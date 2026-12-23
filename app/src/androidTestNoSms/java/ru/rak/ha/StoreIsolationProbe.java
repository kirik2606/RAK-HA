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
        if(view instanceof TextView && ((TextView)view).getText().toString().replace("RAK HA (No SMS)","RAK HA").contains(part)) return true;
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
    private static void noSmsUi(MainActivity a) {
        require(!a.smsConfigured(),"SMS not configured");
        require(!a.mainTabAvailable("controls")&&!a.mainTabAvailable("inbox"),"SMS tabs unavailable");
        require(!hasText(a.root,"SMS")&&!hasText(a.root,"СМС"),"SMS absent from actual screen");
    }
    @Override public void onStart() {
        Bundle report=new Bundle(); MainActivity launched=null;
        try {
            Context c=getTargetContext(); String pkg=c.getPackageName();
            require(!VariantFeatures.SMS&&!VariantFeatures.SELF_UPDATE,"Store compile-time flags");
            require("ru.rak.ha.nosms".equals(pkg),"Distinct application identity");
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
                noSmsUi(a);
                require(hasText(a.root,"Home Assistant")&&hasText(a.root,"Призрак")&&hasText(a.root,"Pandora")&&hasText(a.root,"StarLine")&&hasText(a.root,"ZONT"),"All online onboarding routes visible");
                String before=a.page;
                VehicleProfiles.beginSetup(a,"sms");
                require(before.equals(a.page)&&!VehicleProfiles.drafting(a.prefs),"Forged SMS-only setup cannot create a draft");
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
                require(!"controls".equals(a.page),"Saved SMS controls blocked");
                a.restorePage="inbox"; a.restoreScreen();
                require(!"inbox".equals(a.page),"Saved inbox blocked");
                a.smsSettingsFor(VehicleProfiles.active(a.prefs));
                require("settings".equals(a.page),"Former SMS settings inaccessible");
                a.widgetsHelp(); noSmsUi(a);
                a.supportPage(); noSmsUi(a);
            });
            ui(()->{
                a.onboarding();
                require(tap(a.root,"Демонстрационный режим")||tap(a.root,"Вернуться в деморежим"),"Open reviewable demo");
                require(a.demo()&&"cloud".equals(a.page),"Offline vehicle demo retained");
                noSmsUi(a);
            });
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
