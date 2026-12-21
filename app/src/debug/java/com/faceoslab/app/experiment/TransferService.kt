package com.faceoslab.app.experiment

import android.app.Service
import android.content.Intent
import android.os.*
import com.faceoslab.app.ipc.ITransferStudy
import java.nio.ByteBuffer
import java.util.zip.CRC32

class TransferService:Service() {
    private val receiver=TransferReceiver()
    override fun onBind(intent:Intent)=receiver
    override fun onUnbind(intent:Intent):Boolean { receiver.close();return false }
    override fun onDestroy() { receiver.close();super.onDestroy() }
}

/** Does no recognition or persistence. Each ACK is sent only after both crops are consumed. */
class TransferReceiver:ITransferStudy.Stub(),AutoCloseable {
    private val maps=mutableListOf<ByteBuffer>()
    private val versions=LongArray(2)
    private var epoch=0L

    @Synchronized override fun close() {
        if(Build.VERSION.SDK_INT>=27) maps.forEach { SharedMemory.unmap(it) }
        maps.clear()
        versions.fill(0)
        epoch=0
    }

    @Synchronized override fun exchange(message:Bundle):Bundle {
        val receive=SystemClock.elapsedRealtimeNanos()
        val id=message.getLong("epoch")
        require(id>0)
        if(message.getBoolean("begin")) {
            close()
            try {
                if(message.getBoolean("shared")) {
                    check(Build.VERSION.SDK_INT>=27)
                    repeat(2) { i->
                        requireNotNull(message.getParcelable<SharedMemory>("slot$i")).use { region->
                            require(region.size==56832)
                            maps.add(region.mapReadOnly())
                        }
                    }
                }
                epoch=id
            } catch(t:Throwable) { close();throw t }
            return Bundle().apply {putInt("pid",Process.myPid())}
        }
        require(epoch==id)
        if(message.getBoolean("finish")) {
            close()
            return Bundle().apply {
                putInt("pss",Debug.getPss().toInt())
                putLong("cpu",Process.getElapsedCpuTime())
            }
        }
        val slot=message.getInt("slot",-1)
        val generation=message.getLong("generation")
        val seq=message.getInt("seq",-1)
        require(slot in 0..1 && seq>=0 && generation>versions[slot])
        require(message.getInt("length")==56832)
        val a:ByteArray
        val b:ByteArray
        if(maps.isEmpty()) {
            a=requireNotNull(message.getByteArray("crop80"))
            b=requireNotNull(message.getByteArray("crop112"))
        } else {
            a=ByteArray(19200);b=ByteArray(37632)
            maps[slot].duplicate().get(a).get(b)
        }
        require(a.size==19200 && b.size==37632)
        val ready=SystemClock.elapsedRealtimeNanos()
        versions[slot]=generation
        val checksum=CRC32().apply {update(a);update(b)}.value
        return Bundle().apply {
            putLong("epoch",id);putInt("seq",seq);putInt("slot",slot);putLong("generation",generation)
            putLong("receive",receive);putLong("ready",ready);putLong("checksum",checksum)
            putLong("cpu",Process.getElapsedCpuTime())
        }
    }
}
