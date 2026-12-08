package com.faceoslab.app.ipc;
import android.os.Bundle;
import com.faceoslab.app.ipc.IAiCallback;
/** Binder only enqueues work. All model work runs in named consumers. */
oneway interface IAiService {
    void submit(in Bundle request, IAiCallback callback);
    void status(IAiCallback callback);
    void deleteTemplate(String name, IAiCallback callback);
    void importSample(String sampleId, IAiCallback callback);
    void evaluate(String datasetJson, IAiCallback callback);
    void cancelEvaluation();
    void crashForTest();
}
