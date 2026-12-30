package cn.lightroad.loadtest;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class Start extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        TextView info = new TextView(this);
        info.setGravity(Gravity.CENTER);
        info.setTextSize(21);
        info.setText("双进程测试  ·  主进程 PID " + android.os.Process.myPid()
                + "\n\n:worker 分配 6 MiB，最多运行 10 分钟\n切到进程管理器查看负载\n");
        panel.addView(info);
        Intent job = new Intent(this, Worker.class);
        Button start = new Button(this);
        start.setText("启动测试负载");
        start.setOnClickListener(view -> startService(job));
        panel.addView(start);
        Button stop = new Button(this);
        stop.setText("停止测试负载");
        stop.setOnClickListener(view -> stopService(job));
        panel.addView(stop);
        setContentView(panel);
        if (state == null) startService(job);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        startService(new Intent(this, Worker.class));
    }
}
