package cn.lightroad.fixture;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public final class Commands extends BroadcastReceiver {
    static final String TAG="FloatFixture";

    @Override public void onReceive(Context context,Intent intent){
        if(!context.getPackageName().equals(intent.getPackage()))return;
        Intent service=new Intent(context,TestWindow.class);
        if("com.autonavi.plus.closemap".equals(intent.getAction())){
            Log.i(TAG,"closemap");
            context.stopService(service);
        }else if("com.autonavi.plus.showmap".equals(intent.getAction())){
            int x=intent.getIntExtra("x",-1), y=intent.getIntExtra("y",-1);
            int right=intent.getIntExtra("w",-1), bottom=intent.getIntExtra("h",-1);
            Log.i(TAG,"showmap x="+x+" y="+y+" w="+right+" h="+bottom);
            if(x<0 || y<0 || right<=x || bottom<=y || right>4096 || bottom>4096){
                Log.w(TAG,"invalid bounds");
                return;
            }
            context.startService(service.putExtra("x",x).putExtra("y",y)
                    .putExtra("width",right-x).putExtra("height",bottom-y));
        }
    }
}
