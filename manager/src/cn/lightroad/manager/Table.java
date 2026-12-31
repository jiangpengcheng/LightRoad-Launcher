package cn.lightroad.manager;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import static cn.lightroad.manager.Monitor.*;

/** A single recycled list cell and a header using the same column positions. */
final class Table extends View {
    private final Monitor owner;
    private final boolean header;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect=new RectF();
    private Bitmap icon;
    Sampler.Item item;

    Table(Monitor owner,boolean header) {
        super(owner); this.owner=owner; this.header=header;
        if(header)setClickable(true);
    }

    void bind(Sampler.Item next) {
        item=next;
        icon=null;
        if(item.pkg!=null) {
            icon=owner.icons.get(item.pkg);
            if(icon==null) {
                try {
                    Drawable d=owner.getPackageManager().getApplicationIcon(item.pkg);
                    int size=Math.max(owner.px(42),Math.min(d.getIntrinsicWidth(),owner.px(72)));
                    icon=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
                    d.setBounds(0,0,size,size);d.draw(new Canvas(icon));
                    owner.icons.put(item.pkg,icon);
                } catch(Exception missing) { icon=null; }
            }
        }
        setContentDescription(next.installed?next.label+" "+next.pkg+" "+next.state:
                next.label+" "+next.name+" "+next.pid+" PSS "+mib(next.pss));
        invalidate();
    }

    private void label(Canvas c,String s,float x,float y,float size,int color,boolean center,float limit) {
        p.setTextSize(size);p.setColor(color);
        p.setTextAlign(center?Paint.Align.CENTER:Paint.Align.LEFT);
        if(limit>0 && p.measureText(s)>limit) {
            int cut=p.breakText(s,true,limit-p.measureText("…"),null);
            if(cut>0 && Character.isHighSurrogate(s.charAt(cut-1)))cut--;
            s=s.substring(0,cut)+"…";
        }
        c.drawText(s,x,y-(p.ascent()+p.descent())/2,p);
    }
    private float x(int col) {
        if (col==0) return 25;
        if(owner.processes) return col==1?418:col==2?521:col==3?635:758;
        return col==1?478:col==2?603:742;
    }
    private void title(Canvas c,String name,int col) {
        boolean chosen=owner.column==col;
        int color=chosen?owner.colors.accent:owner.colors.muted;
        label(c,name+(chosen?(owner.descending?" ↓":" ↑"):""),x(col),23,16,color,col!=0,0);
    }
    private int key(float point) {
        if(point<x(1)-59)return 0;
        for(int k=1;k<4;k++)if(point<(x(k)+x(k+1))/2)return k;
        return owner.processes?4:3;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if(!header) return super.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_UP)owner.sort(key(e.getX()*869f/getWidth()));
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        Palette colors=owner.colors;
        c.save();
        c.scale(getWidth()/869f,getHeight()/(header?47f:76f));
        if(header) {
            c.drawColor(colors.header);
            title(c,owner.processes?"进程名称":"应用名称",0);
            title(c,owner.catalog?"类型":owner.processes?"PID":"进程数",1);
            title(c,owner.catalog?"UID":"CPU",2);
            title(c,owner.catalog?"状态":"PSS (MiB)",3);
            if(owner.processes)title(c,"RSS (MiB)",4);
        } else if(item!=null) {
            if(isPressed()) c.drawColor(colors.control);
            p.setColor(colors.line);p.setStrokeWidth(1);
            c.drawLine(20,75.5f,849,75.5f,p);
            rect.set(23,17,65,59);
            if (icon!=null) {
                p.setColor(Color.WHITE);p.setFilterBitmap(true);
                c.drawBitmap(icon,null,rect,p);
            } else {
                p.setColor(colors.control);c.drawRoundRect(rect,11,11,p);
                label(c,"# ",46,38,20,colors.muted,true,0);
            }
            String top=item.label;
            String bottom=item.count>0||item.installed?item.pkg:item.name;
            if(item.count==0 && item.pkg!=null && item.name.startsWith(item.pkg+":"))
                top+=item.name.substring(item.pkg.length());
            if(top.equals(bottom) && !item.installed) bottom=item.state+"   ·   UID "+item.uid;
            float limit=x(1)-145;
            label(c,top,81,25,20,colors.ink,false,limit);
            label(c,bottom,81,52,15,colors.muted,false,limit);
            if(item.installed) {
                label(c,item.category(),x(1),38,17,item.sensitive()?colors.warning:colors.muted,true,117);
                label(c,Integer.toString(item.uid),x(2),38,18,colors.ink,true,0);
                label(c,item.state,x(3),38,18,item.enabled?colors.accent:colors.warning,true,0);
            } else {
                label(c,String.valueOf(item.count>0?item.count:item.pid),x(1),38,18,colors.number,true,0);
                label(c,cpu(item.cpu),x(2),38,18,item.cpu>15?colors.warning:colors.ink,true,0);
                label(c,mib(item.pss),x(3),38,21,colors.accent,true,0);
                if(owner.processes)label(c,mib(item.rss),x(4),38,18,colors.ink,true,0);
            }
            if(item.block!=null) {
                p.setStrokeWidth(2);p.setColor(colors.lock);p.setStyle(Paint.Style.STROKE);
                rect.set(829,28,839,42);c.drawArc(rect,180,180,false,p);
                p.setStyle(Paint.Style.FILL);rect.set(826,35,842,47);c.drawRoundRect(rect,2,2,p);
                p.setColor(colors.panel);c.drawCircle(834,40,1.5f,p);
            } else {
                p.setColor(colors.arrow);p.setStrokeWidth(3);p.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(831,31,838,38,p);c.drawLine(838,38,831,45,p);
            }
        }
        c.restore();
    }
}
