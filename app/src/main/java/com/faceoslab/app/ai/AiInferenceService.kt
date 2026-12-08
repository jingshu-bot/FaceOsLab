package com.faceoslab.app.ai

import android.app.Service
import android.content.Intent
import android.os.*
import com.faceoslab.app.BuildConfig
import com.faceoslab.app.LabConfig
import com.faceoslab.app.ipc.*

open class AiInferenceService : Service() {
    private var engine: AiEngine?=null
    private var engineConfig=""
    private fun send(cb: IAiCallback?, b: Bundle) { try { cb?.onEvent(b) } catch(_: RemoteException) { /* client left */ } }
    private val binder=object : IAiService.Stub() {
        override fun submit(request: Bundle, callback: IAiCallback?) { engine?.submit(request) { send(callback,it) } }
        override fun status(callback: IAiCallback?) { engine?.status { send(callback,it) } }
        override fun deleteTemplate(name: String, callback: IAiCallback?) { engine?.delete(name) { send(callback,it) } }
        override fun importSample(sampleId: String, callback: IAiCallback?) { engine?.importSample(sampleId) { send(callback,it) } }
        override fun evaluate(datasetJson: String,callback: IAiCallback?) { engine?.evaluate(datasetJson) { send(callback,it) } }
        override fun cancelEvaluation() { engine?.cancelEvaluation() }
        override fun crashForTest() {
            if(BuildConfig.DEBUG && this@AiInferenceService !is LocalInferenceService) {
                // Refuse to kill the local-process baseline: otherwise the UI would be killed as well.
                Process.killProcess(Process.myPid())
            }
        }
    }
    override fun onBind(intent: Intent): IBinder {
        val config=LabConfig.from(intent.getBundleExtra("config") ?: Bundle())
        if(engine==null || engineConfig!=config.label()) {
            engine?.close();engine=AiEngine(this,config);engineConfig=config.label()
        }
        return binder
    }
    override fun onDestroy() { engine?.close();engine=null;super.onDestroy() }
}

/** Same implementation, no android:process attribute in manifest; this is the single-process control. */
class LocalInferenceService : AiInferenceService()
