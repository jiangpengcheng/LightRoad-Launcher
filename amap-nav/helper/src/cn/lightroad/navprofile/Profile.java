package cn.lightroad.navprofile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.zip.CRC32;

/** File-only profile for the 58-line hougeSettings version. No Android dependencies. */
public final class Profile {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int LIMIT = 128 * 1024;
    private static final int MAGIC = 0x4e415601;
    private static final String[] KEYS = {
        "带城市天气播报", "城市播报省", "城市播报市", "城市播报县或区域", "天气问候语", "抓日志log"
    };
    private final File root, storage;
    private final byte[] channelXml;

    public Profile(File sharedRoot, File privateDir, byte[] channelXml) {
        this.root = sharedRoot;
        this.storage = privateDir;
        this.channelXml = channelXml.clone();
    }

    public String status() throws IOException { return run(0); }
    public void apply() throws IOException { run(1); }
    public void applyBasic() throws IOException { run(3); }
    public void restore() throws IOException { run(2); }

    private static final class Problem extends IOException {
        Problem(String message) { super(message); }
    }

    // Serialize button presses even if the activity was recreated during a write.
    private String run(int action) throws IOException {
        synchronized (Profile.class) {
            try {
                return update(action);
            } catch (Problem e) {
                throw e;
            } catch (IOException | SecurityException e) {
                throw new IOException("文件读写失败，请检查存储权限和剩余空间，再重新检查配置。", e);
            }
        }
    }

    private String update(int action) throws IOException {
        File journal = child(storage, "nav-profile-v1.bak");
        byte[] saved = read(journal, 2 * LIMIT + 16);
        Plan plan = saved == null ? null : unpack(saved);
        File settings, directory, channels;
        byte[] current, xml;
        try {
            settings = child(root, "hougeSettings.txt");
            directory = child(root, "amapauto9");
            if (directory.exists() && !directory.isDirectory())
                throw new Problem("amapauto9 不是文件夹，无法安全修改。");
            channels = child(directory, "sm_channels.xml");
            current = read(settings, LIMIT);
            xml = read(channels, LIMIT);
            if (plan == null) {
                // Without a journal even an identical XML might belong to someone else.
                if (xml != null) throw new Problem("已有 sm_channels.xml 且没有本工具的备份，不会覆盖或删除。");
                if (action == 2) return "ready";
                if (current == null) throw new Problem("未找到 hougeSettings.txt，请先完整启动一次高德再退出。");
                plan = new Plan(current, action == 3 ? new byte[0] : channelXml);
                if (action == 0) return "ready";
            } else if ((!Arrays.equals(current, plan.before) && !Arrays.equals(current, plan.after))
                    || (xml != null && (plan.xml.length == 0 || !Arrays.equals(xml, plan.xml)))) {
                throw new Problem("配置已被其他程序或用户改动。已保留备份，未覆盖当前文件。");
            }
        } catch (Problem e) {
            if (action == 0) return saved == null ? "conflict" : "changed";
            throw e;
        }

        if (action == 0) {
            if (!Arrays.equals(current, plan.after)) return "partial";
            if (plan.xml.length == 0) return "basic";
            return xml != null ? "applied" : "partial";
        }

        if (action == 1 || action == 3) {
            boolean extended = plan.xml.length > 0;
            if (extended && !Arrays.equals(plan.xml, channelXml))
                throw new Problem("发现旧版配置，请先恢复再应用新版。");
            if (!storage.isDirectory() && !storage.mkdirs()) throw new Problem("无法创建私有备份目录。");
            if (extended && !directory.isDirectory() && !directory.mkdir()) throw new Problem("无法创建 amapauto9 目录。");
            // Persist both expected versions before touching either shared file.
            if (saved == null) write(journal, null, pack(plan));
            if (extended && xml == null) write(channels, null, plan.xml);
            if (!Arrays.equals(current, plan.after)) write(settings, current, plan.after);
            expect(settings, plan.after);
            expect(channels, extended ? plan.xml : null);
            return extended ? "applied" : "basic";
        }

        if (!Arrays.equals(current, plan.before)) write(settings, current, plan.before);
        if (xml != null) {
            expect(channels, plan.xml);
            if (!channels.delete()) throw new Problem("无法删除工具生成的频道配置，备份仍保留，可重试恢复。");
        }
        expect(settings, plan.before);
        expect(channels, null);
        expect(journal, saved);
        if (!journal.delete()) throw new Problem("已还原配置，但未能清理私有备份，请重试恢复。");
        return "ready";
    }

    private static final class Plan {
        final byte[] before, after, xml;
        Plan(byte[] original, byte[] channels) throws Problem {
            if (channels.length > LIMIT) throw new Problem("频道配置大小异常。");
            before = original;
            after = edit(original);
            xml = channels;
        }
    }

