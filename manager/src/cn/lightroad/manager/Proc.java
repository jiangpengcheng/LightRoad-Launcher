package cn.lightroad.manager;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.StringTokenizer;

/** A process is identified by PID + start ticks, not its name. */
final class Proc {
    int pid, parent, uid = -1, threads;
    long start, ticks, rss = -1;
    String comm;

    static String read(String file, byte[] buffer) {
        try (FileInputStream in = new FileInputStream(file)) {
            int n = in.read(buffer);
            return n > 0 ? new String(buffer,0,n,"UTF-8") : "";
        } catch (IOException | SecurityException unavailable) { return ""; }
    }

    static long value(String s, String key) {
        int i = s.indexOf(key);
        if (i < 0) return -1;
        i += key.length();
        while (i < s.length() && (s.charAt(i)==' ' || s.charAt(i)=='\t')) i++;
        long n = 0;
        int begin = i;
        while (i < s.length() && s.charAt(i)>='0' && s.charAt(i)<='9') {
            n = 10*n + s.charAt(i++) - '0';
        }
        return i > begin ? n : -1;
    }

    static Proc get(int pid, byte[] buffer) {
        String dir = "/proc/"+pid+"/";
        Proc p = parse(read(dir+"stat",buffer));
        if (p == null || p.pid != pid) return null;
        String s = read(dir+"status",buffer);
        p.uid = (int)value(s,"\nUid:");
        p.rss = value(s,"\nVmRSS:");
        return p;
    }

    static Proc parse(String s) {
        try {
            int open = s.indexOf('('), close = s.lastIndexOf(')');
            if (open < 2 || close < open) return null;
            Proc p = new Proc();
            p.pid = Integer.parseInt(s.substring(0,open).trim());
            p.comm = s.substring(open+1,close);
            StringTokenizer fields = new StringTokenizer(s.substring(close+1));
            if ("Z".equals(fields.nextToken())) return null;
            p.parent = Integer.parseInt(fields.nextToken());
            for (int field=5; field<=13; field++) fields.nextToken();
            p.ticks = Long.parseLong(fields.nextToken()) + Long.parseLong(fields.nextToken());
            for (int field=16; field<=19; field++) fields.nextToken();
            p.threads = Integer.parseInt(fields.nextToken());
            fields.nextToken();
            p.start = Long.parseLong(fields.nextToken());
            return p;
        } catch (RuntimeException malformed) { return null; }
    }

    boolean same(Proc previous) {
        return previous != null && pid==previous.pid && start==previous.start && uid==previous.uid;
    }

    static long[] totals(String s) {
        if (!s.startsWith("cpu ")) return null;
        try {
            StringTokenizer t = new StringTokenizer(s.substring(0,s.indexOf('\n')));
            t.nextToken();
            long total=0,idle=0;
            // Exclude guest time: it is already included in user/nice.
            for (int i=0; i<8 && t.hasMoreTokens();i++) {
                long ticks=Long.parseLong(t.nextToken());
                if (i==3 || i==4) idle+=ticks;
                total+=ticks;
            }
            return new long[] {total,total-idle};
        } catch (RuntimeException malformed) { return null; }
    }

    static float usage(long change, long all) {
        if (change<0 || all<=0) return -1;
        return Math.min(100f,100f*change/all);
    }
}
