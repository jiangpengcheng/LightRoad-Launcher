package cn.lightroad.manager;

import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.content.pm.*;
import android.provider.Settings;
import java.util.*;

/** Resolve current roles afresh at each operation. Entries never come from external intents. */
final class Packages {
    static final String HOME="桌面", IME="输入法";
    final Set<String> homes=new HashSet<>(), inputs=new HashSet<>(), admins=new HashSet<>();
    final String activeHome,activeInput;
    private final Sampler sampler;

    Packages(Sampler sampler) {
        this.sampler=sampler;
        Context context=sampler.context;
        PackageManager pm=sampler.pm;
        Intent home=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo i:pm.queryIntentActivities(home,PackageManager.MATCH_DEFAULT_ONLY))
            if(i.activityInfo!=null) homes.add(i.activityInfo.packageName);
        ResolveInfo current=pm.resolveActivity(home,PackageManager.MATCH_DEFAULT_ONLY);
        String selected=current!=null && current.activityInfo!=null?current.activityInfo.packageName:null;
        // With no default Android may resolve HOME to the platform's app chooser.
        activeHome=homes.contains(selected)?selected:null;
        for(ResolveInfo i:pm.queryIntentServices(new Intent("android.view.InputMethod"),0))
            if(i.serviceInfo!=null) inputs.add(i.serviceInfo.packageName);
        String input=Settings.Secure.getString(context.getContentResolver(),Settings.Secure.DEFAULT_INPUT_METHOD);
        ComponentName cn=input==null?null:ComponentName.unflattenFromString(input);
        activeInput=cn==null?null:cn.getPackageName();
        DevicePolicyManager policy=(DevicePolicyManager)context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        List<ComponentName> active=policy==null?null:policy.getActiveAdmins();
        if(active!=null) for(ComponentName admin:active) admins.add(admin.getPackageName());
    }

    void assign(Sampler.Item item, ApplicationInfo ai) {
        String pkg=ai.packageName;
        item.pkg=pkg;
        item.uid=ai.uid;
        item.label=sampler.label(ai);
        item.updated=(ai.flags&ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0;
        item.user=(ai.flags&ApplicationInfo.FLAG_SYSTEM)==0 && !item.updated;
        item.enabled=ai.enabled;
        item.role=homes.contains(pkg)||pkg.equals(activeHome)?HOME:
                inputs.contains(pkg)||pkg.equals(activeInput)?IME:null;
        item.block=reason(item);
    }

    private String reason(Sampler.Item item) {
        String pkg=item.pkg;
        if(pkg.equals(sampler.context.getPackageName())) return "管家正在运行，不能操作自身。";
        if(!Action.acceptsPackage(item.uid,pkg))
            return "系统核心、安装与恢复入口或其他用户的应用，仅供查看。";
        if(admins.contains(pkg)) return "设备管理应用由系统管理。";
        String[] owners=sampler.pm.getPackagesForUid(item.uid);
        if(owners==null || !Arrays.asList(owners).contains(pkg))
            return "无法核对应用归属。";
        item.shared=owners.length>1 || item.uid<10000;
        if(item.shared && !item.installed)
            return "共享或系统 UID 不能直接结束进程。可在「已安装」中按包名管理。";
        if(!item.enabled) return null;
        if(pkg.equals(activeHome) || (homes.contains(pkg) && homes.size()<2))
            return "这是当前或唯一可用的桌面。请先安装并试用另一个桌面，在系统设置中切换默认桌面后再返回。";
        if(pkg.equals(activeInput) || (inputs.contains(pkg) && activeInput==null))
            return "请先在语言和输入法设置中启用并切换到其他输入法，再返回操作。";
        return null;
    }

    private Sampler.Item entry(PackageInfo info) {
        Sampler.Item i=new Sampler.Item();
        i.installed=true;
        i.stamp=info.lastUpdateTime;
        i.version=info.versionName==null?Integer.toString(info.versionCode):Sampler.clean(info.versionName);
        assign(i,info.applicationInfo);
        i.name=i.label;
        i.state=i.enabled?"已启用":"已停用";
        return i;
    }

    Sampler.Item find(String pkg) throws PackageManager.NameNotFoundException {
        return entry(sampler.pm.getPackageInfo(pkg,PackageManager.GET_DISABLED_COMPONENTS));
    }

    ArrayList<Sampler.Item> list() {
        ArrayList<Sampler.Item> result=new ArrayList<>();
        for(PackageInfo p:sampler.pm.getInstalledPackages(PackageManager.GET_DISABLED_COMPONENTS)) {
            if(p.applicationInfo==null) continue;
            try { result.add(entry(p)); }
            catch(RuntimeException missing) { /* An app can disappear while enumerating. */ }
        }
        return result;
    }

    boolean valid(Sampler.Item entry) {
        if(entry==null || !entry.installed || entry.block!=null || entry.pkg==null) return false;
        try {
            Sampler.Item now=find(entry.pkg);
            return now.block==null && now.uid==entry.uid && now.stamp==entry.stamp
                && now.pkg.equals(entry.pkg) && now.enabled==entry.enabled && now.user==entry.user
                && now.updated==entry.updated && now.shared==entry.shared
                && (now.role==null?entry.role==null:now.role.equals(entry.role));
        } catch(PackageManager.NameNotFoundException | RuntimeException unavailable) { return false; }
    }
}
