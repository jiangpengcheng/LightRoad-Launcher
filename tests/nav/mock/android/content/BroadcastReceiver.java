package android.content;
public abstract class BroadcastReceiver {
    public boolean ordered;
    public int result;
    public final boolean isOrderedBroadcast() { return ordered; }
    public final void setResultCode(int value) { assert ordered; result=value; }
    public abstract void onReceive(Context context, Intent intent);
}
