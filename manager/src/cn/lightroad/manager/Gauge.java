package cn.lightroad.manager;

import android.graphics.*;
import android.view.View;
import static cn.lightroad.manager.Monitor.*;

final class Gauge extends View {
    private final Monitor owner;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path graph=new Path();
    private final RectF rect=new RectF();
    private final float[] history=new float[30];
    private Sampler.Snapshot data;
    int samples;
    Gauge(Monitor host) { super(host);owner=host; }

    void set(Sampler.Snapshot next) {
        data=next;
        if(next.cpu>=0) {
            if(samples==history.length) {
                System.arraycopy(history,1,history,0,history.length-1); samples--;
            }
            history[samples++]=next.cpu;
        }
        invalidate();
    }

    private void text(Canvas c,String s,float x,float y,float size,int color,Paint.Align align) {
        p.setColor(color); p.setTextSize(size); p.setTextAlign(align);
        c.drawText(s,x,y-(p.ascent()+p.descent())/2,p);
    }

    @Override protected void onDraw(Canvas c) {
        Palette colors=owner.colors;
        if(data==null || getWidth()<=0) return;
        float u=getWidth()/285f,h=getHeight()/u;
        float mid=142.5f;
        c.save(); c.scale(u,u);
        float cy=h*.272f,r=Math.min(90,h*.166f);
        text(c,"内存概览",24,33,21,colors.ink,Paint.Align.LEFT);
        text(c,"MiB",261,33,16,colors.muted,Paint.Align.RIGHT);
        float used=data.total<=0?-1:Math.max(0,1f-data.available/(float)data.total);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(16); p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(colors.control);
        rect.set(mid-r,cy-r,mid+r,cy+r);
        c.drawArc(rect,135,270,false,p);
        p.setColor(used>.9f?colors.warning:colors.accent);
        if(used>0) c.drawArc(rect,135,270*used,false,p);
        p.setStyle(Paint.Style.FILL);
        text(c,used<0?"—":Math.round(100*used)+"%",mid,cy-7,42,colors.ink,Paint.Align.CENTER);
        text(c,"已使用",mid,cy+32,17,colors.muted,Paint.Align.CENTER);
        text(c,"系统可用",24,h*.465f,18,colors.muted,Paint.Align.LEFT);
        text(c,mib(data.available),261,h*.465f,22,colors.accent,Paint.Align.RIGHT);
        text(c,"内存总量",24,h*.535f,18,colors.muted,Paint.Align.LEFT);
        text(c,mib(data.total),261,h*.535f,21,colors.ink,Paint.Align.RIGHT);
        p.setStrokeWidth(1); p.setColor(colors.line); c.drawLine(23,h*.603f,262,h*.603f,p);
        text(c,"CPU 总占用",24,h*.68f,20,colors.ink,Paint.Align.LEFT);
        text(c,cpu(data.cpu),261,h*.68f,23,colors.graph,Paint.Align.RIGHT);
        float top=h*.755f,base=h-.066f*h;
        for(int i=0;i<3;i++) {
            float y=top+(base-top)*i/2;
            p.setColor(colors.line); c.drawLine(24,y,261,y,p);
        }
        if(samples>0) {
            float ceiling=10;
            for(int i=0;i<samples;i++)ceiling=Math.max(ceiling,10f*(float)Math.ceil(history[i]/10f));
            float step=237f/Math.max(5,samples-1), last=0;
            graph.reset();
            for(int i=0;i<samples;i++) {
                float x=261-(samples-1-i)*step;
                last=base-(base-top)*history[i]/ceiling;
                if(i==0)graph.moveTo(x,last);else graph.lineTo(x,last);
            }
            p.setColor(colors.graph); p.setStrokeWidth(3); p.setStyle(Paint.Style.STROKE);
            p.setStrokeJoin(Paint.Join.ROUND); c.drawPath(graph,p);
            p.setStyle(Paint.Style.FILL); c.drawCircle(261,last,5,p);
            graph.lineTo(261,base);graph.lineTo(261-(samples-1)*step,base);graph.close();
            p.setColor(0x304084ff);c.drawPath(graph,p);
            text(c,"最近 "+samples+" 次采样",24,h*.966f,13,colors.muted,Paint.Align.LEFT);
            text(c,"0 – "+(int)ceiling+"%",261,h*.966f,13,colors.muted,Paint.Align.RIGHT);
        } else text(c,"等待第二次采样",mid,(base+top)*.5f,16,colors.muted,Paint.Align.CENTER);
        c.restore();
    }
}
