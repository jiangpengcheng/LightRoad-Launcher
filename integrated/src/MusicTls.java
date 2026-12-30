package io.github.yuntumusic.qq;

import android.content.Context;
import android.os.Build;
import java.io.InputStream;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** Keep the original system trust and ISRG root. On KitKat the music API's
 * intermediate may lead to a root absent from the 2013 system CA bundle. */
final class MusicTls {
    private static final int ISRG_X1 = 0x7f040000;
    private static final int DIGICERT_G2 = 0x7f040001;

    static SSLSocketFactory factory(Context context) throws Exception {
        X509TrustManager trust = BackendTrust.system();
        try (InputStream isrg = context.getResources().openRawResource(ISRG_X1)) {
            trust = BackendTrust.withExtraRoot(trust, isrg);
        }
        if (Build.VERSION.SDK_INT <= 19) {
            try (InputStream g2 = context.getResources().openRawResource(DIGICERT_G2)) {
                trust = BackendTrust.withExtraRoot(trust, g2);
            }
        }
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, new TrustManager[]{trust}, null);
        return tls.getSocketFactory();
    }
}
