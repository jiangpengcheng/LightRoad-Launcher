package android.content;

import java.util.HashMap;
import java.util.Map;

public final class Intent {
    public static final int FLAG_INCLUDE_STOPPED_PACKAGES=32;
    public final Map<String,Object> data=new HashMap<>();
    public final String action;
    public String target,receiver;
    public Intent(String action) { this.action=action; }
    public Intent setClassName(String pkg,String cls) { target=pkg; receiver=cls; return this; }
    public Intent addFlags(int flags) { return this; }
    public Intent putExtra(String key,Object value) { data.put(key,value); return this; }
}
