package dev.infend.vitasolver;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.content.SharedPreferences;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import dev.infend.vitasolver.core.MahjongSolver;
import dev.infend.vitasolver.core.Tile;
import dev.infend.vitasolver.core.BoardObservation;

/** Accessibility runs only on the user's explicitly enabled Android service. */
public final class VitaAccessibilityService extends AccessibilityService {
    public static final String GAME="com.vitastudio.mahjong";
    private static volatile VitaAccessibilityService active;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private OverlayController overlay;
    private boolean busy=false;
    private int noMoveFrames=0;
    private long generation=0;
    private long lastAction=0;
    private int lastCount=-1,failures=0,iterations=0;
    private Set<String> banned=new HashSet<>();
    private String lastBoard="";
    private TileVision.Detection stableFrame, beforeMove, banFrame;
    private Tile pendingFirst,pendingSecond;
    private int verificationFrames, unstableFrames;
    private int visionPass=0, recoveryAttempts=0;
    private long lastRecovery=0;
    private boolean pendingSecondTap;
    private long notBefore;
    private void resetObservation(){
        stableFrame=null;beforeMove=null;banFrame=null;pendingFirst=null;pendingSecond=null;
        pendingSecondTap=false;verificationFrames=0;unstableFrames=0;
        notBefore=0;visionPass=0;recoveryAttempts=0;lastRecovery=0;
    }
    private boolean sameFrame(TileVision.Detection a,TileVision.Detection b){
        return a!=null&&b!=null&&a.trayMode==b.trayMode&&a.topOnly==b.topOnly&&Math.abs(a.scale-b.scale)<0.001f
            &&BoardObservation.same(a.tiles,b.tiles)&&BoardObservation.same(a.tray,b.tray);
    }
    private void schedule(long delay){
        notBefore=android.os.SystemClock.uptimeMillis()+delay;
        handler.removeCallbacks(tick);
        if(prefs().getBoolean("running",false))handler.postDelayed(tick,delay);
    }

    public static boolean enabled(){return active!=null;}
    public static void refresh(){VitaAccessibilityService s=active;if(s!=null){if(s.overlay!=null)s.overlay.update();s.kick();}}
    public static boolean toggleRunning(){VitaAccessibilityService s=active;if(s==null)return false;s.toggle();return true;}
    private SharedPreferences prefs(){return getSharedPreferences("solver",MODE_PRIVATE);}
    public static void publish(android.content.Context c,String value){
        c.getSharedPreferences("solver",MODE_PRIVATE).edit().putString("status",value).apply();
    }

    @Override protected void onServiceConnected(){
        super.onServiceConnected();active=this;
        TileVision.initTemplates(this);
        overlay=new OverlayController(this);overlay.show();
        publish(this,"Служба доступна. Открой Vita Mahjong.");
        kick();
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(e==null)return;
        CharSequence pkg=e.getPackageName();
        if(pkg!=null&&GAME.contentEquals(pkg)&&prefs().getBoolean("running",false)&&!busy&&!handler.hasCallbacks(tick))kick();
    }
    @Override public void onInterrupt(){stop("Служба прервана системой");}
    @Override public void onDestroy(){
        generation++;active=null;handler.removeCallbacksAndMessages(null);
        if(overlay!=null)overlay.destroy();
        super.onDestroy();
    }

