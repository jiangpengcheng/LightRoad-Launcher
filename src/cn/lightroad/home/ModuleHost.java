package cn.lightroad.home;

import android.animation.*;
import android.app.Activity;
import android.app.LocalActivityManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Point;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

/**
 * The rail stays in Dashboard. Only the content to its right moves.
 * KitKat's embedded-activity API preserves the original player and monitor
 * lifecycle without starting another task, window preview, or a second rail.
 */
@SuppressWarnings("deprecation")
final class ModuleHost extends FrameLayout {
    static final String MUSIC="cn.lightroad.home.MUSIC";
    static final String SETTINGS="cn.lightroad.home.SETTINGS";
    private final Home home;
    private final int slop;
    private Screen current,outgoing;
    private ObjectAnimator motion;
    private boolean leaving,drag,ignore;
    private float originX,originY;
    private long started;

    ModuleHost(Home home) {
        super(home);
        this.home=home;
        slop=ViewConfiguration.get(home).getScaledTouchSlop();
        setClickable(true);
        setVisibility(INVISIBLE);
        setSaveFromParentEnabled(false);
    }
    static int width(Point screen){return (int)(106*Math.min(screen.x/1200f,screen.y/640f));}
    @Override protected void onMeasure(int w,int h) {
        int side=width(new Point(MeasureSpec.getSize(w),MeasureSpec.getSize(h)));
        super.onMeasure(MeasureSpec.makeMeasureSpec(Math.max(0,MeasureSpec.getSize(w)-side),
                MeasureSpec.EXACTLY),h);
    }

    private final class Screen {
        final String key;
        final View view;
        final LocalActivityManager child;
        boolean running;
        Screen(String key) {
            this.key=key;
            if(SETTINGS.equals(key)){
                child=null;
                view=new SettingsPage(home);
            }else{
                child=new LocalActivityManager(home,true);
                child.dispatchCreate(null);
                Window w=child.startActivity(key,new Intent().setClassName(home,key));
                if(w==null)throw new ActivityNotFoundException(key);
                view=w.getDecorView();
            }
        }
        void resume() {
            if(child!=null && !running){child.dispatchResume();running=true;}
        }
        void pause(){
            if(child!=null && running){child.dispatchPause(false);running=false;}
        }
        void dispose(){
            pause();
            removeView(view);
            if(child!=null){child.dispatchStop();child.dispatchDestroy(true);}
        }
    }
    boolean active(){ return current!=null; }
    boolean coversBoard(){ return active() && !drag && motion==null && current.view.getTranslationX()==0; }
    String page(){return current==null?null:current.key;}
    void refresh(){
        if(current==null)return;
        if(current.view instanceof SettingsPage)((SettingsPage)current.view).refresh();
        Activity child=current.child==null?null:current.child.getCurrentActivity();
        if(child instanceof ManagerPage)((ManagerPage)child).refreshTheme();
        else if(child!=null && Catalog.MUSIC.equals(current.key))
            io.github.yuntumusic.qq.MusicAccount.refreshTheme(child);
    }
    void musicSettings(){
        show(SETTINGS);
        if(current!=null && current.view instanceof SettingsPage)((SettingsPage)current.view).selectMusic();
    }
    void resume(){
        if(current!=null)current.resume();
        refresh();
    }
    void pause(){
        settle();
        if(current!=null)current.pause();
    }
    void stop(){if(current!=null && current.child!=null)current.child.dispatchStop();}
    void destroy(){
        settle();
        if(current!=null){current.dispose();current=null;}
    }
    boolean owns(Activity a){
        return current!=null && current.child!=null && current.child.getCurrentActivity()==a;
    }
    void back(){
        if(current==null || leaving)return;
        Activity a=current.child==null?null:current.child.getCurrentActivity();
        if(a==null)close();else a.onBackPressed();
    }
    private void keyboard(){
        if(current==null || !current.view.hasFocus())return;
        InputMethodManager input=(InputMethodManager)home.getSystemService(Context.INPUT_METHOD_SERVICE);
        if(input!=null)input.hideSoftInputFromWindow(getWindowToken(),0);
        current.view.clearFocus();
    }

