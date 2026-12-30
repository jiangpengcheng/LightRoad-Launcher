package cn.lightroad.manager;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningAppProcessInfo;

import android.content.*;
import android.content.pm.*;
import android.os.Debug;
import android.os.SystemClock;
import java.io.File;
import java.util.*;

final class Sampler {
    static final class Item {
        String name, pkg, label, block, state;
        int pid, uid, count, importance = Integer.MAX_VALUE;
        long pss = -1, rss = -1;
        float cpu = -1;
        Proc identity;
        boolean user, installed, enabled, updated, shared;
        String role,version;
        long stamp;
        boolean sensitive() { return !user || role!=null || shared; }
        String category() { return role!=null?role:user?"第三方":updated?"系统更新":"系统应用"; }
        String key() { return count>0 ? pkg : pid+":"+(identity==null?0:identity.start); }
        void add(Item part) {
            if (count++ == 0) {
                pkg=part.pkg; label=part.label; name=label; user=part.user;
                block=part.block; uid=part.uid; role=part.role; updated=part.updated; shared=part.shared;
                pss=part.pss; rss=part.rss; cpu=part.cpu;
            } else {
                pss=(pss<0 || part.pss<0) ? -1 : pss+part.pss;
                rss=(rss<0 || part.rss<0) ? -1 : rss+part.rss;
                cpu=(cpu<0 || part.cpu<0) ? -1 : Math.min(100f,cpu+part.cpu);
                if (part.block != null) block=part.block;
            }
            if (identity==null || part.name.equals(pkg)) { pid=part.pid; identity=part.identity; }
            if (importance>=part.importance) { importance=part.importance; state=part.state; }
        }
    }

    static final class Snapshot {
        final ArrayList<Item> apps=new ArrayList<>(), processes=new ArrayList<>();
        long available,total,when;
        float cpu=-1;
    }

    final ActivityManager am;
    final PackageManager pm;
    final Context context;
    private final byte[] buf=new byte[4096];
    private long[] prevTotal;
    private Map<Integer,Proc> previous=new HashMap<>();
    private final Map<String,String> labels=new HashMap<>();

    Sampler(Context c) {
        context=c.getApplicationContext();
        am=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
        pm=c.getPackageManager();
    }

    void reset() {
        previous.clear();
        prevTotal=null;
        labels.clear();
    }

    private String read(String path) { return Proc.read(path,buf); }

    static String clean(String value) {
        if (value==null) return "";
        int n=Math.min(120,value.length());
        for (int i=0;i<n;i++) {
            char c=value.charAt(i);
            if (Character.isISOControl(c) || Character.getType(c)==Character.FORMAT)
                return value.substring(0,i);
        }
        return value.substring(0,n);
    }

    private static String state(int n) {
        if (n<=100) return "前台";
        if (n<=200) return "可见";
        if (n<=300) return "服务";
        if (n<=400) return "后台";
        return "缓存";
    }

    String label(ApplicationInfo ai) {
        String pkg=ai.packageName, label=labels.get(pkg);
        if(label==null) {
            try { label=clean(ai.loadLabel(pm).toString()); }
            catch(RuntimeException unavailable) { label=pkg; }
            if (label.isEmpty()) label=pkg;
            labels.put(pkg,label);
        }
        return label;
    }

    private void identify(Item item, RunningAppProcessInfo info, Packages rules) {
        item.block="原生进程或归属不明，只读";
        if (info==null || info.pkgList==null || info.pkgList.length!=1 || rules==null) return;
        String pkg=info.pkgList[0];
        if (pkg==null || pkg.isEmpty()) return;
        try {
            ApplicationInfo ai=pm.getApplicationInfo(pkg,0);
            if (ai.uid!=info.uid) return;
            rules.assign(item,ai);
            if (item.block==null && (!item.enabled || item.identity==null || item.identity.uid!=ai.uid
                    || item.identity.start<=0 || item.pid<=1 || item.pid==android.os.Process.myPid()))
                item.block="进程已变更或应用已停用，请刷新。";
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            item.block="无法核对应用身份，只读";
        }
    }
    boolean valid(Item item) {
        if(item==null || item.block!=null || item.pkg==null || item.identity==null) return false;
        Proc now=Proc.get(item.pid,buf);
        if (!item.identity.same(now)) return false;
        List<RunningAppProcessInfo> running=am.getRunningAppProcesses();
        if(running!=null) for(RunningAppProcessInfo current:running) {
            if (current.pid==item.pid && current.uid==item.uid) {
                Item check=new Item();
                check.pid=current.pid; check.identity=now;
                identify(check,current,new Packages(this));
                return check.block==null && item.pkg.equals(check.pkg) && item.sensitive()==check.sensitive();
            }
        }
        return false;
    }

