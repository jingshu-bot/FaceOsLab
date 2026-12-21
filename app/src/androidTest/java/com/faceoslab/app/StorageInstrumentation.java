package com.faceoslab.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import com.faceoslab.app.data.VerificationHistory;
import com.faceoslab.app.data.PersonAvatar;
import com.faceoslab.app.data.FaceStore;
import com.faceoslab.app.data.PublicSamples;
import com.faceoslab.app.ai.AiEngine;
import com.faceoslab.app.ai.ScrfdDetector;
import com.faceoslab.app.ai.FaceAlign;
import com.faceoslab.app.ai.ImageOps;
import com.faceoslab.app.ai.EdgeFaceRecognizer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.io.File;
import java.util.List;

/** Durable storage and real-model public-image tests. No claim of liveness accuracy. */
public class StorageInstrumentation extends Instrumentation {
    private String phase;
    @Override public void onCreate(Bundle args) { super.onCreate(args);phase=args.getString("phase","seed");start(); }
    private void check(boolean value,String why) { if(!value)throw new AssertionError(why); }
    private Bundle row(String id,long round,String name,long time) {
        Bundle b=new Bundle();b.putString("event","verification_result");b.putString("record_id",id);
        b.putLong("round_id",round);b.putLong("recorded_at_ms",time);b.putString("note",name);
        b.putString("decision","passed");b.putBoolean("passed",true);b.putDouble("similarity",.83);return b;
    }
    @Override public void onStart() {
        Bundle answer=new Bundle();
        try {
            if ("jointFixed".equals(phase) || "jointSmoke".equals(phase)) {
                JointChecks.INSTANCE.run(this, "jointSmoke".equals(phase));
                answer.putString("stream","PASS: " + phase + " recorded");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if ("peerFixed".equals(phase) || "peerCamera".equals(phase)) {
                PeerChecks.INSTANCE.run(this, "peerCamera".equals(phase));
                answer.putString("stream", "PASS: " + phase + " recorded");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("scheduleCamera".equals(phase) || "cameraDaily".equals(phase) || "cameraStress".equals(phase)) {
                ScheduleCameraCapture.INSTANCE.run(this,phase);
                answer.putString("stream","PASS: " + phase + " windows recorded.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("scheduleScreen".equals(phase)) {
                ScheduleScreenChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: replay, cancel, reopen and switch scheduling tabs.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("scheduleForeground".equals(phase)) {
                SchedulingChecks.INSTANCE.foreground(this);
                answer.putString("stream","PASS: foreground scheduling replay completed.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("schedule".equals(phase)) {
                SchedulingChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: three scheduling policies, four SCRFD replay loads.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("index160".equals(phase)) {
                PhoneChecks.INSTANCE.index(this);
                answer.putString("stream","PASS: template invalidation and paired lookup.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("camera160".equals(phase)) {
                CameraCapture.INSTANCE.run(this);
                answer.putString("stream","PASS: synchronized camera trial");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("fixed160".equals(phase)) {
                PhoneChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: phone fixed workload, PAD scales, transform and group faces.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("paired".equals(phase)) {
                PairedChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: paired offline model experiment. No camera or live user.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("course".equals(phase)) {
                CourseChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: sample validity, service restart, timeout, late reply, burst control.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("people_ui".equals(phase)) {
                PeoplePageChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: people states, search, exact history, old template and enrollment handoff.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("records_ui".equals(phase)) {
                RecordPageChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: records, search, counts, detail, export menu and equipment tabs. Synthetic events.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("preview_overlay".equals(phase)) {
                PreviewOverlayChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: SCRFD preview, mirrored landmarks, box, confidence, latency and clearing.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("verify_ui".equals(phase)) {
                VerificationPageChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: verification UI, three-frame confirmation, saved detail, retry and stop. Synthetic events.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("enrollment".equals(phase)) {
                EnrollmentChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: consent, blank name, duplicate retry, arrows, completion and verify handoff. Synthetic events, no verification records.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("device_ui".equals(phase)) {
                EquipmentPageChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: station selection, registration, active, called, scheduling, receipt, application records. Local fixtures only.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("organization".equals(phase)) {
                OrganizationChecks.INSTANCE.run(this);
                answer.putString("stream","PASS: five tabs, default equipment page, application return, standalone and equipment start/cancel, no training or maintenance UI, AI fault experiment retained and record categories. No successful inference simulated.");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            if("equipment".equals(phase)) {
                EquipmentChecks.INSTANCE.run(getTargetContext());
                answer.putString("stream","PASS: applications, identity mismatch, concurrent claims, restart, expiry, PDF, v1/v2 migration removes offline flags without losing active, queued or returned sessions, history migration");
                finish(Activity.RESULT_OK,answer);
                return;
            }
            VerificationHistory history=new VerificationHistory(getTargetContext());
            if("seed".equals(phase)) {
                long before=history.count();
                history.append(row("storage-test-a",7,"重启保存测试",1700000000000L));
                history.append(row("storage-test-a",7,"重复回调不应新增",1700000000000L));
                history.append(row("storage-test-b",7,"相同轮次编号跨进程仍独立",1700000001000L));
                check(history.count()==before+2,"UUID dedup or cross-session records failed");
                history.close();history=new VerificationHistory(getTargetContext());
                check(history.count()==before+2,"Database reopen lost records");
                byte[] rgb=new byte[112*112*3];java.util.Arrays.fill(rgb,(byte)140);
                PersonAvatar.INSTANCE.save(getTargetContext(),"avatar-restart-test",rgb);
                Bitmap thumb=PersonAvatar.INSTANCE.load(getTargetContext(),"avatar-restart-test");
                check(thumb!=null&&thumb.getWidth()==112,"Avatar save failed");thumb.recycle();
            } else if("restart".equals(phase)) {
                List<Bundle> records=history.snapshot(500);
                check(records.stream().anyMatch(b -> "storage-test-a".equals(b.getString("record_id"))),"Record lost after process restart");
                check(records.stream().anyMatch(b -> "storage-test-b".equals(b.getString("record_id"))),"Same-round separate record lost");
                File csv=history.export(getTargetContext());String text=new String(java.nio.file.Files.readAllBytes(csv.toPath()),java.nio.charset.StandardCharsets.UTF_8);
                check(text.contains("storage-test-a")&&text.contains("相同轮次编号"),"History export missing old records");
                Bitmap thumb=PersonAvatar.INSTANCE.load(getTargetContext(),"avatar-restart-test");
                check(thumb!=null,"Avatar lost after process restart");thumb.recycle();
                PersonAvatar.INSTANCE.delete(getTargetContext(),"avatar-restart-test");
                check(PersonAvatar.INSTANCE.load(getTargetContext(),"avatar-restart-test")==null,"Avatar delete failed");
            } else if("monitor".equals(phase)) {
                TaskMonitorChecks.run(this);
            } else if("pdf".equals(phase)) {
                PdfReportChecks.run(this);
            } else if("public_pad".equals(phase)) {
                PublicPadChecks.run(this);
            } else if("public_benchmark".equals(phase)) {
                PublicBenchmarkChecks.run(this);
            } else if("complete".equals(phase)) {
                CompleteFeatureChecks.run(this);
            } else if("samples".equals(phase)) {
                AiEngine engine=new AiEngine(getTargetContext(),new LabConfig());
                try {
                    for(PublicSamples.Sample sample:PublicSamples.INSTANCE.getAll()) {
                        CountDownLatch latch=new CountDownLatch(1);final Bundle[] returned={null};
                        engine.importSample(sample.getId(),b -> {returned[0]=b;latch.countDown();return kotlin.Unit.INSTANCE;});
                        check(latch.await(40,TimeUnit.SECONDS),"Sample import timeout");
                        check("sample_imported".equals(returned[0].getString("event")),"Sample import: "+returned[0].getString("note"));
                        FaceStore faces=new FaceStore(getTargetContext());
                        check(faces.names().contains(sample.getName()),"Sample template missing");
                        Bitmap thumb=PersonAvatar.INSTANCE.load(getTargetContext(),sample.getName());
                        check(thumb!=null,"Sample avatar missing");thumb.recycle();
                        Bitmap picture;
                        try(java.io.InputStream in=getTargetContext().getAssets().open(sample.getAsset())) {picture=BitmapFactory.decodeStream(in);}
                        ScrfdDetector detector=new ScrfdDetector(getTargetContext());
                        java.util.List<com.faceoslab.app.ai.FaceBox> boxes;
                        try { boxes=detector.detect(picture); } finally {detector.close();}
                        check(boxes.size()==1,"Public sample is not a single detected face");
                        Bitmap aligned=FaceAlign.INSTANCE.align(picture,boxes.get(0).getKps());picture.recycle();
                        byte[] rgb=ImageOps.INSTANCE.bytes(aligned,false);aligned.recycle();
                        EdgeFaceRecognizer recognizer=new EdgeFaceRecognizer(getTargetContext());
                        float[] vector;
                        try {vector=recognizer.embed(rgb);} finally {recognizer.close();}
                        check(sample.getName().equals(faces.match(vector,.6f).getFirst()),"Imported public sample not self-matching");
                        check(faces.checkPortrait("重复录入测试",vector)==FaceStore.Registration.SAME_FACE,"Duplicate portrait accepted");
                        check(!faces.enroll("重复录入测试",vector),"Renamed sample stored");
                        check(!faces.names().contains("重复录入测试"),"Duplicate name persisted");
                    }
                } finally { engine.close(); }
            }
            history.close();
            answer.putString("stream","PASS: "+phase+" durable history/avatars or real public sample import and matching. No liveness accuracy claim.");
            finish(Activity.RESULT_OK,answer);
        } catch(Throwable e) { answer.putString("stream","FAIL: "+android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,answer); }
    }
}
