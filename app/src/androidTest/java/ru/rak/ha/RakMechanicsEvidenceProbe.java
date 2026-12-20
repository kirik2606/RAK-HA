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
            if("ha".equals(topic))auditHa(a,p);
            else if("inbox".equals(topic))auditInbox(a,p);
            else throw new IllegalArgumentException("Invalid fixture topic");
        } finally {
            helper.ui(a::finish);
            instrumentation.waitForIdleSync();
        }
    }

    private void auditHa(MainActivity a,SharedPreferences p)throws Exception{
        KeyPairGenerator keys=KeyPairGenerator.getInstance("EC");
        keys.initialize(new ECGenParameterSpec("secp256r1"));
        RakApiIdentity.Profile fixture=new RakApiIdentity.Profile(UUID.randomUUID().toString(),
            RakApiWire.b64(keys.generateKeyPair().getPublic().getEncoded()),OLD_LOCAL,OLD_REMOTE,
            UUID.randomUUID().toString(),"rak_api_v1_sign_"+UUID.randomUUID());
        SharedPreferences.Editor edit=p.edit().putBoolean(DemoSession.FLAG,false).putString("online_source","none")
            .putString(VehicleProfiles.TITLE,"Синтетический профиль HA");
        SecureStorage.write(context,edit,SecureStorage.Kind.RAK_PAIR,fixture.json().toString().getBytes(StandardCharsets.UTF_8));
        require(edit.commit(),"COMMIT_SYNTHETIC_OFFLINE_HA");
        helper.ui(()->{require(!a.haConfigured(),"FIXTURE_ONLINE_SOURCE_DISABLED");a.settings();OnlineSettings.show(a);a.cloud.pairing.showFor(VehicleProfiles.active(p));});
        fieldsReady(a);
        helper.ui(()->{require(addresses(a,OLD_LOCAL,OLD_REMOTE),"INITIAL_HA_ADDRESS_VALUES");putDraft(a);});
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        helper.await("actual Back navigates from HA form",()->!"cloud_settings".equals(a.page));
        helper.ui(()->{
            record("HA_BACK_NO_DISCARD_CONFIRMATION",a.dialogs.isEmpty());
            a.cloud.pairing.showFor(VehicleProfiles.active(p));
        });
        fieldsReady(a);
        helper.ui(()->{
            record("HA_BACK_REOPEN_LOST_BOTH_EDITS",addresses(a,OLD_LOCAL,OLD_REMOTE));
            putDraft(a);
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
                record("HA_ROTATION_LOST_BOTH_EDITS",addresses(after,OLD_LOCAL,OLD_REMOTE));
                require(!after.haConfigured()&&after.cloud.rakLive==null,"ROTATION_STAYED_OFFLINE");
            });
        }finally{
            helper.ui(()->{
                host.unregisterActivityLifecycleCallbacks(observer);
                MainActivity latest=current.get();if(latest!=a)latest.finish();
            });
        }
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

    private void auditInbox(MainActivity a,SharedPreferences p)throws Exception {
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
            record("INBOX_DENIAL_HAS_NO_SETTINGS_HANDOFF",a.dialogs.isEmpty()&&
                RakOfflineVisualProbe.textView(a.root,"Открыть настройки приложения")==null);
        });
        // Make Android actually grant READ_SMS on the disposable emulator, then exercise the app's callback.
        instrumentation.getUiAutomation().grantRuntimePermission(context.getPackageName(),Manifest.permission.READ_SMS);
        require(context.checkSelfPermission(Manifest.permission.READ_SMS)==PackageManager.PERMISSION_GRANTED,"OS_READ_SMS_GRANTED");
        helper.ui(()->{
            a.onRequestPermissionsResult(12,new String[]{Manifest.permission.READ_SMS},new int[]{PackageManager.PERMISSION_GRANTED});
            record("INBOX_BUTTON_STILL_ASKS_FOR_GRANTED_PERMISSION",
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
        helper.await("banner routes to Inbox",()->"inbox".equals(a.page));
        helper.ui(()->record("SMS_BANNER_ABANDONS_DIRTY_FORM_WITHOUT_PROMPT",a.dialogs.isEmpty()&&!a.connectionForm.dirty()));
    }
}
