package cn.lightroad.manager;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

public class Monitor extends Activity {
    Palette colors;
    private LinearLayout root,panel;
    private TextView title;
    private final ArrayList<TextView> buttons=new ArrayList<>();
    private final Handler ui=new Handler();
    private final java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm:ss",Locale.US);
    private HandlerThread thread;
    private Handler worker;
    private Sampler sampler;
    private Sampler.Snapshot snapshot;
    private boolean foreground, auto=true, busy, stopping, dead, again;
    private String notice, filter="", scope;
    private TextView apps, procs, installed, disabled, only, timer, updated, empty, searchTag;
    private ListView list;
    private Gauge gauge;
    private Table header;
    private Rows rows;
    final android.util.LruCache<String,Bitmap> icons=new android.util.LruCache<>(24);
    private float unit;
    int column=3;
    boolean descending=true, processes, third, catalog, disabledOnly;
    private boolean fetching;
    private ArrayList<Sampler.Item> packages;
    private final ArrayList<Sampler.Item> visible=new ArrayList<>();
    private final Runnable refresh=this::sample;

    int px(float v) { return Math.round(v*unit); }
    static String decimal(float value) {
        int n=Math.round(value*10f);
        return n/10+"."+n%10;
    }
    static String mib(long value) { return value<0?"—":decimal(value/1024f); }
    static String cpu(float value) { return value<0?"—":decimal(value)+"%"; }
    private LinearLayout.LayoutParams space(int w,int h,float weight) {
        return new LinearLayout.LayoutParams(w,h,weight);
    }
    private LinearLayout block(boolean row) {
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if (row) v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private void gap(LinearLayout p,int width) {
        p.addView(new View(this),space(px(width),1,width==0?1:0));
    }
    private void tint(View v,int color,float radius) {
        GradientDrawable g=new GradientDrawable();
        g.setCornerRadius(px(radius)); g.setColor(color);
        v.setBackgroundDrawable(g);
    }
    private TextView text(String title,float size) {
        TextView t=new TextView(this);
        t.setText(title); t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        return t;
    }
    private TextView button(LinearLayout row,String title,int w,View.OnClickListener click) {
        TextView v=text(title,18);
        v.setOnClickListener(click);
        v.setOnTouchListener((view,event)->{
            int a=event.getActionMasked();
            if(a==MotionEvent.ACTION_DOWN) view.setAlpha(.63f);
            if(a==MotionEvent.ACTION_UP || a==MotionEvent.ACTION_CANCEL) view.setAlpha(1f);
            return false;
        });
        buttons.add(v);
        row.addView(v,space(px(w),px(48),0));
        return v;
    }

    protected View hostContent(View content) { return content; }
    protected int contentWidth(Point screen) { return screen.x; }
    protected boolean lightTheme() { return false; }

    // Recolor existing views without restarting sampling or resetting list state.
    public final void refreshTheme() {
        Palette next=lightTheme()?Palette.DAY:Palette.NIGHT;
        if(colors==next)return;
        colors=next;
        root.setBackgroundColor(colors.background);
        tint(gauge,colors.panel,22);
        tint(panel,colors.panel,22);
        title.setTextColor(colors.ink);
        updated.setTextColor(colors.muted);
        empty.setTextColor(colors.muted);
        searchTag.setTextColor(colors.accent);
        for(TextView button:buttons){
            button.setTextColor(colors.ink);
            tint(button,colors.control,12);
        }
        timer.setTextColor(auto?colors.accent:colors.muted);
        styleTabs();
        gauge.invalidate();
        header.invalidate();
        for(int i=0;i<list.getChildCount();i++)list.getChildAt(i).invalidate();
    }

    private void tab(TextView button,boolean active) {
        button.setSelected(active);
        button.setTextColor(active?Color.WHITE:colors.ink);
        tint(button,active?colors.selected:colors.control,12);
    }
    private void styleTabs(){
        tab(apps,!processes && !catalog);
        tab(procs,processes);
        tab(installed,catalog && !disabledOnly);
        tab(disabled,catalog && disabledOnly);
        tint(only,third?colors.filter:colors.control,12);
        only.setTextColor(third?colors.accent:colors.ink);
    }

    private AlertDialog.Builder dialog(){
        return new AlertDialog.Builder(this,colors==Palette.DAY?
                AlertDialog.THEME_HOLO_LIGHT:AlertDialog.THEME_HOLO_DARK);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Point screen=new Point();
        getWindowManager().getDefaultDisplay().getSize(screen);
        unit=Math.min(contentWidth(screen)/1220f,screen.y/660f);
        sampler=new Sampler(this);
        thread=new HandlerThread("LightRoad-stats",android.os.Process.THREAD_PRIORITY_BACKGROUND);
        thread.start(); worker=new Handler(thread.getLooper());
        root=block(false);
        root.setPadding(px(24),0,px(24),px(21));
        LinearLayout bar=block(true);
        root.addView(bar,space(-1,px(89),0));
        ImageView logo=new ImageView(this);
        try {logo.setImageDrawable(getPackageManager().getActivityIcon(getComponentName()));}
        catch(PackageManager.NameNotFoundException ignored){}
        bar.addView(logo,space(px(44),px(44),0)); gap(bar,14);
        title=text("轻途管家",28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title);
        gap(bar,20);
        updated=text("正在读取资源…",16);
        bar.addView(updated);
        gap(bar,0);
        timer=button(bar,"",135,v->{
            auto=!auto;
            schedule();
            if(auto) sample();
        });
        gap(bar,12); button(bar,"刷新",86,v->{ if(catalog) loadPackages(); sample(); });
        gap(bar,12); button(bar,"说明",86,v->help());
        gap(bar,12); button(bar,"返回",86,v->onBackPressed());
        LinearLayout main=block(true);
        root.addView(main,space(-1,0,1));
        gauge=new Gauge(this);
        main.addView(gauge,space(px(285),-1,0));
        gap(main,18);
        panel=block(false);
        main.addView(panel,space(0,-1,1));
        LinearLayout tools=block(true);
        tools.setPadding(px(18),0,px(18),0);
        panel.addView(tools,space(-1,px(80),0));
        apps=button(tools,"应用",102,v->change(false));
        gap(tools,7);
        procs=button(tools,"进程",102,v->change(true));
        gap(tools,7);
        installed=button(tools,"已安装",106,v->showPackages(false));
        gap(tools,7);
        disabled=button(tools,"已停用",106,v->showPackages(true));
        gap(tools,12);
        searchTag=text("",16);
        searchTag.setOnClickListener(v->clearFilter());
        tools.addView(searchTag,space(0,px(50),1));
        gap(tools,12);
        only=button(tools,"仅第三方",108,v->{third=!third; update(true);});
        gap(tools,10);
        button(tools,"搜索",78,v->search());
        header=new Table(this,true);
        panel.addView(header,space(-1,px(47),0));
        list=new ListView(this);
        list.setDivider(null); list.setCacheColorHint(0);
        list.setFadingEdgeLength(0);
        list.setVerticalScrollBarEnabled(true);
        list.setPadding(0,0,0,px(10));
        list.setSelector(android.R.color.transparent);
        list.setOnItemClickListener((parent,v,pos,id)->detail(((Table)v).item));
        rows=new Rows(); list.setAdapter(rows);
        panel.addView(list,space(-1,0,1));
        empty=text("正在采样…",20);
        panel.addView(empty,space(-1,0,1));
        list.setEmptyView(empty);
        setContentView(hostContent(root));
        refreshTheme();
        update(false);
    }

    @Override protected void onResume() {
        super.onResume();
        foreground=true;
        clock.setTimeZone(java.util.TimeZone.getDefault());
        gauge.samples=0;
        if (notice!=null) { toast(notice); notice=null; }
        worker.post(sampler::reset);
        icons.evictAll();
        if (catalog) loadPackages();
        sample();
    }
    @Override protected void onPause() {
        foreground=false;
        ui.removeCallbacks(refresh);
        super.onPause();
    }
    @Override protected void onDestroy() {
        dead=true;
        thread.quit();
        super.onDestroy();
    }
    private void toast(String s) { Toast.makeText(this,s,Toast.LENGTH_LONG).show(); }

    private void schedule() {
        ui.removeCallbacks(refresh);
        timer.setText(auto?"●  自动 5 秒":"手动刷新");
        timer.setTextColor(auto?colors.accent:colors.muted);
        if(auto && foreground && !stopping)
            ui.postDelayed(refresh,snapshot!=null && snapshot.cpu<0 && gauge.samples==0?1400:5000);
    }

    private void sample() {
        if(!foreground || stopping || dead) return;
        if(busy) { again=true; return; }
        busy=true;
        ui.removeCallbacks(refresh);
        worker.post(()->{
            try {
                final Sampler.Snapshot next=sampler.sample();
                ui.post(()->accept(next));
            } catch(RuntimeException error) { ui.post(()->accept(null)); }
        });
    }

    private void accept(Sampler.Snapshot next) {
        busy=false;
        if (dead || !foreground || stopping) return;
        if (next!=null) {
            snapshot=next;
            gauge.set(next);
            updated.setText(clock.format(new java.util.Date())+" 更新");
            update(false);
        } else {
            updated.setText("读取失败，请刷新");
            empty.setText("无法读取资源");
        }
        schedule();
        if (again) { again=false; sample(); }
    }

    private void loadPackages() {
        if(dead || fetching || stopping) return;
        fetching=true;
        worker.post(()->{
            try {
                ArrayList<Sampler.Item> next=new Packages(sampler).list();
                ui.post(()->{
                    fetching=false;
                    if(dead) return;
                    packages=next;
                    if(catalog)update(false);
                });
            } catch(RuntimeException unavailable) {
                ui.post(()->{
                    fetching=false;
                    packages=null;
                    if(!dead && catalog)update(false);
                });
            }
        });
    }
    private void showPackages(boolean disabledTab) {
        catalog=true; disabledOnly=disabledTab; processes=false;
        column=0; descending=false;
        scope=null; filter=""; third=false;
        loadPackages(); update(true);
    }
    private void change(boolean process) {
        if(catalog) { column=3; descending=true; }
        catalog=false;
        processes=process; scope=null;
        if(!processes && column==4) column=3;
        update(true);
    }
    private void clearFilter() {
        scope=null; filter=""; update(true);
    }
    private void search() {
        AlertDialog.Builder prompt=dialog();
        EditText input=new EditText(prompt.getContext());
        input.setSingleLine(true);
        input.setHint(catalog?"应用名称、包名或 UID":"应用名称、包名、进程名或 PID");
        input.setText(filter); input.selectAll();
        prompt.setTitle(catalog?"搜索安装包":"搜索运行项").setView(input)
            .setPositiveButton("搜索",(d,i)->{
                filter=input.getText().toString().trim().toLowerCase(Locale.US);
                scope=null;
                update(true);
            }).setNeutralButton("清除",(d,i)->clearFilter())
            .setNegativeButton("取消",null).show();
    }

    void sort(int key) {
        descending=key==column?!descending:key!=0;
        column=key;
        update(true);
    }
    private int compare(Sampler.Item a,Sampler.Item b) {
        int k;
        if(column==0) k=a.name.compareToIgnoreCase(b.name);
        else if(catalog && column==1) k=a.category().compareTo(b.category());
        else if(catalog && column==2) k=a.uid-b.uid;
        else if(catalog) k=(a.enabled?1:0)-(b.enabled?1:0);
        else {
            double x=number(a),y=number(b);
            if(x<0 || y<0) return x==y?0:x<0?1:-1;
            k=Double.compare(x,y);
        }
        if(k==0) return catalog?a.pkg.compareTo(b.pkg):a.pid-b.pid;
        return descending?-k:k;
    }
    private double number(Sampler.Item item) {
        switch(column) {
            case 1:return processes?item.pid:item.count;
            case 2:return item.cpu;
            case 4:return item.rss;
            default:return item.pss;
        }
    }

    private void update(boolean top) {
        visible.clear();
        int ac=0,pc=0;
        if(snapshot!=null) {
            for(Sampler.Item i:snapshot.apps) if(!third || i.user) ac++;
            for(Sampler.Item i:snapshot.processes) if(!third || i.user) pc++;
        }
        if (catalog?packages!=null:snapshot!=null) {
            for (Sampler.Item i:catalog?packages:processes?snapshot.processes:snapshot.apps) {
                if(catalog && disabledOnly && i.enabled) continue;
                if(third && !i.user) continue;
                if(scope!=null && !scope.equals(i.pkg)) continue;
                if(!filter.isEmpty() && !(i.name+" "+i.label+" "+i.pkg+" "+(catalog?i.uid:processes?i.pid:""))
                        .toLowerCase(Locale.US).contains(filter)) continue;
                visible.add(i);
            }
            Collections.sort(visible,this::compare);
            empty.setText(scope!=null || !filter.isEmpty()?"没有匹配项，点击上方筛选词清除":
                catalog?disabledOnly?"没有已停用的应用":"没有符合条件的应用":"没有运行项");
        } else if(catalog) empty.setText(fetching?"正在读取安装包…":"读取失败，点击刷新重试");
        apps.setText("应用  "+ac); procs.setText("进程  "+pc);
        only.setText(third?"✓ 第三方":"仅第三方");
        styleTabs();
        String term=scope==null?filter:scope;
        searchTag.setText(term.isEmpty()?(catalog?visible.size()+" 项":""):"×   "+term+"  ("+visible.size()+")");
        header.invalidate(); rows.notifyDataSetChanged();
        if(top) list.setSelection(0);
    }

    private final class Rows extends BaseAdapter {
        public int getCount() {return visible.size();}
        public Sampler.Item getItem(int index) {return visible.get(index);}
        public long getItemId(int index) {return catalog?index:getItem(index).pid;}
        public View getView(int index,View old,ViewGroup parent) {
            Table t=old==null?new Table(Monitor.this,false):(Table)old;
            if(old==null)t.setLayoutParams(new AbsListView.LayoutParams(-1,px(76)));
            t.bind(getItem(index));
            return t;
        }
    }

    private void detail(Sampler.Item i) {
        if (i==null || stopping) return;
        if (i.installed) { packageDetail(i); return; }
        boolean app=i.count>0;
        StringBuilder s=new StringBuilder();
        if(i.pkg!=null) s.append(i.pkg).append('\n');
        if(!app && !i.name.equals(i.pkg)) s.append(i.name).append('\n');
        s.append(app?"进程数  "+i.count:"PID  "+i.pid).append("      UID  ").append(i.uid<0?"—":i.uid)
            .append("      ").append(i.state);
        if(!app && i.identity!=null) s.append("\n父进程  ").append(i.identity.parent)
            .append("      线程数  ").append(i.identity.threads);
        s.append("\nPSS  ").append(mib(i.pss)).append(" MiB      CPU  ").append(cpu(i.cpu));
        if(!app) s.append("\nRSS  ").append(mib(i.rss)).append(" MiB");
        if(i.block!=null) s.append("\n\n").append(i.block);
        else s.append("\n\n").append(app?"停止整个应用可能中断导航或播放。":"结束此进程后，系统可能重新启动它。")
            .append("请停车操作。");
        AlertDialog.Builder builder=dialog().setTitle(i.label).setMessage(s)
                .setNegativeButton("返回",null);
        if (i.block==null) builder.setPositiveButton(app?"清理应用…":"结束进程…",(d,w)->confirm(i));
        if (app) builder.setNeutralButton("查看进程",(d,w)->{
            processes=true; scope=i.pkg; filter=""; update(true);
        });
        else if(i.pkg!=null && i.block==null) builder.setNeutralButton("应用信息",(d,w)->settings(i.pkg));
        builder.show();
    }

    private void settings(String pkg) { PackageActions.details(this,pkg); }

    private void packageDetail(Sampler.Item i) {
        String msg=i.pkg+"\n版本  "+i.version+"     UID  "+i.uid+"\n"+i.category()+"   ·   "+i.state;
        if(i.shared) msg+="\n此包使用共享或系统 UID，仅可按包名管理。";
        AlertDialog.Builder detail=dialog().setTitle(i.label)
                .setNegativeButton("返回",null);
        if(i.block!=null) {
            msg+="\n\n"+i.block;
            if(Packages.IME.equals(i.role)) detail.setNeutralButton("输入法设置",(d,w)->{
                try { startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)); }
                catch(RuntimeException noSettings) { toast("请从系统设置中切换输入法"); }
            });
            else if(Packages.HOME.equals(i.role)) detail.setNeutralButton("桌面设置",(d,w)->{
                try { startActivity(new Intent("android.settings.HOME_SETTINGS")); }
                catch(RuntimeException noSettings) { settings(i.pkg); }
            });
        } else {
            detail.setPositiveButton(i.enabled?"停用应用…":"恢复启用…",(d,w)->confirmPackage(i,false));
            if(i.user || i.updated) {
                detail.setNeutralButton(i.updated?"移除更新…":"卸载应用…",(d,w)->confirmPackage(i,true));
                msg+=i.enabled?"\n\n建议先停用测试，再考虑卸载。":"\n\n已停用，应用数据仍然保留。";
            } else {
                msg+="\n\n预装包可停用并恢复。系统组件可能影响车辆功能，请谨慎操作。";
                detail.setNeutralButton("应用信息",(d,w)->settings(i.pkg));
            }
        }
        detail.setMessage(msg).show();
    }

    private void confirmPackage(Sampler.Item i,boolean uninstall) {
        PackageActions.confirm(dialog(),i,uninstall,()->packageOperation(i,uninstall));
    }

    private void packageOperation(Sampler.Item i,boolean uninstall) {
        if(stopping || !foreground || i.block!=null || !i.installed) return;
        if(uninstall) {
            if(!PackageActions.uninstall(this,sampler,i)) loadPackages();
            return;
        }
        stopping=true;
        ui.removeCallbacks(refresh);
        updated.setText("正在核对应用和 root 授权…");
        worker.post(()->{
            String message=Stopper.change(sampler,i);
            ui.post(()->{
                stopping=false;
                if(dead) return;
                if(foreground) { toast(message); if(catalog)loadPackages(); sample(); }
                else notice=message;
            });
        });
    }

    private void confirm(Sampler.Item i) {
        boolean app=i.count>0;
        String what=app?"选择清理方式":"结束单个进程  ·  ROOT";
        String detail=app?i.label+"\n"+i.pkg+"\n\n清理后台  由系统回收后台进程，可能重新启动。\n强行停止  使用 root 停止整个应用和服务。"
            :i.name+"\n"+i.pkg+"   ·   PID "+i.pid+"\n只结束该进程，其他进程可能受影响。";
        if(i.sensitive())detail+="\n\n此项属于"+i.category()+"，操作可能中断桌面、输入或车辆功能。";
        AlertDialog.Builder prompt=dialog().setTitle(what)
            .setMessage(detail+"\n\n未保存的内容可能丢失。请确认没有正在进行的导航、通话或其他重要任务。")
            .setNegativeButton("取消",null)
            .setPositiveButton(app?"强行停止":"确认结束",(d,w)->stop(i,false));
        if(app)prompt.setNeutralButton("清理后台",(d,w)->stop(i,true));
        else prompt.setNeutralButton("应用信息",(d,w)->settings(i.pkg));
        if(i.sensitive()) { PackageActions.acknowledge(prompt); return; }
        AlertDialog dialog=prompt.show();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setTextColor(colors.danger);
    }

    private void stop(Sampler.Item i,boolean backgroundOnly) {
        if(stopping || !foreground || i.block!=null) return;
        stopping=true;
        ui.removeCallbacks(refresh);
        updated.setText(backgroundOnly?"正在清理后台…":"正在核对目标和 root 授权…");
        worker.post(()->{
            String message=Stopper.stop(sampler,i,backgroundOnly);
            ui.post(()->{
                stopping=false;
                if(dead) return;
                if(foreground) { toast(message); sample(); }
                else notice=message;
            });
        });
    }
    @Override public void onBackPressed() {
        if(scope!=null || !filter.isEmpty()) clearFilter();
        else if(stopping) toast("请等待当前操作完成");
        else finish();
    }

    private void help() {
        dialog().setTitle("轻途管家  1.1").setMessage(
            "点击表头排序，点应用查看进程。「已安装」可停用、卸载，「已停用」可恢复。当前桌面和输入法请先切换。灰锁表示暂不可操作。\n\n"+
            "PSS 按比例分摊共享内存，适合比较应用。RSS 包含共享页，不宜累加。CPU 按所有核心的总算力计算，需要两次采样。无法读取时显示横线。\n\n"+
            "清理后台无需 root。强行停止、结束进程和更改启用状态使用 su。系统预装包可按权限停用或移除更新。")
            .setPositiveButton("知道了",null).show();
    }
}
