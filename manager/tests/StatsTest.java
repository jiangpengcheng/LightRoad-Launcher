package cn.lightroad.manager;

/** Pure JVM tests. Only supplies synthetic /proc records. No processes are modified. */
final class StatsTest {
    private static void check(boolean result, String name) {
        if (!result) throw new AssertionError(name);
    }
    public static void main(String[] args) {
        String stat="567 (name with ) and spaces) S 100 0 0 0 0 0 0 0 0 0 55 17 0 0 0 0 12 0 193873 0 0";
        Proc p=Proc.parse(stat);
        check(p!=null && p.pid==567 && p.parent==100 && p.ticks==72 && p.threads==12 &&
                p.start==193873 && p.comm.equals("name with ) and spaces"),"stat positions");
        check(!p.same(Proc.parse(stat.replace("193873","193875"))),"reused PID");
        check(Proc.parse(stat.replace(" S "," Z "))==null,"zombie");
        check(Proc.parse("0 (broken)") == null && Proc.parse("")==null,"malformed");
        String status="Name:\tDemo\nUid:\t10105\t10105\t10105\t10105\nVmRSS:\t  35502 kB\n";
        check(Proc.value(status,"\nUid:")==10105 && Proc.value(status,"\nVmRSS:")==35502,"status");
        check(Proc.value(status,"MemTotal:")==-1,"unavailable");
        long[] cpu=Proc.totals("cpu  100 20 30 500 50 10 30 0 45 45\ncpu0  50\n");
        check(cpu[0]==740 && cpu[1]==190,"cpu accounting");
        check(Proc.usage(1,4)==25 && Proc.usage(10,0)<0,"cpu delta");
        for(String name:new String[]{null,"","app", "bad-name.app", "not a.package", "demo.package\n"}) {
            try {
                Action.command(20,11002,15,name,true,19,20);
                throw new AssertionError("unsafe package name");
            } catch(IllegalArgumentException ok) {}
            try {
                Action.packageState(11002,name,false,15,20);
                throw new AssertionError("unsafe enable/disable target");
            } catch(IllegalArgumentException ok) {}
        }
        try {
            Action.command(1,1000,5,"com.example",false,15,20);
            throw new AssertionError("system UID");
        } catch(IllegalArgumentException ok) {}
        check(!Action.accepts(1000,"com.example") && !Action.accepts(110002,"com.example"),"UID range");
        check(Action.acceptsPackage(1000,"com.example") && !Action.acceptsPackage(1000,"com.android.systemui"),"individual system packages");
        check(Action.packageState(1000,"com.example",false,15,20).contains("/system/bin/pm disable com.example "),"shared UID package");
        try {
            Action.command(1523,1000,5,"com.example",true,15,20);
            throw new AssertionError("system UID force-stop");
        } catch(IllegalArgumentException ok) {}
        check(Action.packageState(10042,"com.example",true,15,20).contains("/system/bin/pm enable com.example "), "4.0 enable");
        check(Action.packageState(10042,"com.example",false,19,20).contains("/system/bin/pm disable --user 0 com.example "), "4.4 disable");
        System.out.println("PASS StatsTest");
    }
}
