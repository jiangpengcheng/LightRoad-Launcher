package android.os;

public final class Bundle extends java.util.HashMap<String,Object> {
    public String getString(String key) { return get(key) instanceof String?(String)get(key):null; }
    public int getInt(String key,int fallback) { return get(key) instanceof Integer?(Integer)get(key):fallback; }
}
