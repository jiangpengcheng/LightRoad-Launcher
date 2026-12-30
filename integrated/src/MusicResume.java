package io.github.yuntumusic.qq;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.JsonReader;
import cn.lightroad.home.MusicLink;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;

/** One startup decision per launcher process, independent of page and window lifetimes. */
final class MusicResume {
    private static boolean launched;

    static void launch(Context app) {
        if (launched) return;
        launched = true;
        String source = MusicAccount.source(app);
        boolean bluetooth = MusicAccount.BLUETOOTH.equals(source);
        File file = app.getFileStreamPath(MusicSources.queueFile(app));
        if (!bluetooth && !file.isFile()) return;
        if (Api.prefs(app).getBoolean("autoPlay", false)) {
            try {
                if (app.startService(new Intent(app, PlaybackService.class)
                        .setAction("resumeQueue").putExtra("source", source)) != null) return;
            } catch (IllegalStateException | SecurityException ignored) {
                // A system that disallows background starts can still display the saved song.
            }
        }
        if (bluetooth) return;
        Api.POOL.execute(() -> {
            try {
                Intent song = readPreview(file);
                if (song != null) new Handler(Looper.getMainLooper()).post(() -> {
                    if (source.equals(MusicAccount.source(app))) MusicLink.preview(song);
                });
            } catch (IOException | RuntimeException ignored) {
                // Missing, interrupted or incompatible save. Never start playback from a preview.
            }
        });
    }

    // The existing files put "items" before "index". Stream through the header first
    // and rewind the same file to read just one track, even for large playlists.
    static Intent readPreview(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            if (in.getChannel().size() > 2 * 1024 * 1024) return null;
            JsonReader r = new JsonReader(new InputStreamReader(in, "UTF-8"));
            int index = 0;
            r.beginObject();
            while (r.hasNext()) {
                if ("index".equals(r.nextName())) { index = r.nextInt(); break; }
                r.skipValue();
            }
            if (index < 0) return null;
            in.getChannel().position(0);
            r = new JsonReader(new InputStreamReader(in, "UTF-8"));
            r.beginObject();
            while (r.hasNext()) {
                if (!"items".equals(r.nextName())) { r.skipValue(); continue; }
                r.beginArray();
                while (r.hasNext() && index > 0) { r.skipValue(); index--; }
                if (!r.hasNext()) return null;
                String title = "", artist = "", cover = "";
                r.beginObject();
                while (r.hasNext()) {
                    String key = r.nextName();
                    if ("name".equals(key)) title = r.nextString();
                    else if ("artist".equals(key)) artist = r.nextString();
                    else if ("cover".equals(key) && r.peek() == android.util.JsonToken.STRING) cover = r.nextString();
                    else r.skipValue();
                }
                return title.isEmpty() ? null : preview(title, artist, cover);
            }
            return null;
        }
    }

    static Intent preview(String title, String artist, String cover) {
        return new Intent("cn.lightroad.home.LYRIC").putExtra("title", title)
                .putExtra("artist", artist).putExtra("cover", cover).putExtra("playing", false);
    }
}
