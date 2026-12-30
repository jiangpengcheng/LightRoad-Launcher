package android.content;

import android.os.Bundle;

public final class Intent {
    public static final int FLAG_INCLUDE_STOPPED_PACKAGES=32;
    public static final int FLAG_EXCLUDE_STOPPED_PACKAGES=16;
    private final Bundle data=new Bundle();
    private final String action;
    public String target, receiver;
    public Intent(String action) { this.action=action; }
    public String getAction() { return action; }
    public String getPackage() { return target; }
    public String getStringExtra(String key) { return data.getString(key); }
    public Bundle getExtras() { return data; }
    public Intent setPackage(String pkg) { target=pkg; return this; }
    public Intent setClassName(String pkg,String cls) { target=pkg; receiver=cls; return this; }
    public Intent addFlags(int flags) { return this; }
    public Intent putExtra(String key,Object value) { data.put(key,value); return this; }
}
