package cn.lightroad.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** Runs in the launcher on a test AVD. Injects in-memory results, never requests a provider or route. */
public final class FavoritesCheck extends Instrumentation {
    private Home home;
    private Dashboard board;
    private boolean captureFrame;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        captureFrame=args!=null && "true".equals(args.getString("frame"));
        start();
    }

    private static Object field(Object obj,String name) throws Exception {
        Field f=obj.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(obj);
    }

    private static void check(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }

    private void ui(Callable<Void> op) throws Exception {
        FutureTask<Void> task=new FutureTask<>(op);
        runOnMainSync(task);
        task.get();
        waitForIdleSync();
    }

    private List<Favorites.Place> fixture() throws Exception {
        Constructor<Favorites.Place> create=Favorites.Place.class.getDeclaredConstructor(Cursor.class);
        create.setAccessible(true);
        List<Favorites.Place> items=new ArrayList<>();
        String[] names={"测试展馆","模拟停车场","测试广场","模拟充电站","测试公园","测试书店","模拟运动场"};
        MatrixCursor rows=new MatrixCursor(new String[]{"name","address","longitude","latitude",
                "poiid","navilongitude","navilatitude","poitype"});
        try {
            for(int i=0;i<names.length;i++) {
                rows.addRow(new Object[]{names[i],i==2?"":"模拟地点 · 测试 "+(i+1),
                        1.0,2.0,"fixture"+i,0.0,0.0,0});
            }
            while(rows.moveToNext())items.add(create.newInstance(rows));
        } finally {
            rows.close();
        }
        return items;
    }

    // Drawing updates the launcher's real touch targets, independent of screen size or DPI.
    private RectF[] draw() throws Exception {
        Bitmap bitmap=Bitmap.createBitmap(board.getWidth(),board.getHeight(),Bitmap.Config.RGB_565);
        try {
            board.draw(new Canvas(bitmap));
        } finally {
            bitmap.recycle();
        }
        return (RectF[])field(board,"hits");
    }

    private void page(int page,int count) throws Exception {
        check(board.showingFavorites && (Integer)field(board,"favPage")==page,"Wrong page");
        RectF[] hits=draw();
        int row=(Integer)field(board,"ROW");
        for(int i=0;i<5;i++)check(hits[row+i].isEmpty()==(i>=count),"Wrong row count");
        check(hits[(Integer)field(board,"FAV_PREV")].isEmpty()==(page==0),"Previous page button");
        check(hits[(Integer)field(board,"FAV_NEXT")].isEmpty()==(page==1),"Next page button");
    }

    private void tap(String button) throws Exception {
        RectF rect=draw()[(Integer)field(board,button)];
        check(!rect.isEmpty(),"Missing "+button);
        float scale=(Float)field(board,"u");
        long now=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
            MotionEvent event=MotionEvent.obtain(now,now,action,rect.centerX()*scale,rect.centerY()*scale,0);
            try { board.dispatchTouchEvent(event); } finally { event.recycle(); }
        }
    }

    private void frame(String name) {
        if(!captureFrame)return;
        SystemClock.sleep(350);
        Bundle progress=new Bundle();
        progress.putString("stage",name);
        sendStatus(1,progress);
        SystemClock.sleep(5000);
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        int status=Activity.RESULT_CANCELED;
        try {
            home=(Home)startActivitySync(new Intent(getTargetContext(),Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            ui(()->{
                board=home.board;
                check(home.resumed && board.page==0 && !board.expanded,"Use an idle launcher");
                board.showingFavorites=true;
                home.favoriteResult(fixture(),null);
                page(0,5);
                return null;
            });
            frame("FAVORITES_FRAME");
            ui(()->{
                tap("FAV_NEXT");
                page(1,2);
                tap("FAV_PREV");
                page(0,5);
                tap("ROW");
                AlertDialog dialog=(AlertDialog)field(home,"dialog");
                check(dialog!=null && dialog.isShowing(),"Missing navigation confirmation");
                return null;
            });
            frame("FAVORITES_CONFIRM");
            ui(()->{
                AlertDialog dialog=(AlertDialog)field(home,"dialog");
                dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
                return null;
            });
            ui(()->{
                check(!((AlertDialog)field(home,"dialog")).isShowing(),"Cancel did not dismiss dialog");
                page(0,5);
                tap("FAV_CLOSE");
                check(!board.showingFavorites && field(board,"saved")==null,"Favorites not released");
                home.favoriteResult(fixture(),null);
                check(field(board,"saved")==null,"Late result displayed after close");
                return null;
            });
            result.putString("test","PASS favorites, paging, confirmation, cancel, close, late result");
            status=Activity.RESULT_OK;
        } catch(Throwable failure) {
            result.putString("test",android.util.Log.getStackTraceString(failure));
        } finally {
            finish(status,result);
        }
    }
}
