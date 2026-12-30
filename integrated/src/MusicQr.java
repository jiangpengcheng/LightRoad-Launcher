package io.github.yuntumusic.qq;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.Base64;
import io.nayuki.qrcodegen.QrCode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** Generates the login image locally. The temporary URL stays in memory. */
final class MusicQr {
    private MusicQr() {}

    static String image(String url) throws IOException {
        QrCode qr = QrCode.encodeText(url, QrCode.Ecc.MEDIUM);
        // 246 px is the login image at 1280x720. Keep an integer grid with
        // at least four white modules on every side, even for a longer URL.
        int size = Math.max(246, (qr.size + 8) * 3);
        int unit = size / (qr.size + 8);
        int inset = (size - unit * qr.size) / 2;
        Bitmap image = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
        try {
            image.eraseColor(Color.WHITE);
            Canvas canvas = new Canvas(image);
            Paint black = new Paint(0);
            black.setColor(Color.BLACK);
            for (int y = 0; y < qr.size; ++y) {
                int top = inset + y * unit;
                for (int x = 0; x < qr.size; ++x) {
                    if (!qr.getModule(x, y)) continue;
                    int left = inset + x * unit;
                    canvas.drawRect(left, top, left + unit, top + unit, black);
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!image.compress(Bitmap.CompressFormat.PNG, 100, out))
                throw new IOException("二维码生成失败，请刷新");
            return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } finally {
            image.recycle();
        }
    }
}
