package cn.lightroad.manager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Host-only integration test. Requires the disposable loadtest fixture and a root emulator shell. */
final class FixtureGuard {
    private static final String APP = "cn.lightroad.loadtest";
    private static final String WORKER = APP + ":worker";
    private final String serial;
    private final int sdk, uid;

    private String shell(String text) throws Exception {
        Process p = new ProcessBuilder("adb", "-s", serial, "shell", text)
                .redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                .replace("\r","").trim();
        if (p.waitFor()!=0) throw new IOException(out);
        return out;
    }

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    FixtureGuard(String port) throws Exception {
        require(port.equals("5588") || port.equals("5582"), "Use test emulators 5588 / 5582 only");
        serial = "emulator-" + port;
        require(shell("getprop ro.kernel.qemu").equals("1"),"Not an emulator");
        sdk = Integer.parseInt(shell("getprop ro.build.version.sdk"));
        require(sdk==15 || sdk==19, "Expected API 15 or 19");
        require(shell("id").startsWith("uid=0("), "Requires an existing root shell");
        Matcher m = Pattern.compile("(?m)^\\s*userId=(\\d+)\\b")
                .matcher(shell("dumpsys package " + APP));
        require(m.find(), "Install the fixture first");
        uid = Integer.parseInt(m.group(1));
        require(uid>=10000 && uid<100000, "Invalid fixture UID");
        System.out.println(serial+" API "+sdk+" fixed package "+APP+" uid="+uid);
    }

    private int pid(String name) throws Exception {
        require(name.equals(APP) || name.equals(WORKER), "Fixture only");
        int result=0;
        for(String row:shell("ps").split("\n")){
            String[] f=row.trim().split("\\s+");
            if(f.length>2 && name.equals(f[f.length-1])){
                require(result==0, "Ambiguous fixture process");
                result=Integer.parseInt(f[1]);
            }
        }
        return result;
    }

    private long identity(int pid, String name) throws Exception {
        require(pid>1 && pid(name)==pid, "Missing or stale fixture process");
        String p="/proc/"+pid+"/";
        require(shell("cat "+p+"cmdline").split("\0")[0].equals(name), "Not the fixture");
        require(Pattern.compile("(?m)^Uid:\\s+"+uid+"\\b").matcher(shell("cat "+p+"status")).find(),
                 "UID mismatch");
        String stat=shell("cat "+p+"stat");
        return Long.parseLong(stat.substring(stat.lastIndexOf(") ")+2).split("\\s+")[19]);
    }

    private void check(String label, int target, boolean whole, boolean stale, boolean expired,
                       int expected) throws Exception {
        String name=whole? APP:WORKER;
        long start=identity(target,name);
        long uptime=Long.parseLong(shell("cat /proc/uptime").split("\\.")[0]);
        String cmd=Action.command(target,uid,start+(stale?1:0),APP,whole,sdk,
                expired?uptime-1:uptime+30);
        Files.writeString(Path.of("build","manager","procguard",serial+"-"+label+".txt"),cmd);
        // API 15/19 adb does not propagate remote exit codes. Preserve the inner command unchanged.
        String result=shell("/system/bin/sh -c '"+cmd.replace("'","'\\''")+"'; echo LR_STATUS:$?");
        System.out.println(label+" "+name+" pid="+target+" start="+start+" => "+result);
        require(result.endsWith("LR_STATUS:"+expected), "Unexpected guard exit");
        require(result.contains("LR_DONE")==(expected==0), "Unexpected success marker");
        if(expected!=0)require(identity(target,name)==start,"Guard failed to preserve test process");
    }

    private void launch() throws Exception {
        shell("am start -n "+APP+"/.Start");
        for(int i=0;i<20;i++){
            if(pid(APP)>1 && pid(WORKER)>1) return;
            Thread.sleep(200);
        }
        throw new AssertionError("Fixture did not start");
    }

    private boolean disabled() throws Exception {
        return shell("pm list packages -d").lines().anyMatch(line->line.equals("package:"+APP));
    }

    private void state(boolean enable, int expected) throws Exception {
        long elapsed=Long.parseLong(shell("cat /proc/uptime").split("\\.")[0]);
        String cmd=Action.packageState(expected==42?uid+1:uid,APP,enable,sdk,
                expected==43?elapsed-1:elapsed+30);
        String result=shell("/system/bin/sh -c '"+cmd.replace("'","'\\''")+"'; echo LR_STATUS:$?");
        System.out.println((enable?"enable":"disable")+" => "+result);
        require(result.endsWith("LR_STATUS:"+expected),"Unexpected state command exit");
        require(disabled()==(!enable && expected==0),"Wrong package state");
    }

    void test() throws Exception {
        launch();
        int main=pid(APP), worker=pid(WORKER);
        long mainStart=identity(main,APP);
        check("stale-worker",worker,false,true,false,42);
        check("expired-worker",worker,false,false,true,43);
        check("stale-app",main,true,true,false,42);
        check("expired-app",main,true,false,true,43);
        check("stop-worker",worker,false,false,false,0);
        Thread.sleep(700);
        require(pid(WORKER)!=worker, "Worker still running");
        require(identity(main,APP)==mainStart,"Main process changed");
        System.out.println("worker stopped, original main alive");
        launch();
        require(pid(APP)==main && pid(WORKER)>1,"Fixture did not restore worker");
        check("stop-app",main,true,false,false,0);
        Thread.sleep(700);
        require(pid(APP)==0 && pid(WORKER)==0,"Fixture app still running");
        System.out.println("PASS: both fixture processes stopped");
        require(!disabled(),"Expected enabled fixture");
        try {
            state(false,42);
            state(false,43);
            state(false,0);
        } finally {
            if(disabled()) state(true,0);
        }
        System.out.println("PASS: stale requests rejected and fixture re-enabled");
    }

    public static void main(String[] args) throws Exception {
        require(args.length==1, "Specify emulator port 5588 or 5582");
        new FixtureGuard(args[0]).test();
    }
}
