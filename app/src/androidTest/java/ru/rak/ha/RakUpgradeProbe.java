package ru.rak.ha;

import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Collections;

/** Offline, disposable emulator only. The same test APK targets the old and new signed release. */
public final class RakUpgradeProbe extends Instrumentation {
    private Bundle args;
    private String legacyVerifier="not_checked";
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);args=arguments;start();}
    private static void require(boolean value,String label){if(!value)throw new AssertionError(label);}
    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static String sample(SecureStorage.Kind kind){return "synthetic-upgrade-"+kind.name();}
    private void providers(Context c)throws Exception {
        require(VehicleWidgets.PROVIDERS.length==4,"widget count");
        for(Class<?> type:VehicleWidgets.PROVIDERS)c.getPackageManager().getReceiverInfo(new ComponentName(c,type),0);
    }
    private static final String CLIENT="11111111-1111-4111-8111-111111111111";
    private static final String SERVER="22222222-2222-4222-8222-222222222222";
    private static final String ALIAS="rak_api_v1_sign_"+CLIENT;
    private static RakApiIdentity.Profile profile(Context c)throws Exception{
        byte[] der=SecureStorage.store().getCertificate(ALIAS).getPublicKey().getEncoded();
        return new RakApiIdentity.Profile(SERVER,RakApiWire.b64(der),"https://127.0.0.1:49152","https://ha.example.org",CLIENT,ALIAS);
    }
    private String previous(){return args.getString("previous","5.4.0");}
    private String candidateVersion(){return args.getString("candidate_version","5.4.1");}
    private int candidateCode(){return Integer.parseInt(args.getString("candidate_code","119"));}
    private int previousCode(){if(args.containsKey("previous_code"))return Integer.parseInt(args.getString("previous_code"));switch(previous()){case "5.4.2-rc.14":return 133;case "5.4.2-rc.13":return 132;case "5.4.2-rc.11":return 130;case "5.4.2-rc.10":return 129;case "5.4.2-rc.9":return 128;case "5.4.2-rc.8":return 127;case "5.4.2-rc.7":return 126;case "5.4.2-rc.6":return 125;case "5.4.2-rc.5":return 124;case "5.4.2-rc.4":return 123;case "5.4.2-rc.3":return 122;case "5.4.2-rc.2":return 121;case "5.4.2-rc.1":return 120;case "5.4.1":return 119;case "5.4.0":return 118;default:return 114;}}
    private boolean disposableSigner(){return "1".equals(args.getString("disposable_signer","0"));}
    private static boolean sameSigner(android.content.pm.PackageInfo own,android.content.pm.PackageInfo candidate){
        return own.signingInfo!=null&&candidate.signingInfo!=null
            &&!own.signingInfo.hasMultipleSigners()&&!candidate.signingInfo.hasMultipleSigners()
            &&java.util.Arrays.equals(own.signingInfo.getApkContentsSigners(),candidate.signingInfo.getApkContentsSigners());
    }
    private boolean legacyStable(){return "5.2.4".equals(previous());}
    private static final String ARCHIVED="77777777-7777-4777-8777-777777777777";
    private static final String PANDORA="88888888-8888-4888-8888-888888888888";
    private void checkArchivedProfiles(Context c,String stage){
        if(legacyStable())return;
        SharedPreferences p=SecureStorage.prefs(c);
        require(VehicleProfiles.PRIMARY.equals(VehicleProfiles.active(p)),stage+": primary active");
        require(VehicleProfiles.ids(p).contains(ARCHIVED),stage+": Tecel profile registered");
        require(VehicleProfiles.ids(p).contains(PANDORA),stage+": Pandora profile registered");
        require(p.contains(VehicleProfiles.prefix(ARCHIVED)+"tecel_cipher")&&p.contains(VehicleProfiles.prefix(ARCHIVED)+"tecel_iv"),stage+": archived Tecel encrypted envelope exists");
        require(p.contains(VehicleProfiles.prefix(PANDORA)+"external_cipher")&&p.contains(VehicleProfiles.prefix(PANDORA)+"external_iv"),stage+": archived Pandora encrypted envelope exists");
    }
    private void seed(Context c)throws Exception{
        require(previous().equals(AppUpdates.version(c)),"old version");
        SharedPreferences.Editor ed=SecureStorage.prefs(c).edit();
        for(SecureStorage.Kind k:new SecureStorage.Kind[]{SecureStorage.Kind.HA,SecureStorage.Kind.TECEL,SecureStorage.Kind.SMS})
            SecureStorage.write(c,ed,k,bytes(sample(k)));
        java.security.KeyPairGenerator keys=java.security.KeyPairGenerator.getInstance("EC","AndroidKeyStore");
        keys.initialize(new android.security.keystore.KeyGenParameterSpec.Builder(ALIAS,android.security.keystore.KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(new java.security.spec.ECGenParameterSpec("secp256r1")).setDigests(android.security.keystore.KeyProperties.DIGEST_SHA256).build());
        keys.generateKeyPair();
        RakApiIdentity.Profile paired=profile(c);
        org.json.JSONObject stored=paired.json();
        SecureStorage.write(c,ed,SecureStorage.Kind.RAK_PAIR,bytes(stored.toString()));
        require(ed.putString("ha_device",RakApiVehicle.device(paired)).putString("cloud_device",RakApiVehicle.device(paired))
            .putString("cloud_name","Synthetic vehicle").putString("theme_mode","dark").putInt("custom_color",0xff123456)
            .putBoolean("custom_accent",true).putString("number","+70000000000").putString("online_source","ha").putInt("legal_revision",("5.4.0".equals(previous())||"5.4.1".equals(previous())||"5.4.2-rc.1".equals(previous())||"5.4.2-rc.2".equals(previous())||"5.4.2-rc.3".equals(previous())||"5.4.2-rc.4".equals(previous())||"5.4.2-rc.5".equals(previous())||"5.4.2-rc.6".equals(previous())||"5.4.2-rc.7".equals(previous())||"5.4.2-rc.8".equals(previous())||"5.4.2-rc.9".equals(previous())||"5.4.2-rc.10".equals(previous()))?8:7).commit(),"seed preferences");
        require(AppUpdates.prefs(c).edit().putBoolean("auto_check",false).putBoolean("auto_download",false).commit(),"disable updates");
        ServiceReminders.Item item=new ServiceReminders.Item();item.name="Synthetic service";item.date=LocalDate.of(2030,1,1);
        require(new ServiceReminders(c,"vehicle:local:").save(Collections.singletonList(item)),"seed service reminder");
        if(!legacyStable()){
        String archived=ARCHIVED;require(VehicleProfiles.swap(SecureStorage.prefs(c),archived,"Existing car","tecel"),"seed existing second profile");SharedPreferences.Editor other=SecureStorage.prefs(c).edit();SecureStorage.write(c,other,SecureStorage.Kind.TECEL,bytes("synthetic-existing-profile"));require(other.putString("cloud_device","123").commit(),"seed archive");require(VehicleProfiles.swap(SecureStorage.prefs(c),VehicleProfiles.PRIMARY,null,null),"restore primary before upgrade");
        String external=PANDORA;
        // Old RC1 cannot create external profiles directly; reproduce the former two-step HA -> provider setup.
        require(VehicleProfiles.swap(SecureStorage.prefs(c),external,"Existing Pandora","ha"),"seed existing Pandora profile");
        SharedPreferences.Editor direct=SecureStorage.prefs(c).edit();
        SecureStorage.write(c,direct,SecureStorage.Kind.EXTERNAL,bytes("{\"provider\":\"pandora\",\"account\":\"1\",\"token\":\"synthetic-existing-pandora\"}"));
        require(direct.putString("online_source","pandora").putString("direct_provider","pandora").putString("external_device","123").putString("cloud_device","123").commit(),"seed existing external credentials");
        require(VehicleProfiles.swap(SecureStorage.prefs(c),VehicleProfiles.PRIMARY,null,null),"restore primary before upgrade");
        }
        checkArchivedProfiles(c,"after seed");
        require(c.getExternalFilesDir(null)!=null,"candidate directory");
        providers(c);
    }
    @SuppressWarnings("deprecation")
    private void validateCandidate(Context c)throws Exception{
        require(previous().equals(AppUpdates.version(c)),"old verifier");
        checkArchivedProfiles(c,"before APK upgrade");
        File pushed=new File(c.getExternalFilesDir(null),"rak-candidate.apk");
        File folder=AppUpdates.folder(c);require(folder.isDirectory()||folder.mkdirs(),"private update directory");
        File apk=new File(folder,"upgrade-probe.apk");
        require(pushed.isFile()&&pushed.length()>0&&pushed.length()<=AppUpdates.LIMIT,"candidate file");
        try(java.io.FileInputStream in=new java.io.FileInputStream(pushed);FileOutputStream out=new FileOutputStream(apk)){
            byte[] buffer=new byte[16384];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
        }
        require(apk.length()==pushed.length(),"candidate copied into actual updater directory");
        android.content.pm.PackageManager pm=c.getPackageManager();
        int flags=android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES;
        android.content.pm.PackageInfo own=pm.getPackageInfo(c.getPackageName(),flags);
        android.content.pm.PackageInfo candidate=pm.getPackageArchiveInfo(apk.getAbsolutePath(),flags|android.content.pm.PackageManager.GET_SIGNATURES);
        require(candidate!=null&&c.getPackageName().equals(candidate.packageName)&&candidateVersion().equals(candidate.versionName)
                &&AppUpdates.code(candidate)==candidateCode()&&AppUpdates.code(own)==previousCode(),"candidate identity/version");
        if(disposableSigner()){
            require(sameSigner(own,candidate),"same disposable signer for Android in-place migration");
            require(!AppUpdates.signed(candidate)&&!AppUpdates.signed(own)
                &&!AppUpdates.verified(c,apk,candidateVersion()),"disposable signer rejected by production updater");
            legacyVerifier="disposable_signer_not_distribution";
        }else{
            require(AppUpdates.signed(candidate)&&AppUpdates.signed(own),"both packages have the pinned current signer");
            if(AppUpdates.verified(c,apk,candidateVersion()))legacyVerifier="PASS";
            else throw new AssertionError(previous()+" updater rejected signed candidate");
        }
        require(!AppUpdates.verified(c,apk,previous()),"wrong version rejected");
        File bad=new File(c.getCacheDir(),"invalid.apk");
        try(FileOutputStream out=new FileOutputStream(bad)){out.write(bytes("not an APK"));}
        require(!AppUpdates.verified(c,bad,candidateVersion()),"invalid APK rejected");
        bad.delete();
    }
    private void after(Context c)throws Exception{
        require(candidateVersion().equals(AppUpdates.version(c)),"upgraded version");
        require(ProviderConfig.load(c).configured("starline")&&(ProviderConfig.load(c).configured("zont")!=disposableSigner())&&ProviderConfig.load(c).value("STARLINE_APP_ID").isEmpty()&&ProviderConfig.load(c).value("STARLINE_APP_SECRET").isEmpty(),"distribution identity present only in a production-signed upgrade input");
        for(SecureStorage.Kind k:new SecureStorage.Kind[]{SecureStorage.Kind.HA,SecureStorage.Kind.TECEL,SecureStorage.Kind.SMS})
            require(sample(k).equals(SecureStorage.readText(c,k)),"preserved encrypted "+k.name());
        SharedPreferences p=SecureStorage.prefs(c);
        require("Synthetic vehicle".equals(p.getString("cloud_name","")),"vehicle alias");
        require("dark".equals(p.getString("theme_mode",""))&&p.getBoolean("custom_accent",false)&&p.getInt("custom_color",0)==0xff123456,"appearance");
        require(OnlineSettings.haSaved(p),"existing pairing survives");
        RakApiIdentity.Profile paired=RakApiProfiles.active(c);
        require(paired!=null&&paired.local.equals(profile(c).local)&&paired.external.equals(profile(c).external)&&paired.alias.equals(ALIAS)&&paired.clientId.equals(CLIENT)&&paired.serverId.equals(SERVER)&&paired.spki.equals(profile(c).spki)&&RakApiVehicle.device(paired).equals(p.getString("cloud_device","")),"identity and both HTTPS origins preserved");
        byte[] challenge=bytes("synthetic signed upgrade proof");
        java.security.Signature verify=java.security.Signature.getInstance("SHA256withECDSA");
        verify.initVerify(SecureStorage.store().getCertificate(ALIAS).getPublicKey());verify.update(challenge);
        require(verify.verify(RakApiWire.decode(RakApiIdentity.sign(c,ALIAS,challenge),80)),"existing nonexportable key signs after upgrade");
        require(!AppUpdates.auto(c)&&!AppUpdates.download(c),"update settings");
        require(new ServiceReminders(c,"vehicle:local:").read().stream().anyMatch(i->"Synthetic service".equals(i.name)),"service reminder");
        providers(c);
        String archived=ARCHIVED;
        if(!legacyStable()){
        checkArchivedProfiles(c,"after APK upgrade");
        require(VehicleProfiles.swap(p,archived,null,null),"existing second profile survives upgrade");require("synthetic-existing-profile".equals(SecureStorage.readText(c,SecureStorage.Kind.TECEL))&&"123".equals(p.getString("cloud_device","")),"existing profile credentials preserved");require(VehicleProfiles.swap(p,VehicleProfiles.PRIMARY,null,null),"restore original after migration");
        String existingExternal=PANDORA;
        require(VehicleProfiles.swap(p,existingExternal,null,null),"existing Pandora survives upgrade");
        require("pandora".equals(OnlineSettings.source(p))&&OnlineSettings.saved(p)&&SecureStorage.readText(c,SecureStorage.Kind.EXTERNAL).contains("synthetic-existing-pandora"),"existing encrypted Pandora preserved");
        require(VehicleProfiles.swap(p,VehicleProfiles.PRIMARY,null,null),"restore primary after checking Pandora");
        }else{
            require(VehicleProfiles.swap(p,archived,"New synthetic car","tecel"),"create profile after stable migration");
            require(VehicleProfiles.swap(p,VehicleProfiles.PRIMARY,null,null),"restore primary after stable migration");
        }
        require(LegalScreen.accepted(p)==("5.4.0".equals(previous())||"5.4.1".equals(previous())||"5.4.2-rc.1".equals(previous())||"5.4.2-rc.2".equals(previous())||"5.4.2-rc.3".equals(previous())||"5.4.2-rc.4".equals(previous())||"5.4.2-rc.5".equals(previous())||"5.4.2-rc.6".equals(previous())||"5.4.2-rc.7".equals(previous())||"5.4.2-rc.8".equals(previous())||"5.4.2-rc.9".equals(previous())||"5.4.2-rc.10".equals(previous())),"unchanged legal revision preserved; older revision still requires acceptance");require(p.edit().putInt("legal_revision",LegalScreen.REVISION).commit(),"synthetic consent for subsequent probe");
        exerciseProfiles(c,paired);
        require(VehicleProfiles.swap(p,archived,null,null),"select archived car for provider isolation");SharedPreferences.Editor ed=p.edit();SecureStorage.write(c,ed,SecureStorage.Kind.EXTERNAL,bytes("{\"provider\":\"zont\",\"token\":\"synthetic-fixture\"}"));require(ed.putString("direct_provider","zont").putString("online_source","zont").putString("external_device","123").putString("cloud_device","123").remove("tecel_cipher").remove("tecel_iv").commit(),"store new provider");require(OnlineSettings.external(p)&&OnlineSettings.saved(p),"external selected");require(VehicleProfiles.swap(p,VehicleProfiles.PRIMARY,null,null)&&!p.contains("external_cipher"),"external credential isolated from primary");require(VehicleProfiles.swap(p,archived,null,null)&&SecureStorage.readText(c,SecureStorage.Kind.EXTERNAL).contains("synthetic-fixture"),"external archive preserved");require(VehicleProfiles.swap(p,VehicleProfiles.PRIMARY,null,null),"restore primary");
        File apk=new File(AppUpdates.folder(c),"upgrade-probe.apk");
        require(apk.isFile()&&(AppUpdates.signed(AppUpdates.archiveInfo(c,apk))!=disposableSigner()),"new archive parser enforces production signer");
        require(!AppUpdates.verified(c,apk,candidateVersion()),"same version rejected");
        apk.delete();new File(c.getExternalFilesDir(null),"rak-candidate.apk").delete();
        if("5.4.26".equals(candidateVersion()))updaterLifecycle(c);
    }
    /** The same signed-upgrade emulator: real system shade/focus + real UI/prefs;
        WorkManager job is deliberately delayed, completion is synthetic, no APK launch. */
    private void updaterLifecycle(Context c)throws Exception {
        SharedPreferences settings=SecureStorage.prefs(c),updates=AppUpdates.prefs(c);
        boolean wasDemo=settings.getBoolean(DemoSession.FLAG,false);
        require(!AppUpdates.auto(c)&&!AppUpdates.download(c),"updater fixture has no automatic network traffic");
        require(!AppUpdates.autoOpen(c),"installer auto-open defaults off");
        require(settings.edit().putBoolean(DemoSession.FLAG,true).commit(),"offline updater UI fixture");
        androidx.work.OneTimeWorkRequest delayed=new androidx.work.OneTimeWorkRequest.Builder(AppUpdates.class)
            .setInitialDelay(1,java.util.concurrent.TimeUnit.HOURS).build();
        androidx.work.WorkManager wm=androidx.work.WorkManager.getInstance(c);
        String id=delayed.getId().toString(),future="99.99.99";
        File placeholder=AppUpdates.versionFile(c,future);
        MainActivity activity=null;
        try {
            wm.enqueue(delayed).getResult().get(10,java.util.concurrent.TimeUnit.SECONDS);
            activity=(MainActivity)startActivitySync(new android.content.Intent(c,MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            final MainActivity screen=activity;
            runOnMainSync(()->{
                updates.edit().putString("manual_work_id",id).putLong("manual_started",System.currentTimeMillis()).putString("status","Синтетическое скачивание").apply();
                AppUpdates.show(screen);
            });
            awaitUi(()->AppUpdates.canShow(screen)&&!updateButton(screen,"Проверить обновления").isEnabled(),"foreground and busy");
            shell("cmd statusbar expand-notifications");
            awaitUi(()->!screen.hasWindowFocus()&&!AppUpdates.canShow(screen),"notification shade takes input focus");
            // A placeholder only demonstrates presentation of an already-produced result.
            // Do not call verification or installation for this file.
            File dir=placeholder.getParentFile();require(dir.isDirectory()||dir.mkdirs(),"fixture private update directory");
            try(FileOutputStream file=new FileOutputStream(placeholder)){file.write(bytes("synthetic presentation fixture, not an APK"));}
            runOnMainSync(()->{
                updates.edit().putString("ready_version",future).apply();
                require(AppUpdates.settle(c,id,"ready","Синтетическое завершение",future),"settle while shade open");
            });
            shell("cmd statusbar collapse");
            awaitUi(()->AppUpdates.canShow(screen)&&updateButton(screen,"Проверить обновления").isEnabled()
                &&updateButton(screen,"Установить обновление").getVisibility()==android.view.View.VISIBLE
                &&updateButton(screen,"Установить обновление").isEnabled(),"dismiss shade: READY, active buttons and no installer");
            require(updates.getString("manual_work_id","").isEmpty()&&!updates.getBoolean("install_prompted_"+future,false),"terminal work cleared and no unsolicited prompt");
            runOnMainSync(()->{screen.settings();AppUpdates.show(screen);});
            awaitUi(()->updateButton(screen,"Проверить обновления").isEnabled()&&updateButton(screen,"Установить обновление").isEnabled(),"reopen update page");
        }finally {
            try{shell("cmd statusbar collapse");}catch(Exception ignored){}
            if(activity!=null){final MainActivity screen=activity;runOnMainSync(screen::finish);}
            wm.cancelWorkById(delayed.getId());
            updates.edit().remove("manual_work_id").remove("manual_started").remove("manual_result_id").remove("manual_result_version").remove("ready_version").remove("status").apply();
            placeholder.delete();settings.edit().putBoolean(DemoSession.FLAG,wasDemo).commit();
        }
    }
    private void awaitUi(java.util.function.BooleanSupplier check,String label)throws Exception{
        for(int i=0;i<60;i++){boolean[] ok={false};runOnMainSync(()->{try{ok[0]=check.getAsBoolean();}catch(NullPointerException pending){}});
            if(ok[0])return;Thread.sleep(100);}
        throw new AssertionError(label);
    }
    private static android.widget.Button updateButton(MainActivity a,String text){return updateButton(a.root,text);}
    private static android.widget.Button updateButton(android.view.View v,String text){
        if(v instanceof android.widget.Button&&text.contentEquals(((android.widget.Button)v).getText()))return (android.widget.Button)v;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)v;for(int i=0;i<group.getChildCount();i++){android.widget.Button found=updateButton(group.getChildAt(i),text);if(found!=null)return found;}}
        return null;
    }
    private void shell(String command)throws Exception{
        try(java.io.InputStream in=new android.os.ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(command))){
            byte[] buf=new byte[512];while(in.read(buf)!=-1){}
        }
    }
    /** Isolated emulator: no connections, no command dispatch, real encrypted envelopes and signing keys. */
    private void exerciseProfiles(Context c,RakApiIdentity.Profile first)throws Exception{
        SharedPreferences p=SecureStorage.prefs(c);
        require(VehicleProfiles.PRIMARY.equals(VehicleProfiles.active(p)),"legacy primary retained");
        String initial=VehicleProfiles.token(p),oldCipher=p.getString("rak_pair_cipher","");
        p.edit().putString("metric_slot:ha:"+RakApiVehicle.device(first)+":hero:0","rpm").commit();
        String ha="33333333-3333-4333-8333-333333333333",tecel="44444444-4444-4444-8444-444444444444",other="55555555-5555-4555-8555-555555555555";
        require(VehicleProfiles.swap(p,ha,"Car 2","ha"),"add second HA");
        require(!RakApiProfiles.configured(p)&&!OnlineSettings.saved(p)&&!p.contains("cipher")&&p.getString("cloud_device","").isEmpty(),"empty independent connection");
        require(!VehicleProfiles.current(p,initial),"old widget token invalid");
        String client="66666666-6666-4666-8666-666666666666",alias="rak_api_v1_sign_"+client;
        java.security.KeyPairGenerator keys=java.security.KeyPairGenerator.getInstance("EC","AndroidKeyStore");
        keys.initialize(new android.security.keystore.KeyGenParameterSpec.Builder(alias,android.security.keystore.KeyProperties.PURPOSE_SIGN).setAlgorithmParameterSpec(new java.security.spec.ECGenParameterSpec("secp256r1")).setDigests(android.security.keystore.KeyProperties.DIGEST_SHA256).build());
        keys.generateKeyPair();
        RakApiIdentity.Profile second=new RakApiIdentity.Profile(SERVER,RakApiWire.b64(SecureStorage.store().getCertificate(alias).getPublicKey().getEncoded()),"https://127.0.0.1:49153","https://ha2.example.org",client,alias);
        SharedPreferences.Editor ed=p.edit();SecureStorage.write(c,ed,SecureStorage.Kind.RAK_PAIR,bytes(second.json().toString()));require(ed.putString("cloud_device",RakApiVehicle.device(second)).putString("ha_device",RakApiVehicle.device(second)).commit(),"second HA credentials");
        String secondToken=VehicleProfiles.token(p);RakApiVehicle.Access access=new RakApiVehicle.Access(c,RakApiVehicle.device(second));
        require(access.current()&&second.same(RakApiProfiles.active(c)),"second HA identity");
        require(VehicleProfiles.swap(p,tecel,"Car 3","tecel"),"add Tecel");
        require(!access.current()&&!VehicleProfiles.current(p,secondToken)&&!RakApiProfiles.configured(p)&&!OnlineSettings.saved(p),"old HA session invalid");
        ed=p.edit();SecureStorage.write(c,ed,SecureStorage.Kind.TECEL,bytes("{\"login\":\"synthetic-a\",\"password\":\"synthetic-a\"}"));require(ed.putString("cloud_device","101").commit(),"first Tecel credentials");
        String scope=VehicleProfiles.scope(p);ServiceReminders.Item item=new ServiceReminders.Item();item.name="Car 3 service";item.date=LocalDate.of(2031,1,1);
        require(new ServiceReminders(c,"vehicle:"+scope).save(Collections.singletonList(item)),"independent service list");
        require(VehicleProfiles.swap(p,other,"Car 4","tecel"),"add second Tecel");
        require(!OnlineSettings.saved(p)&&!p.contains("cloud_device"),"second Tecel empty");
        ed=p.edit();SecureStorage.write(c,ed,SecureStorage.Kind.TECEL,bytes("{\"login\":\"synthetic-b\",\"password\":\"synthetic-b\"}"));require(ed.putString("cloud_device","101").commit(),"second Tecel credentials same device id");
        require("synthetic-b".equals(OnlineSettings.credentials(c).optString("login")),"active Tecel B");
        require(VehicleProfiles.swap(p,tecel,null,null),"switch Tecel B to A");
        require("synthetic-a".equals(OnlineSettings.credentials(c).optString("login"))&&"101".equals(p.getString("cloud_device","")),"Tecel A isolated");
        SmsProfile.Config inactiveSms=SmsProfile.capture(p,VehicleProfiles.PRIMARY);require(inactiveSms!=null&&inactiveSms.ready()&&sample(SecureStorage.Kind.SMS).equals(SecureStorage.readProfileText(c,SecureStorage.Kind.SMS,inactiveSms.id,inactiveSms.cipher,inactiveSms.iv)),"inactive SMS explicit profile access");
        require(tecel.equals(VehicleProfiles.active(p)),"inactive SMS does not switch active profile");
        ProfileWidgetRead.Route archivedRoute=ProfileWidgetRead.Route.capture(p,ha);
        require(archivedRoute!=null&&archivedRoute.current(c)&&archivedRoute.device.equals(RakApiVehicle.device(second)),"explicit archived HA widget route");
        require(second.same(RakApiIdentity.Profile.parse(new org.json.JSONObject(archivedRoute.credentials(c)))),"archived HA credential identity");
        require(tecel.equals(VehicleProfiles.active(p)),"widget read route never swaps active profile");
        ProfileWidgetRead.Route tecelRoute=ProfileWidgetRead.Route.capture(p,other);
        require(tecelRoute!=null&&"synthetic-b".equals(new org.json.JSONObject(tecelRoute.credentials(c)).optString("login")),"same device id different account isolation");
        require(ProfileWidgetCommand.supported(archivedRoute)&&ProfileWidgetCommand.supported(tecelRoute),"explicit HA and Tecel command routes");
        ProfileWidgetRead.DataSnapshot snapshot=new ProfileWidgetRead.DataSnapshot();snapshot.values.put("rpm","720");snapshot.values.put("connection","on");snapshot.stale=false;
        require(ProfileWidgetRead.publish(c,archivedRoute,snapshot)&&"720".equals(ProfileWidgetRead.cache(c,ha).getString("rpm",""))&&!"720".equals(ProfileWidgetRead.cache(c,other).getString("rpm","")),"pinned telemetry isolated");
        require(!ProfileWidgetRead.inProgress(ProfileWidgetRead.cache(c,ha),archivedRoute),"no phantom read");
        ProfileWidgetRead.clear(c,ha);require(!ProfileWidgetRead.cache(c,ha).contains("rpm"),"profile cache cleanup");
        String activeBeforeEdit=VehicleProfiles.token(p),activeCipher=p.getString("cipher","");
        synchronized(WidgetCommand.lock){
            SharedPreferences.Editor archivedEdit=p.edit();
            SecureStorage.writeProfile(c,archivedEdit,SecureStorage.Kind.SMS,other,bytes("2468"));
            require(archivedEdit.putString(VehicleProfiles.key(p,other,"number"),"+70000000001").commit(),"write archived SMS only");
        }
        SmsProfile.Config otherSms=SmsProfile.capture(p,other);
        require(otherSms!=null&&otherSms.ready()&&"2468".equals(SecureStorage.readProfileText(c,SecureStorage.Kind.SMS,other,otherSms.cipher,otherSms.iv)),"archived SMS saved encrypted");
        require(VehicleProfiles.current(p,activeBeforeEdit)&&activeCipher.equals(p.getString("cipher","")),"archive edit leaves active envelope and epoch untouched");
        require(new ServiceReminders(c,"vehicle:"+VehicleProfiles.scope(p)).read().stream().anyMatch(x->"Car 3 service".equals(x.name)),"Car 3 service preserved");
        require(VehicleProfiles.swap(p,ha,null,null),"return second HA");
        require(second.same(RakApiProfiles.active(c))&&!access.current(),"HA key intact but old access never revives");
        SecureStorage.cleanup(c);
        require(VehicleProfiles.swap(p,VehicleProfiles.PRIMARY,null,null),"return primary");
        require(first.same(RakApiProfiles.active(c))&&oldCipher.equals(p.getString("rak_pair_cipher",""))&&sample(SecureStorage.Kind.SMS).equals(SecureStorage.readText(c,SecureStorage.Kind.SMS)),"original encrypted HA/SMS preserved");
        require(sample(SecureStorage.Kind.TECEL).equals(SecureStorage.readText(c,SecureStorage.Kind.TECEL))&&!VehicleProfiles.current(p,initial),"original Tecel preserved, old widget grant invalid");
        // Separate preference fixture tests primary removal, last profile reset and scope isolation.
        SharedPreferences deletion=c.getSharedPreferences("profile_delete_fixture",0);
        require(deletion.edit().clear().putString("number","synthetic-primary").putString("metric_slot:ha:1:hero:0","old").commit(),"seed deletion fixture");
        String next="11111111-2222-4333-8444-555555555555";
        require(VehicleProfiles.swap(deletion,next,"Survivor","zont"),"create survivor");
        require(deletion.edit().putString("number","synthetic-survivor").putString("metric_slot:profile:"+next+":zont:1:hero:0","keep").commit(),"seed survivor");
        require(VehicleProfiles.remove(deletion,VehicleProfiles.PRIMARY),"remove archived primary");
        require(!VehicleProfiles.ids(deletion).contains(VehicleProfiles.PRIMARY)&&"synthetic-survivor".equals(deletion.getString("number",""))&&!deletion.contains("metric_slot:ha:1:hero:0"),"primary removed without touching survivor");
        String token=VehicleProfiles.token(deletion);
        require(VehicleProfiles.remove(deletion,next)&&!VehicleProfiles.current(deletion,token)&&VehicleProfiles.ids(deletion).isEmpty()&&VehicleProfiles.PRIMARY.equals(VehicleProfiles.active(deletion))&&!deletion.contains("number")&&!deletion.contains("metric_slot:profile:"+next+":zont:1:hero:0"),"last profile leaves no visible car");
        deletion.edit().clear().commit();
        String draft="11111111-2222-4333-8444-555555555556";
        require(deletion.edit().putString("number","synthetic-primary").commit(),"seed draft fixture");
        String originalToken=VehicleProfiles.token(deletion);
        require(VehicleProfiles.createDraft(deletion,draft,"sms","settings"),"create detached draft");
        require(VehicleProfiles.current(deletion,originalToken)&&!VehicleProfiles.ids(deletion).contains(draft)&&VehicleProfiles.editable(deletion,draft),"draft not listed or active");
        require(deletion.edit().putString(VehicleProfiles.key(deletion,draft,"number"),"synthetic-draft").commit(),"write draft data");
        require(VehicleProfiles.discardDetachedDraft(deletion,draft)&&VehicleProfiles.current(deletion,originalToken)&&"synthetic-primary".equals(deletion.getString("number","")),"cancel preserves original");
        require(VehicleProfiles.createDraft(deletion,draft,"sms","settings"),"recreate draft");
        require(deletion.edit().putString(VehicleProfiles.key(deletion,draft,"number"),"synthetic-draft").commit(),"write second draft");
        require(VehicleProfiles.promoteDetachedDraft(deletion,draft,"New car")&&draft.equals(VehicleProfiles.active(deletion))&&VehicleProfiles.ids(deletion).size()==2&&"synthetic-primary".equals(deletion.getString(VehicleProfiles.key(deletion,VehicleProfiles.PRIMARY,"number"),""))&&"synthetic-draft".equals(deletion.getString("number","")),"atomic draft promotion");
        deletion.edit().clear().commit();
        require(p.getString("metric_slot:ha:"+RakApiVehicle.device(first)+":hero:0","").equals("rpm")&&new ServiceReminders(c,"vehicle:local:").read().stream().anyMatch(x->"Synthetic service".equals(x.name)),"primary local preferences preserved");
        if(UpdatePolicy.candidate(candidateVersion()))require(!UpdatePolicy.version(candidateVersion())&&UpdatePolicy.candidate(candidateVersion()),"RC candidate excluded from numeric updater");
        else require(UpdatePolicy.version(candidateVersion())&&!UpdatePolicy.candidate(candidateVersion()),"stable target remains in numeric updater");
        require(UpdatePolicy.compare("5.3.0","5.2.4")>0&&UpdatePolicy.compare("5.3.0-rc.10","5.2.4")==0,"stable upgrade is newer; RC remains excluded from numeric updater");
        require(UpdatePolicy.candidate("5.3.0-rc.10")&&!UpdatePolicy.version("5.3.0-rc.10"),"RC target never offered");
        require(UpdatePolicy.compare("5.4.0","5.4.0-rc.3")>0&&UpdatePolicy.compare("5.3.0","5.4.0-rc.3")<0&&UpdatePolicy.compare("5.4.0-rc.4","5.4.0-rc.3")==0&&UpdatePolicy.compare("5.4.0-rc.4","5.4.0")==0,"stable-only updater from either channel");
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try {
            Context c=getTargetContext();
            String mode=args.getString("mode","");
            if("seed".equals(mode))seed(c);
            else if("verify".equals(mode))validateCandidate(c);
            else if("after".equals(mode))after(c);
            else throw new IllegalArgumentException("unknown mode");
            result.putString("legacy_verifier",legacyVerifier);result.putString("probe","PASS");finish(0,result);
        }catch(Throwable e){result.putString("probe","FAIL "+e.getClass().getSimpleName()+": "+e.getMessage());finish(1,result);}
    }
}
