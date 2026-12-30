package cn.lightroad.home;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded UTF-8 LRC reader. The caller owns the input stream. */
final class Lrc {
    private static final int BYTE_LIMIT = 128 * 1024;
    private static final int ROW_LIMIT = 4096;
    private static final int CHAR_LIMIT = 1024;
    private static final Pattern STAMP = Pattern.compile(
            "\\[([0-9]{1,4}):([0-9]{1,2})(?:[.:]([0-9]{1,3}))?\\]");
    private static final Pattern OFFSET = Pattern.compile(
            "\\[offset\\s*:\\s*([+-]?[0-9]{1,8})\\s*\\]", Pattern.CASE_INSENSITIVE);

    private final long[] times;
    private final String[] lines;

    private Lrc(TreeMap<Long, String> rows, long offset) {
        times = new long[rows.size()];
        lines = new String[rows.size()];
        int i = 0;
        for (Map.Entry<Long, String> row : rows.entrySet()) {
            // A positive LRC offset advances display. At time zero the last
            // already-due cue wins, even if several cues were advanced past it.
            times[i] = Math.max(0L, row.getKey() - offset);
            lines[i++] = row.getValue();
        }
    }

    private static void checkTime(long start) throws IOException {
        if (Thread.currentThread().isInterrupted() || System.nanoTime() - start > 3000000000L)
            throw new IOException("读取 LRC 超时或已取消");
    }

    static Lrc read(InputStream in) throws IOException {
        if (in == null) throw new IOException("无法读取 LRC 文件");
        long start = System.nanoTime();
        byte[] bytes = new byte[BYTE_LIMIT + 1];
        int size = 0;
        while (size <= BYTE_LIMIT) {
            checkTime(start);
            int n = in.read(bytes, size, bytes.length - size);
            if (n < 0) break;
            if (n == 0) throw new IOException("无法读取 LRC 数据");
            size += n;
        }
        if (size > BYTE_LIMIT) throw new IOException("LRC 超过 128 KiB");
        String data = Charset.forName("UTF-8").newDecoder().decode(ByteBuffer.wrap(bytes, 0, size)).toString();
        if (data.indexOf('\0') >= 0) throw new IOException("LRC 包含无效字符");

        TreeMap<Long, String> rows = new TreeMap<>();
        Matcher stamp = STAMP.matcher("");
        int count = 0, tags = 0;
        long offset = 0;
        int pos = data.startsWith("\ufeff") ? 1 : 0;
        while (pos < data.length()) {
            checkTime(start);
            if (++count > ROW_LIMIT) throw new IOException("LRC 行数过多");
            int end = pos;
            while (end < data.length() && data.charAt(end) != '\r' && data.charAt(end) != '\n') end++;
            if (end - pos > CHAR_LIMIT) throw new IOException("LRC 单行过长");
            String row = data.substring(pos, end).trim();
            pos = end + 1;
            if (pos < data.length() && data.charAt(end) == '\r' && data.charAt(pos) == '\n') pos++;
            if (row.regionMatches(true, 0, "[offset", 0, 7)) {
                Matcher value = OFFSET.matcher(row);
                if (!value.matches()) throw new IOException("LRC 偏移格式不正确");
                offset = Long.parseLong(value.group(1));
                continue;
            }
            if (row.length() < 2 || row.charAt(0) != '[' || !Character.isDigit(row.charAt(1))) continue;
            stamp.reset(row);
            int text = 0;
            while (text < row.length() && stamp.region(text, row.length()).lookingAt()) {
                if (++tags > ROW_LIMIT) throw new IOException("LRC 时间标记过多");
                text = stamp.end();
                while (text < row.length() && Character.isWhitespace(row.charAt(text))) text++;
            }
            if (text == 0) throw new IOException("LRC 时间格式不正确");
            String label = text == row.length() ? null : row.substring(text);
            stamp.region(0, text);
            while (stamp.find()) {
                int sec = Integer.parseInt(stamp.group(2));
                if (sec >= 60) throw new IOException("LRC 秒数不正确");
                long ms = (Long.parseLong(stamp.group(1)) * 60 + sec) * 1000;
                String part = stamp.group(3);
                if (part != null) ms += Integer.parseInt(part) * (part.length() == 1 ? 100 : part.length() == 2 ? 10 : 1);
                // Duplicate timestamps are commonly translations. Keep the first
                // nonempty line, with a null cue for an explicit pause.
                if (rows.get(ms) == null) rows.put(ms, label);
            }
        }
        if (rows.isEmpty()) throw new IOException("LRC 没有时间标记");
        Lrc result = new Lrc(rows, offset);
        checkTime(start);
        return result;
    }

    int index(long ms) {
        int lo = 0, hi = times.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (times[mid] <= ms) lo = mid + 1;
            else hi = mid;
        }
        return lo - 1;
    }

    String line(int i) { return i < 0 || i >= lines.length ? null : lines[i]; }
    long time(int i) { return i < 0 || i >= times.length ? -1 : times[i]; }
}
