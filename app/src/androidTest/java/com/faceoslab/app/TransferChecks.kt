package com.faceoslab.app

import android.content.*
import android.os.*
import android.system.OsConstants
import com.faceoslab.app.experiment.TransferReceiver
import com.faceoslab.app.experiment.TransferService
import com.faceoslab.app.ipc.ITransferStudy
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.*
import java.util.zip.CRC32

object TransferChecks {
    private fun now()=SystemClock.elapsedRealtimeNanos()
    private fun fds()=File("/proc/self/fd").list()?.size ?: -1

    fun run(ctx:Context,dir:File,crops:List<Pair<ByteArray,ByteArray>>,rounds:Int) {
        val peer=CompletableFuture<ITransferStudy>()
        val connection=object:ServiceConnection {
            override fun onServiceConnected(name:ComponentName,binder:IBinder) {
                peer.complete(ITransferStudy.Stub.asInterface(binder))
            }
            override fun onServiceDisconnected(name:ComponentName) { peer.cancel(false) }
        }
        val begin=now()
        check(ctx.bindService(Intent(ctx,TransferService::class.java),connection,Context.BIND_AUTO_CREATE))
        try {
            val remote=peer.get(10,TimeUnit.SECONDS)
            File(dir,"bind_ns.txt").writeText((now()-begin).toString())
            val modes=if(Build.VERSION.SDK_INT>=27) listOf("local","binder","shared") else listOf("local","binder")
            File(dir,"transfer.csv").printWriter().use { out->
                out.println("round,mode,seq,main_pid,peer_pid,setup_ns,prepare_ns,dispatch_ns,input_ns,ack_ns,main_cpu_ms,peer_cpu_ms,main_pss_kb,peer_pss_kb,fd_before,fd_after")
                TransferReceiver().use { local->
                    repeat(rounds) { round->
                        for(mode in if(round%2==0)modes else modes.reversed()) {
                            val receiver=if(mode=="local")local else remote
                            val fdBefore=fds()
                            val epoch=now()
                            val shared=mode=="shared"
                            val regions=mutableListOf<SharedMemory>()
                            val maps=mutableListOf<ByteBuffer>()
                            val rows=mutableListOf<String>()
                            var active=false
                            try {
                                val setup=Bundle().apply {
                                    putLong("epoch",epoch);putBoolean("begin",true);putBoolean("shared",shared)
                                    if(shared && Build.VERSION.SDK_INT>=27) repeat(2) { i->
                                        val region=SharedMemory.create("face-study-$i",56832)
                                        regions.add(region)
                                        maps.add(region.mapReadWrite())
                                        check(region.setProtect(OsConstants.PROT_READ))
                                        putParcelable("slot$i",region)
                                    }
                                }
                                val pid=receiver.exchange(setup).getInt("pid")
                                active=true
                                val setupNs=now()-epoch
                                check((mode=="local")==(pid==Process.myPid()))
                                var cpu=0L
                                var peerCpu=0L
                                for(i in 0 until 110) {
                                    val slot=i%2
                                    val version=i/2+1L
                                    val (a,b)=crops[(i/2+i)%crops.size] // Each slot must see changing content.
                                    val expected=CRC32().apply {update(a);update(b)}.value
                                    val start=now()
                                    val request=Bundle().apply {
                                        putLong("epoch",epoch);putInt("seq",i);putInt("slot",slot)
                                        putLong("generation",version);putInt("length",a.size+b.size)
                                        if(shared) {
                                            val buffer=maps[slot]
                                            buffer.clear();buffer.put(a).put(b)
                                        } else {
                                            putByteArray("crop80",a);putByteArray("crop112",b)
                                        }
                                    }
                                    val sent=now()
                                    // Synchronous ACK on the instrumentation worker: no reuse on failure.
                                    val ack=receiver.exchange(request)
                                    val end=now()
                                    check(ack.getLong("epoch")==epoch && ack.getInt("seq")==i &&
                                        ack.getInt("slot")==slot && ack.getLong("generation")==version &&
                                        ack.getLong("checksum")==expected)
                                    val received=ack.getLong("receive")
                                    val ready=ack.getLong("ready")
                                    check(received in sent..ready && ready<=end)
                                    if(i==9) {cpu=Process.getElapsedCpuTime();peerCpu=ack.getLong("cpu")}
                                    if(i>=10) rows.add(listOf(round+1,mode,i-10,Process.myPid(),pid,setupNs,
                                        sent-start,received-sent,ready-start,end-start).joinToString(","))
                                }
                                val used=Process.getElapsedCpuTime()-cpu
                                val stats=receiver.exchange(Bundle().apply {putLong("epoch",epoch);putBoolean("finish",true)})
                                active=false
                                val other=if(mode=="local")0L else stats.getLong("cpu")-peerCpu
                                val extra=listOf(used,other,Debug.getPss(),if(mode=="local")0 else stats.getInt("pss"),fdBefore)
                                rows.replaceAll {it+","+extra.joinToString(",")}
                            } finally {
                                if(active) runCatching {receiver.exchange(Bundle().apply {putLong("epoch",epoch);putBoolean("finish",true)})}
                                if(Build.VERSION.SDK_INT>=27) {
                                    maps.forEach {SharedMemory.unmap(it)}
                                    regions.forEach {it.close()}
                                }
                            }
                            val fdAfter=fds()
                            rows.forEach {out.println("$it,$fdAfter")}
                            out.flush()
                        }
                    }
                }
            }
        } finally { ctx.unbindService(connection) }
    }
}
