package com.faceoslab.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.LinearLayout;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Actual Activity workflow test using synthetic model events, not a face accuracy test. */
public final class OneShotInstrumentation extends StorageInstrumentation {
    private Activity activity;
    private boolean storageMode;
    private long seq=1_000_000L;
    private void check(boolean ok,String message) { if(!ok) throw new AssertionError(message); }
    @Override public void onCreate(Bundle args) { storageMode=args.containsKey("phase");super.onCreate(args); }
    @Override public void callActivityOnResume(Activity resumed) {
        super.callActivityOnResume(resumed);
        if(resumed.getClass().getName().equals("com.faceoslab.app.ui.MainActivity")) activity=resumed;
    }
    private Object field(String name) {
        try { Field f=activity.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(activity); }
        catch(Exception e) { throw new RuntimeException(e); }
    }
    private void call(String name,Class<?> type,Object arg) {
        try { Method m=activity.getClass().getDeclaredMethod(name,type);m.setAccessible(true);m.invoke(activity,arg); }
        catch(Exception e) { throw new RuntimeException(e); }
    }
    private Button button(String name) {
        return activity.findViewById(getTargetContext().getResources().getIdentifier(name,"id","com.faceoslab.app"));
    }
    private void page(String name) {
        try { Object ui=field("glassUi");ui.getClass().getMethod("showPage",String.class).invoke(ui,name); }
        catch(Exception e) { throw new RuntimeException(e); }
    }
    @SuppressWarnings("unchecked") private List<Bundle> rows() {
        try { return (List<Bundle>)field("metrics").getClass().getMethod("snapshot").invoke(field("metrics")); }
        catch(Exception e) { throw new RuntimeException(e); }
    }
    private long records() { return rows().stream().filter(b -> "verification_result".equals(b.getString("event"))).count(); }
    private Bundle event(String kind,String name,int feature) {
        Bundle b=new Bundle();b.putString("event",kind);b.putString("note",name);
        b.putLong("seq",++seq);b.putLong("epoch",(Long)field("epoch"));
        b.putDouble("similarity",.91);b.putDouble("score","live_fail".equals(kind)?.2:.9);
        float[] v=new float[512];v[feature]=1;b.putFloatArray("embedding",v);return b;
    }
    private void recognized(String name,int feature) { call("handleEvent",Bundle.class,event("recognized",name,feature)); }
    private void confirmed(String name,int feature) {
        long now=SystemClock.elapsedRealtimeNanos();long before=records();
        for(int i=0;i<3;i++) {
            Bundle b=event("recognized",name,feature);b.putLong("frame_ns",now-(2-i)*200_000_000L);
            call("handleEvent",Bundle.class,b);
            if(i<2)check(records()==before,"Identity ended before three consistent frames");
        }
    }
    private void freeze() {
        runOnMainSync(() -> {
            try { Object f=field("frames");if(f!=null)((AutoCloseable)f).close(); }
            catch(Exception e) { throw new RuntimeException(e); }
        });
        SystemClock.sleep(250);
    }
    private void startRound() {
        runOnMainSync(() -> { page("verify");button("permission").performClick(); });
        SystemClock.sleep(900);freeze();
    }
    private void assertRecords(int expected) {
        try { ((java.util.concurrent.ExecutorService)field("disk")).submit(() -> {}).get(8,java.util.concurrent.TimeUnit.SECONDS); }
        catch(Exception e) { throw new RuntimeException(e); }
        check(records()==expected,"Expected "+expected+" final metric rows, got "+records());
        page("records");
        int id=getTargetContext().getResources().getIdentifier("records_list","id","com.faceoslab.app");
        check(((LinearLayout)activity.findViewById(id)).getChildCount()==expected,"Visible final records differ");
        page("verify");
    }
    private void expired() {
        call("checkRoundDeadline",long.class,SystemClock.elapsedRealtimeNanos()+13_000_000_000L);
    }
    private void stopped() { check(!(Boolean)field("recognitionRequested"),"Capture did not stop"); }
    private void report(String message) { Bundle b=new Bundle();b.putString("stream",message);sendStatus(0,b); }
    private void rotate() {
        ActivityMonitor monitor=addMonitor("com.faceoslab.app.ui.MainActivity",null,false);
        runOnMainSync(() -> activity.setRequestedOrientation(
            activity.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
                ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT : ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
        Activity rotated=monitor.waitForActivityWithTimeout(10000);check(rotated!=null,"No rotated activity");
        activity=rotated;removeMonitor(monitor);SystemClock.sleep(1000);freeze();
    }
    @Override public void onStart() {
        if(storageMode) { super.onStart();return; }
        Bundle result=new Bundle();
        try {
            activity=startActivitySync(new Intent().setClassName("com.faceoslab.app","com.faceoslab.app.ui.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(() -> { stopped();assertRecords(0); });
            startRound();
            runOnMainSync(() -> {
                check(((com.faceoslab.app.ui.VerificationSession)field("verification")).getMode()==com.faceoslab.app.ui.VerificationSession.Mode.SINGLE,"Default mode is not single");
                Bundle late=event("recognized","测试乙",1);
                confirmed("测试甲",0);stopped();assertRecords(1);
                check(field("frames")==null && (Long)field("epoch")==0L,"Successful single round still captures");
                check("核验通过 · 本轮已结束".equals(field("uiTitle")),"Single success state unclear");
                call("handleEvent",Bundle.class,late);recognized("测试乙",1);expired();assertRecords(1);
            });
            rotate();
            runOnMainSync(() -> {stopped();check("核验通过 · 本轮已结束".equals(field("uiTitle")),"Single success lost after rotation");assertRecords(1);});
            startRound();
            runOnMainSync(() -> {
                confirmed("测试甲",0);stopped();assertRecords(2);
                ((com.faceoslab.app.ui.VerificationSession)field("verification")).selectMode(com.faceoslab.app.ui.VerificationSession.Mode.CONTINUOUS);
            });
            report("PASS: single default stops after success, ignores late/new-person events, restores stopped success and requires explicit next round.");
            startRound();
            final Bundle[] old={null};
            runOnMainSync(() -> {
                for(int i=0;i<8;i++)call("handleEvent",Bundle.class,event("live_fail","",0));
                assertRecords(2);
                confirmed("测试甲",0);assertRecords(3);
                check("上一位已通过 · 等待下一位".equals(field("uiTitle")),"Previous-person label missing");
                for(int i=0;i<10;i++)recognized("测试甲",0);
                assertRecords(3);old[0]=event("recognized","测试乙",1);
                recognized("测试乙",1);assertRecords(3);
                recognized("测试乙",1);assertRecords(3);
                check("检测到新人员 · 正在核验".equals(field("uiTitle")),"New round not started");
                call("handleEvent",Bundle.class,old[0]);assertRecords(3);
            });
            SystemClock.sleep(900);freeze();
            runOnMainSync(() -> { confirmed("测试乙",1);assertRecords(4); });
            report("PASS: intermediate failures create no records; change monitoring starts fresh round and old events are ignored.");
            startRound();
            runOnMainSync(() -> {
                Bundle unknown=event("recognized","未知身份",2);
                confirmed("未知身份",2);stopped();assertRecords(5);
                check("核验未通过".equals(field("uiTitle")),"Unknown shown as success");
                recognized("测试甲",0);assertRecords(5);
                check(rows().stream().filter(b -> "verification_result".equals(b.getString("event")) && !b.getBoolean("passed")).count()==1,"Unknown outcome not failed");
            });
            rotate();
            runOnMainSync(() -> { stopped();check("核验未通过".equals(field("uiTitle")),"Failed outcome lost after rotation");assertRecords(5); });
            startRound();
            runOnMainSync(() -> {
                call("handleEvent",Bundle.class,event("live_fail","",0));assertRecords(5);expired();stopped();assertRecords(6);
                check("live_failed".equals(rows().stream().filter(b -> "verification_result".equals(b.getString("event"))).reduce((a,b)->b).get().getString("decision")),"Wrong liveness timeout reason");
                recognized("测试甲",0);assertRecords(6);
            });
            startRound();
            runOnMainSync(() -> { expired();stopped();assertRecords(7); });
            startRound();
            runOnMainSync(() -> { button("stop_recognition").performClick();stopped();expired();assertRecords(7); });
            report("PASS: unknown rejection, terminal deadlines, late callbacks, cancel and rotated failed state.");
            runOnMainSync(() -> call("beginEnrollment",String.class,"录入测试"));
            SystemClock.sleep(900);freeze();
            runOnMainSync(() -> {
                try {
                    Field newerNoFace=activity.getClass().getDeclaredField("lastNoFace");newerNoFace.setAccessible(true);
                    newerNoFace.set(activity,seq+1000);
                } catch(Exception e) { throw new RuntimeException(e); }
                for(int step=1;step<=2;step++) {
                    Bundle progress=event("enrollment_progress","转头采样",3);progress.putInt("enroll_step",step);
                    call("handleEvent",Bundle.class,progress);
                    // assertRecords navigates away, which intentionally cancels an active enrollment.
                    check(records()==7,"Partial enrollment generated a verification record");
                    check(((Integer)field("enrollmentStep"))==step,"Guided enrollment did not advance");
                    check((Boolean)field("recognitionRequested"),"Partial enrollment ended capture");
                }
                Bundle b=event("recognized","已注册 录入测试",3);b.putBoolean("enrollment",true);b.putBoolean("enrolled",true);
                call("handleEvent",Bundle.class,b);stopped();assertRecords(7);
                check("人员录入完成".equals(field("uiTitle")),"Enrollment not completed separately");
                recognized("录入测试",3);assertRecords(7);
            });
            runOnMainSync(() -> call("beginEnrollment",String.class,"重复测试"));
            SystemClock.sleep(900);freeze();
            runOnMainSync(() -> {
                Bundle b=event("recognized","姓名重复 请先删除",3);b.putBoolean("enrollment",true);b.putBoolean("enrolled",false);
                call("handleEvent",Bundle.class,b);stopped();assertRecords(7);
                check("本次未完成录入".equals(field("uiTitle")),"Duplicate enrollment not separated");
            });
            startRound();
            runOnMainSync(() -> { page("people");stopped();page("verify");assertRecords(7); });
            report("PASS: enrollment success and duplicate stop capture without verification records; personnel management pauses capture.");
            startRound();
            runOnMainSync(() -> { confirmed("测试甲",0);assertRecords(8); });
            // Recreate once more while monitoring; previous identity remains latched.
            ActivityMonitor monitor=addMonitor("com.faceoslab.app.ui.MainActivity",null,false);
            runOnMainSync(() -> activity.recreate());
            Activity recreated=monitor.waitForActivityWithTimeout(10000);check(recreated!=null,"No recreated activity");
            activity=recreated;removeMonitor(monitor);SystemClock.sleep(1000);freeze();
            runOnMainSync(() -> { recognized("测试甲",0);assertRecords(8);button("stop_recognition").performClick();stopped(); });
            result.putString("stream","PASS: Workflow integration, exactly one final result per round, new-person reverify, unknown rejection, failure timeout, cancel, enrollment isolation, management pause and recreation. Synthetic output fixtures only.");
            finish(Activity.RESULT_OK,result);
        } catch(Throwable e) {
            result.putString("stream","FAIL: "+android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