    void show(String key){
        if(!SETTINGS.equals(key) && !Catalog.MANAGER.equals(key) && !Catalog.MUSIC.equals(key))return;
        settle();
        if(key.equals(page())){refresh();return;}
        Screen next;
        try { next=new Screen(key); }
        catch(RuntimeException failure){
            android.util.Log.e("LightRoad","Cannot open page "+key,failure);
            home.toast("暂时无法打开此页面");
            return;
        }
        home.board.closeFavorites();
        home.board.cancelMove();
        home.board.settle();
        home.map.hide();
        keyboard();
        outgoing=current;
        if(outgoing!=null)outgoing.pause();
        current=next;
        setVisibility(VISIBLE);
        next.view.setTranslationX(getWidth());
        addView(next.view,new LayoutParams(-1,-1));
        if(home.resumed)next.resume();
        animatePage(false);
    }

    private void prepareReturn() {
        keyboard();
        home.board.prepareHome();
    }
    void close(){
        if(current==null || leaving)return;
        settle();
        prepareReturn();
        animatePage(true);
    }
    private void settle(){
        if(motion!=null)motion.end();
        if(current!=null)current.view.setTranslationX(0);
        drag=false;
    }
    private void animatePage(boolean exit) {
        leaving=exit;
        View v=current.view;
        float end=exit?getWidth():0;
        int full=exit?230:285;
        motion=ObjectAnimator.ofFloat(v,"translationX",v.getTranslationX(),end);
        motion.setDuration(Math.max(100,Math.round(full*Math.abs(end-v.getTranslationX())/Math.max(1,getWidth()))));
        motion.setInterpolator(new DecelerateInterpolator(1.45f));
        motion.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                if(motion!=a)return;
                motion=null;leaving=false;
                if(outgoing!=null){outgoing.dispose();outgoing=null;}
                if(exit){
                    Screen old=current;
                    current=null;
                    setVisibility(INVISIBLE);
                    old.dispose();
                    home.board.restoringMap();
                    home.map.request();
                }
                home.board.invalidate();
            }
        });
        home.board.invalidate();
        motion.start();
    }
    // A horizontal seek, selection or scroll must stay with its original view.
    private boolean reserved(View v,float x,float y){
        if(v instanceof AbsSeekBar || v instanceof EditText || v instanceof HorizontalScrollView)return true;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=group.getChildCount()-1;i>=0;i--){
                View cell=group.getChildAt(i);
                if(cell.getVisibility()!=VISIBLE)continue;
                float l=x+group.getScrollX()-cell.getX(),t=y+group.getScrollY()-cell.getY();
                if(l>=0 && t>=0 && l<cell.getWidth() && t<cell.getHeight() && reserved(cell,l,t))return true;
            }
        }
        return false;
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
        if(motion!=null || current==null){ignore=true;return true;}
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                originX=e.getX();originY=e.getY();started=e.getEventTime();
                ignore=reserved(current.view,originX,originY);
                drag=false;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:ignore=true;break;
            case MotionEvent.ACTION_MOVE:
                if(!ignore && startDrag(e))return true;
                break;
        }
        return false;
    }
    private boolean startDrag(MotionEvent e) {
        float dx=e.getX()-originX,dy=Math.abs(e.getY()-originY);
        if(dx>slop && dx>1.5f*dy){
            drag=true;
            prepareReturn();
            current.view.setTranslationX(Math.max(0,dx-slop));
            return true;
        }
        if(dy>slop || dx< -slop)ignore=true;
        return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(current==null || ignore || motion!=null)return true;
        int action=e.getActionMasked();
        float dx=e.getX()-originX;
        if(action==MotionEvent.ACTION_MOVE && !drag)startDrag(e);
        if(!drag)return true;
        if(action==MotionEvent.ACTION_MOVE){
            current.view.setTranslationX(Math.max(0,dx-slop));
        }else if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL ||
                 action==MotionEvent.ACTION_POINTER_DOWN){
            drag=false;
            boolean far=dx>getWidth()*.17f;
            boolean flick=dx>getWidth()*.072f && e.getEventTime()-started<340;
            animatePage(action==MotionEvent.ACTION_UP && (far || flick));
        }
        return true;
    }
}
