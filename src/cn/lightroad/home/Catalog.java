package cn.lightroad.home;

import android.content.*;
import android.content.pm.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/** Keep small scaled icons, never full pages or application Drawables. */
final class Catalog {
    static final class App {
        // Disabled entries represent a whole package, even if it has no launcher activity.
        final ComponentName component;
        final String pkg,name,key;
        App(ComponentName cn,String name) {
            component=cn; pkg=cn.getPackageName(); this.name=name; key=cn.flattenToString();
        }
        App(ApplicationInfo info,String name) {
            component=null; pkg=info.packageName; this.name=name; key=pkg;
        }
        boolean disabled() { return component==null; }
    }
    static final String SHOW_DISABLED="show_disabled";
    static final String MUSIC="io.github.yuntumusic.qq.MainActivity";
    static final String MANAGER=ManagerPage.class.getName();
    private final Context home;
    private final SharedPreferences prefs;
    private final PackageManager pm;
    private final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(1024*1024) {
        @Override protected int sizeOf(String key,Bitmap icon) { return icon.getByteCount(); }
    };
    private ArrayList<App> apps,grid;
    private int launchableCount;
    Catalog(Context home) {
        this.home=home; pm=home.getPackageManager();
        prefs=home.getSharedPreferences("road",Context.MODE_PRIVATE);
    }

    void forget() { reloadList(); cache.evictAll(); }
    void reloadList() { apps=grid=null; }

    boolean internal(ComponentName cn) {
        return cn!=null && home.getPackageName().equals(cn.getPackageName()) &&
            (MUSIC.equals(cn.getClassName()) || MANAGER.equals(cn.getClassName()));
    }

    App module(String name) { return find(new ComponentName(home,name)); }

    Intent launch(App app) {
        if(app.disabled())return null;
        return internal(app.component)?new Intent().setComponent(app.component):Intent.makeMainActivity(app.component);
    }

    App role(String role) {
        String value=prefs.getString(role,null);
        ComponentName cn=value==null?null:ComponentName.unflattenFromString(value);
        App found=find(cn);
        if(found==null && cn!=null && !home.getPackageName().equals(cn.getPackageName()))found=byPackage(cn.getPackageName());
        if(found!=null)return found;
        if("音乐".equals(role))return module(MUSIC);
        if("导航".equals(role))return byPackage(AmapLink.DEFAULT_PACKAGE);
        return resolve(new Intent(Intent.ACTION_DIAL));
    }

    App binding(String key) {
        if("音乐".equals(key)||"导航".equals(key)||"电话".equals(key))return role(key);
        return find(ComponentName.unflattenFromString(key));
    }

    // Migrate only companion bindings on upgrade. Other players and custom apps stay intact.
    void migrate() {
        if(prefs.getBoolean("unified",false))return;
        SharedPreferences.Editor edit=prefs.edit();
        migrateBinding(edit,"音乐");
        for(int i=0;i<Home.SHORTCUT_COUNT;i++)migrateBinding(edit,"侧栏"+i);
        edit.putBoolean("unified",true).apply();
    }

    private void migrateBinding(SharedPreferences.Editor edit,String key) {
        ComponentName cn=ComponentName.unflattenFromString(prefs.getString(key,""));
        if(cn==null)return;
        String pkg=cn.getPackageName();
        if(pkg.equals(MusicLink.PACKAGE)||pkg.equals(MusicLink.BRIDGE))
            edit.putString(key,new ComponentName(home,MUSIC).flattenToString());
        else if(pkg.equals("cn.lightroad.manager"))
            edit.putString(key,new ComponentName(home,MANAGER).flattenToString());
    }

    App find(ComponentName cn) {
        if (cn==null) return null;
        try {
            ActivityInfo a=pm.getActivityInfo(cn,0);
            if((a.exported || internal(cn)) && a.enabled && a.applicationInfo.enabled)
                return new App(cn,a.loadLabel(pm).toString());
        } catch (PackageManager.NameNotFoundException | RuntimeException missing) {}
        return null;
    }

    App byPackage(String pkg) {
        Intent i=pm.getLaunchIntentForPackage(pkg);
        return i==null?null:find(i.getComponent());
    }

    App resolve(Intent intent) {
        ResolveInfo info=pm.resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
        if(info==null || info.activityInfo==null || "android".equals(info.activityInfo.packageName))
            return null;
        return find(new ComponentName(info.activityInfo.packageName,info.activityInfo.name));
    }

