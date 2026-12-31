package cn.lightroad.home;

import android.graphics.*;
import android.view.*;
import android.animation.ValueAnimator;
import android.view.animation.DecelerateInterpolator;
import java.util.List;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.text.SimpleDateFormat;

/** One canvas for the landscape UI. The external map owns its own surface. */
final class Dashboard extends View {
    private final Home home;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final RectF rect=new RectF();
    private final CardLyrics cardLyrics=new CardLyrics();
    private final Matrix coverTransform=new Matrix();
    private Bitmap cover;
    private BitmapShader coverShader;
    private static final int FAV_CLOSE=15, FAV_RETRY=16, FAV_PREV=17, FAV_NEXT=18, ROW=19, PER_PAGE=5;
    private final RectF[] hits=new RectF[ROW+PER_PAGE];
    private final int[] location=new int[2];
    private static final int WHITE=0xfff8fbff, BLUE=0xff508aff;
    private int ink=WHITE,muted=0xffbdcde1;
    private boolean light,wall;
    private static final int END=25,EDIT=26,SEEK=27,SHOW_DISABLED=28;
    private final RectF finish=new RectF(),track=new RectF();
    private Catalog.App moving,held;
    private boolean sorting;
    private float fingerX,fingerY;
    private int drop=-1,edge,origin;
    private final Runnable turnPage=this::turnDuringDrag;
    private void turnDuringDrag(){
        int next=page+edge;
        if(!sorting || next<1 || next>pageCount())return;
        page=next;
        drop=target(fingerX,fingerY);
        invalidate();
        if(page+edge>=1 && page+edge<=pageCount())postDelayed(turnPage,800);
    }
    private String seeking;
    private int scrub;
    private long mapGraceUntil;
    private final Dock dock=new Dock();
    private static final int FULL=7, PLACE=12, GRID=100;
    private static final String[] PLACES={"家","公司","收藏"};
    private static final int[] ACCENTS={0xff69e7c7,0xff87beff,0xffffce71};
    private static final int[] DAY_ACCENTS={0xff047964,0xff185ac2,0xffb46b04};
    private static final int COLS=5, ROWS=3, CAPACITY=COLS*ROWS;
    private final SimpleDateFormat clock=new SimpleDateFormat("HH:mm",Locale.CHINA);
    private final SimpleDateFormat date=new SimpleDateFormat("M月d日   EEEE",Locale.CHINA);
    private String time="", day="";
    private float w,h,u=1, right,musicTop,mapEnd,navLeft,navEnd,navBottom;
    private boolean three;
    private static final float MAP_START=106, CARD_RADIUS=26, SIGNAL_WIDTH=120;
    private final Rect mapFrame=new Rect();
    private Shader places, player, emerald, backdrop;
    private int down=-1;
    private boolean playing,drag,cancelled;
    private float startX,startY,offset;
    private ValueAnimator slide;
    private int previousPage;
    int page;
    boolean expanded;
    boolean showingFavorites;
    private List<Favorites.Place> saved;
    private int favPage;
    private String favStatus;

    Dashboard(Home owner) {
        super(owner);
        home=owner;
        for(int i=0;i<hits.length;i++)hits[i]=new RectF();
        setOnLongClickListener(v -> {
            if(down<0 || (down>2 && down!=4 && down!=9 && down<GRID))return false;
            int pressed=down;
            down=-1;
            cancelled=true;
            invalidate();
            if(pressed>=GRID) {
                int index=pressed-GRID;
                if(!cancelMove() && index<home.catalog.grid().size()){
                    Catalog.App app=home.catalog.grid().get(index);
                    if(!app.disabled()){
                        held=app;
                        origin=page;
                    }
                    home.organize(app,startX,startY);
                }
            }
            else if(pressed==9 && home.music.paired())home.bridgeHelp();
            else if(pressed==9)home.local.configure();
            else if(pressed==4 && home.pages.active())home.pages.close(0);
            else if(pressed==4 && page==0)toggleMap();
            else home.dockSettings();
            return true;
        });
    }

    @Override protected void onSizeChanged(int width,int height,int oldW,int oldH) {
        if(width<=0 || height<=0)return;
        u=Math.min(width/1200f,height/640f);
        w=width/u;
        h=height/u;
        layoutCards();
        home.map.onExpandedSizeChanged(width-(int)(MAP_START*u),height);
    }
    // Canvas units are normalized to at least 1200 x 640. Even on wide screens the
    // left window must stay narrower than its height to select AMap's portrait UI.
    void layoutCards(){
        if(w<=0 || h<=0)return;
        three=home.prefs.getBoolean(AmapLink.THREE_PREF,true);
        if(three){
            float available=w-MAP_START-20-32;
            float mapWidth=Math.min(available*.41f,(h-40)*.88f);
            mapEnd=MAP_START+mapWidth;
            navLeft=mapEnd+16;
            navEnd=navLeft+(available-mapWidth)*.5f;
            right=navEnd+16;
            navBottom=h-20;
            musicTop=20;
        }else{
            right=w-Math.min(425,w*.32f);
            navBottom=h*.35f;
            mapEnd=right-16;
            navLeft=right;
            navEnd=w-20;
            musicTop=navBottom+16;
        }
        settle();
        for(RectF hit:hits)hit.setEmpty();
        finish.setEmpty();track.setEmpty();
        colors();
    }
    private void colors(){
        light=Home.light(home.prefs);
        ink=light?0xff132745:WHITE;
        muted=light?0xff425d7e:0xffbdcde1;
        places=new LinearGradient(navLeft,20,navEnd,navBottom,light?0xfff7fcff:0xff244675,light?0xffcfe4ff:0xff132844,Shader.TileMode.CLAMP);
        player=new LinearGradient(right,musicTop,w,h,light?0xfffff7fc:0xff473655,light?0xffdfebff:0xff19263e,Shader.TileMode.CLAMP);
        emerald=new LinearGradient(navLeft,20,navEnd,navBottom,0xff087763,0xff103846,Shader.TileMode.CLAMP);
        backdrop=new LinearGradient(MAP_START,20,mapEnd,h,light?0xfff7fbff:0xff1f3c60,light?0xffd8e8ff:0xff101f34,Shader.TileMode.CLAMP);
        backgroundChanged();
    }
    boolean isLight(){return light;}

