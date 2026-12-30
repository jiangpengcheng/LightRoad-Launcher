package cn.lightroad.menufixture;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

/** Disposable launcher target for the system uninstall confirmation test. */
public final class MainActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView label = new TextView(this);
        label.setGravity(Gravity.CENTER);
        label.setTextSize(28);
        label.setText("卸载测试");
        setContentView(label);
    }
}