    private static byte[] edit(byte[] data) throws Problem {
        String source;
        try {
            source = UTF8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException e) {
            throw new Problem("hougeSettings.txt 不是有效的 UTF-8 文本。");
        }
        if (source.indexOf('\0') >= 0) throw new Problem("hougeSettings.txt 含无效字符。");
        StringBuilder out = new StringBuilder(source);
        boolean[] found = new boolean[KEYS.length];
        int lines = 0;
        // Match BufferedReader.readLine() without normalizing line endings or a BOM.
        for (int start = 0, end; start < source.length(); start = end) {
            lines++;
            end = start;
            while (end < source.length() && source.charAt(end) != '\n' && source.charAt(end) != '\r') end++;
            String line = source.substring(start, end);
            if (end < source.length() && source.charAt(end++) == '\r'
                    && end < source.length() && source.charAt(end) == '\n') end++;
            int eq = line.indexOf('=');
            if (eq < 0) continue;
            String key = line.substring(start == 0 && line.startsWith("\ufeff") ? 1 : 0, eq).trim();
            for (int i = 0; i < KEYS.length; i++) {
                if (!key.equals(KEYS[i])) continue;
                int hash = line.indexOf('#', eq + 1);
                String field = line.substring(eq + 1, hash < 0 ? line.length() : hash);
                String value = field.trim();
                if (found[i] || !("0".equals(value) || "1".equals(value)))
                    throw new Problem("开关重复或值异常，请检查“" + key + "”。");
                found[i] = true;
                out.setCharAt(start + eq + 1 + field.indexOf(value), '0');
            }
        }
        if (lines != 58) throw new Problem("仅支持 58 行的 hougeSettings.txt，当前文件未修改。");
        for (int i = 0; i < KEYS.length; i++)
            if (!found[i]) throw new Problem("配置中缺少“" + KEYS[i] + "”，当前文件未修改。");
        return out.toString().getBytes(UTF8);
    }

    // One private, versioned snapshot. CRC detects truncation or accidental damage.
    private static byte[] pack(Plan plan) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream stream = new DataOutputStream(bytes);
        stream.writeInt(MAGIC);
        stream.writeInt(plan.before.length);
        stream.writeInt(plan.xml.length);
        stream.write(plan.before);
        stream.write(plan.xml);
        CRC32 crc = new CRC32();
        crc.update(bytes.toByteArray());
        stream.writeInt((int) crc.getValue());
        return bytes.toByteArray();
    }

    private static Plan unpack(byte[] saved) throws IOException {
        Problem bad = new Problem("私有备份损坏或版本不支持，未修改共享配置。");
        DataInputStream stream = new DataInputStream(new ByteArrayInputStream(saved));
        if (saved.length < 16 || stream.readInt() != MAGIC) throw bad;
        int a = stream.readInt(), b = stream.readInt();
        if (a < 1 || b < 0 || a > LIMIT || b > LIMIT || a + b + 16 != saved.length) throw bad;
        CRC32 crc = new CRC32();
        crc.update(saved, 0, saved.length - 4);
        byte[] original = new byte[a], xml = new byte[b];
        stream.readFully(original);
        stream.readFully(xml);
        if ((int) crc.getValue() != stream.readInt()) throw bad;
        return new Plan(original, xml);
    }

    private static File child(File parent, String name) throws IOException {
        File file = new File(parent.getCanonicalFile(), name);
        checkPath(file);
        return file;
    }

    private static void checkPath(File file) throws IOException {
        if (!file.equals(file.getCanonicalFile())) throw new Problem("配置路径指向其他位置，已停止操作。");
    }

    private static byte[] read(File file, int limit) throws IOException {
        checkPath(file);
        if (!file.exists()) return null;
        if (!file.isFile() || file.length() > limit) throw new Problem(file.getName() + " 类型或大小异常。");
        try (FileInputStream input = new FileInputStream(file)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = input.read(buf)) != -1; ) {
                if (bytes.size() + n > limit) throw new Problem(file.getName() + " 过大。");
                bytes.write(buf, 0, n);
            }
            return bytes.toByteArray();
        }
    }

    private static void expect(File file, byte[] expected) throws IOException {
        if (!Arrays.equals(read(file, 2 * LIMIT + 16), expected))
            throw new Problem(file.getName() + " 发生变化，已停止操作，请重新检查。");
    }

    private static void write(File file, byte[] expected, byte[] content) throws IOException {
        checkPath(file);
        File temp = File.createTempFile(".nav-", ".tmp", file.getParentFile());
        try {
            try (FileOutputStream output = new FileOutputStream(temp)) {
                output.write(content);
                output.getFD().sync();
            }
            expect(temp, content);
            expect(file, expected);
            if (!temp.renameTo(file)) {
                if (File.separatorChar != '\\' || expected == null)
                    throw new Problem("无法安全写入 " + file.getName() + "，请退出高德后重试。");
                replaceOnWindows(temp, file);
            }
            expect(file, content);
        } finally {
            temp.delete();
        }
    }

    // Windows File.renameTo cannot replace an existing file. Keep java.nio.file
    // out of the Dalvik class references because Android 4.4 lacks this API.
    private static void replaceOnWindows(File from, File to) throws IOException {
        try {
            Class<?> path = Class.forName("java.nio.file.Path");
            Class<?> option = Class.forName("java.nio.file.CopyOption");
            Class<?> standard = Class.forName("java.nio.file.StandardCopyOption");
            Object[] flags = (Object[]) java.lang.reflect.Array.newInstance(option, 2);
            flags[0] = standard.getField("ATOMIC_MOVE").get(null);
            flags[1] = standard.getField("REPLACE_EXISTING").get(null);
            java.lang.reflect.Method toPath = File.class.getMethod("toPath");
            Class.forName("java.nio.file.Files").getMethod("move", path, path, flags.getClass())
                    .invoke(null, toPath.invoke(from), toPath.invoke(to), flags);
        } catch (Exception e) {
            throw new IOException("无法在 Windows 上安全替换配置文件。", e);
        }
    }
}
