package com.faceoslab.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.faceoslab.app.perf.TaskMonitor;
import com.faceoslab.app.ui.TaskMonitorController;
import java.lang.reflect.Field;

/** Explicit synthetic telemetry checks for UI rendering only; never creates identity results. */
final class TaskMonitorChecks {
    private static Object field(Object target,String name) throws Exception {
        Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);
    }
    private static void check(boolean ok,String message) { if(!ok)throw new AssertionError(message); }
    private static boolean contains(View root,String text) {
        if(root instanceof TextView && ((TextView)root).getText().toString().contains(text))return true;
        if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++)
            if(contains(((ViewGroup)root).getChildAt(i),text))return true;
        return false;
    }
    private static void e(TaskMonitor m,long seq,String kind,long ms) {
        m.record(new TaskMonitor.Event(123,seq,kind,1_000_000_000L+ms*1_000_000,1_000_000_000L,900,901,"",0));
    }
    static void run(Instrumentation test) throws Exception {
        Activity a=test.startActivitySync(new Intent().setClassName("com.faceoslab.app","com.faceoslab.app.ui.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        Handler main=(Handler)field(a,"main");Runnable tick=(Runnable)field(a,"tick");
        TaskMonitorController ui=(TaskMonitorController)field(a,"taskUi");
        TaskMonitor m=new TaskMonitor(160);m.begin(123);
        e(m,128,"frame_arrival",0);e(m,128,"detect_queued",0);e(m,128,"detect_running",1);
        e(m,128,"detect_start",1);e(m,128,"detect_end",19);e(m,128,"detect_released",20);
        e(m,128,"live_queued",22);e(m,128,"live_running",46);e(m,128,"live_start",46);
        e(m,128,"live_pass",78);e(m,128,"live_released",79);
        e(m,128,"recog_queued",78);e(m,128,"recog_running",90);e(m,128,"recog_start",90);
        e(m,128,"recog_model_end",116);e(m,128,"recognized",119);e(m,128,"recog_released",120);
        e(m,129,"recog_queued",120);e(m,129,"recog_running",121);
        e(m,130,"live_queued",120);e(m,130,"live_running",121);
        e(m,131,"live_queued",122);e(m,132,"detect_queued",122);e(m,132,"detect_running",123);
        test.runOnMainSync(() -> {
            main.removeCallbacks(tick);
            ((Button)a.findViewById(R.id.task_monitor_open)).performClick();
            ui.refresh(m.snapshot(),new LabConfig(),true,"已连接","等待采样");
            check(m.snapshot().getRunning()==3,"Three stages not observed concurrently");
            check(m.snapshot().getWaiting()==1,"Queued stage not observed");
            check(contains(a.findViewById(R.id.tasks_content),"等待 #131"),"Queued task missing from UI");
            LinearLayout list=a.findViewById(R.id.task_recent_list);check(list.getChildCount()==5,"Recent rows mismatch");
            list.getChildAt(4).performClick();
            check(a.findViewById(R.id.taskDetailPage).getVisibility()==View.VISIBLE,"Detail page missing");
            check(contains(a.findViewById(R.id.task_detail_content),"119.0 ms"),"Task elapsed time incorrect");
            check(contains(a.findViewById(R.id.task_detail_content),"已测排队 37.0 ms"),"Measured queue time incorrect");
            check(contains(a.findViewById(R.id.task_detail_content),"PID 900 / TID 901"),"Process/thread attribution missing");
        });
        test.runOnMainSync(() -> {
            // Navigate through the actual back callback to restore the overview.
            ((androidx.activity.ComponentActivity)a).getOnBackPressedDispatcher().onBackPressed();
            ((Button)a.findViewById(R.id.tasks_freeze)).performClick();
            e(m,131,"timeout",1600);e(m,130,"timeout",1600);
            ui.refresh(m.snapshot(),new LabConfig(),true,"已连接","等待采样");
            check(!contains(a.findViewById(R.id.tasks_content),"请求已过期"),"Frozen display changed");
            ((Button)a.findViewById(R.id.tasks_freeze)).performClick();
            ui.refresh(m.snapshot(),new LabConfig(),true,"已连接","等待采样");
            check(contains(a.findViewById(R.id.tasks_content),"已超时，仍在执行"),"Timeout incorrectly hid active execution");
            m.end(3_000_000_000L);ui.refresh(m.snapshot(),new LabConfig(),false,"已连接","等待采样");
            check(m.snapshot().getRunning()==0,"Stopped observation still shown active");
            check(contains(a.findViewById(R.id.tasks_content),"采集已停止"),"Stop state missing");
            a.finish();
        });
    }
}