    void backgroundChanged(){
        invalidate();
        home.corners.refresh();
    }

    boolean drawBackdrop(Canvas c){
        c.drawColor(light?0xffe8eff9:0xff0b1322);
        return home.wallpaper.draw(c,getWidth(),getHeight(),light);
    }

    float cardRadiusPx(){return u*CARD_RADIUS;}

    // Align the waiting panel and the external window on the same physical pixels.
    private void computeMapFrame(Rect out){
        int left=(int)(MAP_START*u), top=expanded?0:(int)(20*u);
        out.set(left,top,expanded?getWidth():left+(int)((mapEnd-MAP_START)*u),
                expanded?getHeight():top+(int)((h-40)*u));
    }

    boolean mapBounds(Rect out) {
        if(page!=0 || home.pages.active() || !isShown() || getWidth()<=0 || getHeight()<=0)return false;
        computeMapFrame(out);
        getLocationOnScreen(location);
        out.offset(location[0],location[1]);
        return !out.isEmpty() && out.left>=0 && out.top>=0;
    }

    void toggleMap() {
        if(page!=0)return;
        home.map.dismissInput();
        closeFavorites();
        expanded=!expanded;
        invalidate();
        home.map.request();
    }

    void catalogChanged() {
        cancelMove();
        settle();
        if(page!=0)page=Math.min(page,pageCount());
        invalidate();
    }
    void move(Catalog.App app){moving=app;invalidate();}
    boolean cancelMove(){
        if(!home.dismissMenu() && moving==null && held==null)return false;
        if(sorting)page=origin;
        moving=null;
        endHold();
        return true;
    }
    private void endHold(){
        removeCallbacks(turnPage);
        held=null;sorting=false;edge=0;drop=-1;
        invalidate();
    }

    private int target(float x,float y){
        int index=gridIndex(x,y);
        int count=home.catalog.launchableCount();
        if(index>=count && home.catalog.grid().size()>count)return -1;
        return Math.min(index,count-1);
    }

    private void toggleDisabled(){
        boolean show=!home.catalog.showDisabled();
        home.prefs.edit().putBoolean(Catalog.SHOW_DISABLED,show).apply();
        home.catalog.reloadList();
        catalogChanged();
        if(show){
            int first=home.catalog.launchableCount();
            if(first<home.catalog.grid().size())navigate(first/CAPACITY+1);
            else home.toast("没有已停用的应用");
        }
    }

    // The long press opens a menu immediately. Keep the original pointer on this
    // view until release, so it can turn into a drag without a second gesture.
    private boolean hold(MotionEvent event){
        int action=event.getActionMasked();
        super.onTouchEvent(event);
        if(action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_POINTER_DOWN){
            cancelMove();
            return true;
        }
        fingerX=event.getX()/u;fingerY=event.getY()/u;
        if(!sorting && (Math.abs(event.getX()-startX)>20*u || Math.abs(event.getY()-startY)>20*u)){
            home.dismissMenu();
            sorting=true;
        }
        if(sorting){
            drop=target(fingerX,fingerY);
            int dir=0;
            if(fingerY>=97 && fingerY<h-58 && fingerX>=MAP_START){
                if(fingerX<MAP_START+58)dir=-1;
                else if(fingerX>w-58)dir=1;
            }
            if(edge!=dir){
                removeCallbacks(turnPage);
                edge=dir;
                if(edge!=0 && page+edge>=1 && page+edge<=pageCount())postDelayed(turnPage,520);
            }
            invalidate();
        }
        if(action==MotionEvent.ACTION_UP){
            if(sorting){
                if(drop>=0)home.catalog.move(held,drop);
                else page=origin;
            }
            endHold();
        }
        return true;
    }

    void settle() {
        if(slide!=null)slide.cancel();
        slide=null;offset=0;previousPage=page;
        seeking=null;down=-1;cancelLongPress();
    }

    private int pageCount() {
        return Math.max(1,(home.catalog.grid().size()+CAPACITY-1)/CAPACITY);
    }

    // Pick the surface revealed by the outgoing module without starting a second animation.
    void behind(int dest){
        settle();
        page=dest;
        invalidate();
    }

    void navigate(int dest) {
        dest=Math.max(0,dest);
        if(dest>0)dest=Math.min(pageCount(),dest);
        if(page==dest)return;
        closeFavorites();
        settle();
        int from=page;
        page=dest;
        if(dest==0) {
            cancelMove();
            home.map.request();
        } else {
            home.map.hide();
            // Only two grids are painted during a short transition, without page bitmaps.
            previousPage=from;
            float start=from==0?80:(dest>from?w-MAP_START:MAP_START-w);
            slide=ValueAnimator.ofFloat(start,0);
            slide.setDuration(175);
            slide.setInterpolator(new DecelerateInterpolator());
            slide.addUpdateListener(a->{offset=(Float)a.getAnimatedValue();invalidate();});
            slide.start();
        }
        invalidate();
    }

