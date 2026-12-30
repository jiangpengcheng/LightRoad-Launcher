package cn.lightroad.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.*;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.Toast;

/** A single, verified package selection shared by the app grid and manager. */
public final class PackageActions {
    private final Activity owner;
    private final Sampler sampler;
    private final Sampler.Item item;
    private static boolean changing; // Accessed on the UI thread only.

    private PackageActions(Activity owner,Sampler sampler,Sampler.Item item) {
        this.owner=owner;
        this.sampler=sampler;
        this.item=item;
    }

    public static PackageActions find(Activity owner,String pkg) {
        if(pkg==null || owner.getPackageName().equals(pkg)) return null;
        try {
            Sampler sampler=new Sampler(owner);
            return new PackageActions(owner,sampler,new Packages(sampler).find(pkg));
        } catch(PackageManager.NameNotFoundException | RuntimeException missing) { return null; }
    }

    public boolean canUninstall() { return item.enabled && item.user && item.block==null && !item.sensitive(); }
    public boolean canDisable() { return item.enabled && item.block==null; }
    public boolean canEnable() { return !item.enabled && item.block==null; }

    public void uninstall() {
        if(canUninstall()) uninstall(owner,sampler,item);
    }

    private boolean attached() {
        return !owner.isFinishing() && owner.getWindow().getDecorView().getWindowToken()!=null;
    }

    public AlertDialog confirmChange(Runnable refresh) {
        if(item.block!=null || !attached()) return null;
        return confirm(owner,item,false,()->{
            if(attached()) change(sampler,item,refresh);
        });
    }

    // No sampling loop or resident worker for the launcher. Stopper rechecks the
    // selected package, user, role and installation stamp before it can call su.
    private static void change(Sampler sampler,Sampler.Item item,Runnable refresh) {
        if(changing) {
            Toast.makeText(sampler.context,"请等待当前应用操作完成",Toast.LENGTH_SHORT).show();
            return;
        }
        changing=true;
        Handler main=new Handler(Looper.getMainLooper());
        new Thread(()->{
            String message=Stopper.change(sampler,item);
            main.post(()->{
                changing=false;
                Toast.makeText(sampler.context,message,Toast.LENGTH_LONG).show();
                refresh.run();
            });
        },"LightRoad-package-state").start();
    }

    private static boolean launchSystem(Activity owner,String action,String pkg) {
        Intent intent=new Intent(action,Uri.fromParts("package",pkg,null));
        try {
            for(ResolveInfo info:owner.getPackageManager().queryIntentActivities(intent,PackageManager.MATCH_DEFAULT_ONLY)) {
                ActivityInfo a=info.activityInfo;
                if(a==null || !a.exported || (a.applicationInfo.flags&ApplicationInfo.FLAG_SYSTEM)==0) continue;
                try {
                    owner.startActivity(intent.setClassName(a.packageName,a.name));
                    return true;
                } catch(RuntimeException denied) { /* Try another system handler. */ }
            }
        } catch(RuntimeException unavailable) { /* Restricted package manager. */ }
        return false;
    }

    public static void details(Activity owner,String pkg) {
        if(!launchSystem(owner,Settings.ACTION_APPLICATION_DETAILS_SETTINGS,pkg))
            Toast.makeText(owner,"车机不支持打开应用信息",Toast.LENGTH_LONG).show();
    }

    // The manager also allows removing updates after its own confirmation.
    static boolean uninstall(Activity owner,Sampler sampler,Sampler.Item item) {
        try {
            if((item.user || item.updated) && new Packages(sampler).valid(item)) {
                if(!launchSystem(owner,Intent.ACTION_DELETE,item.pkg)
                        && !launchSystem(owner,Intent.ACTION_UNINSTALL_PACKAGE,item.pkg))
                    details(owner,item.pkg);
                return true;
            }
        } catch(RuntimeException unavailable) { /* Cannot verify the selection. */ }
        Toast.makeText(owner,"应用状态已变化，请刷新。",Toast.LENGTH_LONG).show();
        return false;
    }

    static AlertDialog confirm(Activity owner,Sampler.Item i,boolean uninstall,Runnable confirmed) {
        String what=uninstall?(i.updated?"移除更新":"卸载应用"):i.enabled?"停用应用":"恢复启用";
        String msg=i.label+"\n"+i.pkg+"   ·   UID "+i.uid+"\n\n";
        if(uninstall) msg+=i.updated?
                "将打开系统卸载确认页。移除更新可能清除数据并还原预装版本。":
                "将打开系统卸载确认页。卸载可能永久删除应用及其本地数据，请先备份。";
        else if(i.enabled) msg+="停用后应用和服务将不可用，重启后仍然生效。可在管家「已停用」中恢复。需要 root。";
        else msg+="重新启用后系统可以启动该应用。需要 root。";
        boolean risk=i.sensitive()&&(uninstall||i.enabled);
        if(risk && i.shared)msg+="\n仅对所选包操作，共享 UID 的关联组件仍可能受影响。";
        if(risk) msg+="\n\n桌面、输入、车控或倒车影像可能失效。请停车操作，先确认有可用的备用入口。";
        AlertDialog.Builder builder=new AlertDialog.Builder(owner).setTitle(what).setMessage(msg)
            .setNegativeButton("取消",null).setPositiveButton(uninstall?"继续到系统确认":"确认"+what,
                    (d,w)->confirmed.run());
        return risk?acknowledge(owner,builder):builder.show();
    }

    static AlertDialog acknowledge(Activity owner,AlertDialog.Builder prompt) {
        CheckBox check=new CheckBox(owner);
        check.setText("我已确认有替代方案和恢复入口");
        AlertDialog dialog=prompt.setView(check).show();
        Button positive=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        Button neutral=dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
        positive.setEnabled(false);
        if(neutral!=null) neutral.setEnabled(false);
        check.setOnCheckedChangeListener((view,on)->{
            positive.setEnabled(on);
            if(neutral!=null) neutral.setEnabled(on);
        });
        return dialog;
    }
}
