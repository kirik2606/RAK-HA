package ru.rak.ha;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Fresh disposable emulator, only the in-memory demo. No server, no commands. */
final class RakOfflineVisualProbe {
    final Instrumentation instrumentation;
    final Context context;
    RakOfflineVisualProbe(Instrumentation i, Context c){instrumentation=i;context=c;}
    static void require(boolean value){if(!value)throw new AssertionError("Offline visual assertion");}
    // Bounded method-only stack before the input watchdog fires.
    void ui(Runnable check){ui("readiness",check);}
    void ui(String stage,Runnable check){
        AtomicReference<Throwable> error=new AtomicReference<>();
        AtomicBoolean finished=new AtomicBoolean();
        Thread main=android.os.Looper.getMainLooper().getThread();
        Thread watchdog=new Thread(()->{
            try{Thread.sleep(3000);}catch(InterruptedException ignored){return;}
            if(!finished.get()){
                android.util.Log.w("RakOfflineVisual","Slow UI stage: "+stage);
                StackTraceElement[] frames=main.getStackTrace();
                for(int n=0;n<Math.min(24,frames.length);n++)
                    android.util.Log.w("RakOfflineVisual",frames[n].getClassName()+"."+frames[n].getMethodName()+":"+frames[n].getLineNumber());
            }
        },"offline-visual-watchdog");
        watchdog.setDaemon(true);watchdog.start();
        try{instrumentation.runOnMainSync(()->{try{check.run();}catch(Throwable failure){error.set(failure);}});}
        finally{finished.set(true);watchdog.interrupt();}
        if(error.get()!=null)throw new AssertionError("Offline UI: "+stage,error.get());
    }
    static boolean click(View v,String label){if(v instanceof android.widget.CompoundButton&&label.contentEquals(((android.widget.CompoundButton)v).getText())){android.widget.CompoundButton toggle=(android.widget.CompoundButton)v;boolean before=toggle.isChecked();toggle.performClick();return toggle.isChecked()!=before;}if(v instanceof android.widget.Button&&label.contentEquals(((android.widget.Button)v).getText()))return v.performClick();if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(click(g.getChildAt(i),label))return true;}return false;}
    static boolean clickDialog(MainActivity a,String label){for(android.app.Dialog d:new java.util.ArrayList<>(a.dialogs))if(d.isShowing()&&click(d.getWindow().getDecorView(),label))return true;return false;}
    static View described(View v,String label){
        if(label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View found=described(g.getChildAt(i),label);if(found!=null)return found;}}
        return null;
    }
    static View dialogControl(MainActivity a,String label){
        for(android.app.Dialog d:new java.util.ArrayList<>(a.dialogs))if(d.isShowing()){View v=described(d.getWindow().getDecorView(),label);if(v!=null)return v;}
        return null;
    }
    static View textView(View view,String label){
        if(view instanceof android.widget.TextView&&label.contentEquals(((android.widget.TextView)view).getText()))return view;
        if(view instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View found=textView(group.getChildAt(i),label);if(found!=null)return found;}}
        return null;
    }
    static boolean clickEntry(View root,String label){
        View view=textView(root,label);
        while(view!=null){if(view.isClickable())return view.performClick();android.view.ViewParent parent=view.getParent();view=parent instanceof View?(View)parent:null;}
        return false;
    }
    static android.widget.EditText editText(View v,String hint){
        if(v instanceof android.widget.EditText&&(hint==null||hint.contentEquals(((android.widget.EditText)v).getHint())))return (android.widget.EditText)v;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++){android.widget.EditText found=editText(g.getChildAt(i),hint);if(found!=null)return found;}}
        return null;
    }
    static View shownDialog(MainActivity a){
        for(android.app.Dialog d:a.dialogs)if(d.isShowing())return d.getWindow().getDecorView();
        throw new AssertionError("Expected app dialog");
    }
    MainActivity launch(){
        return (MainActivity)instrumentation.startActivitySync(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private static boolean windowFocused(MainActivity a){
        View decor=a.getWindow()==null?null:a.getWindow().peekDecorView();
        return decor!=null&&decor.hasWindowFocus();
    }
    void declineFreshLegal()throws Exception{
        MainActivity declined=launch();
        instrumentation.waitForIdleSync();
        ui("decline-first-use",()->{
            require("legal_accept".equals(declined.page));
            require(click(declined.root,"Не принимаю — выйти"));
            require(declined.isFinishing()&&!LegalScreen.accepted(declined.prefs)&&!declined.demo());
        });
        // Finishing posts lifecycle/window work; main-queue idle is not proof
        // that Android has destroyed the old Activity and released its focus.
        await("declined-activity-destroyed",()->declined.isDestroyed()&&!declined.resumed&&!windowFocused(declined),
                ()->"finishing="+declined.isFinishing()+", destroyed="+declined.isDestroyed()+", resumed="+declined.resumed+", focus="+windowFocused(declined));
    }
    void await(String stage,java.util.function.BooleanSupplier condition)throws Exception{await(stage,condition,null);}
    void await(String stage,java.util.function.BooleanSupplier condition,java.util.function.Supplier<String> diagnostics)throws Exception{
        long until=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<until){
            AtomicBoolean pass=new AtomicBoolean();ui(stage,()->pass.set(condition.getAsBoolean()));if(pass.get())return;Thread.sleep(70);
        }
        // stage is a compile-time label of a local demo probe; no vehicle, IDs or UI text.
        android.os.Bundle status=new android.os.Bundle();status.putString("demo_timeout",stage);
        if(diagnostics!=null){AtomicReference<String> details=new AtomicReference<>();ui("timeout-diagnostics",()->details.set(diagnostics.get()));status.putString("demo_focus",details.get());android.util.Log.w("RakOfflineVisual","Synthetic demo focus "+stage+": "+details.get());}
        instrumentation.sendStatus(1,status);android.util.Log.w("RakOfflineVisual","Synthetic wait timed out: "+stage);
        throw new AssertionError("Timed out: "+stage);
    }
    static HoldButton engine(MainActivity a){
        android.widget.LinearLayout row=a.cloud.primaryActionRow;
        return (HoldButton)row.getChildAt(0);
    }
    static void touch(HoldButton button,long down,int action,float x,float y){
        android.view.MotionEvent e=android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);
        try{button.dispatchTouchEvent(e);}finally{e.recycle();}
    }
    void nativeTouch(long down,int action,int x,int y){
        android.view.MotionEvent e=android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);
        e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        try{require(instrumentation.getUiAutomation().injectInputEvent(e,true));}finally{e.recycle();}
    }
    /** A measured but clipped tile is not a touch target. Scroll the actual pane as a user would. */
    int[] visibleEngine(MainActivity a)throws Exception{
        int[] target=new int[2];
        for(int pass=0;pass<=4;pass++){
            AtomicBoolean usable=new AtomicBoolean();int[] scroll=new int[3];final int attempt=pass;
            ui("visible-primary-control",()->{
                HoldButton b=engine(a);android.graphics.Rect visible=new android.graphics.Rect();int[] at=new int[2];
                require(b.hasWindowFocus()&&b.isEnabled());
                b.getLocationOnScreen(at);boolean onScreen=b.getLocalVisibleRect(visible)&&!visible.isEmpty();
                android.util.Log.i("RakOfflineVisual","Synthetic action viewport: layout="+a.cloud.autostartLayout+
                    ", attempt="+attempt+", tileY="+at[1]+", visible="+(onScreen?visible.height():0));
                if(onScreen&&visible.width()>=a.dp(32)&&visible.height()>=a.dp(32)){
                    target[0]=at[0]+visible.centerX()-b.getScrollX();target[1]=at[1]+visible.centerY()-b.getScrollY();usable.set(true);return;
                }
                View pane=b;
                while(!(pane instanceof android.widget.ScrollView)&&pane.getParent() instanceof View)pane=(View)pane.getParent();
                require(pane instanceof android.widget.ScrollView&&pane.getLocalVisibleRect(visible));pane.getLocationOnScreen(at);
                // getLocalVisibleRect includes the scrollable view's content origin, not its viewport origin.
                visible.offset(-pane.getScrollX(),-pane.getScrollY());
                require(!visible.isEmpty()&&visible.left>=0&&visible.top>=0&&visible.right<=pane.getWidth()&&visible.bottom<=pane.getHeight());
                scroll[0]=at[0]+visible.left+visible.width()*(attempt%2==0?1:4)/5;
                scroll[1]=at[1]+visible.top+visible.height()*7/8;scroll[2]=visible.height()*2/3;
            });
            if(usable.get())return target;
            require(pass<4&&scroll[2]>0);
            long start=SystemClock.uptimeMillis();
            nativeTouch(start,android.view.MotionEvent.ACTION_DOWN,scroll[0],scroll[1]);
            for(int step=1;step<=5;step++){Thread.sleep(55);nativeTouch(start,android.view.MotionEvent.ACTION_MOVE,scroll[0],scroll[1]-scroll[2]*step/5);}
            nativeTouch(start,android.view.MotionEvent.ACTION_UP,scroll[0],scroll[1]-scroll[2]);
            Thread.sleep(450);
        }
        throw new AssertionError("Primary control cannot be reached by scrolling");
    }
    private static boolean demoDashboardFocused(MainActivity a,CloudScreen c){
        return c!=null&&a.cloud==c&&a.resumed&&a.demo()&&!a.isFinishing()&&!a.isDestroyed()&&"cloud".equals(a.page)
                &&c.attached&&c.ready&&a.gate!=null&&!a.gate.locked&&a.dialogs.isEmpty()&&windowFocused(a);
    }
    private static String dashboardFocusState(MainActivity a,CloudScreen c){
        return "resumed="+a.resumed+", finishing="+a.isFinishing()+", destroyed="+a.isDestroyed()+", focus="+windowFocused(a)
                +", dashboard="+"cloud".equals(a.page)+", demo="+a.demo()+", sameCloud="+(a.cloud==c)+", attached="+(c!=null&&c.attached)
                +", ready="+(c!=null&&c.ready)+", locked="+(a.gate!=null&&a.gate.locked)+", dialogs="+a.dialogs.size()+", banner="+(a.actionBanner!=null);
    }
    private static boolean metricPaneFocused(MainActivity a,CloudScreen c){
        if(!demoDashboardFocused(a,c)||!c.metricsPage||c.hero==null||c.hero.selected!=1||c.hero.settling||c.hero.progress!=0
                ||c.heroMetrics==null||!c.heroMetrics.isShown()||!c.heroMetrics.isAttachedToWindow()||c.heroCards.size()!=6)return false;
        for(View card:c.heroCards)if(!card.isAttachedToWindow()||!card.isShown()||!card.hasWindowFocus()||card.getWidth()<=0||card.getHeight()<=0)return false;
        return true;
    }
    private static String metricPaneState(MainActivity a,CloudScreen c){
        StringBuilder report=new StringBuilder(dashboardFocusState(a,c)).append(", metricPage=").append(c.metricsPage)
                .append(", heroPage=").append(c.hero==null?-1:c.hero.selected).append(", settling=").append(c.hero!=null&&c.hero.settling)
                .append(", progress=").append(c.hero==null?0:c.hero.progress).append(", paneShown=").append(c.heroMetrics!=null&&c.heroMetrics.isShown())
                .append(", paneAttached=").append(c.heroMetrics!=null&&c.heroMetrics.isAttachedToWindow()).append(", cards=").append(c.heroCards.size());
        for(int i=0;i<c.heroCards.size();i++){View v=c.heroCards.get(i);report.append(", card").append(i).append("=").append(v.getWidth()).append("x").append(v.getHeight())
                .append("/attached:").append(v.isAttachedToWindow()).append("/shown:").append(v.isShown()).append("/focus:").append(v.hasWindowFocus());}
        return report.toString();
    }
    private void awaitMetricPane(MainActivity a,CloudScreen c,String stage)throws Exception{
        await(stage,()->metricPaneFocused(a,c),()->metricPaneState(a,c));
    }
    void fifthMetricHistory(MainActivity a)throws Exception{
        final CloudScreen c=a.cloud;
        final String pref=c.slotPref(false,4);
        final String saved=c.p.getString(pref,null);
        final boolean wasMetrics=c.metricsPage;
        CustomSensors.Binding[] bindings=new CustomSensors.Binding[SensorExpression.MAX_VARS];
        bindings[0]=CustomSensors.Binding.number("12");
        CustomSensors.Definition d=new CustomSensors.Definition(CustomSensors.newId(),"Route fixture","Fixture","V","A","gauge",2,false,bindings);
        try{
            await("dashboard before fifth metric pane",()->demoDashboardFocused(a,c),()->dashboardFocusState(a,c));
            ui("fifth-hero-gsm",()->{c.closeHistory();c.p.edit().putString(pref,"gsm_level").commit();c.metricsPage=true;c.switchHero();c.render();});
            awaitMetricPane(a,c,"fifth metric pane");
            ui("fifth hero short tap opens GSM history",()->{
                String id=c.slotEntity("gsm_level").optString("entity_id");tapMetric(c.heroCards.get(4));
                require(c.history!=null&&!c.history.journal&&c.history.ids.equals(java.util.Collections.singletonList(id)));
            });
            awaitDemoFocus(a,"GSM history dialog focus",true);
            ui("close GSM history and set custom source",()->{c.closeHistory();require(c.customSensors.save(d));c.p.edit().putString(pref,d.id).commit();c.render();});
            awaitMetricPane(a,c,"custom fifth metric pane");
            ui("fifth hero custom tap opens editor",()->{
                require(c.slotEntity(d.id)!=null);tapMetric(c.heroCards.get(4));
                require(c.history==null);
            });
            awaitDemoFocus(a,"custom metric editor focus",true);
            ui("cancel custom metric editor",()->require(clickDialog(a,"Отмена")));
            awaitMetricPane(a,c,"return from custom editor");
            ui("accessible fifth hero click opens same editor",()->{require(c.heroCards.get(4).performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,null)&&c.history==null);});
            awaitDemoFocus(a,"accessible custom editor focus",true);
            ui("cancel accessible custom editor",()->require(clickDialog(a,"Отмена")));
            awaitMetricPane(a,c,"return from accessible editor");
            ui("long press chooses sensor, not history",()->{require(c.heroCards.get(4).performLongClick()&&c.history==null&&!a.dialogs.isEmpty());});
            awaitDemoFocus(a,"metric picker focus",true);
            ui("cancel metric picker",()->require(clickDialog(a,"Отмена")));
            awaitMetricPane(a,c,"return from metric picker");
            ui("body journal remains separate",()->{c.metricsPage=false;c.switchHero();c.openSlotHistory(true,4);require(c.history!=null&&c.history.journal);});
            awaitDemoFocus(a,"body journal dialog focus",true);
            ui("close body journal",c::closeHistory);
            await("dashboard after body journal",()->demoDashboardFocused(a,c),()->dashboardFocusState(a,c));
        }finally{ui("restore metric route fixture",()->{c.closeHistory();for(android.app.Dialog dialog:new java.util.ArrayList<>(a.dialogs))dialog.dismiss();c.customSensors.remove(d.id);if(saved==null)c.p.edit().remove(pref).commit();else c.p.edit().putString(pref,saved).commit();c.metricsPage=wasMetrics;c.switchHero();c.render();});}
    }
    private static void tapMetric(View card){
        long began=SystemClock.uptimeMillis();float x=card.getWidth()/2f,y=card.getHeight()/2f;
        for(int action:new int[]{android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP}){
            android.view.MotionEvent event=android.view.MotionEvent.obtain(began,SystemClock.uptimeMillis(),action,x,y,0);
            try{require(card.dispatchTouchEvent(event));}finally{event.recycle();}
        }
    }
    private static boolean demoControlFocused(MainActivity a){
        if(!a.resumed||!a.demo()||!"cloud".equals(a.page)||a.cloud==null||!a.cloud.attached
                ||a.gate==null||a.gate.locked||!a.dialogs.isEmpty()||!a.getWindow().getDecorView().hasWindowFocus())return false;
        android.widget.LinearLayout row=a.cloud.primaryActionRow;
        if(row==null||!(row.getChildAt(0) instanceof HoldButton))return false;
        HoldButton b=engine(a);
        return b.isAttachedToWindow()&&b.isShown()&&b.hasWindowFocus()&&b.getWidth()>0&&b.getHeight()>0;
    }
    private static boolean demoDialogFocused(MainActivity a){
        if(!a.resumed||a.dialogs.size()!=1)return false;
        android.app.Dialog dialog=a.dialogs.iterator().next();
        if(!dialog.isShowing()||dialog.getWindow()==null)return false;
        View decor=dialog.getWindow().getDecorView();
        return decor.isAttachedToWindow()&&decor.isShown()&&decor.hasWindowFocus()&&decor.getWidth()>0&&decor.getHeight()>0;
    }
    private void awaitDemoFocus(MainActivity a,String stage,boolean modal)throws Exception{
        try{await(stage,()->modal?demoDialogFocused(a):demoControlFocused(a));}
        catch(AssertionError timeout){
            // No label, identifier or private data: distinguish a blocked window
            // (including a surviving modal) from an unmeasured/detached control.
            ui("demo-focus-diagnostics",()->{
                int shown=0,focused=0;
                for(android.app.Dialog d:a.dialogs)if(d.isShowing()){
                    shown++;if(d.getWindow()!=null&&d.getWindow().getDecorView().hasWindowFocus())focused++;
                }
                android.widget.LinearLayout row=a.cloud==null?null:a.cloud.primaryActionRow;
                View b=row==null?null:row.getChildAt(0);
                String details="resumed="+a.resumed+", dashboard="+"cloud".equals(a.page)+", appFocus="+a.getWindow().getDecorView().hasWindowFocus()
                        +", dialogs="+a.dialogs.size()+", showing="+shown+", focused="+focused+", banner="+(a.actionBanner!=null)
                        +", locked="+(a.gate!=null&&a.gate.locked)+", attached="+(b!=null&&b.isAttachedToWindow())
                        +", shownControl="+(b!=null&&b.isShown())+", controlFocus="+(b!=null&&b.hasWindowFocus())
                        +", enabled="+(b!=null&&b.isEnabled())+", size="+(b==null?"none":b.getWidth()+"x"+b.getHeight());
                android.util.Log.w("RakOfflineVisual","Synthetic demo focus "+stage+": "+details);
                android.os.Bundle status=new android.os.Bundle();status.putString("demo_focus",details);instrumentation.sendStatus(1,status);
            });
            throw timeout;
        }
    }
    void demoActions(MainActivity a)throws Exception{
        awaitDemoFocus(a,"demo-initial-control-focus",false);
        visibleEngine(a);
        ui("demo-open-confirmation-for-cancel",()->{
            require(engine(a).isEnabled()&&"Автозапуск".contentEquals(engine(a).getText()));
            require(engine(a).performClick());
        });
        awaitDemoFocus(a,"demo-cancel-dialog-focus",true);
        ui("demo-tap-confirm-cancel",()->require(clickDialog(a,"Отмена")));
        // Dismissal posts the listener and window focus restores asynchronously.
        // A real user cannot open the next modal before the old window is gone.
        // Keep both modal round trips separate, even when animations are disabled.
        awaitDemoFocus(a,"demo-return-after-cancel",false);
        ui("demo-open-confirmation-for-send",()->{
            require(a.cloud.waitingKey().isEmpty()&&engine(a).isEnabled()&&"Автозапуск".contentEquals(engine(a).getText()));
            require(engine(a).performClick());
        });
        awaitDemoFocus(a,"demo-confirm-dialog-focus",true);
        ui("demo-tap-confirm-send",()->{
            require(clickDialog(a,"Подтвердить"));
            require("autolaunch_on".equals(a.cloud.waitingKey())&&!engine(a).isEnabled());
        });
        await("demo-start-result",()->a.cloud.waitingKey().isEmpty()&&"Отменить запуск".contentEquals(engine(a).getText()));
        awaitDemoFocus(a,"demo-control-focus",false);
        ui("demo-hold-cancel",()->{
            HoldButton b=engine(a);long down=SystemClock.uptimeMillis();float x=b.getWidth()/2f,y=b.getHeight()/2f;
            touch(b,down,android.view.MotionEvent.ACTION_DOWN,x,y);require(b.tracking);
            touch(b,down,android.view.MotionEvent.ACTION_CANCEL,x,y);require(!b.tracking&&a.cloud.waitingKey().isEmpty());
        });
        int[] target=visibleEngine(a);long down=SystemClock.uptimeMillis();
        nativeTouch(down,android.view.MotionEvent.ACTION_DOWN,target[0],target[1]);
        try{
            ui("demo-hold-start",()->require(engine(a).tracking));
            await("demo-hold-sends-once",()->"autolaunch_off".equals(a.cloud.waitingKey())&&a.dialogs.isEmpty());
        }finally{nativeTouch(down,android.view.MotionEvent.ACTION_UP,target[0],target[1]);}
        await("demo-stop-result",()->a.cloud.waitingKey().isEmpty()&&"Автозапуск".contentEquals(engine(a).getText()));
    }
    void firstSmsCar(MainActivity a){
        require(click(a.dashboardPanes.controls,"Подключить мой автомобиль")&&"onboarding".equals(a.page));
        for(String label:VehicleProfiles.SETUP_LABELS)require(textView(a.root,label)!=null);
        require(clickEntry(a.root,VehicleProfiles.SETUP_LABELS[1]));
        require(clickDialog(a,"Отмена")&&"onboarding".equals(a.page)&&!VehicleProfiles.drafting(a.prefs));
        require(clickEntry(a.root,VehicleProfiles.SETUP_LABELS[5])&&"sms_settings".equals(a.page)&&VehicleProfiles.drafting(a.prefs));
        require(click(a.root,"Сохранить настройки")&&a.smsPhoneField.getError()!=null);
        require(click(a.root,"Выбрать производителя и модель")&&clickDialog(a,SmsProtocol.name(SmsProtocol.TEC)));
        a.smsPhoneField.setText("+12025550123");
        android.widget.EditText pin=editText(a.root,"Введите код");require(pin!=null);pin.setText("1234");
        require(click(a.root,"Сохранить настройки")&&a.draftFinishDialog!=null);
        android.widget.EditText name=editText(shownDialog(a),null);require(name!=null);name.setText("Синтетический автомобиль");
        require(clickDialog(a,"Готово")&&"controls".equals(a.page)&&!a.demo()&&!VehicleProfiles.drafting(a.prefs)&&a.smsConfigured());
        String id=VehicleProfiles.active(a.prefs),token=VehicleProfiles.token(a.prefs);
        require(VehicleProfiles.ids(a.prefs).size()==1&&"Синтетический автомобиль".equals(VehicleProfiles.label(a.prefs,id)));
        a.settings();
        require(clickEntry(a.root,"Мои автомобили")&&"vehicle_profiles".equals(a.page));
        require(clickEntry(a.root,"Добавить автомобиль")&&clickDialog(a,VehicleProfiles.SETUP_LABELS[5])&&"sms_settings".equals(a.page));
        require(a.handleInternalBack()&&clickDialog(a,"Отменить добавление")&&VehicleProfiles.current(a.prefs,token)&&VehicleProfiles.ids(a.prefs).size()==1);
        require("vehicle_profiles".equals(a.page));
        View trash=described(a.root,"Удалить автомобиль Синтетический автомобиль");require(trash!=null&&trash.performClick());
        require(clickDialog(a,"Отмена")&&VehicleProfiles.current(a.prefs,token)&&VehicleProfiles.ids(a.prefs).size()==1);
        trash=described(a.root,"Удалить автомобиль Синтетический автомобиль");require(trash!=null&&trash.performClick());
        require(clickDialog(a,"Удалить")&&"no_vehicles".equals(a.page)&&VehicleProfiles.ids(a.prefs).isEmpty());
        require(clickEntry(a.root,"Демонстрационный режим")&&a.demo()&&"cloud".equals(a.page));
    }
    void safeFrame(MainActivity a){
        if(android.os.Build.VERSION.SDK_INT<35)return;
        require(a.bannerHost!=null&&a.bannerHost.getWidth()>0&&a.bannerHost.getHeight()>0);
        androidx.core.view.WindowInsetsCompat insets=androidx.core.view.ViewCompat.getRootWindowInsets(a.bannerHost);
        require(insets!=null);
        androidx.core.graphics.Insets bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()|
                androidx.core.view.WindowInsetsCompat.Type.displayCutout());
        require(a.bannerHost.getPaddingLeft()>=bars.left&&a.bannerHost.getPaddingTop()>=bars.top
                &&a.bannerHost.getPaddingRight()>=bars.right&&a.bannerHost.getPaddingBottom()>=bars.bottom);
        View shell=a.bannerHost.getChildAt(0);
        require(shell.getTop()>=a.bannerHost.getPaddingTop()&&shell.getBottom()<=a.bannerHost.getHeight()-a.bannerHost.getPaddingBottom());
    }
    void tecelAutostartReadout(MainActivity a){
        CloudScreen fixture=new CloudScreen(a);
        fixture.selected="synthetic-tecel-selected";
        long wall=System.currentTimeMillis(),elapsed=2000;
        try{
            fixture.observeTecelAutostart("synthetic-tecel-other",new org.json.JSONObject().put("autolaunch","EnabledStarted"),elapsed,wall);
            fixture.observeTecelAutostart(fixture.selected,new org.json.JSONObject().put("rpm",1200),elapsed,wall);
            AutostartState unknown=fixture.tecelAutostartState(true,true,true,elapsed);
            require(unknown.phase==AutostartState.Phase.UNKNOWN&&unknown.action(true)==AutostartState.NONE);
            fixture.observeTecelAutostart(fixture.selected,new org.json.JSONObject().put("autolaunch","EnabledNormalStop"),elapsed+1000,wall+1000);
            AutostartState off=fixture.tecelAutostartState(false,false,true,elapsed+1000);
            require(off.phase==AutostartState.Phase.OFF&&off.action(true)==AutostartState.START);
            fixture.observeTecelAutostart(fixture.selected,new org.json.JSONObject().put("autolaunch","EnabledStarting"),elapsed+2000,wall+2000);
            AutostartState starting=fixture.tecelAutostartState(true,false,true,elapsed+2000);
            require(starting.phase==AutostartState.Phase.STARTING&&starting.action(true)==AutostartState.NONE);
            a.cloud.renderAutostart(starting);
            require(a.cloud.remoteStatus.getText().toString().toLowerCase(java.util.Locale.ROOT).contains("запускается"));
            fixture.observeTecelAutostart(fixture.selected,new org.json.JSONObject().put("autolaunch","EnabledStarted"),elapsed+3000,wall+3000);
            AutostartState started=fixture.tecelAutostartState(true,true,true,elapsed+3000);
            require(started.phase==AutostartState.Phase.ON&&started.action(true)==AutostartState.STOP&&started.seconds==null&&started.minutes==null);
            a.cloud.renderAutostart(started);
            require(a.cloud.remoteStatus.getText().toString().toLowerCase(java.util.Locale.ROOT).contains("активен"));
            require(a.cloud.engineStatus.getText().toString().toLowerCase(java.util.Locale.ROOT).contains("работает"));
            fixture.observeTecelAutostart(fixture.selected,new org.json.JSONObject().put("autolaunch",org.json.JSONObject.NULL),elapsed+4000,wall+4000);
            require(fixture.tecelAutostartState(false,false,true,elapsed+4000).action(true)==AutostartState.NONE);
            fixture.disconnect("Synthetic disconnect");
            require(fixture.tecelAutostartState(null,null,true,elapsed+4000).phase==AutostartState.Phase.UNKNOWN);
        }catch(org.json.JSONException failure){throw new AssertionError(failure);}
        finally{a.cloud.renderAutostart(a.cloud.autostartStatus());}
    }
    static boolean unavailableWithoutLast(android.widget.TextView view){
        String visible=view.getText().toString().toLowerCase(java.util.Locale.ROOT);
        CharSequence description=view.getContentDescription();
        String accessible=description==null?visible:description.toString().toLowerCase(java.util.Locale.ROOT);
        return visible.contains("нет данных")&&accessible.contains("нет данных")
            &&!visible.contains("последн")&&!accessible.contains("последн");
    }
    void unavailableVehicleReadouts(MainActivity a){
        CloudScreen cloud=a.cloud;
        AutostartState disconnected=new AutostartState(true,true,true,null,AutostartState.Phase.ON,
            AutostartState.Readiness.LEGACY,false,true,123,null);
        cloud.renderAutostart(disconnected);
        require(unavailableWithoutLast(cloud.ignitionStatus));
        require(unavailableWithoutLast(cloud.engineStatus));
        require(unavailableWithoutLast(cloud.remoteStatus));
        require(!cloud.remoteStatus.getText().toString().contains("02:03")&&disconnected.action()==AutostartState.NONE);
        AutostartState connected=new AutostartState(true,true,true,null,AutostartState.Phase.ON,
            AutostartState.Readiness.LEGACY,true,true,123,null);
        cloud.renderAutostart(connected);
        require(cloud.remoteStatus.getText().toString().contains("02:03")&&connected.action()==AutostartState.STOP);
        boolean connectedBefore=DemoSession.on("connection");
        try{
            DemoSession.binary("connection",false);
            DemoSession.load(cloud);
            cloud.renderVehicleStatus();
            String footer=cloud.doorSummary.getText().toString().toLowerCase(java.util.Locale.ROOT);
            require(footer.contains("данные неактуальны")&&!footer.contains("последн"));
            String diagram=cloud.diagram.getContentDescription().toString().toLowerCase(java.util.Locale.ROOT);
            require(diagram.contains("данные неактуальны")&&!diagram.contains("последн"));
        }finally{
            DemoSession.binary("connection",connectedBefore);DemoSession.load(cloud);cloud.render();
        }
    }
    void haRpmTileUsesFreshEvidence(MainActivity a){
        android.content.SharedPreferences prefs=a.getSharedPreferences("settings",0);
        boolean demo=prefs.getBoolean(DemoSession.FLAG,false);
        String source=prefs.getString("online_source",null);
        try{
            require(prefs.edit().putBoolean(DemoSession.FLAG,false).putString("online_source","ha").commit());
            require(!a.demo()&&!OnlineSettings.direct(a.prefs));
            CloudScreen cloud=new CloudScreen(a);
            cloud.selected="rak-v1:synthetic-rpm";
            cloud.ready=true; // No active transport, only the real dashboard's wire fixtures.
            String now=java.time.Instant.now().minusSeconds(1).toString(),old=java.time.Instant.now().minusSeconds(130).toString();
            org.json.JSONObject rpm=new org.json.JSONObject().put("value",1850).put("quality","unverified")
                .put("unit","об/мин").put("ha_observed_at",now).put("vehicle_measured_at",old);
            org.json.JSONObject voltage=new org.json.JSONObject().put("value",14.6).put("quality","unverified")
                .put("unit","В").put("ha_observed_at",old).put("vehicle_measured_at",old);
            org.json.JSONObject connection=new org.json.JSONObject().put("value",true).put("quality","valid").put("ha_observed_at",now);
            cloud.rakAutostartFields.put("rpm",rpm).put("battery_voltage",voltage).put("connection",connection);
            cloud.rakField("rpm",rpm);cloud.rakField("battery_voltage",voltage);cloud.rakField("connection",connection);
            require(cloud.autostartStatus().running==null&&cloud.engineCommand()==AutostartState.NONE);
            require("—".equals(cloud.slotValue("rpm",true)));
            require("—".equals(cloud.slotValue(RakApiVehicle.id("rpm"),true)));
            require(!"—".equals(cloud.slotValue("battery_voltage",true)));
            rpm.put("vehicle_measured_at",org.json.JSONObject.NULL);
            cloud.rakField("rpm",rpm);
            require(cloud.slotValue("rpm",true).contains("1850")&&Boolean.TRUE.equals(cloud.autostartStatus().running));
            // No fake ignition/remote start from a valid RPM value.
            require(cloud.autostartStatus().ignition==null&&cloud.autostartStatus().phase==AutostartState.Phase.UNKNOWN
                &&cloud.engineCommand()==AutostartState.NONE);
        }catch(org.json.JSONException failure){throw new AssertionError(failure);}
        finally{
            android.content.SharedPreferences.Editor restore=prefs.edit().putBoolean(DemoSession.FLAG,demo);
            if(source==null)restore.remove("online_source");else restore.putString("online_source",source);
            require(restore.commit());
        }
    }
    void haRouteMustNotMaskMissingVehicleEvidence(MainActivity a){
        final CloudScreen cloud=a.cloud;
        final android.content.SharedPreferences prefs=a.getSharedPreferences("settings",0);
        final boolean demo=prefs.getBoolean(DemoSession.FLAG,false);
        final String source=prefs.getString("online_source",null);
        final org.json.JSONObject fieldsBefore=cloud.rakAutostartFields,capsBefore=cloud.rakCaps;
        final long lastBefore=cloud.last;
        final boolean remoteBefore=cloud.backupRoute,blockedBefore=cloud.blocked;
        try{
            require(prefs.edit().putBoolean(DemoSession.FLAG,false).putString("online_source","ha").commit());
            require(!a.demo()&&!OnlineSettings.direct(a.prefs));
            cloud.selected="rak-v1:synthetic-native-vehicle";
            org.json.JSONObject caps=new org.json.JSONObject().put("vehicle_data_available",true)
                .put("tecel_session_independent",true).put("permissions",new org.json.JSONArray().put("vehicle.read"));
            String now=java.time.Instant.now().minusSeconds(1).toString(),
                old=java.time.Instant.now().minusSeconds(180).toString();
            org.json.JSONObject staleRpm=new org.json.JSONObject().put("value",1850).put("quality","unverified")
                .put("unit","об/мин").put("ha_observed_at",old).put("vehicle_measured_at",old);
            org.json.JSONObject metadata=new org.json.JSONObject().put("value",now).put("quality","unverified")
                .put("ha_observed_at",now).put("vehicle_measured_at",org.json.JSONObject.NULL);
            org.json.JSONObject state=new org.json.JSONObject().put("rpm",staleRpm).put("last_update",metadata);
            for(String key:new String[]{"driver_door","front_pass_door","rear_left_door","rear_right_door","hood","trunk"})
                state.put(key,new org.json.JSONObject().put("value",false).put("quality","unverified").put("ha_observed_at",old));
            state.put("guard",new org.json.JSONObject().put("value",false).put("quality","unverified").put("ha_observed_at",old));
            cloud.rakSnapshot(caps,state,new org.json.JSONObject(),true,System.currentTimeMillis(),true);
            cloud.render();
            final int existingGuard=cloud.guardCommand();
            final boolean existingGuardEnabled=cloud.usableCommand(existingGuard);
            require(cloud.status.getText().toString().contains("HA подключён")&&cloud.status.getText().toString().contains("удалённо"));
            require(cloud.vehicleLinkStatus.getVisibility()==View.GONE);
            require(cloud.status.getText().toString().contains("последние данные авто"));
            require(!cloud.doorSummary.getText().toString().contains("Всё закрыто"));
            long advanced=SystemClock.elapsedRealtime()+HaVehicleLink.OPEN_GRACE_MS+1000;
            HaVehicleLink.View quiet=cloud.haVehicleView(System.currentTimeMillis(),advanced);
            require(quiet.phase==HaVehicleLink.Phase.QUIET&&quiet.at==java.time.Instant.parse(old).toEpochMilli());
            cloud.renderHaVehicleLink(quiet);
            require(cloud.vehicleLinkStatus.getVisibility()==View.GONE);
            // An authenticated door event on a quiet/sleeping Tecel profile must stand on its own.
            state.put("connection",new org.json.JSONObject().put("value",false)
                    .put("quality","unverified").put("ha_observed_at",now));
            state.put("driver_door",new org.json.JSONObject().put("value",true)
                    .put("quality","unverified").put("ha_observed_at",now));
            cloud.rakSnapshot(caps,state,new org.json.JSONObject(),true,System.currentTimeMillis(),true);
            cloud.render();
            require(cloud.diagram.isOpen(0)&&cloud.diagram.color(0)==VehicleDiagram.SYMBOL_WARN
                    &&cloud.diagram.doorOld[1]&&!cloud.diagram.isOpen(1));
            require(cloud.doorSummary.getText().toString().contains("Открыто: водительская")
                    &&!cloud.doorSummary.getText().toString().contains("Всё закрыто"));
            require(cloud.engineCommand()==AutostartState.NONE&&cloud.guardCommand()==existingGuard
                &&cloud.usableCommand(existingGuard)==existingGuardEnabled);
            // Receipt-only door evidence updates that door display, not the physical contact clock.
            HaVehicleLink.View doorReceiptOnly=cloud.haVehicleView(System.currentTimeMillis(),SystemClock.elapsedRealtime());
            require(doorReceiptOnly.phase==HaVehicleLink.Phase.QUIET&&doorReceiptOnly.at==java.time.Instant.parse(old).toEpochMilli());
            // Same bound vehicle: a genuinely measured, current voltage is enough
            // to remove the badge without inventing engine, ignition or start.
            org.json.JSONObject voltage=new org.json.JSONObject().put("value",14.6).put("quality","unverified")
                .put("unit","V").put("ha_observed_at",now).put("vehicle_measured_at",now);
            state.put("battery_voltage",voltage);
            cloud.rakSnapshot(caps,state,new org.json.JSONObject(),false,System.currentTimeMillis(),true);
            cloud.render();
            require(cloud.status.getText().toString().contains("HA подключён")&&cloud.status.getText().toString().contains("локально"));
            require(cloud.status.getText().toString().contains("данные авто")&&cloud.vehicleLinkStatus.getVisibility()==View.GONE);
            require(cloud.autostartStatus().running==null&&cloud.autostartStatus().ignition==null&&cloud.engineCommand()==AutostartState.NONE);
            long proof=cloud.haVehicleView(System.currentTimeMillis(),SystemClock.elapsedRealtime()).at;
            org.json.JSONObject missing=new org.json.JSONObject().put("last_update",metadata);
            cloud.rakSnapshot(caps,missing,new org.json.JSONObject(),false,System.currentTimeMillis(),true);
            cloud.render();
            require(cloud.haVehicleView(System.currentTimeMillis(),SystemClock.elapsedRealtime()).at==proof);
            require(cloud.status.getText().toString().contains("данные авто")&&cloud.vehicleLinkStatus.getVisibility()==View.GONE);
            org.json.JSONObject older=new org.json.JSONObject().put("battery_voltage",new org.json.JSONObject(voltage.toString())
                .put("ha_observed_at",java.time.Instant.parse(now).minusSeconds(10).toString()));
            cloud.rakSnapshot(caps,older,new org.json.JSONObject(),false,System.currentTimeMillis(),true);
            require(cloud.haVehicleView(System.currentTimeMillis(),SystemClock.elapsedRealtime()).at==proof);
            require(!cloud.doorSummary.getText().toString().contains("Всё закрыто")); // no sensor snapshot is retained
            cloud.rakOptionalInterrupted(); // already accepted primary survives the optional 503 recovery
            cloud.render();
            require(cloud.vehicleLinkStatus.getVisibility()==View.GONE&&cloud.status.getText().toString().contains("данные авто"));
            // Simulate ordinary HA proxy failures after a valid snapshot. The real
            // failure classifier and UI must retain cached telemetry, schedule the
            // existing read reconnect and accept the next authenticated snapshot.
            for(int status:new int[]{502,504}){
                cloud.rakSnapshot(caps,state,new org.json.JSONObject(),false,System.currentTimeMillis(),true);
                String battery=RakApiVehicle.id("battery_voltage");long last=cloud.last;
                require(cloud.states.containsKey(battery)&&cloud.active&&cloud.attempt==0);
                RakApiTransport.ConnectFailure problem=new RakApiTransport.ConnectFailure(RakApiTransport.Failure.ENDPOINT);
                problem.addSuppressed(new RakConnectionLog.Diagnostic(RakConnectionLog.Stage.HTTP,status,RakConnectionLog.ErrorClass.IO));
                cloud.rakFailure("Synthetic upstream HTTP "+status,RakDashboard.blocksAutomaticReconnect(problem),false);
                require(!cloud.blocked&&cloud.last==last&&cloud.states.containsKey(battery)&&cloud.attempt==1&&cloud.ui.hasCallbacks(cloud.retry));
                cloud.ui.removeCallbacks(cloud.retry); // disposable fixture: no actual reconnect to any external server
                cloud.rakSnapshot(caps,state,new org.json.JSONObject(),false,System.currentTimeMillis(),true);
                require(cloud.ready&&cloud.attempt==0&&cloud.states.containsKey(battery));
            }
            // Authentication failure is intentionally still blocked, not another
            // transient proxy status. No authorization is inferred from old data.
            RakApiTransport.ConnectFailure auth=new RakApiTransport.ConnectFailure(RakApiTransport.Failure.ENDPOINT);
            auth.addSuppressed(new RakConnectionLog.Diagnostic(RakConnectionLog.Stage.HTTP,401,RakConnectionLog.ErrorClass.IO));
            require(RakDashboard.blocksAutomaticReconnect(auth));
            cloud.rakFailure("Synthetic HTTP 401",true,false);
            require(cloud.blocked&&cloud.last==0&&cloud.states.isEmpty()&&!cloud.ui.hasCallbacks(cloud.retry));
            cloud.blocked=false;cloud.rakSnapshot(caps,state,new org.json.JSONObject(),false,System.currentTimeMillis(),true);
            org.json.JSONObject denied=new org.json.JSONObject().put("vehicle_data_available",false);
            cloud.rakSnapshot(denied,state,new org.json.JSONObject(),false,System.currentTimeMillis(),true);
            cloud.render();
            require("Нет доступа к данным автомобиля".contentEquals(cloud.status.getText())&&cloud.vehicleLinkStatus.getVisibility()==View.GONE);
            require(cloud.rakAutostartFields.length()==0);
            cloud.rakFailure("Доступ RAK HA отклонён",true,true);
            cloud.render();
            require("Нет доступа к данным автомобиля".contentEquals(cloud.status.getText())&&cloud.vehicleLinkStatus.getVisibility()==View.GONE);
        }catch(org.json.JSONException failure){throw new AssertionError(failure);}
        finally{
            cloud.haVehicleLink.clear();cloud.rakAutostartFields=fieldsBefore;cloud.rakCaps=capsBefore;cloud.last=lastBefore;cloud.backupRoute=remoteBefore;
            cloud.blocked=blockedBefore;cloud.rakOptionalRecovering=false;
            android.content.SharedPreferences.Editor restore=prefs.edit().putBoolean(DemoSession.FLAG,demo);
            if(source==null)restore.remove("online_source");else restore.putString("online_source",source);
            require(restore.commit());DemoSession.load(cloud);cloud.render();
        }
    }
    void run(String theme)throws Exception{
        require(!RakApiProfiles.configured(SecureStorage.prefs(context))&&!OnlineSettings.saved(SecureStorage.prefs(context)));
        require(AppUpdates.prefs(context).edit().putBoolean("auto_check",false).putBoolean("auto_download",false).commit());
        boolean first=!LegalScreen.accepted(SecureStorage.prefs(context));
        require(java.util.Arrays.asList("system","light","dark","amoled").contains(theme));
        require(SecureStorage.prefs(context).edit().putString("theme_mode",theme).commit());
        if(first)declineFreshLegal();
        MainActivity a=launch();
        try{
            if(first){instrumentation.waitForIdleSync();ui("accept-legal",()->{require("legal_accept".equals(a.page));require(click(a.root,"Принимаю условия"));});}
            AtomicBoolean ready=new AtomicBoolean();
            long until=SystemClock.elapsedRealtime()+15000;
            while(SystemClock.elapsedRealtime()<until){
                ui(()->ready.set(demoDashboardFocused(a,a.cloud)));
                if(ready.get())break;
                Thread.sleep(100);
            }
            if(!ready.get())ui("dashboard-ready-diagnostics",()->android.util.Log.w("RakOfflineVisual","Synthetic dashboard readiness: "+dashboardFocusState(a,a.cloud)));
            require(ready.get());
            instrumentation.waitForIdleSync();
            ui("dashboard",()->{
                safeFrame(a);
                AppPalette palette=AppPalette.read(a);require(MainActivity.contrast(palette.text,palette.bg)>=4.5&&MainActivity.contrast(palette.accent,palette.panel)>=4.5);
                if("light".equals(theme))require(palette.light);if("dark".equals(theme))require(!palette.light&&!palette.amoled);if("amoled".equals(theme))require(palette.amoled&&palette.bg==0xff000000);
                a.cloud.render();
                require("cloud".equals(a.page)&&a.cloud.diagram!=null&&a.cloud.actions!=null);
                require(a.cloud.autostartLayout!=null);
                if(a.cloud.autostartLayout==AutostartLayout.Mode.SHELF){
                    require(a.dashboardPanes.controls.indexOfChild(a.cloud.autostartShelf)>a.dashboardPanes.controls.indexOfChild(a.cloud.actions));
                    require(a.cloud.remoteStatus.getText().toString().startsWith("Автозапуск"));
                }else if(a.cloud.autostartLayout==AutostartLayout.Mode.ROW){
                    require(a.cloud.remoteStatus.getContentDescription().toString().startsWith("Автозапуск"));
                }
                require(a.serviceButton!=null&&a.serviceButton.getVisibility()==View.VISIBLE);
                require(a.scenarioButton!=null&&a.scenarioButton.getVisibility()==View.GONE);
                require(a.cloud.connectionHelp.getVisibility()==View.GONE);
                require(a.navigation!=null);
                for(android.widget.Button tab:a.navigation.items){
                    require(tab.getHeight()>=a.navigation.minimumItemHeight(tab));
                    require(tab.getLayout()!=null&&tab.getLayout().getEllipsisCount(tab.getLayout().getLineCount()-1)==0);
                }
                for(int raw:palette.light?MainActivity.LIGHT_ACCENTS:MainActivity.DARK_ACCENTS){
                    int accent=AppPalette.accessibleAccent(raw,palette.light,palette.bg,palette.panel);
                    require(MainActivity.contrast(accent,AppPalette.statusSurface(palette.panel,accent,14))>=4.5);
                }
                CloudScreen empty=new CloudScreen(a);empty.data=a.vertical();empty.renderDashboard();
                View emptyMessage=empty.data.getChildAt(empty.data.getChildCount()-1);
                require(emptyMessage instanceof android.widget.TextView&&"Ожидание параметров автомобиля…".contentEquals(((android.widget.TextView)emptyMessage).getText()));
                empty.renderDashboard();require(empty.data.getChildAt(empty.data.getChildCount()-1)==emptyMessage);
                empty.ready=true;empty.renderDashboard();
                View readyEmpty=empty.data.getChildAt(empty.data.getChildCount()-1);
                require(readyEmpty instanceof android.widget.TextView&&"Нет доступных параметров".contentEquals(((android.widget.TextView)readyEmpty).getText()));
            });
            instrumentation.waitForIdleSync();
            fifthMetricHistory(a);
            demoActions(a);
            ui("direct-tecel-autostart-state",()->tecelAutostartReadout(a));
            ui("vehicle-status-no-last-known",()->unavailableVehicleReadouts(a));
            ui("vehicle-rpm-freshness",()->haRpmTileUsesFreshEvidence(a));
            ui("HA-vehicle-evidence-matrix",HaVehicleLinkProbe::run);
            ui("separate-HA-and-vehicle-freshness",()->haRouteMustNotMaskMissingVehicleEvidence(a));
            ui("HA-human-only-Tecel-Start",()->RakManualTecelDashboardProbe.run(a));
            ui("additional-button-editor",()->{
                DemoSession.engine(false);DemoSession.load(a.cloud);a.cloud.render();
                View editor=described(a.getWindow().getDecorView(),"Настройка кнопок управления");
                require(editor!=null&&editor.performClick());
                require(clickDialog(a,"Продлить автозапуск"));
                require(clickDialog(a,"Открыть багажник"));
                require(clickDialog(a,"Включить предпусковой подогреватель"));
                View move=dialogControl(a,"Переместить выше: Открыть багажник");
                require(move!=null&&move.performClick());
                require(clickDialog(a,"Сохранить"));
                require(ExtraVehicleActions.selected(a.cloud).equals(java.util.Arrays.asList("trunk_open","autolaunch_extend","heater_on")));
                require(!ExtraVehicleActions.enabled(a.cloud,"autolaunch_extend"));
                require(ExtraVehicleActions.enabled(a.cloud,"trunk_open"));
                android.widget.LinearLayout fixedRow=(android.widget.LinearLayout)a.cloud.actions.getChildAt(0);
                android.widget.LinearLayout second=(android.widget.LinearLayout)a.cloud.actions.getChildAt(1);
                android.widget.LinearLayout third=(android.widget.LinearLayout)a.cloud.actions.getChildAt(2);
                require(fixedRow.getChildCount()==2&&second.getChildCount()==2&&third.getChildCount()==1);
                require("Открыть багажник".contentEquals(((android.widget.Button)second.getChildAt(0)).getText()));
                require(!second.getChildAt(1).isEnabled()&&second.getChildAt(1).getAlpha()<1f);
                for(View tile:new View[]{second.getChildAt(0),second.getChildAt(1),third.getChildAt(0)}){
                    android.widget.LinearLayout.LayoutParams lp=(android.widget.LinearLayout.LayoutParams)tile.getLayoutParams();
                    require(lp.width==0&&lp.weight==1f);
                }
                require(DemoSession.online("trunk_open")&&DemoSession.on("trunk"));
                require(DemoSession.online("trunk_close")&&!DemoSession.on("trunk"));
                require(!ExtraVehicleActions.supported(a.cloud,"fan_on")&&!DemoSession.online("fan_on"));
                for(String[] pair:new String[][]{{"search","search"},{"heater","heater"},{"alarm","alarm"}}){
                    require(DemoSession.online(pair[1]+"_on")&&DemoSession.on(pair[0]));
                    require(DemoSession.online(pair[1]+"_off")&&!DemoSession.on(pair[0]));
                }
                require(!DemoSession.online("autolaunch_extend"));
                DemoSession.engine(true);DemoSession.load(a.cloud);a.cloud.render();
                require(ExtraVehicleActions.enabled(a.cloud,"autolaunch_extend")&&DemoSession.remainingMinutes()==20);
                require(DemoSession.online("autolaunch_extend")&&DemoSession.remainingMinutes()==30);
                DemoSession.engine(false);DemoSession.load(a.cloud);
                ExtraVehicleActions.demoSelection.clear();a.cloud.actionSignature="";a.cloud.render();
            });
            ui("settings",()->{
                a.settings();
                require("settings".equals(a.page)&&a.root.getChildCount()>0);
                require(a.hasInternalBack());
            });
            instrumentation.waitForIdleSync();
            ui(()->safeFrame(a));
            ui("support-feedback",()->{
                a.supportPage();require("support".equals(a.page));
                java.util.ArrayList<View> found=new java.util.ArrayList<>();
                a.root.findViewsWithText(found,"Обратная связь",View.FIND_VIEWS_WITH_TEXT);
                require(!found.isEmpty());
                require(a.handleInternalBack()&&"settings".equals(a.page));
                require(clickEntry(a.root,"О приложении")&&"about".equals(a.page));found.clear();
                require(("Версия "+AppUpdates.version(a)).contentEquals(a.screenSubtitle.getText()));
                require(textView(a.root,"Версия "+AppUpdates.version(a)+" · MIT")!=null);
                a.root.findViewsWithText(found,"Обратная связь",View.FIND_VIEWS_WITH_TEXT);require(found.isEmpty());
                require(clickEntry(a.root,"Условия использования")&&"legal".equals(a.page));
                for(String label:java.util.Arrays.asList("Политика конфиденциальности","Политика безопасности","Лицензии проекта и интеграции","Лицензии библиотек")){
                    require(clickEntry(a.root,label));
                    View doc=shownDialog(a).findViewWithTag("legal_text");
                    require(doc instanceof android.widget.TextView&&((android.widget.TextView)doc).isTextSelectable()&&((android.widget.TextView)doc).getText().length()>80);
                    require(clickDialog(a,"Закрыть")&&"legal".equals(a.page));
                }
                require(a.handleInternalBack()&&"about".equals(a.page));
                require(a.handleInternalBack()&&"settings".equals(a.page));
            });
            instrumentation.waitForIdleSync();
            ui(()->safeFrame(a));
            ui("return-dashboard",()->{
                a.cloud.show();
                require("cloud".equals(a.page)&&a.cloud.diagram!=null);
            });
            instrumentation.waitForIdleSync();
            ui(()->safeFrame(a));
            ui("calculated-sensor-editor",()->{
                a.cloud.sensorSettings();
                require("sensor_settings".equals(a.page));
                CustomSensorScreen.show(a.cloud);
                require(clickDialog(a,"＋ Добавить датчик"));
                require(clickDialog(a,"До полного бака (проценты)"));
                require(clickDialog(a,"Рассчитать предпросмотр"));
                for(android.app.Dialog dialog:new java.util.ArrayList<>(a.dialogs))dialog.dismiss();
                SensorPrecisionSettings.show(a.cloud);require(!a.dialogs.isEmpty());
                for(android.app.Dialog dialog:new java.util.ArrayList<>(a.dialogs))dialog.dismiss();
                a.cloud.show();
            });
            ui("non-secret-form-restore",()->{ConnectionFormState form=new ConnectionFormState();form.begin("synthetic:one");android.widget.EditText login=new android.widget.EditText(a),secret=new android.widget.EditText(a);form.attach("login",login);form.secret(secret);login.setText("synthetic-login");secret.setText("synthetic-secret");require(form.dirty());android.os.Bundle bundle=new android.os.Bundle();form.save(bundle);android.os.Bundle safe=bundle.getBundle("connection_form");require(safe!=null&&!safe.containsKey("password")&&!safe.toString().contains("synthetic-secret"));ConnectionFormState restored=new ConnectionFormState();restored.restore(bundle);restored.begin("synthetic:one");require("synthetic-login".equals(restored.value("login","")));restored.begin("synthetic:two");require("".equals(restored.value("login","")));});
            ui("sms-phone-and-contact",()->{require("+7 (900) 123-45-67".equals(SmsPhoneInput.format("89001234567")));require("+79001234567".equals(SmsPhoneInput.contact("900 123 45 67")));require("+442012345678".equals(SmsPhoneInput.contact("+44 20 1234 5678")));require(SmsPhoneInput.canonical("+7").isEmpty());require(SmsPhoneInput.canonical("+7 (900) 123-45-678").isEmpty());android.database.MatrixCursor row=new android.database.MatrixCursor(new String[]{"number","name"});row.addRow(new Object[]{"8\u00a0900 123-45-67","Synthetic"});SmsContactPicker.Result contact=SmsContactPicker.parse(row);require("+79001234567".equals(contact.number)&&"Synthetic".equals(contact.name));row.close();android.widget.EditText phone=new android.widget.EditText(a);phone.setText("+7");SmsPhoneInput.attach(phone);phone.setText("+79001234567");require("+7 (900) 123-45-67".equals(phone.getText().toString()));phone.setText("+7");phone.getText().append("89001234567");require("+7 (900) 123-45-67".equals(phone.getText().toString()));android.widget.ProgressBar progress=ConnectionProgress.add(a);require(progress.getVisibility()==android.view.View.GONE);ConnectionProgress.set(progress,true);require(progress.getVisibility()==android.view.View.VISIBLE);ConnectionProgress.set(progress,false);require(progress.getVisibility()==android.view.View.GONE);a.root.removeView(progress);});
            ui("cancel-detached-first-car",()->{require(VehicleProfiles.ids(a.prefs).isEmpty());require(click(a.dashboardPanes.controls,"Подключить мой автомобиль"));require(clickEntry(a.root,VehicleProfiles.SETUP_LABELS[5]));require(VehicleProfiles.drafting(a.prefs)&&VehicleProfiles.ids(a.prefs).isEmpty());require(a.handleInternalBack()&&clickDialog(a,"Отменить добавление"));require(a.demo()&&!VehicleProfiles.drafting(a.prefs)&&VehicleProfiles.ids(a.prefs).isEmpty());});
            ui("first-sms-car-commit-cancel-second-and-delete",()->firstSmsCar(a));
        }finally{
            instrumentation.runOnMainSync(a::finish);
            instrumentation.waitForIdleSync();
        }
    }
}
