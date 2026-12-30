package android.content.pm;
public final class PackageManager {
    public static final int SIGNATURE_MATCH=0;
    public boolean sameSigner;
    public int checkSignatures(String a,String b) {
        assert "cn.lightroad.home".equals(a) && "com.autonavi.amapauto".equals(b);
        return sameSigner ? SIGNATURE_MATCH : -3;
    }
    public static final class NameNotFoundException extends Exception {}
    public final boolean enabled=true;
    public PackageManager getApplicationInfo(String pkg,int flags) throws NameNotFoundException { return this; }
}