    private void stop(String text){
        generation++;
        resetObservation();
        handler.removeCallbacks(tick);
        prefs().edit().putBoolean("running",false).apply();
        DiagnosticSnapshot.reason(text);
        publish(this,text);if(overlay!=null)overlay.update();
    }
    public void toggle(){
        boolean next=!prefs().getBoolean("running",false);
        prefs().edit().putBoolean("running",next).apply();
        generation++;noMoveFrames=0;resetObservation();
        failures=0;lastCount=-1;banned.clear();lastBoard="";
        publish(this,next?"Автоигра включена":"Автоигра остановлена");
        if(overlay!=null)overlay.update();
        if(next)kick();
    }
    public void kick(){
        handler.removeCallbacks(tick);
        if(prefs().getBoolean("running",false))handler.postDelayed(tick,Math.max(250,notBefore-android.os.SystemClock.uptimeMillis()));
    }
    private final Runnable tick=this::runTick;
    private void runTick(){
        if(busy||!prefs().getBoolean("running",false)){if(busy)handler.postDelayed(tick,400);return;}
        long wait=notBefore-android.os.SystemClock.uptimeMillis();if(wait>0){handler.postDelayed(tick,wait);return;}
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null||root.getPackageName()==null||!GAME.contentEquals(root.getPackageName())){
            if(root!=null)root.recycle();
            if(beforeMove!=null){stop("Пауза: игра потеряла фокус во время хода.");return;}
            stableFrame=null;
            publish(this,"Ожидаю открытого Vita Mahjong");
            handler.postDelayed(tick,1600);return;
        }
        root.recycle();
        busy=true;
        final long captureGeneration=generation;
        final String selectedMode=prefs().getString("game_mode","auto");
        final int capturePass=visionPass;
        final boolean diagnostic=prefs().getBoolean("diagnostic_capture",false);
        try{
            takeScreenshot(Display.DEFAULT_DISPLAY,getMainExecutor(),new TakeScreenshotCallback(){
                @Override public void onSuccess(ScreenshotResult shot){
                    HardwareBuffer hardware=shot.getHardwareBuffer();
                    Bitmap frame=null;
                    try{
                        Bitmap wrapped=Bitmap.wrapHardwareBuffer(hardware,shot.getColorSpace());
                        if(wrapped!=null)frame=wrapped.copy(Bitmap.Config.ARGB_8888,false);
                    }catch(Exception ex){publish(VitaAccessibilityService.this,"Ошибка чтения кадра: "+ex.getMessage());}
                    finally{hardware.close();}
                    if(frame==null){busy=false;handler.postDelayed(tick,1100);return;}
                    if(captureGeneration!=generation||!gameForeground()||!prefs().getBoolean("running",false)){frame.recycle();busy=false;kick();return;}
                    final Bitmap captured=frame;
                    // Screenshot analysis is off the UI thread.
                    new Thread(()->{
                        TileVision.Detection detected;
                        try{detected=TileVision.detect(captured,selectedMode,capturePass);}
                        catch(Exception err){
                            handler.post(()->{busy=false;publish(VitaAccessibilityService.this,"Ошибка распознавания: "+err.getMessage());handler.postDelayed(tick,1500);});
                            captured.recycle();return;
                        }
                        final Bitmap debug=diagnostic?captured.copy(Bitmap.Config.ARGB_8888,false):null;
                        captured.recycle();
                        handler.post(()->{
                            if(captureGeneration!=generation||!gameForeground()){if(debug!=null)debug.recycle();busy=false;kick();return;}
                            if(debug!=null&&prefs().getBoolean("diagnostic_capture",false))DiagnosticSnapshot.record(debug,detected,capturePass,selectedMode);
                            else if(debug!=null)debug.recycle();
                            onDetection(detected);
                        });
                    },"vita-vision").start();
                }
                @Override public void onFailure(int errorCode){
                    busy=false;publish(VitaAccessibilityService.this,"Снимок экрана недоступен: "+errorCode);
                    handler.postDelayed(tick,1200);
                }
            });
        }catch(Exception err){busy=false;publish(this,"Не удалось захватить экран: "+err.getMessage());handler.postDelayed(tick,1500);}
    }

    private void onDetection(TileVision.Detection seen){
        busy=false;
        if(!prefs().getBoolean("running",false))return;
        if(!gameForeground()){kick();return;}
        if(!verifyAndStabilize(seen))return;
        List<Tile> tiles=seen.tiles;
        if(seen.trayMode&&seen.tray.stream().anyMatch(t->!t.tappable)){
            if(++noMoveFrames<=4){visionPass=(visionPass+1)%3;stableFrame=null;publish(this,"Неясное содержимое лотка · повторное распознавание");schedule(450);return;}
            stop("Пауза: не удалось прочитать все занятые ячейки лотка.");return;
        }
        if(seen.trayMode ? (tiles.isEmpty() && seen.tray.isEmpty()) : tiles.size()<2){
            failures++;
            if(prefs().getBoolean("auto_next",true)&&clickNextLevel()){
                publish(this,"Переход к следующему уровню");handler.postDelayed(tick,1800);return;
            }
            publish(this,"Поле не распознано (плиток: "+tiles.size()+"). Проверь отображение.");
            if(failures>=9){stop("Пауза: не удалось распознать поле");return;}
            if(failures%2==0){visionPass=(visionPass+1)%3;stableFrame=null;banned.clear();}
            schedule(650);return;
        }
        lastCount=tiles.size();
        int identified=0;for(Tile t:tiles)if(!t.reference.isEmpty())identified++;
        publish(this,"Анализ: "+(seen.topOnly?"золотой лоток · ":seen.trayMode?"лоток · ":"классика · ")+tiles.size()+" плиток · эталоны "+identified+"/"+tiles.size());
        float threshold=prefs().getInt("tolerance",28)/100f;
        // Planning can be CPU-intensive; never block Accessibility's main thread.
        busy=true;
        final long planningGeneration=generation;
        final java.util.Set<String> rejected=new java.util.HashSet<>(banned);
        new Thread(()->{
            try{
                MahjongSolver.TrayPlan plan=seen.trayMode
                    ?MahjongSolver.findTrayPlan(seen.tray,tiles,threshold,rejected,seen.topOnly):null;
                MahjongSolver.Move pair=seen.trayMode?null:MahjongSolver.findMove(tiles,threshold,rejected);
                handler.post(()->{
                    busy=false;
                    if(planningGeneration!=generation||!prefs().getBoolean("running",false)||!gameForeground()){
                        kick();return;
                    }
                    executePlan(seen,pair,plan);
                });
            }catch(RuntimeException ex){
                handler.post(()->{busy=false;if(planningGeneration==generation)stop("Ошибка расчёта: "+ex.getMessage());else kick();});
            }
        },"vita-plan").start();
    }

    /** Require two compatible observations before planning, including after a failed move.
     * Classic pair: re-detect the second target after the first tap. */
    private boolean verifyAndStabilize(TileVision.Detection seen){
        if(beforeMove!=null&&pendingSecondTap){
            Tile next=BoardObservation.at(seen.tiles,pendingSecond);
            if(seen.trayMode||next==null||!MahjongSolver.isFree(next,seen.tiles)||!BoardObservation.sameFace(next,pendingSecond)
                ||Math.abs(seen.scale-beforeMove.scale)>0.001f){
                if(++verificationFrames<3){schedule(300);return false;}
                stop("Пауза: вторая плитка изменилась после первого касания.");return false;
            }
            pendingSecondTap=false;verificationFrames=0;busy=true;
            tap(next.centerX()/seen.scale,next.centerY()/seen.scale,()->{
                busy=false;schedule(Math.max(350,prefs().getInt("tap_delay",280)));
            });
            return false;
        }
        if(!sameFrame(stableFrame,seen)){
            stableFrame=seen;
            if(++unstableFrames>=12){stop("Пауза: поле не стабилизируется. Проверь анимацию или окно игры.");return false;}
            schedule(300);return false;
        }
        unstableFrames=0;
        if(beforeMove!=null){
            boolean sameMode=beforeMove.trayMode==seen.trayMode&&beforeMove.topOnly==seen.topOnly&&Math.abs(beforeMove.scale-seen.scale)<0.001f;
            boolean unchanged=sameFrame(beforeMove,seen);
            boolean removed=sameMode&&(beforeMove.trayMode
                ? !BoardObservation.remains(seen.tiles,pendingFirst)&&
                    BoardObservation.trayTransition(beforeMove.tray,seen.tray,pendingFirst,prefs().getInt("tolerance",28)/100f)
                : BoardObservation.pairRemoved(seen.tiles,pendingFirst,pendingSecond));
            if(removed){
                banned.clear();failures=0;noMoveFrames=0;recoveryAttempts=0;
                publish(this,"Ход подтверждён · плиток: "+seen.tiles.size());
            }else if(++verificationFrames<3){
                schedule(350);return false;
            }else if(unchanged&&beforeMove.trayMode&&BoardObservation.sameIds(beforeMove.tiles,seen.tiles)){
                // Try another candidate only when the collector and board are demonstrably unchanged.
                failures++;
                if(failures>=5){stop("Пауза: игра не принимает касания.");return false;}
                publish(this,"Касание не принято · ищу другой безопасный ход");
            }else{
                stop("Пауза: результат хода не подтверждён. Проверь поле перед продолжением.");return false;
            }
            beforeMove=null;pendingFirst=null;pendingSecond=null;verificationFrames=0;
        }
        if(banFrame!=null&&(!BoardObservation.sameIds(banFrame.tiles,seen.tiles)||!BoardObservation.sameIds(banFrame.tray,seen.tray)||banFrame.trayMode!=seen.trayMode)){
            banned.clear();banFrame=null;
        }
        stableFrame=seen;
        return true;
    }

    private void executePlan(TileVision.Detection seen,MahjongSolver.Move move,MahjongSolver.TrayPlan plan){
        List<Tile> tiles=seen.tiles;
        if(move==null&&plan==null){
            if(tiles.isEmpty() && prefs().getBoolean("auto_next",true) && clickNextLevel()){
                publish(this,"Продолжаю прохождение");handler.postDelayed(tick,1600);return;
            }
            if(++noMoveFrames<3){publish(this,"Повторная проверка поля");schedule(450);return;}
            if(noMoveFrames<=4){
                visionPass=(visionPass+1)%3;stableFrame=null;banned.clear();
                publish(this,"Альтернативное распознавание "+(visionPass+1)+"/3");
                schedule(400);return;
            }
            if(prefs().getBoolean("free_recovery",false)&&recoveryAttempts<1&&
                android.os.SystemClock.uptimeMillis()-lastRecovery>10000&&clickFreeRecovery()){
                recoveryAttempts++;lastRecovery=android.os.SystemClock.uptimeMillis();
                stableFrame=null;banned.clear();noMoveFrames=0;visionPass=0;
                publish(this,"Запущено явно бесплатное восстановление поля");
                schedule(1500);return;
            }
            stop(seen.trayMode
                ?"Пауза: нет безопасного совпадения для лотка ("+seen.tray.size()+"/4)."
                :"Пауза: нет уверенно распознанной свободной пары ("+tiles.size()+" плиток)");
            return;
        }
        noMoveFrames=0;
        busy=true;
        final int delay=prefs().getInt("tap_delay",280);
        beforeMove=seen;banFrame=seen;stableFrame=null;verificationFrames=0;
        if(seen.trayMode){
            Tile target=plan.target;
            pendingFirst=target;pendingSecond=null;pendingSecondTap=false;
            banned.add("C:"+target.id);
            publish(this,"Ход "+(++iterations)+" · лоток "+seen.tray.size()+"/4 · "+(plan.clearsVisibleBoard?"маршрут видимого поля: ":"прогноз пар: ")+plan.cleared);
            tap(target.centerX()/seen.scale,target.centerY()/seen.scale,()->{
                busy=false;lastAction=System.currentTimeMillis();schedule(Math.max(350,delay));
            });
            return;
        }else{
            banned.add(MahjongSolver.pairKey(move.first,move.second));
            final Tile first=move.first,second=move.second;
            publish(this,"Ход "+(++iterations)+" · поле · плиток: "+tiles.size()+" · сходство: "+Math.round((1-move.distance)*100)+"%");
            pendingFirst=first;pendingSecond=second;pendingSecondTap=true;
            tap(first.centerX()/seen.scale,first.centerY()/seen.scale,()->{
                busy=false;schedule(Math.max(300,delay));
            });
        }
    }

    private String fingerprint(List<Tile> tiles,List<Tile> tray){
        long acc=1469598103934665603L;
        for(Tile t:tiles){
            acc^=Math.round(t.centerX()/4f);acc*=1099511628211L;
            acc^=Math.round(t.centerY()/4f);acc*=1099511628211L;
            for(int i=0;i<t.signature.length;i+=61){acc^=(long)(t.signature[i]*100);acc*=1099511628211L;}
        }
        // A tray update counts as a changed board even if visible field tiles remain.
        for(Tile t:tray){
            acc^=0x9e3779b9L;acc*=1099511628211L;
            acc^=t.centerX();acc*=1099511628211L;
            for(int i=0;i<t.signature.length;i+=61){acc^=(long)(t.signature[i]*100);acc*=1099511628211L;}
        }
        return Long.toHexString(acc);
    }

    private boolean gameForeground(){
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null)return false;
        try{return GAME.contentEquals(root.getPackageName()==null?"":root.getPackageName());}
        finally{root.recycle();}
    }

    private void tap(float x,float y,Runnable complete){
        if(!prefs().getBoolean("running",false)||!gameForeground()){
            busy=false;kick();return;
        }
        final long gestureGeneration=generation;
        Path p=new Path();p.moveTo(x,y);
        GestureDescription.Builder builder=new GestureDescription.Builder();
        builder.addStroke(new GestureDescription.StrokeDescription(p,0,45));
        boolean accepted=dispatchGesture(builder.build(),new GestureResultCallback(){
            @Override public void onCompleted(GestureDescription gestureDescription){handler.post(()->{
                if(gestureGeneration!=generation){busy=false;kick();return;}complete.run();
            });}
            @Override public void onCancelled(GestureDescription gestureDescription){
                busy=false;if(gestureGeneration==generation)stop("Касание отменено системой. Запусти решатель снова.");else kick();
            }
        },handler);
        if(!accepted){busy=false;stop("Система отклонила касание. Запусти решатель снова.");}
    }

    // Never tap a generic Shuffle/Undo button: it may cost coins or require an ad.
    // Only use a visible, enabled, explicitly free action exposed by the game.
    private boolean clickFreeRecovery(){
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null)return false;
        try{
            if(root.getPackageName()==null||!GAME.contentEquals(root.getPackageName()))return false;
            return clickFreeNode(root,0);
        }finally{root.recycle();}
    }
    private boolean clickFreeNode(AccessibilityNodeInfo node,int depth){
        if(depth>16)return false;
        String text=node.getText()==null?"":node.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
        String desc=node.getContentDescription()==null?"":node.getContentDescription().toString().trim().toLowerCase(java.util.Locale.ROOT);
        if(node.isVisibleToUser()&&node.isEnabled()&&node.isClickable()&&(freeLabel(text)||freeLabel(desc)))
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        for(int i=0;i<node.getChildCount();i++){
            AccessibilityNodeInfo child=node.getChild(i);if(child==null)continue;
            boolean done;
            try{done=clickFreeNode(child,depth+1);}finally{child.recycle();}
            if(done)return true;
        }
        return false;
    }
    private boolean freeLabel(String text){
        return text.equals("free shuffle")||text.equals("shuffle for free")||
            text.equals("бесплатное перемешивание")||text.equals("перемешать бесплатно")||
            text.equals("free undo")||text.equals("undo for free")||text.equals("бесплатная отмена хода")||
            text.equals("отменить ход бесплатно");
    }
    private boolean clickNextLevel(){
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null)return false;
        try{
            if(root.getPackageName()==null||!GAME.contentEquals(root.getPackageName()))return false;
            return clickEligibleNext(root,0);
        }finally{root.recycle();}
    }
    private boolean clickEligibleNext(AccessibilityNodeInfo node,int depth){
        if(depth>16)return false;
        String text=node.getText()==null?"":node.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
        String desc=node.getContentDescription()==null?"":node.getContentDescription().toString().trim().toLowerCase(java.util.Locale.ROOT);
        boolean target=text.equals("next level")||text.equals("следующий уровень")||text.equals("play next")||
          desc.equals("next level")||desc.equals("следующий уровень");
        if(target && node.isVisibleToUser()){
            AccessibilityNodeInfo click=node;
            for(int i=0;i<3&&click!=null;i++){
                if(click.isClickable())return click.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                click=click.getParent();
            }
        }
        for(int i=0;i<node.getChildCount();i++){
            AccessibilityNodeInfo child=node.getChild(i);
            if(child==null)continue;
            boolean clicked=clickEligibleNext(child,depth+1);child.recycle();
            if(clicked)return true;
        }
        return false;
    }
}
