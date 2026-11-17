package com.faceoslab.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Integration test with explicitly synthetic model-output events; not a face accuracy test.
 * Runs against the actual Activity, lifecycle, metrics and record-list UI without ML input fixtures.
 */
public final class OneShotInstrumentation extends Instrumentation {
    private Activity activity;
    private long seq = 1_000_000L;

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }
    private void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private Object field(String name) {
        try {
            Field f = activity.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(activity);
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    private void call(String name, Class<?> type, Object value) {
        try {
            Method m = activity.getClass().getDeclaredMethod(name, type); m.setAccessible(true); m.invoke(activity, value);
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    private Button button(String id) {
        return activity.findViewById(getTargetContext().getResources().getIdentifier(id, "id", "com.faceoslab.app"));
    }
    @SuppressWarnings("unchecked") private List<Bundle> rows() {
        try { return (List<Bundle>) field("metrics").getClass().getMethod("snapshot").invoke(field("metrics")); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private long records() { return rows().stream().filter(b -> "verification_result".equals(b.getString("event"))).count(); }
    private void page(String page) {
        try { Object ui = field("glassUi"); ui.getClass().getMethod("showPage", String.class).invoke(ui, page); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
    private void freezeCameraAnalysis() {
        runOnMainSync(() -> {
            try { Object frames = field("frames"); if (frames != null) ((AutoCloseable) frames).close(); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        SystemClock.sleep(400);
    }
    private void recognized(String name, int featureIndex) {
        float[] vector = new float[512]; vector[featureIndex] = 1f;
        Bundle event = new Bundle();
        event.putString("event", "recognized"); event.putString("note", name);
        event.putLong("epoch", (Long) field("epoch")); event.putLong("seq", ++seq);
        event.putDouble("similarity", .91); event.putFloatArray("embedding", vector);
        call("handleEvent", Bundle.class, event);
    }
    private void assertRows(int expected) {
        check(records() == expected, "Expected " + expected + " decisions, got " + records());
        page("records");
        int id = getTargetContext().getResources().getIdentifier("records_list", "id", "com.faceoslab.app");
        check(((LinearLayout) activity.findViewById(id)).getChildCount() == expected, "Visible record count mismatch");
        page("verify");
    }
    private void report(String message) {
        Bundle b = new Bundle(); b.putString("stream", message); sendStatus(0, b);
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Intent intent = new Intent().setClassName("com.faceoslab.app", "com.faceoslab.app.ui.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity = startActivitySync(intent);
            runOnMainSync(() -> {
                check(!(Boolean) field("recognitionRequested"), "Fresh launch must not capture");
                page("verify"); button("permission").performClick();
            });
            SystemClock.sleep(3500); freezeCameraAnalysis();
            runOnMainSync(() -> {
                recognized("测试人员甲", 0);
                for (int i = 0; i < 20; i++) recognized("测试人员甲", 0);
                assertRows(1);
                check(button("permission").isEnabled(), "Manual reverify button disabled");
                check("再次核验".contentEquals(button("permission").getText()), "Missing reverify label");
                recognized("测试人员乙", 1); assertRows(1);
                seq--; recognized("测试人员乙", 1); assertRows(1);
                recognized("测试人员甲", 0);
                recognized("测试人员乙", 1); assertRows(1);
                recognized("测试人员乙", 1); assertRows(2);
                button("permission").performClick();
            });
            report("Same-person dedup and two-observation person change passed.");
            SystemClock.sleep(2000); freezeCameraAnalysis();
            runOnMainSync(() -> { recognized("测试人员乙", 1); recognized("测试人员乙", 1); assertRows(3); });
            report("Manual reverify creates exactly one additional decision.");
            ActivityMonitor monitor = addMonitor("com.faceoslab.app.ui.MainActivity", null, false);
            runOnMainSync(() -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            Activity rotated = monitor.waitForActivityWithTimeout(10000);
            check(rotated != null, "Rotation did not recreate Activity");
            activity = rotated; removeMonitor(monitor);
            SystemClock.sleep(2500); freezeCameraAnalysis();
            runOnMainSync(() -> {
                recognized("测试人员乙", 1); assertRows(3);
                recognized("测试人员甲", 0); assertRows(3);
                recognized("测试人员甲", 0); assertRows(4);
                recognized("未知身份", 2); recognized("未知身份", 2); assertRows(5);
                recognized("未知身份", 2); assertRows(5);
                recognized("未知身份", 3); assertRows(5);
                recognized("未知身份", 3); assertRows(6);
                button("stop_recognition").performClick();
                check(!(Boolean) field("recognitionRequested"), "Manual stop failed");
            });
            report("Rotation restoration, unknown-person separation and manual stop passed.");
            SystemClock.sleep(1500);
            final int[] count = {0};
            runOnMainSync(() -> { count[0] = rows().size(); assertRows(6); });
            SystemClock.sleep(2000);
            runOnMainSync(() -> check(rows().size() == count[0], "Events grew after manual stop"));
            result.putString("stream", "PASS: Activity, rendered records, duplicate suppression, manual reverify, person change, rotation and stop. Synthetic outputs only.");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable e) {
            result.putString("stream", "FAIL: " + android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
