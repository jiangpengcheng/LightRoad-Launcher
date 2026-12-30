package cn.lightroad.home;

import android.content.*;
import android.content.pm.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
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
        final ComponentName component;
        final String name;
        App(ComponentName cn,String name) { this.component=cn; this.name=name; }
    }
    static final String MUSIC="io.github.yuntumusic.qq.MainActivity";
    static final String MANAGER=ManagerPage.class.getName();
    private final Context home;
    private final SharedPreferences prefs;
    private final PackageManager pm;
    private final LruCache<ComponentName,Bitmap> cache=new LruCache<ComponentName,Bitmap>(1024*1024) {
        @Override protected int sizeOf(ComponentName cn,Bitmap icon) { return icon.getByteCount(); }
    };
    private ArrayList<App> apps,grid;
    Catalog(Context home) {
        this.home=home; pm=home.getPackageManager();
        prefs=home.getSharedPreferences("road",Context.MODE_PRIVATE);
    }

    void forget() { reloadList(); cache.evictAll(); }
    void reloadList() { apps=grid=null; }

    boolean internal(ComponentName cn) {
        return home.getPackageName().equals(cn.getPackageName()) &&
            (MUSIC.equals(cn.getClassName()) || MANAGER.equals(cn.getClassName()));
    }

    App module(String name) { return find(new ComponentName(home,name)); }

    Intent launch(App app) {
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
        for(String key:new String[]{"音乐","侧栏0","侧栏1","侧栏2"}){
            String old=prefs.getString(key,"");
            ComponentName cn=ComponentName.unflattenFromString(old);
            if(cn==null)continue;
            String pkg=cn.getPackageName();
            if(pkg.equals(MusicLink.PACKAGE)||pkg.equals(MusicLink.BRIDGE))
                edit.putString(key,new ComponentName(home,MUSIC).flattenToString());
            else if(pkg.equals("cn.lightroad.manager"))
                edit.putString(key,new ComponentName(home,MANAGER).flattenToString());
        }
        edit.putBoolean("unified",true).apply();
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
            if(a==null || !a.exported || home.getPackageName().equals(a.packageName))continue;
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

    List<App> grid() {
        if(grid!=null)return grid;
        String order=prefs.getString("order","");
        HashMap<String,Integer> rank=new HashMap<>();
        for(String item:order.split("\n"))if(!item.isEmpty())rank.put(item,rank.size());
        Set<String> hidden=hidden();
        grid=new ArrayList<>();
        for(App a:all())if(!hidden.contains(a.component.flattenToString()))grid.add(a);
        if(!rank.isEmpty())Collections.sort(grid,(a,b)->{
            Integer x=rank.get(a.component.flattenToString()),y=rank.get(b.component.flattenToString());
            return (x==null?rank.size():x)-(y==null?rank.size():y);
        });
        return grid;
    }

    Set<String> hidden(){ return prefs.getStringSet("hidden",Collections.<String>emptySet()); }
    void setHidden(Set<String> selected){
        prefs.edit().putStringSet("hidden",new HashSet<>(selected)).apply();
        grid=null;
    }
    void move(App app,int index){
        ArrayList<App> sorted=new ArrayList<>(grid());
        if(index<0 || index>=sorted.size() || !sorted.remove(app))return;
        sorted.add(index,app);
        StringBuilder value=new StringBuilder();
        for(App a:sorted)value.append(a.component.flattenToString()).append('\n');
        prefs.edit().putString("order",value.toString()).apply();
        grid=sorted;
    }
    void resetOrder(){ prefs.edit().remove("order").apply();grid=null; }

    Bitmap icon(App app) {
        if(app==null)return null;
        Bitmap bitmap=cache.get(app.component);
        if(bitmap!=null)return bitmap;
        try {
            Drawable d=pm.getActivityIcon(app.component);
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
            cache.put(app.component,bitmap);
            return bitmap;
        } catch (PackageManager.NameNotFoundException | RuntimeException missing) {
            return null;
        }
    }
}