    Snapshot sample() {
        Snapshot result=new Snapshot();
        result.when=SystemClock.elapsedRealtime();
        ActivityManager.MemoryInfo memory=new ActivityManager.MemoryInfo();
        am.getMemoryInfo(memory);
        result.available=memory.availMem/1024;
        result.total=Proc.value(read("/proc/meminfo"),"MemTotal:");
        long[] now=Proc.totals(read("/proc/stat"));
        long delta=-1;
        if (now!=null && prevTotal!=null) {
            delta=now[0]-prevTotal[0];
            result.cpu=Proc.usage(now[1]-prevTotal[1],delta);
        }
        prevTotal=now;
        Map<Integer,RunningAppProcessInfo> managed=new HashMap<>();
        List<RunningAppProcessInfo> running=am.getRunningAppProcesses();
        if(running!=null) for (RunningAppProcessInfo r:running) managed.put(r.pid,r);
        Set<Integer> pids=new HashSet<>(managed.keySet());
        String[] dirs=new File("/proc").list();
        if (dirs!=null) for(String d:dirs) {
            if(!d.isEmpty() && Character.isDigit(d.charAt(0))) {
                try { pids.add(Integer.parseInt(d)); } catch (NumberFormatException ignored) {}
            }
        }

        Packages rules;
        try { rules=new Packages(this); } catch (RuntimeException unavailable) { rules=null; }
        Map<Integer,Proc> current=new HashMap<>();
        for (int pid:pids) {
            Proc proc=Proc.get(pid,buf);
            RunningAppProcessInfo r=managed.get(pid);
            if (r==null && (proc==null || proc.rss<0)) continue;
            if (proc!=null && r!=null && proc.uid>=0 && proc.uid!=r.uid) continue;
            Item item=new Item();
            item.pid=pid;
            item.identity=proc;
            if (proc!=null) {
                item.rss=proc.rss;
                Proc prev=previous.get(pid);
                if (proc.same(prev)) item.cpu=Proc.usage(proc.ticks-prev.ticks,delta);
                current.put(pid,proc);
            }
            item.uid=r==null?proc.uid:r.uid;
            item.name=clean(r==null?proc.comm:r.processName);
            if(item.name.isEmpty()) item.name="PID "+pid;
            item.label=item.name;
            item.state=r==null?"原生":state(item.importance=r.importance);
            identify(item,r,rules);
            result.processes.add(item);
        }
        previous=current;
        Map<String,Item> groups=new HashMap<>();
        for(int i=0;i<result.processes.size();i+=24) {
            int[] ids=new int[Math.min(24,result.processes.size()-i)];
            for(int j=0;j<ids.length;j++) ids[j]=result.processes.get(i+j).pid;
            try {
                Debug.MemoryInfo[] detail=am.getProcessMemoryInfo(ids);
                for(int j=0;j<ids.length && j<detail.length;j++) {
                    int pss=detail[j]==null?0:detail[j].getTotalPss();
                    if(pss>0) result.processes.get(i+j).pss=pss;
                }
            } catch (RuntimeException unsupported) { /* RSS stays separate from PSS. */ }
        }
        for(Item item:result.processes) {
            if(item.pkg==null) continue;
            Item app=groups.get(item.pkg);
            if(app==null) { app=new Item(); groups.put(item.pkg,app); result.apps.add(app); }
            app.add(item);
        }
        return result;
    }
}

