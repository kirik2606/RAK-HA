package ru.rak.ha;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** Real view measurement with a local synthetic HA snapshot; there is no transport or paired vehicle. */
final class RakFoldLayoutProbe {
    private final Instrumentation instrumentation;
    private final Context context;
    private final RakOfflineVisualProbe helper;

    RakFoldLayoutProbe(Instrumentation i, Context c) {
        instrumentation=i;context=c;helper=new RakOfflineVisualProbe(i,c);
    }

    private static void require(boolean value,String message) {
        if(!value){android.util.Log.w("RakFoldLayout",message);throw new AssertionError(message);}
    }

    private static JSONObject field(Object value,String unit,String stamp)throws Exception {
        return new JSONObject().put("value",value).put("unit",unit).put("quality","unverified")
            .put("ha_observed_at",stamp).put("vehicle_measured_at",stamp);
    }

    private void snapshot(MainActivity a,String state) {
        try {
            CloudScreen cloud=a.cloud;
            require(cloud.rakLive==null&&cloud.tecel==null&&cloud.external==null,"fixture must not use a transport");
            require(!a.demo()&&!a.haConfigured(),"only unpaired synthetic HA");
            cloud.selected="rak-v1:synthetic-fold-layout";
            boolean timer="timer".equals(state),old="stale".equals(state);
            String at=Instant.now().minusSeconds(old?180:1).toString();
            JSONObject caps=new JSONObject().put("vehicle_data_available",true)
                .put("permissions",new JSONArray().put("vehicle.read"));
            JSONObject data=new JSONObject().put("connection",field(true,"",at))
                .put("battery_voltage",field(14.2,"V",at)).put("rpm",field(timer?1450:0,"RPM",at))
                .put("speed",field(0,"km/h",at)).put("temperature",field(22.4,"°C",at))
                .put("ignition",field(timer,"",at)).put("engine_running",field(timer,"",at))
                .put("remote_start_session",field(timer,"",at)).put("program_neutral",field(false,"",at))
                .put("remote_start_readiness",field(timer?"ready":"blocked","",at))
                .put("guard",field(true,"",at)).put("central_lock",field(false,"",at));
            if(timer)data.put("remote_start_remaining_seconds",field(495,"s",at));
            for(String key:new String[]{"driver_door","front_pass_door","rear_left_door","rear_right_door","hood","trunk"})
                data.put(key,field(false,"",at));
            cloud.rakSnapshot(caps,data,new JSONObject(),false,System.currentTimeMillis(),true);
            cloud.stopStartup();
            cloud.render();
        } catch(Exception failure) {throw new AssertionError(failure);}
    }

    private static Rect bounds(View view) {
        int[] screen=new int[2];view.getLocationOnScreen(screen);
        return new Rect(screen[0],screen[1],screen[0]+view.getWidth(),screen[1]+view.getHeight());
    }

    private void recordBitmap(String name)throws Exception {
        Bitmap frame=instrumentation.getUiAutomation().takeScreenshot();
        require(frame!=null,"synthetic screenshot");
        try(FileOutputStream file=new FileOutputStream(new File(context.getFilesDir(),name+".png"))) {
            require(frame.compress(Bitmap.CompressFormat.PNG,100,file),"write synthetic screenshot");
        } finally {frame.recycle();}
    }

    private static String accessible(TextView text) {
        return text.getContentDescription()==null?text.getText().toString():text.getContentDescription().toString();
    }

