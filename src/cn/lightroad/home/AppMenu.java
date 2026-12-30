package cn.lightroad.home;

import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.lightroad.manager.PackageActions;

/** A sibling of the grid so the original finger can continue dragging under the menu. */
final class AppMenu extends FrameLayout {
    private final Home home;
    private final float unit;
    private final int ink,soft,tile,pressed;
    private final LinearLayout card;

    AppMenu(Home home,Catalog.App app,float x,float y){
        super(home);
        this.home=home;
        unit=Math.min(home.board.getWidth()/1200f,home.board.getHeight()/640f);
        boolean light=home.board.isLight(),internal=home.catalog.internal(app.component);
        ink=light?0xff132947:0xfff1f6ff;
        soft=light?0xff526987:0xffb4c6df;
        tile=light?0xffe7eef9:0xff233856;
        pressed=light?0xffbdd6ff:0xff385989;
        setBackgroundColor(0x66040914);
        setOnClickListener(v->home.dismissMenu());
        card=new LinearLayout(home);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setBackground(round(light?0xfff9fbff:0xff122239,24));
        int pad=px(18);
        card.setPadding(pad,px(14),pad,pad);
        String pkg=app.pkg;
        LinearLayout header=row(64);
        Bitmap icon=home.catalog.icon(app);
        if(icon!=null){
            ImageView badge=new ImageView(home);
            badge.setImageBitmap(icon);
            header.addView(badge,px(50),px(50));
        }
        LinearLayout label=new LinearLayout(home);
        label.setOrientation(LinearLayout.VERTICAL);
        label.setPadding(px(12),0,px(10),0);
        label.addView(text(app.disabled()?"已停用 · "+app.name:app.name,23,ink));
        label.addView(text(internal?"轻途桌面 · 内置功能":pkg,15,soft));
        header.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView close=text("×",32,soft);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("关闭菜单");
        close.setOnClickListener(v->home.dismissMenu());
        header.addView(close,px(54),-1);

        PackageActions actions=internal?null:PackageActions.find(home,pkg);
        LinearLayout first=row(62);
        if(app.disabled()){
            if(actions!=null && actions.canEnable())button(first,"恢复启用 · ROOT",0xffffffff,0xff2869dc,
                    ()->home.changeEnabled(app,actions));
        }else button(first,"打开应用",0xffffffff,0xff2869dc,()->home.launchApp(app));
        if(internal)button(first,"隐藏与恢复",ink,tile,home::visibility);
        else button(first,"应用信息",ink,tile,()->PackageActions.details(home,pkg));
        if(!app.disabled()){
            LinearLayout order=row(62);
            button(order,"移动到指定位置",ink,tile,()->home.board.move(app));
            button(order,"移到最前",ink,tile,()->{home.catalog.move(app,0);home.board.catalogChanged();});
            LinearLayout manage=row(62);
            button(manage,"隐藏应用",ink,tile,()->home.hide(app));
            button(manage,"恢复默认排序",ink,tile,()->{home.catalog.resetOrder();home.board.catalogChanged();});
            if(actions!=null && (actions.canDisable() || actions.canUninstall())){
                LinearLayout system=row(62);
                if(actions.canDisable())button(system,"停用应用 · ROOT",light?0xff955000:0xffffc675,
                        light?0xffffefd6:0xff403326,()->home.changeEnabled(app,actions));
                if(actions.canUninstall())button(system,"卸载应用",light?0xffbd2b37:0xffff9999,
                        light?0xffffe6ea:0xff472838,actions::uninstall);
            }
        }
        int width=px(450),height=px(96)+(card.getChildCount()-1)*(px(62)+px(10));
        LayoutParams lp=new LayoutParams(width,-2,Gravity.TOP|Gravity.LEFT);
        int side=x<(home.board.getWidth()+px(106))/2?(int)x+px(96):(int)x-px(96)-width;
        lp.leftMargin=Math.max(px(114),Math.min(side,home.board.getWidth()-width-pad));
        lp.topMargin=Math.max(pad,Math.min((int)y-height/2,home.board.getHeight()-height-pad));
        addView(card,lp);
    }

    private int px(int n){return Math.round(n*unit);}
    private GradientDrawable round(int color,int radius){
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);bg.setCornerRadius(px(radius));return bg;
    }
    private TextView text(String name,int size,int color){
        TextView view=new TextView(home);
        view.setText(name);view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        view.setSingleLine();view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        return view;
    }
    private LinearLayout row(int height){
        LinearLayout view=new LinearLayout(home);
        view.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,px(height));
        if(card.getChildCount()>0)lp.topMargin=px(10);
        card.addView(view,lp);
        return view;
    }
    private void button(LinearLayout row,String title,int color,int background,Runnable action){
        TextView view=text(title,20,color);
        view.setGravity(Gravity.CENTER);
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},round(pressed,15));
        states.addState(new int[0],round(background,15));
        view.setBackground(states);
        view.setOnClickListener(v->{
            if(getParent()!=null && home.resumed && home.dismissMenu())action.run();
        });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
        if(row.getChildCount()>0)lp.leftMargin=px(10);
        row.addView(view,lp);
    }
}