    List<App> all() {
        if (apps!=null) return apps;
        ArrayList<App> next=new ArrayList<>();
        HashSet<ComponentName> seen=new HashSet<>();
        Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for(ResolveInfo info:pm.queryIntentActivities(query,0)) {
            ActivityInfo a=info.activityInfo;
            if(a==null || !a.exported || a.applicationInfo==null || !a.applicationInfo.enabled
                    || home.getPackageName().equals(a.packageName))continue;
            ComponentName cn=new ComponentName(a.packageName,a.name);
            if(seen.add(cn)) {
                String label=a.packageName;
                try { label=info.loadLabel(pm).toString(); } catch (RuntimeException missing) {}
                if("cn.lightroad.manager".equals(a.packageName) || MusicLink.PACKAGE.equals(a.packageName)
                        || MusicLink.BRIDGE.equals(a.packageName))label+=" · 独立版";
                next.add(new App(cn,label));
            }
        }
        Collections.sort(next,(a,b)->{
            int label=a.name.compareToIgnoreCase(b.name);
            return label==0?a.component.compareTo(b.component):label;
        });
        App music=module(MUSIC),manager=module(MANAGER);
        if(manager!=null)next.add(0,manager);
        if(music!=null)next.add(0,music);
        apps=next;
        return apps;
    }

    boolean showDisabled() { return prefs.getBoolean(SHOW_DISABLED,false); }

    // Keep these out of all(): role/shortcut pickers must only offer launchable activities.
    private void appendDisabled() {
        List<ApplicationInfo> installed;
        try { installed=pm.getInstalledApplications(PackageManager.GET_DISABLED_COMPONENTS); }
        catch(RuntimeException unavailable) { return; }
        for(ApplicationInfo info:installed) {
            if(info.enabled || home.getPackageName().equals(info.packageName))continue;
            String name=info.packageName;
            try { name=info.loadLabel(pm).toString(); } catch(RuntimeException missing) {}
            grid.add(new App(info,name));
        }
        Collections.sort(grid.subList(launchableCount,grid.size()),(a,b)->{
            int label=a.name.compareToIgnoreCase(b.name);
            return label==0?a.pkg.compareTo(b.pkg):label;
        });
    }

    int launchableCount() { grid(); return launchableCount; }

    List<App> grid() {
        if(grid!=null)return grid;
        String order=prefs.getString("order","");
        HashMap<String,Integer> rank=new HashMap<>();
        for(String item:order.split("\n"))if(!item.isEmpty())rank.put(item,rank.size());
        Set<String> hidden=hidden();
        grid=new ArrayList<>();
        for(App a:all())if(!hidden.contains(a.key))grid.add(a);
        if(!rank.isEmpty())Collections.sort(grid,(a,b)->{
            Integer x=rank.get(a.key),y=rank.get(b.key);
            return (x==null?rank.size():x)-(y==null?rank.size():y);
        });
        launchableCount=grid.size();
        if(showDisabled())appendDisabled();
        return grid;
    }

    Set<String> hidden(){ return prefs.getStringSet("hidden",Collections.<String>emptySet()); }
    void setHidden(Set<String> selected){
        prefs.edit().putStringSet("hidden",new HashSet<>(selected)).apply();
        grid=null;
    }
    void move(App app,int index){
        if(app.disabled() || index<0 || index>=launchableCount())return;
        ArrayList<App> sorted=new ArrayList<>(grid());
        if(!sorted.remove(app))return;
        sorted.add(index,app);
        StringBuilder value=new StringBuilder();
        for(int i=0;i<launchableCount;i++)value.append(sorted.get(i).key).append('\n');
        prefs.edit().putString("order",value.toString()).apply();
        grid=sorted;
    }
    void resetOrder(){ prefs.edit().remove("order").apply();grid=null; }

    Bitmap icon(App app) {
        if(app==null)return null;
        Bitmap bitmap=cache.get(app.key);
        if(bitmap!=null)return bitmap;
        try {
            Drawable d=app.disabled()?pm.getApplicationInfo(app.pkg,PackageManager.GET_DISABLED_COMPONENTS)
                    .loadIcon(pm):pm.getActivityIcon(app.component);
            if(app.disabled()){
                ColorMatrix gray=new ColorMatrix();
                gray.setSaturation(0);
                d.mutate().setColorFilter(new ColorMatrixColorFilter(gray));
            }
            int size=Math.max(48,Math.min(96,Math.round(home.getResources()
                    .getDisplayMetrics().widthPixels*.074f)));
            bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(bitmap);
            int w=d.getIntrinsicWidth(), h=d.getIntrinsicHeight();
            if(w<=0 || h<=0) w=h=size;
            float k=size/(float)Math.max(w,h);
            canvas.translate((size-k*w)*.5f,(size-k*h)*.5f);
            canvas.scale(k,k);
            d.setBounds(0,0,w,h);
            d.draw(canvas);
            cache.put(app.key,bitmap);
            return bitmap;
        } catch (PackageManager.NameNotFoundException | RuntimeException missing) {
            return null;
        }
    }
}