    private void geometry(MainActivity a,String state,boolean centerRequired,boolean expandedText) {
        CloudScreen c=a.cloud;
        Rect card=bounds(c.hero),body=bounds(c.diagram),footer=bounds(c.doorSummary),read=bounds(c.autostartReadout),
            actions=bounds(c.actions),nav=bounds(a.navigation);
        float density=a.getResources().getDisplayMetrics().density;
        org.json.JSONObject r=new org.json.JSONObject();
        try {
            r.put("state",state).put("width_dp",Math.round(UiInsets.availableWidth(a)/density))
              .put("height_dp",Math.round(UiInsets.availableHeight(a)/density)).put("mode",c.autostartLayout.name())
              .put("scale",a.getResources().getConfiguration().fontScale).put("density",density)
              .put("card",card.flattenToString()).put("car",body.flattenToString()).put("summary",footer.flattenToString())
              .put("readout",read.flattenToString()).put("actions",actions.flattenToString()).put("nav",nav.flattenToString())
              .put("offset_dp",(body.centerX()-card.centerX())/density)
              .put("visibility_dp",bounds(a.dashboardPanes).height()/density);
        } catch(Exception invalid){throw new AssertionError(invalid);}
        android.util.Log.i("RakFoldLayout","FOLD_LAYOUT "+r);
        if(centerRequired){
            require(Math.abs(body.centerX()-card.centerX())<=a.dp(2),"FOLD_PRIMARY_ALIGNMENT car/card: "+r);
            require(Math.abs(body.centerX()-footer.centerX())<=a.dp(2),"FOLD_PRIMARY_ALIGNMENT car/caption: "+r);
        }
        require(footer.top>=body.bottom,"caption must follow the drawing");
        if(expandedText){
            require(read.top>=footer.bottom&&c.autostartReadout.getParent()==c.heroCar,"expanded captions remain inside and below the car card");
            require(Math.abs(body.centerX()-read.centerX())<=a.dp(2),"expanded readout alignment");
            require(c.remoteStatus.getText().toString().contains(state.equals("idle")?"программная нейтраль не активна":
                state.equals("timer")?"08:":"нет данных"),"expanded status remains visible, not just spoken");
        }
        String remote=accessible(c.remoteStatus);
        require(remote.startsWith("Автозапуск"),"remote state has an accessible title");
        if("idle".equals(state)) {
            require("Всё закрыто".contentEquals(c.doorSummary.getText())&&remote.contains("запуск недоступен")
                &&remote.contains("программная нейтраль не активна"),"closed doors and full readiness");
            if(centerRequired&&card.width()>=a.dp(525)){
                require(c.diagram.showsMetrics(),"four metric tiles retained at Fold size");
                for(String v:c.diagram.telemetry)require(v!=null&&!v.isEmpty()&&!"—".equals(v),"synthetic metric");
            }
        } else if("timer".equals(state)) {
            require(remote.contains("08:")&&"Всё закрыто".contentEquals(c.doorSummary.getText()),"timer and closed doors");
        } else {
            require(remote.contains("нет данных")&&"Часть данных не обновлялась".contentEquals(c.doorSummary.getText())
                &&c.doorSummary.getCurrentTextColor()==MainActivity.MUTED,"expired native fields and neutral caption, not an explicit offline report");
        }
        for(TextView text:new TextView[]{c.ignitionStatus,c.engineStatus,c.remoteStatus,c.doorSummary}) {
            android.text.Layout layout=text.getLayout();require(layout!=null&&layout.getLineCount()>0,"each status is measured");
            for(int line=0;line<layout.getLineCount();line++)require(layout.getEllipsisCount(line)==0,"status must not be ellipsized");
            require(layout.getHeight()+text.getCompoundPaddingTop()+text.getCompoundPaddingBottom()<=text.getHeight()+1,"status must not clip");
        }
    }

