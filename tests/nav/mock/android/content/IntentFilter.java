package android.content;
public final class IntentFilter {
    public final java.util.Set<String> actions=new java.util.HashSet<>();
    public IntentFilter(String action) { addAction(action); }
    public void addAction(String action) { actions.add(action); }
}
