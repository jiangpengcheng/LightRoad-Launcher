package cn.lightroad.tlstest;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import java.lang.reflect.Method;
import java.net.CookieHandler;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.X509Certificate;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocketFactory;

/** Run the launcher's built music code in an isolated test app, without account calls or media. */
public final class TlsCheck extends Instrumentation {
    private static final String[] HOSTS = {"u.y.qq.com", "api.tencentmusic.com"};
    private int repeat = 2;
    private boolean checkWebsite;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        checkWebsite = args != null && "true".equals(args.getString("website"));
        if (args != null && args.containsKey("repeat")) {
            try { repeat = Math.max(1, Math.min(10, Integer.parseInt(args.getString("repeat")))); }
            catch (NumberFormatException ignored) { }
        }
        start();
    }

    private SSLSocketFactory factory() throws Exception {
        Context context = getTargetContext();
        Class<?> api = context.getClassLoader().loadClass("io.github.yuntumusic.qq.Api");
        Method tls = api.getDeclaredMethod("tls", Context.class);
        tls.setAccessible(true);
        return (SSLSocketFactory) tls.invoke(null, context);
    }

    // Only emit known public issuer families, never arbitrary certificate or server text.
    private static String issuer(Certificate[] chain) {
        if (chain.length == 0 || !(chain[0] instanceof X509Certificate)) return "unknown";
        String name = ((X509Certificate) chain[0]).getIssuerX500Principal().getName();
        if (name.contains("DigiCert")) {
            if (name.contains(" G5 ")) return "DigiCert-G5";
            if (name.contains(" G2 ")) return "DigiCert-G2";
            return "DigiCert";
        }
        if (name.contains("Let's Encrypt")) return "LetsEncrypt";
        if (name.contains("GlobalSign")) return "GlobalSign";
        if (name.contains("Sectigo")) return "Sectigo";
        if (name.contains("TrustAsia")) return "TrustAsia";
        return "other";
    }

    private static String failure(Throwable error) {
        String kind = "request";
        StringBuilder types = new StringBuilder();
        for (int i = 0; i < 8 && error != null; i++, error = error.getCause()) {
            if (i != 0) types.append('/');
            types.append(error.getClass().getSimpleName());
            String detail = String.valueOf(error.getMessage()).toLowerCase(java.util.Locale.US);
            for (String token : new String[] {"certificate verify failed", "trust anchor",
                    "handshake failure", "protocol version", "connection reset", "timed out",
                    "unknown ca", "no shared cipher", "expired", "not yet valid", "unexpected eof"}) {
                if (detail.contains(token)) types.append('[').append(token).append(']');
            }
            if (error instanceof SSLPeerUnverifiedException) kind = "identity";
            else if (error instanceof CertificateException || error instanceof CertPathValidatorException)
                kind = "certificate";
            else if (error instanceof UnknownHostException) kind = "dns";
            else if (error instanceof SocketTimeoutException) kind = "timeout";
            else if (error instanceof SSLException && kind.equals("request")) kind = "tls";
        }
        return kind + " " + types;
    }

    private boolean check(SSLSocketFactory socketFactory, String host) {
        HttpsURLConnection connection = null;
        Bundle report = new Bundle();
        report.putString("host", host);
        long start = android.os.SystemClock.elapsedRealtime();
        try {
            connection = (HttpsURLConnection) new URL("https", host, "/").openConnection();
            connection.setSSLSocketFactory(socketFactory);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("HEAD");
            connection.setUseCaches(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestProperty("Connection", "close");
            int status = connection.getResponseCode();
            report.putInt("status", status);
            report.putString("issuer", issuer(connection.getServerCertificates()));
            return status >= 100 && status <= 599;
        } catch (Exception error) {
            report.putString("error", failure(error));
            return false;
        } finally {
            report.putLong("ms", android.os.SystemClock.elapsedRealtime() - start);
            if (connection != null) connection.disconnect();
            sendStatus(1, report);
        }
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        boolean success = false;
        try {
            SSLSocketFactory socketFactory = factory();
            CookieHandler previous = CookieHandler.getDefault();
            try {
                CookieHandler.setDefault(null);
                success = true;
                for (int round = 0; round < repeat; ++round)
                    for (String host : HOSTS) success &= check(socketFactory, host);
                // The website is a Referer, not the address used to fetch music metadata.
                if (checkWebsite) result.putString("website", check(socketFactory, "y.qq.com") ? "PASS" : "FAIL");
            } finally {
                CookieHandler.setDefault(previous);
            }
        } catch (Exception | LinkageError error) {
            success = false;
            result.putString("error", failure(error));
        }
        result.putString("test", success ? "PASS" : "FAIL");
        finish(success ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }
}