    void run(String screenshot,boolean center,boolean expandedText,boolean auditOnly,boolean resize)throws Exception {
        require(screenshot.matches("[a-z0-9-]{1,60}"),"safe fixture name");
        SharedPreferences p=SecureStorage.prefs(context);
        require(!RakApiProfiles.configured(p)&&!OnlineSettings.saved(p),"disposable emulator only");
        require(AppUpdates.prefs(context).edit().putBoolean("auto_check",false).putBoolean("auto_download",false).commit(),"disable updater");
        p.edit().putString("theme_mode","dark").commit();
        MainActivity a=helper.launch();
        try {
            if(!LegalScreen.accepted(p)) {
                helper.await("first-use screen",()->"legal_accept".equals(a.page));
                if("short-landscape-large".equals(screenshot))acceptTermsWithNativeScroll(a);
                else helper.ui(()->require(RakOfflineVisualProbe.click(a.root,"Принимаю условия"),"accept synthetic first-use"));
            }
            helper.await("synthetic dashboard",()->a.demo()&&a.cloud.attached&&a.cloud.autostartLayout!=null&&a.navigation!=null);
            helper.ui(()->{
                require(p.edit().putBoolean(DemoSession.FLAG,false).putString("online_source","ha").commit(),"switch to fixture");
                snapshot(a,"idle");
            });
            instrumentation.waitForIdleSync();
            recordBitmap(screenshot+"-idle");
            helper.ui("fold-idle-geometry",()->geometry(a,"idle",center,expandedText));
            if(auditOnly)return;
            for(String state:new String[]{"timer","stale"}){
                helper.ui(()->snapshot(a,state));
                instrumentation.waitForIdleSync();
                recordBitmap(screenshot+"-"+state);
                helper.ui("fold-"+state+"-geometry",()->geometry(a,state,center,expandedText));
            }
            helper.ui(()->{
                require(p.edit().putBoolean(DemoSession.FLAG,true).remove("online_source").commit(),"restore demo");
                DemoSession.load(a.cloud);a.cloud.render();
            });
            instrumentation.waitForIdleSync();
            if(screenshot.startsWith("short-landscape")){
                helper.await("visible short primary action layout",()->a.cloud.primaryActionRow!=null
                    &&a.cloud.primaryActionRow.isLaidOut()&&!a.cloud.primaryActionRow.isLayoutRequested());
                helper.ui("short primary controls before any scroll",()->{
                    require(a.demo()&&a.cloud.rakLive==null&&a.cloud.external==null&&a.cloud.tecel==null,"disposable controls only");
                    require(a.navigation!=null&&!a.navigation.rail,"all four tabs at bottom");
                    require(a.cloud.primaryActionRow.getParent()==a.cloud.compactPrimaryActions,"same existing row at front");
                    for(int i=0;i<2;i++){
                        android.widget.Button b=(android.widget.Button)a.cloud.primaryActionRow.getChildAt(i);
                        Rect visible=new Rect();
                        boolean onScreen=b.isEnabled()&&b.getLocalVisibleRect(visible);
                        require(onScreen&&visible.width()>=a.dp(48)&&visible.height()>=a.dp(48),"both visible 48dp primary targets before gesture");
                        Rect location=bounds(b);visible.offset(location.left,location.top);
                        require(!Rect.intersects(visible,bounds(a.navigation)),"bottom nav must not obscure the primary row");
                        android.text.Layout label=b.getLayout();
                        require(label!=null&&label.getLineCount()>0,"primary label layout");
                        for(int line=0;line<label.getLineCount();line++)require(label.getEllipsisCount(line)==0,"primary labels have no ellipsis");
                        require(label.getHeight()+b.getCompoundPaddingTop()+b.getCompoundPaddingBottom()<=b.getHeight(),"primary label entirely inside tile");
                    }
                    android.util.Log.i("RakFoldLayout","FOLD_SHORT_ACTIONS visible-before-scroll scale="+a.getResources().getConfiguration().fontScale);
                });
                recordBitmap(screenshot+"-primary");
                helper.demoActions(a); // unchanged confirmation and real one-second hold, disposable demo only
            }
            visibleControls(a); // existing real scroll budget and overlap test are unchanged
            if(resize)resizeWhileLoaded(a,screenshot);
        } finally {
            helper.ui(()->{
                p.edit().putBoolean(DemoSession.FLAG,true).remove("online_source").apply();
                a.finish();
            });
            instrumentation.waitForIdleSync();
        }
    }
    private void acceptTermsWithNativeScroll(MainActivity a)throws Exception {
        require(!LegalScreen.accepted(a.prefs),"fresh legal screen at short 150% size");
        recordBitmap("short-landscape-large-first-run");
        for(int pass=0;pass<=100;pass++){
            int[] touch={0,0,0,0,0};final int gesture=pass;
            helper.ui("short first-run legal accept reachability",()->{
                require("legal_accept".equals(a.page)&&a.contentScroll!=null,"native legal screen is open");
                View button=RakOfflineVisualProbe.textView(a.root,"Принимаю условия");
                require(button instanceof android.widget.Button&&button.isEnabled(),"correct enabled legal action");
                Rect visible=new Rect();
                if(button.getGlobalVisibleRect(visible)&&visible.width()>=a.dp(48)&&visible.height()>=a.dp(40)){
                    touch[0]=visible.centerX();touch[1]=visible.centerY();touch[4]=1;
                }else{
                    Rect frame=new Rect();require(a.contentScroll.getGlobalVisibleRect(frame)&&frame.height()>=a.dp(48),"scrollable terms viewport");
                    touch[0]=frame.left+frame.width()/4;
                    touch[1]=frame.top+frame.height()*7/8;
                    touch[2]=frame.height()*2/3;
                    touch[3]=a.contentScroll.getScrollY();
                    if(gesture%8==0)android.util.Log.i("RakFoldLayout","FOLD_SHORT_ONBOARDING scroll gesture="+gesture+" scrollY="+touch[3]);
                }
            });
            long down=android.os.SystemClock.uptimeMillis();
            if(touch[4]==1){
                helper.nativeTouch(down,android.view.MotionEvent.ACTION_DOWN,touch[0],touch[1]);
                helper.nativeTouch(down,android.view.MotionEvent.ACTION_UP,touch[0],touch[1]);
                helper.await("native legal tap enters demo",()->LegalScreen.accepted(a.prefs)&&a.demo()&&"cloud".equals(a.page));
                android.util.Log.i("RakFoldLayout","FOLD_SHORT_ONBOARDING accepted via native touch after "+pass+" gestures");
                return;
            }
            if(pass==100)break;
            helper.nativeTouch(down,android.view.MotionEvent.ACTION_DOWN,touch[0],touch[1]);
            for(int step=1;step<=5;step++){
                Thread.sleep(19);
                helper.nativeTouch(down,android.view.MotionEvent.ACTION_MOVE,touch[0],touch[1]-touch[2]*step/5);
            }
            helper.nativeTouch(down,android.view.MotionEvent.ACTION_UP,touch[0],touch[1]-touch[2]);
            Thread.sleep(140);
        }
        recordBitmap("short-landscape-large-first-run-blocked");
        throw new AssertionError("short 150% first-run consent not reachable through native scrolling");
    }

