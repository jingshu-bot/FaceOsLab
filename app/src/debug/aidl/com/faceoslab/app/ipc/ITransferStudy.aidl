package com.faceoslab.app.ipc;
import android.os.Bundle;
/** Debug-only IPC microbenchmark. Only the study's background thread waits for ACK. */
interface ITransferStudy {
    Bundle exchange(in Bundle message);
}
