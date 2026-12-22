package ru.rak.ha;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.EditText;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Read-only findings on saved synthetic forms. No provider, network operation or SMS send. */
final class RakMechanicsEvidenceProbe {
    private static final String LOG="RakMechanics";
    private static final String LOCAL_HINT="https://192.168.1.100:PORT", EXTERNAL_HINT="https://ha.example.org";
    private static final String OLD_LOCAL="https://192.168.240.11:18443",OLD_REMOTE="https://fixture-old.example.invalid";
    private static final String DRAFT_LOCAL="https://192.168.240.12:18443",DRAFT_REMOTE="https://fixture-draft.example.invalid";
    private final Instrumentation instrumentation;
    private final Context context;
    private final RakOfflineVisualProbe helper;

    RakMechanicsEvidenceProbe(Instrumentation i,Context c) {
        instrumentation=i;context=c;helper=new RakOfflineVisualProbe(i,c);
    }

    private static void require(boolean value,String marker){
        if(!value){android.util.Log.w(LOG,marker);throw new AssertionError(marker);}
    }

    private static void record(String marker,boolean result){
        android.util.Log.i(LOG,"MECHANICS "+marker+"="+result);
        require(result,marker);
    }

    void run(String topic)throws Exception {
        SharedPreferences p=SecureStorage.prefs(context);
        require(!RakApiProfiles.configured(p)&&!OnlineSettings.saved(p)&&!SmsProfile.configured(p),"DISPOSABLE_NO_PERSISTED_PROFILE");
        require(AppUpdates.prefs(context).edit().putBoolean("auto_check",false).putBoolean("auto_download",false).commit(),"DISABLE_UPDATER");
        MainActivity a=helper.launch();
        try{
            if(!LegalScreen.accepted(p)){
                helper.await("first-use",()->"legal_accept".equals(a.page));
                helper.ui(()->require(RakOfflineVisualProbe.click(a.root,"Принимаю условия"),"ACCEPT_TEST_TERMS"));
            }
            helper.await("own disposable activity",()->a.resumed&&a.demo()&&a.cloud.attached);
            if("ha".equals(topic)||"ha_fixed".equals(topic))auditHa(a,p,"ha_fixed".equals(topic));
            else if("inbox".equals(topic)||"inbox_fixed".equals(topic))auditInbox(a,p,"inbox_fixed".equals(topic));
            else throw new IllegalArgumentException("Invalid fixture topic");
        } finally {
            helper.ui(a::finish);
            instrumentation.waitForIdleSync();
        }
    }

