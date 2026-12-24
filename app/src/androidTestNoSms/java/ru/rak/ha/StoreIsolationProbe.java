package ru.rak.ha;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicReference;

/** Run only on a fresh disposable emulator. No account login, external requests or live commands. */
public final class StoreIsolationProbe extends Instrumentation {
    private boolean seedUpgrade;
    private String predecessor="5.4.23";
    @Override public void onCreate(Bundle args) {
        seedUpgrade=args!=null && "seed".equals(args.getString("upgrade")); if(args!=null)predecessor=args.getString("predecessor","5.4.23"); super.onCreate(args); start();
    }
    private static void require(boolean value,String name) {
        if(!value) throw new AssertionError(name);
    }
    private void ui(Runnable checked) {
        AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{try { checked.run(); } catch(Throwable t) { failure.set(t); }});
        if(failure.get()!=null) throw new AssertionError("Store isolation UI",failure.get());
        waitForIdleSync();
    }
    private static boolean hasText(View view,String part) {
        if(view instanceof TextView && ((TextView)view).getText().toString().replace("RAK HA SE","RAK HA").contains(part)) return true;
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) if(hasText(group.getChildAt(i),part)) return true;
        }
        return false;
    }
    private static boolean tap(View view,String exact) {
        if(view instanceof TextView && exact.contentEquals(((TextView)view).getText())) {
            for(View candidate=view;candidate!=null;candidate=candidate.getParent() instanceof View?(View)candidate.getParent():null)
                if(candidate.isEnabled() && candidate.isClickable()) return candidate.performClick();
        }
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) if(tap(group.getChildAt(i),exact)) return true;
        }
        return false;
    }
    private static void noAutomaticSmsUi(MainActivity a) {
        require(!a.mainTabAvailable("inbox"),"SMS inbox unavailable");
        require(!hasText(a.root,"Разрешить отправку SMS")&&!hasText(a.root,"Разрешить чтение SMS")&&!hasText(a.root,"Выбрать из контактов"),"No SMS or contacts permission UI");
    }
    private static boolean tapDialog(MainActivity a,String label) {
        for(android.app.Dialog d:a.dialogs) if(d.isShowing()&&tap(d.getWindow().getDecorView(),label))return true;
        return false;
    }
    private static android.widget.EditText editText(View v,String hint) {
        if(v instanceof android.widget.EditText && ((android.widget.EditText)v).getHint()!=null&&hint.contentEquals(((android.widget.EditText)v).getHint()))return (android.widget.EditText)v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){android.widget.EditText found=editText(group.getChildAt(i),hint);if(found!=null)return found;}
        }
        return null;
    }
    private void verifyManualTemplate(MainActivity a) {
        AtomicReference<Intent> recorded=new AtomicReference<>();
        java.util.concurrent.atomic.AtomicInteger hits=new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean noHandler=new java.util.concurrent.atomic.AtomicBoolean();
        ActivityMonitor blocker=new ActivityMonitor(){
            @Override public ActivityResult onStartActivity(Intent intent) {
                if(!Intent.ACTION_SENDTO.equals(intent.getAction()))return null;
                // Always block before the platform opens another app. Entirely synthetic data.
                hits.incrementAndGet(); recorded.set(new Intent(intent));
                if(noHandler.get())throw new android.content.ActivityNotFoundException("synthetic-no-handler");
                return new ActivityResult(Activity.RESULT_CANCELED,null);
            }
        };
        addMonitor(blocker);
        try {
            ui(()->{
                a.openDemoSetup();
                require("onboarding".equals(a.page),"Demo setup");
                VehicleProfiles.beginSetup(a,"sms");
                require("sms_settings".equals(a.page)&&VehicleProfiles.drafting(a.prefs),"Manual-only SMS profile supported");
                noAutomaticSmsUi(a);
                require(tap(a.root,"Выбрать производителя и модель")&&tapDialog(a,SmsProtocol.name(SmsProtocol.TEC)),"Choose synthetic SMS protocol");
                a.smsPhoneField.setText("+12025550123");
                android.widget.EditText pin=editText(a.root,"Введите код");
                require(pin!=null,"Local access-code field");pin.setText("1234");
                require(tap(a.root,"Сохранить настройки")&&a.draftFinishDialog!=null,"Save manual template profile");
                require(tapDialog(a,"Готово")&&"controls".equals(a.page)&&a.smsConfigured(),"Manual controls after profile save");
                noAutomaticSmsUi(a);
                require(tap(a.root,"На охрану")&&hits.get()==0,"No compose before confirmation");
                require(tapDialog(a,"Отмена")&&hits.get()==0,"Cancel never opens SMS app");
                require(tap(a.root,"На охрану")&&tapDialog(a,"Открыть SMS-приложение"),"Explicit handoff");
                Intent intent=recorded.get();
                require(hits.get()==1&&intent!=null&&Intent.ACTION_SENDTO.equals(intent.getAction()),"One blocked SENDTO");
                require("smsto".equals(intent.getData().getScheme())&&"+12025550123".equals(intent.getData().getSchemeSpecificPart()),"Exact synthetic destination");
                require(SmsProtocol.body(SmsProtocol.TEC,true,false,"1234","822#").equals(intent.getStringExtra("sms_body")),"Exact synthetic template");
                require(a.pendingCode==null&&!a.observing&&a.receiver==null,"No automatic send state");
                noHandler.set(true);
                require(tap(a.root,"На охрану")&&tapDialog(a,"Открыть SMS-приложение")&&hits.get()==2,"Missing handler path");
                require(a.actionBanner!=null&&hasText(a.actionBanner,"Не удалось открыть приложение для SMS.")&&!hasText(a.actionBanner,"отправлена"),"No fabricated send success, user gets fallback");
            });
        } finally { removeMonitor(blocker); }
    }
    private WidgetActionActivity launchWidget(android.app.PendingIntent pending) throws Exception {
        ActivityMonitor m=addMonitor(WidgetActionActivity.class.getName(),null,false);
        try{
            pending.send();
            Activity found=waitForMonitorWithTimeout(m,8000);
            require(found instanceof WidgetActionActivity,"Actual widget confirmation activity launched");
            waitForIdleSync();
            return (WidgetActionActivity)found;
        }finally{removeMonitor(m);}
    }
    private void verifyWidget(MainActivity a) throws Exception {
        Context c=getTargetContext();
        android.appwidget.AppWidgetManager manager=android.appwidget.AppWidgetManager.getInstance(c);
        android.appwidget.AppWidgetHost host=new android.appwidget.AppWidgetHost(c,72915);
        int widget=host.allocateAppWidgetId();
        AtomicReference<Intent> recorded=new AtomicReference<>();
        java.util.concurrent.atomic.AtomicInteger hits=new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean noHandler=new java.util.concurrent.atomic.AtomicBoolean();
        ActivityMonitor blocker=new ActivityMonitor(){
            @Override public ActivityResult onStartActivity(Intent intent) {
                if(!Intent.ACTION_SENDTO.equals(intent.getAction()))return null;
                hits.incrementAndGet();recorded.set(new Intent(intent));
                if(noHandler.get())throw new android.content.ActivityNotFoundException("synthetic-no-handler");
                return new ActivityResult(Activity.RESULT_CANCELED,null);
            }
        };
        addMonitor(blocker);
        try {
            ComponentName provider=new ComponentName(c,SmsWidget.class);
            require(manager.bindAppWidgetIdIfAllowed(widget,provider),"Disposable SE appwidget grantbind required");
            require(SmsWidget.owns(c,widget),"Real AppWidget provider owns allocated widget");
            String first=VehicleProfiles.active(a.prefs);
            String firstName=VehicleProfiles.label(a.prefs,first);
            ui(()->{
                a.widgetsHelp();
                require(hasText(a.root,"SMS-команда"),"Fifth widget listed");
                require(tap(a.root,"SMS-команда"),"Open real widget settings entry");
                require(tapDialog(a,firstName)&&tapDialog(a,"Поставить на охрану"),"Select first vehicle and its command");
                require(first.equals(WidgetBinding.target(a.prefs,widget))&&SmsWidget.index(c,widget)==0,"Explicit stable binding");
                new SmsWidget().onUpdate(c,manager,new int[]{widget});
                require(hits.get()==0,"No SENDTO on widget update");
                VehicleProfiles.beginSetup(a,"sms");
                require("sms_settings".equals(a.page),"Second fixture vehicle settings");
                require(tap(a.root,"Выбрать производителя и модель")&&tapDialog(a,SmsProtocol.name(SmsProtocol.TEC)),"Second fixture protocol");
                a.smsPhoneField.setText("+12025550124");
                android.widget.EditText pin=editText(a.root,"Введите код");require(pin!=null,"Second fixture code editor");pin.setText("4321");
                require(tap(a.root,"Сохранить настройки")&&a.draftFinishDialog!=null,"Save second local template");
                require(tapDialog(a,"Готово")&&"controls".equals(a.page),"Activate second vehicle");
                require(!first.equals(VehicleProfiles.active(a.prefs)),"Active vehicle changes");
                require(first.equals(WidgetBinding.target(a.prefs,widget))&&SmsWidget.index(c,widget)==0,"Widget remains bound");
                try{a.gate.save("2468");}catch(Exception e){throw new AssertionError("Synthetic app PIN setup",e);}
            });
            SmsProfile.Config cfg=SmsWidget.config(c,widget);
            require(cfg!=null&&first.equals(cfg.id)&&"+12025550123".equals(cfg.number),"Pinned vehicle and recipient after switch");
            SmsProtocol.Command command=SmsProtocol.commands(cfg.model)[SmsWidget.index(c,widget)];
            require(command.code.equals("822#"),"Pinned command after switch");
            // Use the very PendingIntent constructor used by provider draw. Android launches production non-exported Activity.
            new SmsWidget().onUpdate(c,manager,new int[]{widget});
            require(hits.get()==0,"Refresh after car switch cannot dispatch");
            WidgetActionActivity cancel=launchWidget(SmsWidget.actionPendingIntent(c,widget,cfg,command));
            ui(()->{
                require(cancel.dialog!=null&&cancel.dialog.isShowing()&&!cancel.confirmed,"Widget tap opens confirmation only");
                require(tap(cancel.dialog.getWindow().getDecorView(),"Отмена")&&hits.get()==0,"Cancel never opens composer");
            });
            WidgetActionActivity opened=launchWidget(SmsWidget.actionPendingIntent(c,widget,cfg,command));
            ui(()->{
                require(opened.dialog!=null&&tap(opened.dialog.getWindow().getDecorView(),"Открыть SMS-приложение"),"Widget explicit confirmation");
                require(hits.get()==0&&opened.pin!=null&&!opened.authorized,"PIN required before handoff");
                opened.pin.setText("1357");opened.verify();require(hits.get()==0&&!opened.authorized,"Wrong PIN blocks handoff");
                opened.pin.setText("2468");opened.verify();
            });
            // The blocked composer result is recorded in the invocation, not handed to a messaging app.
            long deadline=android.os.SystemClock.elapsedRealtime()+5000;
            while(hits.get()<1&&android.os.SystemClock.elapsedRealtime()<deadline){Thread.sleep(50);waitForIdleSync();}
            require(hits.get()==1&&recorded.get()!=null,"Correct PIN opens only one composer");
            require("+12025550123".equals(recorded.get().getData().getSchemeSpecificPart()),"Not retargeted to active second vehicle");
            require(SmsProtocol.body(SmsProtocol.TEC,true,false,"1234","822#").equals(recorded.get().getStringExtra("sms_body")),"Pinned code, not second vehicle's PIN");
            noHandler.set(true);
            WidgetActionActivity missing=launchWidget(SmsWidget.actionPendingIntent(c,widget,cfg,command));
            ui(()->{
                require(missing.dialog!=null&&tap(missing.dialog.getWindow().getDecorView(),"Открыть SMS-приложение"),"Missing handler path confirmation");
                require(missing.pin!=null&&hits.get()==1,"Still protected by PIN");
                missing.pin.setText("2468");missing.verify();
            });
            deadline=android.os.SystemClock.elapsedRealtime()+5000;
            while(hits.get()<2&&android.os.SystemClock.elapsedRealtime()<deadline){Thread.sleep(50);waitForIdleSync();}
            require(hits.get()==2,"Exactly one attempted compose handoff with missing handler");
            ui(()->{
                require(missing.dialog!=null&&missing.dialog.isShowing()&&hasText(missing.dialog.getWindow().getDecorView(),"Не удалось открыть приложение для SMS"),"Missing handler visible and no fake success");
                missing.finish();
            });
            // Deliberately invalid widget id: production intent validation must reject without opening a draft.
            Intent forged=SmsWidget.actionIntent(c,widget,cfg,command).putExtra(SmsWidget.EXTRA,99999999);
            android.app.PendingIntent invalid=android.app.PendingIntent.getActivity(c,72916,forged,android.app.PendingIntent.FLAG_IMMUTABLE|android.app.PendingIntent.FLAG_CANCEL_CURRENT);
            WidgetActionActivity rejected=launchWidget(invalid);
            ui(()->{require(rejected.isFinishing()&&hits.get()==2,"Forged ownership never stages a command");});
        } finally{
            removeMonitor(blocker);
            host.deleteAppWidgetId(widget);host.deleteHost();
        }
    }
    @Override public void onStart() {
        Bundle report=new Bundle(); MainActivity launched=null;
        try {
            Context c=getTargetContext(); String pkg=c.getPackageName();
            require(!VariantFeatures.SMS&&VariantFeatures.COMPOSER&&!VariantFeatures.SELF_UPDATE,"Store compile-time flags");
            require("ru.rak.ha.se".equals(pkg),"Distinct application identity");
            PackageInfo p=c.getPackageManager().getPackageInfo(pkg,PackageManager.GET_PERMISSIONS|PackageManager.GET_RECEIVERS|PackageManager.GET_ACTIVITIES|PackageManager.GET_PROVIDERS|PackageManager.GET_SERVICES);
            android.content.SharedPreferences settings=c.getSharedPreferences("settings",Context.MODE_PRIVATE);
            if(seedUpgrade){
                require(("5.4.22".equals(predecessor)&&"5.4.22".equals(p.versionName)&&p.getLongVersionCode()==162)||
                        ("5.4.23".equals(predecessor)&&"5.4.23".equals(p.versionName)&&p.getLongVersionCode()==163)||
                        ("5.4.24".equals(predecessor)&&"5.4.24".equals(p.versionName)&&p.getLongVersionCode()==164),"Exact supported SE predecessor");
                require(settings.edit().putBoolean("hold_to_send",true).putString("store_upgrade_probe","preserved").commit(),"Persist user preference");
                report.putString("result","PASS: predecessor saved command confirmation preference"); finish(Activity.RESULT_OK,report); return;
            }
            require(settings.getBoolean("hold_to_send",false)&&"preserved".equals(settings.getString("store_upgrade_probe","")),"User settings survived predecessor upgrade");
            require("5.4.25".equals(p.versionName)&&p.getLongVersionCode()==165,"Version parity");
            SyntheticProviderRouteChecks.run();ExternalCommandClockChecks.run();HaWidgetPollWindowChecks.run();WidgetReadDeadlineChecks.run();ZontGpsChecks.run();
            TecelFieldOrderChecks.run();StarlineFieldMergeTest.run();WidgetFieldViewChecks.run();WidgetAccessChecks.run(c);
            HashSet<String> permissions=new HashSet<>();
            if(p.requestedPermissions!=null) Collections.addAll(permissions,p.requestedPermissions);
            for(String forbidden:new String[]{"SEND_SMS","READ_SMS","RECEIVE_SMS","WRITE_SMS","RECEIVE_MMS","RECEIVE_WAP_PUSH","REQUEST_INSTALL_PACKAGES","READ_CONTACTS"}) require(!permissions.contains("android.permission."+forbidden),"No "+forbidden);
            boolean smsWidgetPresent=false,smsConfigPresent=false;
            if(p.receivers!=null) for(android.content.pm.ActivityInfo r:p.receivers) if(r.name.contains("Sms")){
                require(r.name.equals(SmsWidget.class.getName()),"Only SMS widget receiver");
                require(!r.exported,"SMS widget receiver not exported");smsWidgetPresent=true;
            }
            if(p.activities!=null) for(android.content.pm.ActivityInfo r:p.activities) if(r.name.contains("Sms")){
                require(r.name.equals("ru.rak.ha.SmsWidgetConfig"),"Only safe SMS widget config activity");smsConfigPresent=true;
            }
            require(smsWidgetPresent&&smsConfigPresent,"Configurable fifth store widget");
            if(p.services!=null) for(android.content.pm.ServiceInfo r:p.services) require(!r.name.contains("Sms"),"No SMS service");
            if(p.providers!=null) for(android.content.pm.ProviderInfo r:p.providers) require(!r.authority.contains(".updates"),"No APK installer provider");
            require(!LegalScreen.accepted(c),"Clean disposable emulator");
            launched=(MainActivity)startActivitySync(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(pkg,MainActivity.class.getName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            MainActivity a=launched;
            ui(()->{
                require("legal_accept".equals(a.page),"First launch terms");
                require(tap(a.root,"Принимаю условия"),"Terms consent");
                require(LegalScreen.accepted(a.prefs),"Consent persisted");
            });
            ui(()->{
                if(a.demo()) a.openDemoSetup();
                require("onboarding".equals(a.page),"Actual first-run setup screen");
                noAutomaticSmsUi(a);
                require(hasText(a.root,"Home Assistant")&&hasText(a.root,"Призрак")&&hasText(a.root,"Pandora")&&hasText(a.root,"StarLine")&&hasText(a.root,"ZONT"),"All online onboarding routes visible");
                String before=a.page;
                require(java.util.Arrays.asList(VehicleProfiles.SETUP_SOURCES).contains("sms"),"Manual template source visible");
                a.onNewIntent(new Intent("ru.rak.ha.OPEN_UPDATES"));
                require(!"updates".equals(a.page)&&!"updates".equals(a.restorePage),"APK update deep link ignored");
                a.onNewIntent(new Intent("ru.rak.ha.SMS_WIDGET").putExtra("appWidgetId",999999).putExtra("sms_command","test-only"));
                require(before.equals(a.page)&&a.pendingCode==null,"Forged SMS widget cannot stage a command");
                a.onNewIntent(new Intent("ru.rak.ha.OPEN_VEHICLE").putExtra("open_widget_id",999999).putExtra("open_widget_target","test-only"));
                require(a.pendingCode==null&&a.widgetAction.isEmpty(),"Unowned widget cannot stage a command");
                // Directly invoke formerly reachable handlers to prove they cannot request a runtime grant.
                a.requestSend("test-only","test-only"); a.send("test-only","test-only"); a.observe();
                a.onRequestPermissionsResult(11,new String[]{"android.permission.SEND_SMS"},new int[]{PackageManager.PERMISSION_GRANTED});
                require(a.pendingCode==null&&!a.observing&&a.receiver==null,"No SMS execution or observing callback");
                a.restorePage="updates"; a.restoreScreen();
                require("settings".equals(a.page)&&!hasText(a.root,"Обновления"),"Saved updater route falls back to settings");
                a.restorePage="controls"; a.restoreScreen();
                require(!"controls".equals(a.page),"Unconfigured SMS controls blocked");
                a.restorePage="inbox"; a.restoreScreen();
                require(!"inbox".equals(a.page),"Saved inbox blocked");

                a.widgetsHelp(); noAutomaticSmsUi(a);
                a.supportPage(); noAutomaticSmsUi(a);
            });
            ui(()->{
                a.onboarding();
                require(tap(a.root,"Демонстрационный режим")||tap(a.root,"Вернуться в деморежим"),"Open reviewable demo");
                require(a.demo()&&"cloud".equals(a.page),"Offline vehicle demo retained");
                noAutomaticSmsUi(a);
            });
            verifyManualTemplate(a);
            verifyWidget(a);
            report.putString("result","PASS: store manifest identity, launcher, online onboarding, demo, unsupported routes, callbacks and guarded pinned SMS composer widget");
            ui(a::finish);
            finish(Activity.RESULT_OK,report);
        } catch(Throwable failure) {
            report.putString("stream","Store isolation FAILED: "+failure.toString());
            android.util.Log.e("StoreIsolationProbe","Synthetic store isolation failed",failure);
            if(launched!=null) { MainActivity a=launched; runOnMainSync(a::finish); }
            finish(Activity.RESULT_CANCELED,report);
        }
    }
}
