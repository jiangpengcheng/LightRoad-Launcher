package cn.lightroad.home;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;

/** Plain JVM tests using synthetic labels only. */
public final class LrcTest {
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    private static Lrc parse(String text) throws IOException {
        return Lrc.read(new ByteArrayInputStream(text.getBytes("UTF-8")));
    }

    private static void invalid(byte[] data) throws IOException {
        try {
            Lrc.read(new ByteArrayInputStream(data));
            throw new AssertionError("Expected IOException");
        } catch (IOException expected) { }
    }

    public static void main(String[] args) throws IOException {
        Lrc a = parse("\ufeff[ti:测试]\r\n[00:03.501] [00:01.5] 测试一\r\n"
                + "[00:01.50]测试二\r[00:02.03]　\n[01:00:007]测试三\n[offset:+100]");
        check(a.index(-1) == -1 && a.index(1399) == -1, "before first cue");
        check(a.time(0) == 1400 && a.index(1400) == 0 && "测试一".equals(a.line(0)), "offset and duplicate");
        check(a.index(1930) == 1 && a.line(1) == null, "pause");
        check(a.time(2) == 3401 && "测试一".equals(a.line(2)), "shared text");
        check(a.time(3) == 59907 && "测试三".equals(a.line(a.index(Long.MAX_VALUE))), "milliseconds");
        check(a.time(-1) == -1 && a.time(4) == -1 && a.line(-1) == null && a.line(4) == null, "bounds");
        Lrc b = parse("[offset:-75]\n[00:00]\n[00:00.000]测试四\n[00:04]");
        check(b.time(0) == 75 && "测试四".equals(b.line(0)), "negative offset and blank duplicate");
        check(b.index(4075) == 1 && b.line(1) == null, "final pause");
        Lrc c = parse("[offset:2000]\n[00:00]测试五\n[00:01]测试六");
        check(c.index(-1) == -1 && "测试六".equals(c.line(c.index(0))), "multiple overdue cues");
        invalid("测试".getBytes("UTF-8"));
        invalid("[00:60]测试".getBytes("UTF-8"));
        invalid("[00:01.0001]测试".getBytes("UTF-8"));
        invalid("[offset:x]\n[00:01]测试".getBytes("UTF-8"));
        invalid(new byte[] {(byte) 0xff, (byte) 0xfe});
        invalid(new byte[128 * 1024 + 1]);
        byte[] longRow = new byte[1025];
        Arrays.fill(longRow, (byte) 'a');
        byte[] valid = "[00:00]\n".getBytes("UTF-8");
        System.arraycopy(valid, 0, longRow, 0, valid.length - 1);
        invalid(longRow);
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 4097; i++) rows.append("[00:00]\n");
        invalid(rows.toString().getBytes("UTF-8"));
        Thread.currentThread().interrupt();
        try { invalid(valid); } finally { Thread.interrupted(); }
        System.out.println("PASS LrcTest");
    }
}