    private void auditHa(MainActivity a,SharedPreferences p,boolean fixed)throws Exception{
        KeyPairGenerator keys=KeyPairGenerator.getInstance("EC");
        keys.initialize(new ECGenParameterSpec("secp256r1"));
        RakApiIdentity.Profile fixture=new RakApiIdentity.Profile(UUID.randomUUID().toString(),
            RakApiWire.b64(keys.generateKeyPair().getPublic().getEncoded()),OLD_LOCAL,OLD_REMOTE,
            UUID.randomUUID().toString(),"rak_api_v1_sign_"+UUID.randomUUID());
        SharedPreferences.Editor edit=p.edit().putBoolean(DemoSession.FLAG,false).putString("online_source","none")
            .putString(VehicleProfiles.TITLE,"Синтетический профиль HA");
        SecureStorage.write(context,edit,SecureStorage.Kind.RAK_PAIR,fixture.json().toString().getBytes(StandardCharsets.UTF_8));
        String archived=UUID.randomUUID().toString();
        String alternateLocal="https://192.168.241.11:18443",alternateRemote="https://fixture-other.example.invalid";
        if(fixed){
            // Real app navigation is enabled by an inert SMS profile; READ and SEND remain denied.
            edit.putString("number","+12025550123");
            SecureStorage.write(context,edit,SecureStorage.Kind.SMS,"0000".getBytes(StandardCharsets.UTF_8));
            // The real secure store accepts only a profile already registered in preferences.
            require(p.edit().putStringSet(VehicleProfiles.IDS,java.util.Collections.singleton(archived)).commit()
                &&VehicleProfiles.editable(p,archived),"REGISTER_SYNTHETIC_ARCHIVE_PROFILE");
            edit.putString(VehicleProfiles.prefix(archived)+VehicleProfiles.TITLE,"Второй синтетический профиль");
            edit.putString(VehicleProfiles.prefix(archived)+"online_source","none");
            RakApiIdentity.Profile alternative=new RakApiIdentity.Profile(UUID.randomUUID().toString(),fixture.spki,
                alternateLocal,alternateRemote,UUID.randomUUID().toString(),"rak_api_v1_sign_"+UUID.randomUUID());
            SecureStorage.writeProfile(context,edit,SecureStorage.Kind.RAK_PAIR,archived,alternative.json().toString().getBytes(StandardCharsets.UTF_8));
        }
        require(edit.commit(),"COMMIT_SYNTHETIC_OFFLINE_HA");
        helper.ui(()->{require(!a.haConfigured(),"FIXTURE_ONLINE_SOURCE_DISABLED");a.settings();OnlineSettings.show(a);a.cloud.pairing.showFor(VehicleProfiles.active(p));});
        fieldsReady(a);
        helper.ui(()->{require(addresses(a,OLD_LOCAL,OLD_REMOTE),"INITIAL_HA_ADDRESS_VALUES");putDraft(a);});
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        if(fixed){
            helper.await("HA Back opens discard prompt",()->!a.dialogs.isEmpty());
            helper.ui(()->{
                record("HA_BACK_ASKS_BEFORE_LEAVING","cloud_settings".equals(a.page)&&a.connectionForm.dirty());
                require(RakOfflineVisualProbe.clickDialog(a,"Продолжить настройку"),"HA_KEEP_ADDRESS_EDITS");
                record("HA_BACK_CANCEL_RETAINS_BOTH_VALUES",addresses(a,DRAFT_LOCAL,DRAFT_REMOTE));
            });
            // Dialog.dismiss() returns before input focus is restored to the Activity window.
            // A second injected key must be targeted at the form, not the dying dialog.
            helper.ui(()->traceFocus(a,"BEFORE_REFOCUS"));
            stage("HA_BACK_WAIT_FOR_FORM_FOCUS",()->a.resumed&&a.dialogs.isEmpty()
                &&a.getWindow().getDecorView().hasWindowFocus()&&a.systemBackCallback!=null);
            helper.ui(()->traceFocus(a,"AT_SECOND_BACK"));
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            stage("HA_BACK_WAIT_FOR_SECOND_PROMPT",()->!a.dialogs.isEmpty());
            helper.ui(()->require(RakOfflineVisualProbe.clickDialog(a,"Выйти"),"HA_DISCARD_ADDRESS_EDITS"));
        }
        stage("HA_BACK_WAIT_FOR_PARENT_PAGE",()->!"cloud_settings".equals(a.page));
        helper.ui(()->{
            if(!fixed)record("HA_BACK_NO_DISCARD_CONFIRMATION",a.dialogs.isEmpty());
            a.cloud.pairing.showFor(VehicleProfiles.active(p));
        });
        fieldsReady(a);
        helper.ui(()->{
            record(fixed?"HA_EXPLICIT_DISCARD_RESTORES_SAVED_VALUES":"HA_BACK_REOPEN_LOST_BOTH_EDITS",addresses(a,OLD_LOCAL,OLD_REMOTE));
            putDraft(a);
            if(fixed){
                Bundle saved=new Bundle();instrumentation.callActivityOnSaveInstanceState(a,saved);
                Bundle form=saved.getBundle("connection_form");
                record("HA_ADDRESSES_NOT_SERIALIZED",form!=null&&!form.containsKey("ha_local")&&!form.containsKey("ha_external")
                    &&!RakOfflineVisualProbe.editText(a.root,LOCAL_HINT).isSaveEnabled()
                    &&!RakOfflineVisualProbe.editText(a.root,EXTERNAL_HINT).isSaveEnabled());
            }
        });
        Application host=a.getApplication();
        AtomicReference<MainActivity> current=new AtomicReference<>(a);
        Application.ActivityLifecycleCallbacks observer=new Application.ActivityLifecycleCallbacks(){
            public void onActivityCreated(Activity activity,Bundle state){}
            public void onActivityStarted(Activity activity){}
            public void onActivityResumed(Activity activity){if(activity instanceof MainActivity)current.set((MainActivity)activity);}
            public void onActivityPaused(Activity activity){}
            public void onActivityStopped(Activity activity){}
            public void onActivitySaveInstanceState(Activity activity,Bundle state){}
            public void onActivityDestroyed(Activity activity){}
        };
        helper.ui(()->host.registerActivityLifecycleCallbacks(observer));
        try{
            try(ParcelFileDescriptor.AutoCloseInputStream input=new ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.getUiAutomation().executeShellCommand("wm size 1500x840"))){
                byte[] bytes=new byte[512];while(input.read(bytes)!=-1){}
            }
            helper.await("landscape HA form recreation",()->{
                MainActivity next=current.get();
                return next!=a&&next.resumed&&"cloud_settings".equals(next.page)
                    &&UiInsets.availableWidth(next)>UiInsets.availableHeight(next);
            });
            MainActivity after=current.get();fieldsReady(after);
            helper.ui(()->{
                if(fixed)record("HA_ROTATION_RETAINS_BOTH_VALUES",addresses(after,DRAFT_LOCAL,DRAFT_REMOTE)&&after.connectionForm.dirty());
                else record("HA_ROTATION_LOST_BOTH_EDITS",addresses(after,OLD_LOCAL,OLD_REMOTE));
                require(!after.haConfigured()&&after.cloud.rakLive==null,"ROTATION_STAYED_OFFLINE");
            });
            if(fixed){
                hitSettingsTab(after);
                helper.await("physical navigation tap opens HA discard prompt",()->!after.dialogs.isEmpty());
                helper.ui(()->{
                    record("HA_NAV_ASKS_BEFORE_LEAVING","cloud_settings".equals(after.page)&&after.connectionForm.dirty());
                    require(RakOfflineVisualProbe.clickDialog(after,"Продолжить настройку"),"HA_KEEP_FROM_NAV");
                    record("HA_NAV_CANCEL_RETAINS_BOTH_VALUES",addresses(after,DRAFT_LOCAL,DRAFT_REMOTE));
                });
                hitSettingsTab(after);
                helper.await("second physical navigation tap opens HA discard prompt",()->!after.dialogs.isEmpty());
                helper.ui(()->{
                    require(RakOfflineVisualProbe.clickDialog(after,"Выйти"),"HA_DISCARD_FROM_NAV");
                    record("HA_NAV_DISCARD_ROUTES_TO_SETTINGS","settings".equals(after.page)&&!after.connectionForm.dirty());
                    after.cloud.pairing.showFor(VehicleProfiles.active(p));
                });
                fieldsReady(after);
                helper.ui(()->{
                    require(addresses(after,OLD_LOCAL,OLD_REMOTE),"HA_NAV_DISCARD_RESTORES_SAVED_VALUES");
                    putDraft(after);
                    // Enter a different real settings target in the same Activity. Its archived
                    // stored addresses must win over the other profile's retained form values.
                    after.cloud.pairing.showFor(archived);
                });
                fieldsReady(after);
                helper.ui(()->record("HA_DRAFT_DOES_NOT_CROSS_PROFILE",
                    archived.equals(after.cloud.pairing.target())&&addresses(after,alternateLocal,alternateRemote)
                        &&!after.connectionForm.dirty()));
            }
        }finally{
            helper.ui(()->{
                host.unregisterActivityLifecycleCallbacks(observer);
                MainActivity latest=current.get();if(latest!=a)latest.finish();
            });
        }
    }

    private static void traceFocus(MainActivity a,String marker){
        android.util.Log.i(LOG,"STAGE "+marker+" focused="+a.getWindow().getDecorView().hasWindowFocus()
            +" dialogs="+a.dialogs.size()+" resumed="+a.resumed+" backRegistered="+(a.systemBackCallback!=null));
    }

    private void stage(String marker,java.util.function.BooleanSupplier ready)throws Exception {
        android.util.Log.i(LOG,"STAGE "+marker);
        try {helper.await(marker,ready);}
        catch(AssertionError timeout){android.util.Log.w(LOG,"TIMEOUT "+marker);throw timeout;}
    }

    private void hitSettingsTab(MainActivity a)throws Exception {
        helper.await("HA Settings navigation measured",()->a.resumed&&a.navigation!=null&&a.navigation.isLaidOut()
            &&a.navigation.hasWindowFocus()&&a.navigation.tabs.contains(3));
        int[] point=new int[2];
        helper.ui(()->{
            android.widget.Button b=a.navigation.items.get(a.navigation.tabs.indexOf(3));
            android.graphics.Rect visible=new android.graphics.Rect();
            require(b.getGlobalVisibleRect(visible)&&!visible.isEmpty(),"HA_SETTINGS_TAB_VISIBLE");
            b.getLocationOnScreen(point);point[0]+=b.getWidth()/2;point[1]+=b.getHeight()/2;
        });
        long down=SystemClock.uptimeMillis();
        helper.nativeTouch(down,MotionEvent.ACTION_DOWN,point[0],point[1]);
        helper.nativeTouch(down,MotionEvent.ACTION_UP,point[0],point[1]);
    }

    private void fieldsReady(MainActivity a)throws Exception {
        helper.await("HA addresses loaded",()->{
            EditText local=RakOfflineVisualProbe.editText(a.root,LOCAL_HINT);
            EditText external=RakOfflineVisualProbe.editText(a.root,EXTERNAL_HINT);
            return local!=null&&external!=null&&local.isEnabled()&&external.isEnabled()&&!a.cloud.pairing.busy.get();
        });
    }

    private static boolean addresses(MainActivity a,String local,String remote){
        return local.contentEquals(RakOfflineVisualProbe.editText(a.root,LOCAL_HINT).getText())
            &&remote.contentEquals(RakOfflineVisualProbe.editText(a.root,EXTERNAL_HINT).getText());
    }

    private static void putDraft(MainActivity a){
        RakOfflineVisualProbe.editText(a.root,LOCAL_HINT).setText(DRAFT_LOCAL);
        RakOfflineVisualProbe.editText(a.root,EXTERNAL_HINT).setText(DRAFT_REMOTE);
        require(addresses(a,DRAFT_LOCAL,DRAFT_REMOTE),"INPUT_HA_DRAFT");
    }

    private void auditInbox(MainActivity a,SharedPreferences p,boolean fixed)throws Exception {
        require(context.checkSelfPermission(Manifest.permission.READ_SMS)!=PackageManager.PERMISSION_GRANTED,"INBOX_START_WITHOUT_READ");
        SharedPreferences.Editor edit=p.edit().putBoolean(DemoSession.FLAG,false).putString("online_source","none")
            .putString(VehicleProfiles.TITLE,"Синтетический SMS-профиль").putString("number","+12025550123");
        SecureStorage.write(context,edit,SecureStorage.Kind.SMS,"0000".getBytes(StandardCharsets.UTF_8));
        require(edit.commit(),"COMMIT_SYNTHETIC_SMS_ONLY");
        helper.ui(()->{
            require(!a.haConfigured()&&a.smsConfigured(),"FIXTURE_SMS_READ_ONLY");
            a.showInbox();
            require(RakOfflineVisualProbe.textView(a.root,"Разрешить чтение SMS")!=null,"INITIAL_SMS_PERMISSION_BUTTON");
            a.onRequestPermissionsResult(12,new String[]{Manifest.permission.READ_SMS},new int[]{PackageManager.PERMISSION_DENIED});
            android.view.View settings=RakOfflineVisualProbe.textView(a.root,"Открыть настройки приложения");
            if(fixed)record("INBOX_DENIAL_OFFERS_SETTINGS",settings!=null&&settings.getVisibility()==android.view.View.VISIBLE);
            else record("INBOX_DENIAL_HAS_NO_SETTINGS_HANDOFF",a.dialogs.isEmpty()&&settings==null);
        });
        if(fixed){
            helper.ui(()->require(RakOfflineVisualProbe.click(a.root,"Открыть настройки приложения"),"OPEN_APP_PERMISSION_SETTINGS"));
            helper.await("Android Settings foreground",()->!a.resumed);
            long until=SystemClock.elapsedRealtime()+8000;
            boolean androidSettings=false;
            while(SystemClock.elapsedRealtime()<until){
                android.view.accessibility.AccessibilityNodeInfo node=instrumentation.getUiAutomation().getRootInActiveWindow();
                if(node!=null&&"com.android.settings".contentEquals(node.getPackageName())){androidSettings=true;break;}
                SystemClock.sleep(80);
            }
            record("INBOX_HANDOFF_OPENS_ANDROID_SETTINGS",androidSettings);
        }
        // Grant READ_SMS on the disposable emulator. The fixed handoff must recover on Activity
        // resume, as a grant from app settings doesn't call onRequestPermissionsResult.
        instrumentation.getUiAutomation().grantRuntimePermission(context.getPackageName(),Manifest.permission.READ_SMS);
        require(context.checkSelfPermission(Manifest.permission.READ_SMS)==PackageManager.PERMISSION_GRANTED,"OS_READ_SMS_GRANTED");
        if(fixed){
            try(ParcelFileDescriptor.AutoCloseInputStream input=new ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.getUiAutomation().executeShellCommand("input keyevent 4"))){
                byte[] bytes=new byte[512];while(input.read(bytes)!=-1){}
            }
            helper.await("resume Inbox after Android Settings",()->a.resumed&&"inbox".equals(a.page));
        }
        helper.ui(()->{
            if(!fixed)a.onRequestPermissionsResult(12,new String[]{Manifest.permission.READ_SMS},new int[]{PackageManager.PERMISSION_GRANTED});
            if(fixed) {
                android.view.View settings=RakOfflineVisualProbe.textView(a.root,"Открыть настройки приложения");
                record("INBOX_GRANT_UPDATES_ACTION_AND_SETTINGS_LINK",
                    RakOfflineVisualProbe.textView(a.root,"Разрешить чтение SMS")==null&&
                    RakOfflineVisualProbe.textView(a.root,"Обновить сообщения")!=null&&
                    (settings==null||settings.getVisibility()==android.view.View.GONE));
            } else record("INBOX_BUTTON_STILL_ASKS_FOR_GRANTED_PERMISSION",
                RakOfflineVisualProbe.textView(a.root,"Разрешить чтение SMS")!=null&&
                RakOfflineVisualProbe.textView(a.root,"Обновить сообщения")==null);
            a.smsSettings();
            EditText number=RakOfflineVisualProbe.editText(a.root,"+7 (___) ___-__-__");
            if(number==null)number=RakOfflineVisualProbe.editText(a.root,null);
            require(number!=null,"SMS_DRAFT_NUMBER_FIELD");
            number.setText("+12025550124");
            require(a.connectionForm.dirty(),"SMS_DRAFT_DIRTY");
            a.showBanner("Синтетическое уведомление","Без отправки SMS",true,true);
        });
        helper.await("synthetic incoming banner",()->a.actionBanner!=null&&a.actionBanner.getWidth()>0&&a.actionBanner.hasWindowFocus());
        int[] point=new int[2];
        helper.ui(()->{a.actionBanner.getLocationOnScreen(point);point[0]+=a.actionBanner.getWidth()/2;point[1]+=a.actionBanner.getHeight()/2;});
        Thread.sleep(250);
        long down=SystemClock.uptimeMillis();
        helper.nativeTouch(down,MotionEvent.ACTION_DOWN,point[0],point[1]);
        helper.nativeTouch(down,MotionEvent.ACTION_UP,point[0],point[1]);
        if(fixed){
            helper.await("banner requests discard confirmation",()->!a.dialogs.isEmpty());
            helper.ui(()->{
                record("SMS_BANNER_ASKS_BEFORE_LEAVING_FORM","sms_settings".equals(a.page)&&a.connectionForm.dirty());
                require(RakOfflineVisualProbe.clickDialog(a,"Продолжить настройку"),"KEEP_SMS_DRAFT");
                record("SMS_BANNER_CANCEL_RETAINS_DIRTY_FORM","sms_settings".equals(a.page)&&a.connectionForm.dirty());
                a.showBanner("Синтетическое уведомление","Без отправки SMS",true,true);
                require(a.actionBanner!=null&&a.actionBanner.performClick(),"OPEN_SYNTHETIC_SMS_BANNER");
                require(RakOfflineVisualProbe.clickDialog(a,"Выйти"),"DISCARD_SMS_DRAFT_EXPLICITLY");
                record("SMS_BANNER_DISCARD_ROUTES_TO_INBOX","inbox".equals(a.page)&&!a.connectionForm.dirty());
            });
        }else{
            helper.await("banner routes to Inbox",()->"inbox".equals(a.page));
            helper.ui(()->record("SMS_BANNER_ABANDONS_DIRTY_FORM_WITHOUT_PROMPT",a.dialogs.isEmpty()&&!a.connectionForm.dirty()));
        }
    }
}
