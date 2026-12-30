package cn.lightroad.fixture;

import android.app.Activity;
import android.os.Bundle;

public final class Start extends Activity {
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        // First launch enables delivery to a freshly installed package.
        finish();
    }
}
