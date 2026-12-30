package cn.lightroad.manager;

import android.app.ActivityManager.RunningAppProcessInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

final class Stopper {
    private static final String DENIED="未获得 root 权限，请检查 su 授权或使用系统应用信息。";
    private static final String CHANGED="目标已变化或受保护，本次未执行。请刷新后再试。";

    static String stop(Sampler sampler, Sampler.Item item, boolean backgroundOnly) {
        try {
            if (!sampler.valid(item)) return CHANGED;
            boolean app=item.count>0;
            if(backgroundOnly) {
                if(!app) return CHANGED;
                sampler.am.killBackgroundProcesses(item.pkg);
            } else {
                long expires=SystemClock.elapsedRealtime()/1000+30;
                String cmd=Action.command(item.pid,item.uid,item.identity.start,item.pkg,
                    app,Build.VERSION.SDK_INT,expires);
                String error=run(cmd);
                if (error!=null) return error;
            }
            for (int attempt=0;attempt<5;attempt++) {
                SystemClock.sleep(250);
                if (!app) {
                    if (!item.identity.same(Proc.get(item.pid,new byte[2048])))
                        return "原进程已退出，应用可能会重新启动它。";
                } else {
                    List<RunningAppProcessInfo> running=sampler.am.getRunningAppProcesses();
                    if (running==null) break;
                    boolean found=false;
                    for (RunningAppProcessInfo r:running) if(r.uid==item.uid) found=true;
                    if (!found) return backgroundOnly?"已清理后台进程。":"已停止应用，保留了应用数据。";
                }
            }
            return backgroundOnly?"已请求清理，系统可能保留服务或重新启动应用。":"已发出请求，未确认目标退出。请刷新查看。";
        } catch (IOException | SecurityException denied) { return backgroundOnly?"系统拒绝后台清理。":DENIED; }
          catch (RuntimeException changed) { return CHANGED; }
    }

    static String change(Sampler sampler,Sampler.Item item) {
        try {
            if(!new Packages(sampler).valid(item)) return CHANGED;
            boolean enable=!item.enabled;
            String command=Action.packageState(item.uid,item.pkg,enable,Build.VERSION.SDK_INT,
                    SystemClock.elapsedRealtime()/1000+30);
            String error=run(command);
            if(error!=null) return error;
            for(int attempt=0;attempt<4;attempt++) {
                SystemClock.sleep(200);
                ApplicationInfo ai=sampler.pm.getApplicationInfo(item.pkg,PackageManager.GET_DISABLED_COMPONENTS);
                if(ai.uid!=item.uid) return "应用身份已变化，请刷新确认。";
                if(ai.enabled==enable) return enable?"已恢复启用 "+item.label:"已停用，可在「已停用」中恢复。";
            }
            return "系统未确认更改，请在应用信息中检查当前状态。";
        } catch(IOException | SecurityException denied) { return DENIED; }
          catch(PackageManager.NameNotFoundException | RuntimeException changed) { return CHANGED; }
    }

    private static String run(String command) throws IOException {
        final Process child=new ProcessBuilder("su","-c",command).redirectErrorStream(true).start();
        final ByteArrayOutputStream reply=new ByteArrayOutputStream();
        final InputStream in=child.getInputStream();
        Thread output=new Thread(() -> {
            byte[] data=new byte[256];
            try {
                int n;
                while ((n=in.read(data))!=-1) if(reply.size()<4096) reply.write(data,0,n);
            } catch(IOException ignored) {}
        },"su-response");
        output.setDaemon(true);
        output.start();
        try {
            child.getOutputStream().close();
            long end=SystemClock.elapsedRealtime()+31000;
            while (SystemClock.elapsedRealtime()<end) {
                int status;
                try { status=child.exitValue(); }
                catch (IllegalThreadStateException waiting) { SystemClock.sleep(100); continue; }
                try { output.join(400); } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                if(status==0 && reply.toString("UTF-8").trim().endsWith("LR_DONE")) return null;
                if(status==42) return CHANGED;
                if(status==43) break;
                if(status==44) return "系统拒绝了操作，请检查 root 权限或打开应用信息页。";
                return DENIED;
            }
            return "等待授权超时，请重新检查进程状态。";
        } finally {
            child.destroy();
            try { in.close(); } catch (IOException ignored) {}
        }
    }
}
