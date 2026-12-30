package cn.lightroad.home;

/** Compile-time only. The launcher supplies the active day/night policy. */
public abstract class Home extends android.app.Activity {
    public static native boolean light(android.content.SharedPreferences preferences);
}