    private void visibleControls(MainActivity a)throws Exception {
        helper.visibleEngine(a);
        helper.ui("fold-primary-controls",()->{
            helper.safeFrame(a);
            android.widget.LinearLayout row=a.cloud.primaryActionRow;
            require(row!=null&&row.getChildCount()==2,"two-button row");
            for(int i=0;i<2;i++){
                View control=row.getChildAt(i);
                Rect visible=new Rect();
                require(control.isEnabled()&&control.getLocalVisibleRect(visible)
                    &&visible.width()>=a.dp(32)&&visible.height()>=a.dp(32),"each primary button has a visible touch target");
                Rect screen=bounds(control);
                visible.offset(screen.left,screen.top);
                require(!Rect.intersects(visible,bounds(a.navigation)),"navigation overlaps a primary control");
            }
        });
    }

    private void resizeWhileLoaded(MainActivity original,String screenshot)throws Exception {
        Application host=original.getApplication();
        AtomicReference<MainActivity> current=new AtomicReference<>(original);
        Application.ActivityLifecycleCallbacks observer=new Application.ActivityLifecycleCallbacks(){
            public void onActivityCreated(Activity a,Bundle state){}
            public void onActivityStarted(Activity a){}
            public void onActivityResumed(Activity a){if(a instanceof MainActivity)current.set((MainActivity)a);}
            public void onActivityPaused(Activity a){}
            public void onActivityStopped(Activity a){}
            public void onActivitySaveInstanceState(Activity a,Bundle state){}
            public void onActivityDestroyed(Activity a){}
        };
        helper.ui(()->{
            host.registerActivityLifecycleCallbacks(observer);
            original.cloud.metricsPage=true;
            original.cloud.switchHero();
        });
        try {
            // Emulator display/window simulation while the dashboard is open. No force-stop or relaunch.
            resize("792x1742");
            helper.await("resized narrow dashboard",()->{
                MainActivity a=current.get();
                return a.resumed&&a.cloud.attached&&a.cloud.autostartLayout!=null&&UiInsets.availableWidth(a)<a.dp(420);
            });
            helper.ui("preserved carousel through width change",()->{
                MainActivity a=current.get();
                require(a.cloud.metricsPage&&a.cloud.hero.selected==1,"carousel page lost across width change");
                a.cloud.metricsPage=false;a.cloud.switchHero();a.cloud.stopStartup();
            });
            resize("2048x1546");
            helper.await("landscape dashboard",()->{
                MainActivity a=current.get();
                return a.resumed&&a.cloud.attached&&a.cloud.autostartLayout!=null
                        &&UiInsets.availableWidth(a)>UiInsets.availableHeight(a);
            });
            MainActivity a=current.get();
            helper.ui("landscape safe frame",()->{a.cloud.stopStartup();helper.safeFrame(a);});
            visibleControls(a);
            recordBitmap(screenshot+"-resized-landscape");
            android.util.Log.i("RakFoldLayout","FOLD_LIVE_RESIZE completed");
        } finally {
            helper.ui(()->{
                host.unregisterActivityLifecycleCallbacks(observer);
                MainActivity active=current.get();
                if(active!=original)active.finish();
            });
        }
    }

    private void resize(String size)throws Exception {
        try(ParcelFileDescriptor.AutoCloseInputStream input=new ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.getUiAutomation().executeShellCommand("wm size "+size))) {
            byte[] buf=new byte[512];while(input.read(buf)!=-1){}
        }
    }

}
