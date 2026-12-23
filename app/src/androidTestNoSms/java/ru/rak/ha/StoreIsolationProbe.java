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
    @Override public void onCreate(Bundle args) {
        seedUpgrade=args!=null && "seed".equals(args.getString("upgrade")); super.onCreate(args); start();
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
    @Override public void onStart() {
        Bundle report=new Bundle(); MainActivity launched=null;
        try {
            Context c=getTargetContext(); String pkg=c.getPackageName();
            require(!VariantFeatures.SMS&&VariantFeatures.COMPOSER&&!VariantFeatures.SELF_UPDATE,"Store compile-time flags");
            require("ru.rak.ha.se".equals(pkg),"Distinct application identity");
            PackageInfo p=c.getPackageManager().getPackageInfo(pkg,PackageManager.GET_PERMISSIONS|PackageManager.GET_RECEIVERS|PackageManager.GET_ACTIVITIES|PackageManager.GET_PROVIDERS|PackageManager.GET_SERVICES);
            android.content.SharedPreferences settings=c.getSharedPreferences("settings",Context.MODE_PRIVATE);
            if(seedUpgrade){
                require(p.getLongVersionCode()==160,"Fixture old code 160");
                require(settings.edit().putBoolean("hold_to_send",true).putString("store_upgrade_probe","preserved").commit(),"Persist user preference");
                report.putString("result","PASS: predecessor saved command confirmation preference"); finish(Activity.RESULT_OK,report); return;
            }
            require(settings.getBoolean("hold_to_send",false)&&"preserved".equals(settings.getString("store_upgrade_probe","")),"User settings survived 160 to 161");
            require("5.4.21".equals(p.versionName)&&p.getLongVersionCode()==161,"Version parity");
            HashSet<String> permissions=new HashSet<>();
            if(p.requestedPermissions!=null) Collections.addAll(permissions,p.requestedPermissions);
            for(String forbidden:new String[]{"SEND_SMS","READ_SMS","RECEIVE_SMS","WRITE_SMS","RECEIVE_MMS","RECEIVE_WAP_PUSH","REQUEST_INSTALL_PACKAGES","READ_CONTACTS"}) require(!permissions.contains("android.permission."+forbidden),"No "+forbidden);
            if(p.receivers!=null) for(android.content.pm.ActivityInfo r:p.receivers) require(!r.name.contains("Sms"),"No SMS receiver");
            if(p.activities!=null) for(android.content.pm.ActivityInfo r:p.activities) require(!r.name.contains("Sms"),"No SMS widget config");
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
            report.putString("result","PASS: store manifest identity, launcher, online onboarding, demo, unsupported routes and callbacks");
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