    void refreshClock() {
        if(w>0 && light!=Home.light(home.prefs))colors();
        Date now=new Date();
        TimeZone zone=TimeZone.getDefault();
        clock.setTimeZone(zone);
        date.setTimeZone(zone);
        time=clock.format(now);
        day=date.format(now);
        if(page!=0)invalidate();
        redrawTop();
        refreshPlayer();
    }
    void redrawTop() {
        if(home.pages.coversBoard())return;
        if(showingFavorites && home.map.visible()!=null)closeFavorites();
        if(page==0 && !expanded)invalidate((int)(navLeft*u),0,(int)(navEnd*u)+1,(int)(navBottom*u)+1);
    }
    void refreshPlayer() {
        playing=home.playing();
        if(home.pages.coversBoard())return;
        if(page==0 && !expanded && (!showingFavorites || three))
            invalidate((int)(right*u),(int)(musicTop*u),getWidth(),getHeight());
    }

    private void box(Canvas c,float l,float t,float x,float y,float rad,int color) {
        rect.set(l,t,x,y);p.setColor(color);c.drawRoundRect(rect,rad,rad,p);
    }
    private void panel(Canvas c,float l,float t,float x,float y, Shader shader) {
        p.setShader(shader);
        box(c,l,t,x,y,CARD_RADIUS,wall && shader!=emerald?(light?0xdfffffff:0xbaffffff):WHITE);
        p.setShader(null);
    }
    private void dot(Canvas c,float x,float y,float radius,int color) {
        p.setColor(color);c.drawCircle(x,y,radius,p);
    }
    private void text(Canvas c,String s,float x,float y,float size,int color,boolean left) {
        p.setTextSize(size);p.setColor(color);
        p.setTextAlign(left?Paint.Align.LEFT:Paint.Align.CENTER);
        c.drawText(s,x,y-(p.ascent()+p.descent())/2,p);
    }
    private void fit(Canvas c,String s,float x,float y,float size,float limit,int color) {
        p.setTextSize(size);
        if(p.measureText(s)>limit) {
            int cut=p.breakText(s,true,limit-p.measureText("…"),null);
            if(cut>0 && Character.isHighSurrogate(s.charAt(cut-1)))cut--;
            s=s.substring(0,cut)+"…";
        }
        text(c,s,x,y,size,color,true);
    }
    private void shape(Canvas c,int color,float... xy) {
        path.reset();path.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);
        path.close();p.setColor(color);c.drawPath(path,p);
    }
    // Keep instructions and their touch targets out of the slide while AMap reattaches.
    void restoringMap(){
        if(page!=0 || !home.map.installed || home.map.denied)return;
        mapGraceUntil=android.os.SystemClock.uptimeMillis()+1100;
        postInvalidateDelayed(1120);
    }

    // When the other process paints the overlay this panel is completely covered.
    // There is no showmap acknowledgement. Never claim that a request means success.
    private void waiting(Canvas c) {
        float end=expanded?w:mapEnd;
        computeMapFrame(mapFrame);
        panel(c,mapFrame.left/u,mapFrame.top/u,mapFrame.right/u,mapFrame.bottom/u,backdrop);
        float x=(MAP_START+end)*.5f,y=h*.5f;
        boolean reattaching=home.map.installed && !home.map.denied &&
            (home.pages.active() || android.os.SystemClock.uptimeMillis()<mapGraceUntil);
        c.save();c.translate(x,reattaching?y:y-112);
        dot(c,0,0,83,0x174981ff);dot(c,0,0,63,0x304981ff);
        dot(c,0,0,45,BLUE);shape(c,WHITE,0,-29,23,23,0,13,-23,23);
        c.restore();
        if(reattaching){
            hits[5].setEmpty();hits[6].setEmpty();
            return;
        }
        boolean available=home.map.installed;
        String title=!available?"未找到高德车机版":home.map.denied?"浮窗请求被拒绝":"导航地图浮窗";
        text(c,title,x,y+5,34,ink,false);
        centeredFit(c,!available?"请安装支持浮窗的高德版本，或选择已安装的应用":
            "打开导航，等地图加载后按 HOME 返回桌面",x,y+59,20,end-MAP_START-24,muted);
        hits[5].set(x-201,y+118,x+13,y+188);
        hits[6].set(x+29,y+118,x+201,y+188);
        box(c,x-201,y+118,x+13,y+188,20,down==5?0xff78afff:0xff3575f5);
        box(c,x+29,y+118,x+201,y+188,20,down==6?BLUE:0xff314b6c);
        text(c,available?"打开导航":"选择应用",x-94,y+153,23,WHITE,false);
        text(c,"重新连接",x+115,y+153,23,WHITE,false);
    }

    private void placeIcon(Canvas c,int i,float x,float y,int color) {
        c.save();c.translate(x,y);
        if(i==0){
            shape(c,color,-21,-1,0,-19,21,-1,17,-1,17,17,5,17,5,3,-5,3,-5,17,-17,17,-17,-1);
        }else if(i==1){
            box(c,-16,-18,6,18,3,color);
            box(c,9,-6,18,18,2,color);
            for(int j=0;j<6;j++){
                int a=-12+9*(j%2),b=-13+9*(j/2);
                box(c,a,b,a+5,b+5,1,light?WHITE:0xff274369);
            }
        }else{
            shape(c,color,0,-21,6,-8,21,-6,10,4,13,19,0,12,-13,19,-10,4,-21,-6,-6,-8);
        }
        c.restore();
    }

    private void destinations(Canvas c) {
        float end=navEnd,cell=(end-navLeft-20)/3,top=84,cy=top+(navBottom-top-12)*.36f;
        panel(c,navLeft,20,end,navBottom,places);
        String street=home.map.cruiseRoad();
        if(three){
            float mid=(navLeft+end)*.5f,height=h-40;
            float line=20+height*.395f;
            text(c,time,mid,20+height*(street==null?.151f:.116f),66,ink,false);
            text(c,day,mid,20+height*(street==null?.275f:.235f),22,muted,false);
            if(street!=null)centeredFit(c,street,mid,20+height*.321f,21,end-navLeft-42,ink);
            box(c,navLeft+28,line,end-28,line+1,0,light?0x29083566:0x32ffffff);
            float row=(navBottom-line-14)/3;
            for(int i=0;i<3;i++){
                int id=PLACE+i;
                float y=line+row*(i+.5f);
                hits[id].set(navLeft+8,y-row/2,end-8,y+row/2);
                if(down==id)box(c,navLeft+12,y-row*.42f,end-12,y+row*.42f,18,0x435faaff);
                placeIcon(c,i,navLeft+58,y,(light?DAY_ACCENTS:ACCENTS)[i]);
                text(c,PLACES[i],navLeft+106,y,26,ink,true);
                shape(c,muted,end-51,y-10,end-47,y-10,end-37,y,end-47,y+10,end-51,y+10,end-42,y);
            }
            return;
        }
        text(c,time,right+24,54,32,ink,true);
        String detail=street!=null?street:day;
        p.setTextSize(18);
        float space=end-right-160;
        fit(c,detail,end-24-Math.min(space,p.measureText(detail)),54,18,space,muted);
        for(int i=0;i<3;i++){
            float left=right+10+i*cell,x=left+cell/2;
            int id=PLACE+i,color=(light?DAY_ACCENTS:ACCENTS)[i];
            hits[id].set(left,top,left+cell,navBottom-10);
            if(down==id)dot(c,x,cy,34,0x435faaff);
            placeIcon(c,i,x,cy,color);
            text(c,PLACES[i],x,top+(navBottom-top-12)*.76f,22,ink,false);
        }
    }

    // Reuse the destinations area, leaving both AMap and the third column available.
    void openFavorites() {
        if(page!=0 || expanded || home.map.visible()!=null)return;
        showingFavorites=true;favPage=0;saved=null;favStatus="正在读取高德收藏…";
        invalidate();
        home.favorites.load();
    }
    boolean closeFavorites() {
        if(!showingFavorites)return false;
        showingFavorites=false;favPage=0;saved=null;favStatus=null;
        home.favorites.cancel();
        invalidate();
        return true;
    }
    void favoriteResult(List<Favorites.Place> items,String error) {
        if(!showingFavorites)return;
        favPage=0;saved=items;
        favStatus=error==null?"高德中暂无收藏地点":error;
        invalidate();
    }
    private void favButton(Canvas c,int id,String label,float x,float y,float width) {
        hits[id].set(x-width/2,y-32,x+width/2,y+32);
        box(c,x-width/2,y-26,x+width/2,y+26,15,down==id?BLUE:light?0x18003488:0x24ffffff);
        text(c,label,x,y,20,ink,false);
    }
    private void favorites(Canvas c) {
        float right=navLeft,end=navEnd,mid=(right+end)/2,width=end-right;
        panel(c,right,20,end,h-20,places);
        for(int i=FAV_CLOSE;i<hits.length;i++)hits[i].setEmpty();
        text(c,"高德收藏",right+23,69,28,ink,true);
        favButton(c,FAV_CLOSE,"返回",end-65,69,92);
        if(saved==null || saved.isEmpty()){
            c.save();c.translate(mid,h*.41f);
            shape(c,ACCENTS[2],0,-31,10,-12,31,-9,16,7,20,28,0,18,-20,28,-16,7,-31,-9,-10,-12);
            c.restore();
            centeredFit(c,favStatus,mid,h*.53f,20,width-26,muted);
            if(saved!=null)favButton(c,FAV_RETRY,"重新读取",mid,h*.66f,150);
            return;
        }
        float rowH=(h-210)/PER_PAGE;
        for(int j=0;j<PER_PAGE;j++){
            int ix=favPage*PER_PAGE+j;
            if(ix>=saved.size())break;
            Favorites.Place item=saved.get(ix);
            int id=ROW+j;
            float top=114+j*rowH,y=top+rowH/2;
            hits[id].set(right+10,top,end-10,top+rowH);
            box(c,right+13,top+3,end-13,top+rowH-3,15,down==id?0x666699ff:light?0x12003488:0x15ffffff);
            fit(c,item.name,right+27,y-(item.address.isEmpty()?0:13),22,width-78,ink);
            if(!item.address.isEmpty())fit(c,item.address,right+27,y+15,16,width-78,muted);
            text(c,"›",end-34,y-2,32,muted,false);
        }
        int pages=(saved.size()+PER_PAGE-1)/PER_PAGE;
        if(favPage>0)favButton(c,FAV_PREV,"上一页",right+72,h-70,111);
        if(favPage+1<pages)favButton(c,FAV_NEXT,"下一页",end-72,h-70,111);
        text(c,(favPage+1)+" / "+pages,mid,h-70,19,muted,false);
    }

    private void arrow(Canvas c,int icon) {
        c.save();
        if(icon==3 || icon==5 || icon==7 || icon==19)c.scale(-1,1);
        if(icon==2 || icon==3){
            path.reset();path.moveTo(20,34);path.lineTo(20,4);path.quadTo(20,-15,1,-15);path.lineTo(-12,-15);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(12);p.setColor(WHITE);c.drawPath(path,p);
            p.setStyle(Paint.Style.FILL);
            shape(c,WHITE,-37,-15,-9,-37,-9,7);
        }else if(icon==4 || icon==5){
            shape(c,WHITE,9,32,9,8,-13,-14,-24,-3,-31,-33,-1,-26,-5,-22,21,3,21,32);
        }else if(icon==6 || icon==7){
            shape(c,WHITE,17,32,17,-17,-11,11,-1,21,-33,29,-25,-3,-19,3,16,-32,29,-32,29,32);
        }else if(icon==8 || icon==19){
            path.reset();path.moveTo(22,33);path.lineTo(22,-9);path.cubicTo(22,-40,-19,-40,-19,-9);path.lineTo(-19,5);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(12);p.setColor(WHITE);c.drawPath(path,p);
            p.setStyle(Paint.Style.FILL);shape(c,WHITE,-19,33,-37,4,-1,4);
        }else if(icon==9 || icon==20){
            shape(c,WHITE,0,-35,23,-7,7,-7,7,33,-7,33,-7,-7,-23,-7);
        }else if(icon==11 || icon==12 || icon==17 || icon==18 || icon>=21){
            dot(c,0,0,29,WHITE);dot(c,0,0,18,0xff0d665c);
            box(c,-5,24,5,40,0,WHITE);
            for(int i=0;i<3;i++){c.rotate(90);box(c,-5,24,5,40,0,WHITE);}
        }else{
            dot(c,0,-8,23,WHITE);shape(c,WHITE,-19,5,19,5,0,33);dot(c,0,-8,10,0xff0d665c);
        }
        c.restore();
    }

    private void routeRow(Canvas c,float y,String label,String value){
        if(value.isEmpty())return;
        text(c,label,navLeft+23,y,18,0xffa4ded2,true);
        fit(c,value,navLeft+92,y,21,navEnd-navLeft-113,WHITE);
    }

    private void trafficLight(Canvas c,AmapLink.Signal signal,float x,float y){
        box(c,x,y-18,x+SIGNAL_WIDTH,y+18,12,0xff0a2230);
        // Lamp position also identifies the phase when the colours are hard to distinguish.
        float active=x+(signal.red?16:56);
        dot(c,x+(signal.red?56:16),y,7,0xff405765);
        dot(c,x+36,y,7,0xff405765);
        dot(c,active,y,10,signal.red?0x55ff524d:0x5531ed96);
        dot(c,active,y,8,signal.red?0xffff524d:0xff31ed96);
        text(c,String.valueOf(signal.seconds),x+91,y,25,signal.red?0xffff958b:0xff68ffb7,false);
    }

    private void routeColumn(Canvas c,Turn f){
        float x=navLeft+23,end=navEnd-23,width=end-x,mid=(x+end)*.5f,height=h-40;
        panel(c,navLeft,20,navEnd,h-20,emerald);
        text(c,time,x,68,27,WHITE,true);
        if(f.simulated)text(c,"模拟",x+95,68,18,0xffffdf9b,true);
        finish.set(navEnd-108,29,navEnd-6,107);
        box(c,navEnd-99,43,navEnd-16,93,15,down==END?0x70ff8c8c:0x28ffffff);
        text(c,"结束",navEnd-57,68,21,WHITE,false);

        float turn=20+height*.246f;
        c.save();c.translate(x+45,turn);c.scale(1.14f,1.14f);arrow(c,f.icon);c.restore();
        centeredFit(c,f.distance,x+105+(width-105)*.5f,turn-20,42,width-105,WHITE);
        centeredFit(c,f.action,x+105+(width-105)*.5f,turn+26,25,width-105,0xffbcffdf);
        centeredFit(c,f.road,mid,20+height*.386f,31,width,WHITE);
        if(!f.then.isEmpty())centeredFit(c,"随后 "+f.then,mid,20+height*.477f,20,width+10,0xffd0f6ee);

        AmapLink.Signal signal=home.map.signal();
        float line=20+height*.54f;
        box(c,x,line,end,line+1,0,0x38ffffff);
        boolean current=!f.currentRoad.isEmpty() && !f.road.startsWith("当前 · ");
        int rows=(current?1:0)+(f.destination.isEmpty()?0:1)+(signal==null?0:1);
        float step=height*.074f, y=20+height*.685f-(rows-1)*step/2;
        if(current){routeRow(c,y,"当前",f.currentRoad);y+=step;}
        if(!f.destination.isEmpty()){routeRow(c,y,"目的地",f.destination);y+=step;}
        if(signal!=null)trafficLight(c,signal,rows==1?mid-SIGNAL_WIDTH/2:x,y);
        float progressY=20+height*.825f;
        if(f.progress>=0){
            box(c,x,progressY-3,end,progressY+3,3,0x32ffffff);
            float pos=x+width*f.progress;
            box(c,x,progressY-3,pos,progressY+3,3,0xff70efc4);
            dot(c,pos,progressY,5,WHITE);
        }
        if(!f.eta.isEmpty()){
            float cell=(width+22)/3;
            routeMetric(c,x-11+cell*.5f,cell,f.leftDistance,"剩余里程");
            routeMetric(c,mid,cell,f.duration,"剩余时间");
            routeMetric(c,end+11-cell*.5f,cell,f.eta,"预计到达");
        }else centeredFit(c,f.remaining,mid,20+height*.91f,21,width,WHITE);
    }
    private void routeMetric(Canvas c,float x,float cell,String value,String label){
        if(value.isEmpty())return;
        centeredFit(c,value,x,20+(h-40)*.892f,23,cell-6,WHITE);
        text(c,label,x,20+(h-40)*.951f,16,0xffa4ded2,false);
    }

    private void directions(Canvas c,Turn f) {
        if(three){routeColumn(c,f);return;}
        float end=w-20,height=navBottom-20,x=right+23,y=20+height*.30f,width=end-right-46;
        panel(c,right,20,end,navBottom,emerald);
        c.save();c.translate(x+34,y);c.scale(.9f,.9f);arrow(c,f.icon);c.restore();
        finish.set(end-98,27,end-6,96);
        box(c,end-91,36,end-14,87,15,down==END?0x70ff8c8c:0x2effffff);
        text(c,"结束",end-52,61,21,WHITE,false);
        AmapLink.Signal signal=home.map.signal();
        centeredFit(c,f.distance,x+88+(width-165)*.5f,y-18,32,width-165,WHITE);
        fit(c,f.action+(f.simulated?" · 模拟":""),x+89,y+22,21,width-92,0xffb8f7e1);
        float roadY=20+height*.62f;
        fit(c,f.road,x,roadY,26,width-(signal==null?0:SIGNAL_WIDTH),WHITE);
        if(signal!=null)trafficLight(c,signal,end-15-SIGNAL_WIDTH,roadY);
        fit(c,f.remaining,x,20+height*.84f,19,width,0xffc4efea);
    }

    void coverChanged(Bitmap image) {
        if (cover==image) return;
        cover=image;
        coverShader=image==null?null:new BitmapShader(image,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
        invalidate();
    }

    private void artwork(Canvas c,float x,float y,float scale){
        if (coverShader!=null && !cover.isRecycled()) {
            float half=50*scale, radius=11*scale;
            float factor=2*half/Math.min(cover.getWidth(),cover.getHeight());
            coverTransform.setScale(factor,factor);
            coverTransform.postTranslate(x-factor*cover.getWidth()/2,y-factor*cover.getHeight()/2);
            coverShader.setLocalMatrix(coverTransform);
            p.setShader(coverShader);
            p.setFilterBitmap(true);
            box(c,x-half,y-half,x+half,y+half,radius,WHITE);
            p.setShader(null);
            p.setFilterBitmap(false);
            return;
        }
        // No artwork yet. Do not show the previous track while its replacement loads.
        c.save();c.translate(x,y);c.scale(scale,scale);
        dot(c,0,0,50,0xff151629);
        for(int i=44;i>22;i-=5){dot(c,0,0,i,0xff343044);dot(c,0,0,i-1,0xff151629);}
        if(three){
            rect.set(-48,-48,48,48);
            p.setColor(0x1de9e3ff);
            c.drawArc(rect,202,28,true,p);c.drawArc(rect,22,28,true,p);
        }
        dot(c,0,0,19,0xffff8191);dot(c,0,0,6,0xff151629);
        c.restore();
    }
    private void music(Canvas c) {
        float end=w-20,m=(right+end)/2,k=Math.min(1.25f,(end-right)/365);
        float top=musicTop,height=h-20-top,cy=top+height*.208f,controls=top+height*.81f;
        panel(c,right,top,end,h-20,player);
        hits[9].set(right,top,end,h-20);
        String name=home.music.title,by=home.music.artist;
        if(name==null)name=home.music.lyricTitle;
        String detail=home.music.loadingRadio!=null?"正在加载"+home.music.loadingRadio+"…":by!=null && !by.isEmpty()?by:
                playing?"正在播放":name!=null?"已暂停":"点击打开播放器";
        boolean timed=home.music.duration>0;
        if(three){
            artwork(c,m,top+height*.189f,Math.min(1.9f,height*.00265f));
            centeredFit(c,name==null?home.musicTitle:name,m,top+height*.395f,27,end-right-40,ink);
            centeredFit(c,detail,m,top+height*.463f,19,end-right-40,muted);
            controls=top+height*.877f;
            lyrics(c,m,top+height*.463f+20,end-right-32,timed?top+height*.738f-17:controls-49);
        }else{
            artwork(c,right+76*k,cy,k);
            fit(c,name==null?home.musicTitle:name,right+148*k,cy-17,25*k,198*k,ink);
            fit(c,detail,right+148*k,cy+20,18*k,198*k,muted);
            lyrics(c,m,cy+50*k+6,end-right-36,timed?top+height*.637f-17:controls-49);
        }
        track.setEmpty();
        if(timed){
            if(!three)controls=top+height*.835f;
            float y=top+height*(three?.738f:.637f);
            track.set(right+73*k,y-22,end-73*k,y+22);
            int position=seeking!=null?scrub:home.music.position;
            int duration=home.music.duration;
            float at=track.left+track.width()*Math.min(1f,(float)position/duration);
            box(c,track.left,y-2.5f,track.right,y+2.5f,3,light?0x33204367:0x44ffffff);
            box(c,track.left,y-2.5f,at,y+2.5f,3,light?0xffcc4164:0xffff91ad);
            if(home.music.seekable)dot(c,at,y,seeking!=null?10:6,ink);
            text(c,stamp(position),right+38*k,y,15,muted,false);
            text(c,stamp(duration),end-38*k,y,15,muted,false);
        }
        for(int i=-1;i<=1;i++){
            float cx=m+i*105*k;
            int index=i==0?11:i<0?8:10;
            hits[index].set(cx-42,controls-42,cx+42,controls+42);
            c.save();c.translate(cx,controls);
            if(i==0){
                dot(c,0,0,37,down==index?BLUE:ink);
                if(playing){box(c,-10,-13,-3,13,2,light?WHITE:0xff223048);box(c,3,-13,10,13,2,light?WHITE:0xff223048);}
                else shape(c,light?WHITE:0xff223048,-8,-15,16,0,-8,15);
            }else{
                c.scale(i,1);shape(c,down==index?BLUE:ink,-12,-12,7,0,-12,12);box(c,7,-12,12,12,2,ink);
            }
            c.restore();
        }
    }

    private static String stamp(int ms) {
        int sec=ms/1000;
        return sec/60+":"+(sec%60<10?"0":"")+sec%60;
    }

    private void centeredFit(Canvas c,String value,float x,float y,float size,float width,int color) {
        p.setTextSize(size);
        float measured=p.measureText(value);
        if(measured>width)size=Math.max(size*.80f,size*width/measured);
        p.setTextSize(size);
        fit(c,value,x-Math.min(width,p.measureText(value))*.5f,y,size,width,color);
    }

    private void lyrics(Canvas c,float x,float top,float width,float bottom) {
        String line=home.music.line,next=home.music.nextLine;
        if(line==null){line=home.local.line;next=home.local.next;}
        if(line!=null) {
            cardLyrics.draw(c,line,next,x,top,width,bottom,ink,muted);
        } else {
            cardLyrics.clear();
            float y=(top+bottom)/2;
            // A quiet divider when the player has no lyrics. No animation timer.
            for(int j=-13;j<=13;j++){
                float a=Math.abs(j),r=3+(13-a)*(.36f+((int)a*7%5)*.31f);
                box(c,x+8*j-2,y-r,x+8*j+2,y+r,2,playing?0x99ff7195:light?0x66466898:0x50bdcde1);
            }
        }
    }

    private void image(Canvas c,Bitmap icon,float x,float y,float size) {
        rect.set(x-size/2,y-size/2,x+size/2,y+size/2);
        p.setFilterBitmap(true);p.setColor(WHITE);
        c.drawBitmap(icon,null,rect,p);
    }

    private void grid(Canvas c,int current,float shift) {
        if(current<1)return;
        List<Catalog.App> list=home.catalog.grid();
        float width=w-MAP_START;
        float cellW=(width-56)/COLS,cellH=(h-155)/ROWS;
        c.save();
        c.translate(MAP_START+shift,0);
        panel(c,0,20,width-20,h-20,backdrop);
        text(c,"全部应用",38,66,30,ink,true);
        text(c,list.size()+" 个",185,68,18,muted,true);
        if(sorting)fit(c,drop<0?"松开取消 · 在左右边缘停留可翻页":"松开移动到第 "+(drop+1)+" 位 · 在左右边缘停留可翻页",272,68,18,width-560,ink);
        else if(moving==null){
            boolean show=home.catalog.showDisabled();
            int disabled=list.size()-home.catalog.launchableCount();
            String hint=disabled>0?"已停用 "+disabled+" 个 · 点击图标可恢复":"长按打开菜单，拖动图标排序";
            fit(c,hint,272,68,18,width-780,muted);
            box(c,width-482,39,width-292,93,16,down==SHOW_DISABLED?BLUE:light?0x18003488:0x24ffffff);
            text(c,"显示已停用",width-415,66,19,ink,false);
            box(c,width-351,52,width-305,80,14,show?0xff3076eb:light?0xff899cb7:0xff506581);
            dot(c,width-(show?319:337),66,10,WHITE);
        }
        else fit(c,"移动「"+moving.name+"」 · 点击目标位置，可翻页",272,68,20,width-590,ink);
        box(c,width-276,39,width-158,93,16,down==EDIT?BLUE:light?0x18003488:0x24ffffff);
        text(c,moving==null?"管理应用":"取消移动",width-217,66,19,ink,false);
        text(c,time,width-91,66,24,ink,false);
        for(int j=0;j<CAPACITY;j++) {
            int index=(current-1)*CAPACITY+j;
            if(index>=list.size())break;
            Catalog.App app=list.get(index);
            float x=18+(j%COLS+.5f)*cellW,y=97+(j/COLS+.5f)*cellH;
            if(x+shift+cellW*.5f<0 || x+shift-cellW*.5f>width)continue;
            if(sorting && index==drop)box(c,x-cellW*.44f,y-cellH*.46f,x+cellW*.44f,y+cellH*.46f,23,0x885f99ee);
            if(sorting && app==held){
                if(index!=drop)box(c,x-45,y-64,x+45,y+26,20,0x255f99ee);
                continue;
            }
            if(down==GRID+index || app==moving)box(c,x-cellW*.44f,y-cellH*.46f,x+cellW*.44f,y+cellH*.46f,23,0x555f99ee);
            Bitmap b=home.catalog.icon(app);
            if(b!=null)image(c,b,x,y-19,Math.min(91,cellH*.58f));
            else {dot(c,x,y-19,35,app.disabled()?0xff838b94:BLUE);text(c,"?",x,y-19,34,ink,false);}
            if(app.disabled()){
                dot(c,x+36,y-54,17,Color.WHITE);
                dot(c,x+36,y-54,15,0xffe52e39);
                box(c,x+27,y-56.5f,x+45,y-51.5f,2.5f,Color.WHITE);
            }
            String name=app.name;
            p.setTextSize(21);
            if(p.measureText(name)>cellW-22) {
                int cut=p.breakText(name,true,cellW-22-p.measureText("…"),null);
                if(cut>0 && Character.isHighSurrogate(name.charAt(cut-1)))cut--;
                name=name.substring(0,cut)+"…";
            }
            text(c,name,x,y+43,21,ink,false);
        }
        if(list.isEmpty())text(c,"没有可启动的应用",width/2,h/2,26,muted,false);
        int pages=pageCount();
        if(pages<=12) {
            float cx=width*.5f-10-(pages-1)*13;
            for(int k=1;k<=pages;k++,cx+=26) {
                if(k==current)box(c,cx-10,h-47,cx+10,h-39,4,ink);
                else dot(c,cx,h-43,4,0xff60748f);
            }
        }
        text(c,current+" / "+pages,width-85,h-44,17,muted,false);
        c.restore();
    }

    @Override protected void onDraw(Canvas c) {
        wall=drawBackdrop(c);
        c.save();c.scale(u,u);
        if(home.pages.coversBoard()){
            // Only the rail is exposed. Avoid drawing the app grid or fetching its icons.
        }else if(page==0) {
            waiting(c);
            if(showingFavorites){
                favorites(c);
                if(three)music(c);
            }else if(!expanded) {
                Turn guide=home.map.visible();
                if(guide==null)destinations(c);else directions(c,guide);
                music(c);
            }
        } else {
            c.save();c.clipRect(MAP_START,0,w,h);
            if(offset!=0 && previousPage!=0)grid(c,previousPage,offset+(offset>0?-1:1)*(w-MAP_START));
            grid(c,page,offset);
            c.restore();
        }
        dock.draw(c,h,home.pages.active()?-1:page,down,expanded,light,home.quick,home.catalog,home.shortcuts);
        if(sorting){
            float x=Math.max(55,Math.min(fingerX,w-55)),y=Math.max(55,fingerY-44);
            box(c,x-55,y-55,x+55,y+55,26,0xdd285baf);
            Bitmap icon=home.catalog.icon(held);
            if(icon!=null)image(c,icon,x,y,92);
        }
        c.restore();
    }

    private int gridIndex(float x,float y){
        float from=x-MAP_START-18;
        if(page<=0 || from<0 || from>=w-MAP_START-56 || y<97 || y>=h-58)return -1;
        int col=(int)(from*COLS/(w-MAP_START-56)), row=(int)((y-97)*ROWS/(h-155));
        return (page-1)*CAPACITY+row*COLS+col;
    }
    private int hit(MotionEvent event) {
        float x=event.getX()/u,y=event.getY()/u;
        if(x<MAP_START)return dock.hit(x,y,home.pages.active()?-1:page);
        if(home.pages.active())return -1;
        if(page!=0){
            if(y>=30 && y<97 && x>w-290 && x<w-145)return EDIT;
            if(y>=30 && y<97 && x>w-490 && x<=w-290 && moving==null && !sorting)return SHOW_DISABLED;
            int n=gridIndex(x,y);
            return n>=0 && n<home.catalog.grid().size()?GRID+n:-1;
        }
        if(showingFavorites && x>=navLeft && (!three || x<right)) {
            for(int i=FAV_CLOSE;i<hits.length;i++)if(hits[i].contains(x,y))return i;
            return -1;
        }
        if(!expanded && home.map.visible()!=null && finish.contains(x,y))return END;
        if(!expanded && home.music.seekable && track.contains(x,y))return SEEK;
        if(!expanded && !showingFavorites && home.map.visible()==null)
            for(int i=PLACE;i<PLACE+3;i++)if(hits[i].contains(x,y))return i;
        for(int i=expanded?FULL:11;i>=5;i--)if(i!=9 && hits[i].contains(x,y))return i;
        return !expanded && hits[9].contains(x,y)?9:-1;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if(held!=null)return hold(event);
        int id=hit(event);
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            startX=event.getX();startY=event.getY();
            drag=cancelled=false;down=id;
            if(id==SEEK)seeking=home.music.title;
        }
        float dx=event.getX()-startX,dy=event.getY()-startY;
        if(seeking!=null){
            if(action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_POINTER_DOWN ||
                    Math.abs(dy)>68*u || !seeking.equals(home.music.title) || track.isEmpty())cancelled=true;
            if(!cancelled){
                scrub=Math.round(home.music.duration*Math.max(0,Math.min(1,(event.getX()/u-track.left)/track.width())));
                if(action==MotionEvent.ACTION_UP)home.music.seek(scrub,seeking);
            }
            if(cancelled || action==MotionEvent.ACTION_UP){seeking=null;down=-1;cancelled=true;}
            refreshPlayer();
            return true;
        }
        if(Math.abs(dx)>16*u || Math.abs(dy)>16*u)drag=true;
        if(action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_POINTER_DOWN)cancelled=true;
        if(id!=down || cancelled || drag) {cancelLongPress();down=-1;}
        super.onTouchEvent(event);
        if(action==MotionEvent.ACTION_UP && !cancelled) {
            if(drag && dy>64*u && dy>Math.abs(dx) && (startY<92*u || startX<MAP_START*u)){
                home.controls();
            }else if(drag && showingFavorites && startX>=navLeft*u && startX<=navEnd*u && saved!=null && Math.abs(dy)>68*u && Math.abs(dy)>Math.abs(dx)){
                favPage=Math.max(0,Math.min((saved.size()-1)/PER_PAGE,favPage+(dy<0?1:-1)));
            }else if(drag && Math.abs(dx)>=68*u && Math.abs(dx)>1.4f*Math.abs(dy)) {
                if(home.pages.active()){if(dx>0)home.pages.close(0);}
                else navigate(page+(dx<0?1:-1));
            } else if(down>=0 && !drag) {
                down=-1;
                switch(id) {
                    case Dock.QUICK:home.controls();break;
                    case EDIT:if(!cancelMove())home.visibility();break;
                    case SHOW_DISABLED:toggleDisabled();break;
                    case END:home.map.endNavigation();break;
                    case 0:case 1:case 2:home.shortcut(id);break;
                    case 3:home.settings();break;
                    case 4:if(home.pages.active())home.pages.close(0);else navigate(page==0?1:0);break;
                    case 5:home.openRole(true);break;
                    case 6:home.map.resume(home.navigationPackage());break;
                    case FULL:if(home.pages.active())home.pages.close(1);else toggleMap();break;
                    case 8:home.media(KeyEvent.KEYCODE_MEDIA_PREVIOUS);break;
                    case 9:home.openRole(false);break;
                    case 10:home.media(KeyEvent.KEYCODE_MEDIA_NEXT);break;
                    case 11:home.media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);break;
                    case PLACE:case PLACE+1:case PLACE+2:home.destination(id-PLACE);break;
                    case FAV_CLOSE:closeFavorites();break;
                    case FAV_RETRY:openFavorites();break;
                    case FAV_PREV:if(favPage>0)favPage--;break;
                    case FAV_NEXT:if(saved!=null && (favPage+1)*PER_PAGE<saved.size())favPage++;break;
                    default:
                        if(id>=ROW && id<ROW+PER_PAGE && showingFavorites && saved!=null){
                            int n=favPage*PER_PAGE+id-ROW;
                            if(n<saved.size())home.confirmFavorite(saved.get(n));
                        }else if(id>=GRID && id-GRID<home.catalog.grid().size()){
                            Catalog.App app=home.catalog.grid().get(id-GRID);
                            if(moving!=null){
                                if(app.disabled())home.toast("请选择可启动的应用位置");
                                else {home.catalog.move(moving,id-GRID);cancelMove();}
                            }else if(app.disabled())home.organize(app,startX,startY);
                            else home.launchApp(app);
                        }
                }
            }
        }
        invalidate();
        return true;
    }
}
