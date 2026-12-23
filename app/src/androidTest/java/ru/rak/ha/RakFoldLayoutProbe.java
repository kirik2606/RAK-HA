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
            JSONObject caps=new JSONObject().put("vehicle_data_available",true).put("vehicle_refresh_available",true)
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

    private void recordBitmap(String name)throws Exception {recordBitmap(name,null);}
    private void recordBitmap(String name,Rect legalViewport)throws Exception {
        Bitmap frame=instrumentation.getUiAutomation().takeScreenshot();
        require(frame!=null,"synthetic screenshot");
        try(FileOutputStream file=new FileOutputStream(new File(context.getFilesDir(),name+".png"))) {
            require(frame.compress(Bitmap.CompressFormat.PNG,100,file),"write synthetic screenshot");
            // File size is still checked by the shell. For the initial legal
            // page check actual nonblank pixels inside its content viewport,
            // excluding system bars (which alone made a valid blank PNG).
            if(legalViewport!=null){
                Rect region=new Rect(legalViewport);
                require(region.intersect(0,0,frame.getWidth(),frame.getHeight())&&!region.isEmpty(),"legal screenshot content bounds");
                int[] histogram=new int[4096];int samples=0,dominant=0;
                for(int y=region.top;y<region.bottom;y+=4)for(int x=region.left;x<region.right;x+=4){
                    int color=frame.getPixel(x,y);
                    int bin=((color>>16)&0xf0)<<4|((color>>8)&0xf0)|((color&0xf0)>>4);
                    dominant=Math.max(dominant,++histogram[bin]);samples++;
                }
                android.util.Log.i("RakFoldLayout","FOLD_SHORT_ONBOARDING first-run pixels="+samples+" non-dominant="+(samples-dominant));
                require(samples>=100&&100L*(samples-dominant)>=samples,"first-run screenshot must show actual nonblank legal content");
            }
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
            final long[] timerObservation={0};
            for(String state:new String[]{"timer","stale"}){
                helper.ui(()->{
                    snapshot(a,state);
                    long observed=a.cloud.haVehicleView(System.currentTimeMillis(),android.os.SystemClock.elapsedRealtime()).at;
                    if("timer".equals(state)){require(observed>0,"timer snapshot has an original observation");timerObservation[0]=observed;}
                    else require(observed==timerObservation[0],"older field clocks must not renew or roll back the header observation");
                });
                instrumentation.waitForIdleSync();
                recordBitmap(screenshot+"-"+state);
                helper.ui("fold-"+state+"-geometry",()->geometry(a,state,center,expandedText));
            }
            // Manual feedback intentionally expires after four seconds. Do not
            // wait for a busy emulator to become globally idle between applying
            // the result and asserting the transient UI: that can take longer
            // than its lifetime. Keep actual text, accessibility and native
            // TextView measurement in the same main-thread transaction.
            helper.ui("fold-inline-refresh-accessible",()->{
                CloudScreen cloud=a.cloud;
                require(cloud.rakLive==null&&cloud.haManualFeedbackEligible(),"no transport and valid synthetic feedback scope");
                TextView subtitle=cloud.status;
                int width=subtitle.getWidth();require(width>0,"settled native subtitle width");
                long fieldAt=cloud.haVehicleView(System.currentTimeMillis(),android.os.SystemClock.elapsedRealtime()).at;
                require(fieldAt==timerObservation[0]&&fieldAt>0,"use original vehicle observation, not receipt time");
                long ticket=cloud.haManualFeedback.begin(cloud.haVehicleScope());
                require(ticket>0,"mocked HA presentation scope");
                cloud.manualRefresh=true;cloud.rakProviderManual=true;
                cloud.rakProviderRefreshAdmitted(ticket,HaVehicleRefresh.Status.ACCEPTED);
                long started=android.os.SystemClock.elapsedRealtime();
                cloud.rakProviderRefreshFinished(ticket,HaVehicleRefresh.Outcome.ACCEPTED_NO_DATA);
                cloud.render();
                String shown=subtitle.getText().toString();
                java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("yyyyMMdd",java.util.Locale.ROOT);
                boolean today=day.format(new java.util.Date(fieldAt)).equals(day.format(new java.util.Date()));
                String expectedTime=new java.text.SimpleDateFormat(today?"HH:mm":"dd.MM.yyyy HH:mm",java.util.Locale.getDefault()).format(new java.util.Date(fieldAt));
                android.util.Log.i("RakFoldLayout","FOLD_INLINE_REFRESH since_result="+(android.os.SystemClock.elapsedRealtime()-started)
                    +" visible="+shown.contains("Новых данных нет")+" clock_matches="+shown.endsWith(expectedTime));
                require(shown.contains("Новых данных нет")&&shown.endsWith(" · "+expectedTime),"inline lab status includes the exact real field time");
                require(shown.contentEquals(subtitle.getContentDescription())&&a.actionBanner==null,"accessible inline text, no modal or banner");
                // Force the actual native TextView to measure its current text
                // at the width already committed by the real Fold layout. Its
                // real maxLines/ellipsize/compound paddings remain untouched.
                subtitle.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                android.text.Layout layout=subtitle.getLayout();
                require(layout!=null&&layout.getLineCount()>0&&layout.getLineCount()<=2,"inline text stays within two native lines");
                require(layout.getLineEnd(layout.getLineCount()-1)>=shown.length(),"native layout includes the entire inline label");
                for(int line=0;line<layout.getLineCount();line++)require(layout.getEllipsisCount(line)==0,"inline text is not ellipsized");
                require(layout.getHeight()+subtitle.getCompoundPaddingTop()+subtitle.getCompoundPaddingBottom()<=subtitle.getMeasuredHeight()+1,"inline text is not clipped");
                require(a.navigation!=null,"navigation remains present");
                cloud.clearHaManualFeedback();cloud.render();
            });
            // Separately verify exact expiry on the production feedback state
            // machine with deterministic elapsed times, without extending it.
            HaVehicleRefresh.ManualFeedback expiry=new HaVehicleRefresh.ManualFeedback();
            long token=expiry.begin("synthetic-fold-expiry");
            expiry.admitted(token,"synthetic-fold-expiry",HaVehicleRefresh.Status.ACCEPTED);
            require(expiry.show(token,"synthetic-fold-expiry",expiry.timeout(token,"synthetic-fold-expiry"),1000),"synthetic feedback admitted");
            expiry.end();
            require("Новых данных нет".equals(expiry.label("synthetic-fold-expiry",1000+HaVehicleRefresh.ManualFeedback.SHOW_MS-1))
                &&expiry.label("synthetic-fold-expiry",1000+HaVehicleRefresh.ManualFeedback.SHOW_MS).isEmpty(),"exact feedback lifetime without extending UI");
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
                        android.text.Layout label=b.getLayout();
                        float density=a.getResources().getDisplayMetrics().density;
                        android.util.Log.i("RakFoldLayout","FOLD_SHORT_ACTIONS tile="+i
                            +" body_dp="+a.dashboardPanes.getHeight()/density+" tile_dp="+b.getHeight()/density
                            +" visible_dp="+visible.height()/density+" lines="+(label==null?0:label.getLineCount()));
                        require(onScreen&&visible.width()>=a.dp(48)&&visible.height()>=a.dp(48),"both visible 48dp primary targets before gesture");
                        require(visible.width()==b.getWidth()&&visible.height()==b.getHeight(),"both primary tiles entirely visible before gesture");
                        Rect location=bounds(b);visible.offset(location.left,location.top);
                        require(!Rect.intersects(visible,bounds(a.navigation)),"bottom nav must not obscure the primary row");
                        require(label!=null&&label.getLineCount()>0,"primary label layout");
                        int lastLine=label.getLineCount()-1;
                        for(int line=0;line<=lastLine;line++)require(label.getEllipsisCount(line)==0,"primary labels have no ellipsis");
                        require(label.getLineEnd(lastLine)>=b.getText().length()
                            &&label.getHeight()+b.getCompoundPaddingTop()+b.getCompoundPaddingBottom()<=b.getHeight(),"full primary label entirely inside tile");
                    }
                    android.util.Log.i("RakFoldLayout","FOLD_SHORT_ACTIONS visible-before-scroll scale="+a.getResources().getConfiguration().fontScale);
                });
                committedFrame(a);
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
    private static boolean initialLegalViewReady(MainActivity a){
        if(!a.resumed||a.isFinishing()||a.isDestroyed()||!"legal_accept".equals(a.page)||LegalScreen.accepted(a.prefs)
                ||a.gate==null||a.gate.locked||!a.dialogs.isEmpty()||!a.getWindow().getDecorView().hasWindowFocus())return false;
        View root=a.root,scroll=a.contentScroll;
        TextView title=a.screenTitle;
        return title!=null&&title.isAttachedToWindow()&&title.isShown()&&title.isLaidOut()&&title.getWidth()>0&&title.getHeight()>0
                &&"Условия использования".contentEquals(title.getText())
                &&root!=null&&scroll!=null&&root.isAttachedToWindow()&&scroll.isAttachedToWindow()&&root.isShown()&&scroll.isShown()
                &&root.isLaidOut()&&scroll.isLaidOut()&&!root.isLayoutRequested()&&!scroll.isLayoutRequested()
                &&root.getWidth()>0&&root.getHeight()>0&&scroll.getWidth()>0&&scroll.getHeight()>0&&a.contentScroll.getScrollY()==0;
    }
    private static String initialLegalViewState(MainActivity a){
        View root=a.root,scroll=a.contentScroll;
        return "resumed="+a.resumed+", legal="+"legal_accept".equals(a.page)+", accepted="+LegalScreen.accepted(a.prefs)
                +", focus="+a.getWindow().getDecorView().hasWindowFocus()+", dialogs="+a.dialogs.size()+", locked="+(a.gate!=null&&a.gate.locked)
                +", titleShown="+(a.screenTitle!=null&&a.screenTitle.isShown())
                +", root="+(root==null?"none":root.getWidth()+"x"+root.getHeight()+"/attached:"+root.isAttachedToWindow()+"/shown:"+root.isShown()+"/laidout:"+root.isLaidOut()+"/layout-request:"+root.isLayoutRequested())
                +", scroll="+(scroll==null?"none":scroll.getWidth()+"x"+scroll.getHeight()+"/attached:"+scroll.isAttachedToWindow()+"/shown:"+scroll.isShown()+"/laidout:"+scroll.isLaidOut()+"/layout-request:"+scroll.isLayoutRequested()+"/offset:"+scroll.getScrollY());
    }
    private void acceptTermsWithNativeScroll(MainActivity a)throws Exception {
        require(!LegalScreen.accepted(a.prefs),"fresh legal screen at short 150% size");
        try{
            // page is set by base() before the window's first actual frame.
            // Capture the untouched legal page only after Android has attached,
            // focused, laid out, and committed the frame, never before scrolling.
            helper.await("initial legal page ready to draw",()->initialLegalViewReady(a),()->initialLegalViewState(a));
            committedFrame(a);
            Rect[] viewport={null};
            helper.ui("committed untouched initial legal page",()->{
                require(initialLegalViewReady(a),"initial legal page remains attached, focused and unscrolled");
                viewport[0]=visibleOnScreen(a.contentScroll);
                require(viewport[0]!=null&&viewport[0].width()>0&&viewport[0].height()>0,"actual initial legal viewport");
                android.util.Log.i("RakFoldLayout","FOLD_SHORT_ONBOARDING initial legal frame committed "+viewport[0].flattenToString());
            });
            recordBitmap("short-landscape-large-first-run",viewport[0]);
            int gestures=nativeFirstRunTap(a,"legal_accept","Принимаю условия","consent",100);
            helper.await("native legal tap persists acceptance",()->LegalScreen.accepted(a.prefs)&&!"legal_accept".equals(a.page));
            helper.ui(()->android.util.Log.i("RakFoldLayout","FOLD_SHORT_ONBOARDING accepted via native touch after "
                +gestures+" gestures, screen="+a.page+", demo="+a.demo()));
            committedFrame(a);
            recordBitmap("short-landscape-large-after-consent");
            if(!a.demo()){
                helper.await("offline onboarding after native acceptance",()->"onboarding".equals(a.page)
                    &&!a.haConfigured()&&!a.smsConfigured());
                int demoGestures=nativeFirstRunTap(a,"onboarding","Демонстрационный режим","demo",35);
                android.util.Log.i("RakFoldLayout","FOLD_SHORT_ONBOARDING native demo entry after "+demoGestures+" gestures");
            }
            helper.await("demo after real first-run actions",()->LegalScreen.accepted(a.prefs)&&a.demo()&&"cloud".equals(a.page));
        }catch(Exception|AssertionError failure){
            helper.ui(()->android.util.Log.w("RakFoldLayout","FOLD_SHORT_ONBOARDING failed at screen="
                +a.page+" accepted="+LegalScreen.accepted(a.prefs)+" demo="+a.demo()
                +" focused="+a.getWindow().getDecorView().hasWindowFocus()
                +" scrollY="+(a.contentScroll==null?-1:a.contentScroll.getScrollY())));
            recordBitmap("short-landscape-large-first-run-blocked");
            throw failure;
        }
    }

    private int nativeFirstRunTap(MainActivity a,String page,String label,String stage,int limit)throws Exception {
        for(int pass=0;pass<=limit;pass++){
            Rect[] candidate=new Rect[1];final int gesture=pass;
            int[] scroll=new int[4];
            helper.ui("short first-run "+stage+" target",()->{
                require(page.equals(a.page)&&a.contentScroll!=null,"expected native "+page+" page");
                candidate[0]=visibleFirstRunTarget(a,label);
                if(candidate[0]!=null)return;
                Rect frame=visibleOnScreen(a.contentScroll);
                require(frame!=null&&frame.height()>=a.dp(48),"scrollable "+stage+" viewport");
                View item=RakOfflineVisualProbe.textView(a.root,label);
                require(item!=null&&item.isEnabled(),"correct enabled "+stage+" entry");
                scroll[0]=frame.left+frame.width()/4;
                boolean above=bounds(item).centerY()<frame.top+frame.height()/2;
                scroll[1]=above?frame.top+frame.height()/8:frame.top+frame.height()*7/8;
                scroll[2]=(above?-1:1)*frame.height()*2/3;
                scroll[3]=a.contentScroll.getScrollY();
                if(gesture%8==0)android.util.Log.i("RakFoldLayout","FOLD_SHORT_ONBOARDING "+stage
                    +" scroll gesture="+gesture+" scrollY="+scroll[3]);
            });
            if(candidate[0]!=null){
                // ScrollView legitimately consumes ACTION_DOWN while a previous fling is still moving.
                // Require observed stationary bounds and actual window focus before the physical tap.
                final String[] prior={""};final long[] stableSince={-1L};
                final Rect[] finalHit={null};
                helper.await("stationary focused "+stage+" target",()->{
                    Rect hit=visibleFirstRunTarget(a,label);
                    String state=hit!=null&&a.getWindow().getDecorView().hasWindowFocus()
                        ?hit.flattenToString()+":"+a.contentScroll.getScrollY():"";
                    long now=android.os.SystemClock.uptimeMillis();
                    if(state.isEmpty()||!state.equals(prior[0])){prior[0]=state;stableSince[0]=now;return false;}
                    if(now-stableSince[0]<230)return false;
                    finalHit[0]=hit;return true;
                });
                committedFrame(a);
                helper.ui(()->{
                    Rect actual=visibleFirstRunTarget(a,label);
                    require(actual!=null&&actual.equals(finalHit[0])&&a.getWindow().getDecorView().hasWindowFocus(),"untouched stationary tap target");
                    android.util.Log.i("RakFoldLayout","FOLD_SHORT_ONBOARDING "+stage+" target="+actual.flattenToString()
                        +" focused=true scrollY="+a.contentScroll.getScrollY());
                });
                recordBitmap("short-landscape-large-"+stage+"-target");
                long down=android.os.SystemClock.uptimeMillis();
                helper.nativeTouch(down,android.view.MotionEvent.ACTION_DOWN,finalHit[0].centerX(),finalHit[0].centerY());
                helper.nativeTouch(down,android.view.MotionEvent.ACTION_UP,finalHit[0].centerX(),finalHit[0].centerY());
                return pass;
            }
            if(pass==limit)break;
            long down=android.os.SystemClock.uptimeMillis();
            helper.nativeTouch(down,android.view.MotionEvent.ACTION_DOWN,scroll[0],scroll[1]);
            for(int step=1;step<=5;step++){
                Thread.sleep(19);
                helper.nativeTouch(down,android.view.MotionEvent.ACTION_MOVE,scroll[0],scroll[1]-scroll[2]*step/5);
            }
            helper.nativeTouch(down,android.view.MotionEvent.ACTION_UP,scroll[0],scroll[1]-scroll[2]);
            Thread.sleep(140);
        }
        throw new AssertionError("short 150% "+stage+" target not reachable through native scrolling");
    }

    private static Rect visibleFirstRunTarget(MainActivity a,String label){
        View item=RakOfflineVisualProbe.textView(a.root,label);
        require(item!=null&&item.isEnabled(),"expected enabled "+label);
        if("Принимаю условия".equals(label))require(item instanceof android.widget.Button&&item.isClickable(),"legal acceptance button");
        else{
            View host=item;while(!host.isClickable()&&host.getParent() instanceof View)host=(View)host.getParent();
            require(host.isClickable(),"explicit demo card is clickable");
            if(visibleOnScreen(item)==null)return null;
            item=host;
        }
        Rect hit=visibleOnScreen(item);
        return hit!=null&&hit.width()>=a.dp(48)&&hit.height()>=a.dp(40)?hit:null;
    }

    private static Rect visibleOnScreen(View v){
        Rect clip=new Rect();
        if(!v.getLocalVisibleRect(clip)||clip.isEmpty())return null;
        int[] point=new int[2];v.getLocationOnScreen(point);
        clip.offset(point[0]-v.getScrollX(),point[1]-v.getScrollY());return clip;
    }

    private void committedFrame(MainActivity a)throws Exception {
        java.util.concurrent.CountDownLatch rendered=new java.util.concurrent.CountDownLatch(1);
        helper.ui("next displayed frame",()->{
            View decor=a.getWindow().getDecorView();
            require(decor.isHardwareAccelerated(),"native hardware frame");
            decor.getViewTreeObserver().registerFrameCommitCallback(rendered::countDown);
            decor.invalidate();
        });
        require(rendered.await(3,java.util.concurrent.TimeUnit.SECONDS),"frame submitted");
        java.util.concurrent.CountDownLatch after=new java.util.concurrent.CountDownLatch(1);
        helper.ui(()->a.getWindow().getDecorView().postOnAnimation(()->a.getWindow().getDecorView().postOnAnimation(after::countDown)));
        require(after.await(3,java.util.concurrent.TimeUnit.SECONDS),"frame displayed");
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
