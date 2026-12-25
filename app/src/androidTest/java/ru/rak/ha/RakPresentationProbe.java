package ru.rak.ha;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.Collections;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;

/** Real foreground Views and widget layouts on disposable Android, with synthetic HA only. */
final class RakPresentationProbe {
    private final Instrumentation instrumentation;
    private final Context context;

    RakPresentationProbe(Instrumentation instrumentation, Context context) {
        this.instrumentation=instrumentation;
        this.context=context;
    }
    interface Check { void run() throws Exception; }
    private static void require(boolean value,String label) {
        if(!value)throw new AssertionError(label);
    }
    // Build the same projected state as a real gateway read. No command worker or
    // real provider is involved; receipt, measurement and packet clocks stay separate.
    private static JSONObject commandProbeRpm(int rpm,long receipt,Long measured,Object packet)throws Exception {
        JSONObject row=new JSONObject().put("value",rpm).put("quality","unverified").put("unit","rpm")
                .put("ha_observed_at",java.time.Instant.ofEpochMilli(receipt).toString())
                .put("vehicle_measured_at",measured==null?JSONObject.NULL:java.time.Instant.ofEpochMilli(measured).toString());
        if(packet!=null)row.put("source_packet_at",packet instanceof Long?java.time.Instant.ofEpochMilli((Long)packet).toString():packet);
        return RakApiVehicle.presentation("rpm",row);
    }
    private void ui(Check check)throws Exception {
        AtomicReference<Throwable> error=new AtomicReference<>();
        instrumentation.runOnMainSync(()->{
            try{check.run();}catch(Throwable failure){error.set(failure);}
        });
        if(error.get()!=null)throw new AssertionError("Presentation assertion",error.get());
    }
    private static android.widget.Button findButton(View view,String text){
        if(view instanceof android.widget.Button&&text.contentEquals(((android.widget.Button)view).getText()))return (android.widget.Button)view;
        if(view instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)view;for(int i=0;i<group.getChildCount();i++){android.widget.Button found=findButton(group.getChildAt(i),text);if(found!=null)return found;}}
        return null;
    }
    private static android.app.Dialog activeDialog(MainActivity a){
        for(android.app.Dialog d:a.dialogs)if(d.isShowing())return d;
        throw new AssertionError("Missing new-vehicle dialog");
    }
    private static void pressDialog(MainActivity a,String label){
        android.widget.Button b=findButton(activeDialog(a).getWindow().getDecorView(),label);
        require(b!=null&&b.isEnabled(),"new-vehicle choice: "+label);
        b.performClick();
    }
    private static View findDescription(View view,String description){
        if(description.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;
        if(view instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View found=findDescription(group.getChildAt(i),description);if(found!=null)return found;}}
        return null;
    }
    private static View findText(View view,String text){
        if(view instanceof android.widget.TextView&&text.contentEquals(((android.widget.TextView)view).getText()))return view;
        if(view instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View found=findText(group.getChildAt(i),text);if(found!=null)return found;}}
        return null;
    }
    private static void assertOnlineScope(MainActivity a){
        a.vehicleSettings();
        OnlineSettings.show(a);
        require(findText(a.root,"Выбрать автомобиль")==null,"connection settings must not switch profiles");
        require(a.handleInternalBack()&&"vehicle_settings".equals(a.page),"connection back returns to vehicle settings");
        a.cloud.show();
        require(a.screenTitle.performClick(),"global picker stays on dashboard");
    }
    private static View pickerTrash(MainActivity a,String id){
        View trash=findDescription(activeDialog(a).getWindow().getDecorView(),"Удалить автомобиль "+VehicleProfiles.label(a.prefs,id));require(trash!=null,"picker trash present");return trash;
    }
    private static void lastKnownDirect(MainActivity a)throws Exception {
        SharedPreferences p=a.prefs;String original=VehicleProfiles.active(p);a.cloud.pause();
        String id=java.util.UUID.randomUUID().toString();require(VehicleProfiles.swap(p,id,"Synthetic cache","tecel"),"isolated cache profile");
        String receipt=TecelRetainedStart.privateBinding(id,"123");
        SharedPreferences ledger=TecelStartAttempts.prefs(a);
        require(!TecelStartAttempts.blocksWidgetStart(a,"tecel",id,"123",AutostartState.START),"normal widget gate without a receipt is untouched");
        try{
            long now=System.currentTimeMillis();require(ledger.edit().putLong(receipt,now).commit(),"fixture can store the unresolved restrictive receipt");
            require(TecelStartAttempts.blocksWidgetStart(a,"tecel",id,"123",AutostartState.START)
                    &&!TecelStartAttempts.blocksWidgetStart(a,"tecel",id,"123",AutostartState.STOP)
                    &&!TecelStartAttempts.blocksWidgetStart(a,"tecel",id,"124",AutostartState.START)
                    &&!TecelStartAttempts.blocksWidgetStart(a,"tecel",original,"123",AutostartState.START)
                    &&!TecelStartAttempts.blocksWidgetStart(a,"ha",id,"123",AutostartState.START),
                    "only the same Tecel device/profile Start is denied on either widget surface");
            require(ledger.getLong(receipt,0)==now,"render does not reset or consume the receipt");
            long old=now-30000;require(ledger.edit().putLong(receipt,old).commit(),"legacy fixture");
            require(!TecelStartAttempts.blocksWidgetStart(a,"tecel",id,"123",AutostartState.START),"unconfirmed earlier attempt no longer hides explicit action forever");
            synchronized(WidgetCommand.lock){
                require(!TecelStartAttempts.reserve(a,id,"123",now),"different outstanding generation is never replaced");
                require(TecelStartAttempts.reserve(a,id,"123",old),"new confirmed intent replaces own older generation");
                require(!TecelStartAttempts.reserve(a,id,"123",old),"the same confirmation cannot send twice");
            }
        }finally{ledger.edit().remove(receipt).remove("manual:"+receipt).commit();}
        CloudScreen c=new CloudScreen(a);c.selected="123";c.ready=true;c.devices.put("123",c.obj("id","123","name","Synthetic"));
        c.tecelEntity("binary_sensor","123","guard");String key=c.tecelId("binary_sensor","123","guard");
        String firstGuardStamp=java.time.Instant.now().minusSeconds(10).toString();
        c.tecelState("binary_sensor","123","guard","on","",firstGuardStamp);c.syncDisplay();
        // Omission does not invalidate a previously observed independent field.
        c.states.remove(key);c.syncDisplay();
        require("on".equals(c.displayValue("binary_sensor","guard"))&&c.displayStale(key),"omitted guard shown as stale");
        require(firstGuardStamp.equals(c.displayState(key).optString("last_updated")),"omission does not renew guard clock");
        require(!"on".equals(c.stateOf("binary_sensor","guard")),"cached guard never live");
        c.active=true;long at=android.os.SystemClock.elapsedRealtime();java.util.HashMap<String,Long> times=new java.util.HashMap<>();times.put("connection",at);times.put("rpm",at);c.tecelFields.put("123",times);
        c.tecelEntity("binary_sensor","123","connection");c.tecelState("binary_sensor","123","connection","on","",java.time.Instant.now().toString());
        c.tecelEntity("sensor","123","rpm");c.tecelState("sensor","123","rpm","1200","RPM",java.time.Instant.now().toString());
        for(String action:new String[]{"guard_on","guard_off","autolaunch_off"}){c.tecelEntity("button","123",action);c.tecelState("button","123",action,"unknown","",java.time.Instant.now().toString());}
        require(c.engineCommand()==-1&&c.guardCommand()==1,"unconfirmed autostart is never inferred from live RPM; guard remains independent");
        require(c.diagramFieldOld("sensor","rpm","1200")&&c.diagramFieldOld("binary_sensor","guard","on"),"unconfirmed cloud marks readings last-known");
        // Fixture has observed state, but no real subscription. Confirm that
        // live commands stay disabled until a simulated subscription ACK.
        require(!c.manualTecelGuard(0)&&!c.manualTecelGuard(1),"no commands before subscription ACK");
        c.tecel=new TecelClient(a,new TecelClient.AuthCache(),new TecelClient.Listener(){
            public void devices(org.json.JSONArray list){}
            public void event(String device,JSONObject state){}
            public void completion(int request,boolean ok){}
            public void failure(String reason,boolean credentials){}
        });
        c.tecel.watchConfirmed=true;
        require(c.sourceReady()&&!c.diagramFieldOld("sensor","rpm","1200")&&c.diagramFieldOld("binary_sensor","guard","on"),"subscription ACK separates fresh RPM from missing guard");
        // Synthetic ACK exercises presentation only: no connected Hub exists.
        require(!c.manualDirectAction(0)&&!c.manualTecelGuard(0)&&!c.usableCommand(3),"no command without actual cloud transport");
        require(!c.explicitUnknownGuard("guard_off",1,-1,true),"unknown guard never sends on hold");
        c.tecelState("binary_sensor","123","connection","off","",java.time.Instant.now().toString());
        require(c.sourceReady()&&!c.metricStale()&&!c.diagramFieldOld("sensor","rpm","1200"),"closed vehicle session does not stale recent RPM");
        require(c.engineCommand()==-1&&c.guardCommand()==1,"closed Tecel session retains readings, not an unverified autostart action");
        require(VehicleWidgets.desiredAction(0,false,"on",1)==0
                &&VehicleWidgets.desiredAction(0,false,"off",0)==1
                &&AutostartState.action(true,false,true,true,AutostartState.Readiness.LEGACY)==3
                &&AutostartState.action(true,false,false,false,AutostartState.Readiness.LEGACY)==2,
                "widget and dashboard preserve manual guard actions and explicit session selection");
        require(VehicleWidgets.desiredAction(0,false,"unknown",-1)==-1
                &&VehicleWidgets.desiredAction(1,false,"unknown",-1)==-1
                &&VehicleWidgets.desiredAction(0,true,"on",1)==-1,
                "unknown or unavailable widget never guesses an action");
        require(!c.manualDirectAction(0)&&!c.manualTecelGuard(1),"synthetic ACK never authorizes command");
        times.put("rpm",at-120001L);
        require(c.diagramFieldOld("sensor","rpm","1200"),"RPM observation ages independently");
        times.put("rpm",at);
        c.tecel.watchConfirmed=false;
        require(!c.sourceReady()&&c.diagramFieldOld("sensor","rpm","1200"),"lost subscription marks last-known readings");
        c.tecel.watchConfirmed=true;
        c.tecelState("binary_sensor","123","connection","on","",java.time.Instant.now().toString());
        String stamp=java.time.Instant.now().toString();
        times.put("fuel_level",at);times.put("battery_voltage",at);times.put("latitude",at);
        c.tecelEntity("sensor","123","fuel_level");c.tecelState("sensor","123","fuel_level","25.25","л",stamp);
        c.tecelEntity("sensor","123","battery_voltage");c.tecelState("sensor","123","battery_voltage","12.739999771118164","V",stamp);
        c.tecelEntity("sensor","123","latitude");c.tecelState("sensor","123","latitude","52.367573123456","°",stamp);
        String battery=c.tecelId("sensor","123","battery_voltage"),fuel=c.tecelId("sensor","123","fuel_level");
        require("12,74 V".equals(c.slotValue("battery_voltage",true))&&"12.739999771118164".equals(c.states.get(battery).optString("state")),"round display only");
        require("52,367573123456 °".equals(c.slotValue("latitude",false)),"exact GPS presentation");
        String precision=SensorPrecisionSettings.pref(c.metricScope(),"battery_voltage");
        p.edit().putString(precision,"3:1").commit();require("12,740 V".equals(c.slotValue("battery_voltage",false)),"profile precision override");
        CustomSensors.Binding[] bindings=new CustomSensors.Binding[SensorExpression.MAX_VARS];
        bindings[0]=CustomSensors.Binding.number("60");bindings[1]=CustomSensors.Binding.sensor(fuel,"л");bindings[2]=CustomSensors.Binding.number("2");
        CustomSensors.Definition d=new CustomSensors.Definition(CustomSensors.newId(),"До полного","Бак","л","max(0,A-B-C)","fuel",2,false,bindings);
        String customPref=c.customSensors.key();
        require(c.customSensors.save(d),"save computed sensor");
        require(c.slotOptions().contains(d.id)&&"32,75 л".equals(c.slotValue(d.id,false)),"computed sensor in normal slots");
        times.put("fuel_level",at-120001L);
        require("stale".equals(c.customSensors.evaluate(d).quality)&&c.displayStale(d.id)&&!c.showAgeWarning(d.id),"formula retains stale quality without UI warning");
        require(c.showAgeWarning(fuel),"ordinary stale source still warns");
        JSONObject computed=c.slotEntity(d.id);
        require(computed!=null&&d.name.equals(c.dashboardLabel(computed,c.customSensors.state(d.id),null)),"computed label contains no age warning");
        times.put("fuel_level",at);
        require(!c.entities.containsKey(d.id)&&!c.states.containsKey(d.id),"computed sensor never enters live or command registry");
        CustomSensors.Binding[] loop=bindings.clone();loop[0]=CustomSensors.Binding.sensor(d.id,"л");
        boolean rejected=false;try{c.customSensors.validate(new CustomSensors.Definition(d.id,d.name,d.shortName,d.unit,"A","fuel",2,false,loop));}catch(IllegalArgumentException expected){rejected=true;}
        require(rejected,"cyclic dependency rejected");
        c.tecelState("sensor","123","fuel_level","unknown","л",stamp);
        require("—".equals(c.slotValue(d.id,false)),"unknown input never becomes zero");
        c.tecelState("sensor","123","fuel_level","25.25","л",stamp);
        c.selected="other";require(c.customSensors.all().isEmpty()&&SensorPrecisionSettings.override(p,c.metricScope(),"battery_voltage")==null,"vehicle-specific formulas and precision");
        c.selected="123";require(c.customSensors.get(d.id)!=null&&"32,75 л".equals(c.slotValue(d.id,false)),"restore vehicle-specific formula");
        require(p.contains(customPref)&&p.contains(precision),"profile settings persisted");c.active=false;c.tecel.close();c.tecel=null;
        c.entities.clear();c.states.clear();c.syncDisplay();require("on".equals(c.displayValue("binary_sensor","guard")),"missing guard retained");
        require(firstGuardStamp.equals(c.displayState(key).optString("last_updated")),"empty frame keeps original guard clock");
        long change=System.currentTimeMillis()-1000;
        String offStamp=java.time.Instant.ofEpochMilli(change).toString(),unknownStamp=java.time.Instant.ofEpochMilli(change+500).toString();
        c.tecelEntity("binary_sensor","123","guard");c.tecelState("binary_sensor","123","guard","off","",offStamp);c.syncDisplay();
        require("off".equals(c.displayValue("binary_sensor","guard")),"new guard replaces cache");
        // An explicitly invalidated field differs from omission: the tombstone
        // must survive both missing frames and replay of the older value.
        c.tecelState("binary_sensor","123","guard","unknown","",unknownStamp);c.syncDisplay();
        require("unknown".equals(c.displayValue("binary_sensor","guard"))&&c.guardCommand()==-1,"dated unknown clears prior guard and never infers a toggle");
        require(c.snapshot.values.get(key)!=null&&c.snapshot.values.get(key).optBoolean("invalidated"),"guard tombstone cached");
        c.states.remove(key);c.syncDisplay();c.snapshot.scope="";
        require("unknown".equals(c.displayValue("binary_sensor","guard"))&&unknownStamp.equals(c.displayState(key).optString("last_updated")),"tombstone survives omission and cache reload");
        c.tecelState("binary_sensor","123","guard","off","",offStamp);c.syncDisplay();
        require("unknown".equals(c.displayValue("binary_sensor","guard"))&&c.guardCommand()==-1,"older guard frame cannot revive tombstone");
        c.tecelState("binary_sensor","123","guard","on","",java.time.Instant.ofEpochMilli(change+750).toString());c.syncDisplay();
        require("on".equals(c.displayValue("binary_sensor","guard")),"genuinely later guard sample restores value");
        c.devices.clear();c.entities.clear();c.states.clear();c.syncDisplay();
        require(c.displayState(key)==null&&!c.snapshot.values.containsKey(key)&&c.guardCommand()==-1,"authoritative vehicle removal clears display and command target");
        require(CloudScreen.oldSpeed(c.obj("last_updated","2020-01-01T00:00:00Z"),System.currentTimeMillis()),"old speed is not fresh");
        require(VehicleProfiles.remove(p,id)&&original.equals(VehicleProfiles.active(p)),"restore fixture profile");require(!p.contains(customPref)&&!p.contains(precision),"calculated sensor and precision removed with profile");VehicleProfiles.clearProfileCaches(a,id);
    }
    private static void pandoraSpeedClock(MainActivity a)throws Exception {
        SharedPreferences p=a.prefs;String profile=java.util.UUID.randomUUID().toString();
        require(VehicleProfiles.swap(p,profile,"Synthetic Pandora speed","pandora"),"isolated Pandora profile");
        try {
            CloudScreen c=new CloudScreen(a);c.selected="123";
            String key=c.tecelId("sensor","123","speed");long now=System.currentTimeMillis()/1000;
            PandoraStreamState stream=new PandoraStreamState(c.obj("type","alarm","id",123));
            stream.seed(c.obj("speed",0,"state_utc",now-180),null);
            c.externalSnapshot(stream.vehicle());
            require(CloudScreen.oldSpeed(c.displayState(key),now*1000),"old speed sample is stale");
            stream.seed(c.obj("cabin_temp",20,"state_utc",now),null);
            c.externalSnapshot(stream.vehicle());
            require(CloudScreen.oldSpeed(c.displayState(key),now*1000),"other fields do not refresh speed");
            stream.seed(c.obj("speed",0,"state_utc",now),null);
            c.externalSnapshot(stream.vehicle());
            require(java.time.Instant.ofEpochSecond(now).toString().equals(c.displayState(key).getString("last_updated")),
                    "equal speed with its own new measurement retains the new timestamp");
        } finally {VehicleProfiles.remove(p,profile);VehicleProfiles.clearProfileCaches(a,profile);}
    }

    private static Check newVehicleChoices(MainActivity a)throws Exception {
        SharedPreferences p=a.prefs;String original=VehicleProfiles.active(p),before=VehicleProfiles.token(p),cipher=p.getString("rak_pair_cipher","");
        int count=VehicleProfiles.ids(p).size();
        a.cloud.pause();a.dismissBanner();
        a.settings();OnlineSettings.show(a);
        require(RakOfflineVisualProbe.clickEntry(a.root,"Изменить источник"),"replace source picker");
        pressDialog(a,OnlineSettings.connectionLabels(new String[]{"starline"})[0]);
        require("external_settings".equals(a.page),"replacement opens StarLine form");
        android.widget.EditText replacementLogin=RakOfflineVisualProbe.editText(a.root,"Логин");
        require(replacementLogin!=null,"replacement login field");replacementLogin.setText("synthetic-login");
        require(a.handleInternalBack(),"dirty replacement asks before exit");
        pressDialog(a,"Продолжить настройку");
        require("external_settings".equals(a.page)&&"synthetic-login".contentEquals(replacementLogin.getText()),"continuing preserves draft text");
        require(a.handleInternalBack(),"can leave dirty replacement");
        pressDialog(a,"Выйти");
        require("online_settings".equals(a.page)&&VehicleProfiles.current(p,before)&&cipher.equals(p.getString("rak_pair_cipher",""))&&"ha".equals(OnlineSettings.source(p)),"abandoned replacement preserves the existing HA pair");
        String[] providers={"pandora","starline","zont"};
        String[] names={"Pandora","StarLine","ZONT"};
        for(int i=0;i<providers.length;i++){
            // Exercise the real provider-first draft and cancellation without sign-in or cloud requests.
            a.cloud.pause();
            VehicleProfiles.add(a);
            View dialog=activeDialog(a).getWindow().getDecorView();
            for(String label:VehicleProfiles.SETUP_LABELS)
                require(findButton(dialog,label)!=null,"visible new-vehicle row "+label);
            pressDialog(a,names[i]+" · экспериментально");
            require("external_settings".equals(a.page),"provider settings opened: "+providers[i]);
            String draft=VehicleProfiles.draftId(p);
            require(providers[i].equals(VehicleProfiles.source(p,draft))&&providers[i].equals(p.getString(VehicleProfiles.key(p,draft,"direct_provider"),"")),"provider bound to draft");
            require(!p.contains(VehicleProfiles.key(p,draft,"external_cipher"))&&!p.contains(VehicleProfiles.key(p,draft,"tecel_cipher"))&&!p.contains(VehicleProfiles.key(p,draft,"rak_pair_cipher"))&&cipher.equals(p.getString("rak_pair_cipher","")),"draft credentials isolated");
            require(VehicleProfiles.drafting(p)&&VehicleProfiles.current(p,before)&&VehicleProfiles.ids(p).size()==count&&!VehicleProfiles.ids(p).contains(draft),"detached draft preserves active epoch and list");
            require(!WidgetBinding.permitted(p,123456),"draft blocks widgets");
            if("starline".equals(providers[i])){
                View info=findDescription(a.getWindow().getDecorView(),"Инструкция: StarLine");
                require(info!=null&&info.performClick(),"StarLine help opens");
                require(findText(activeDialog(a).getWindow().getDecorView(),"Как подключить StarLine")!=null,"StarLine help title");
                pressDialog(a,"Понятно");
                require("external_settings".equals(a.page),"help preserves form");
            }
            require(a.handleInternalBack(),"draft back confirmation");
            pressDialog(a,"Отменить добавление");
            require(!VehicleProfiles.drafting(p)&&original.equals(VehicleProfiles.active(p))&&VehicleProfiles.ids(p).size()==count&&cipher.equals(p.getString("rak_pair_cipher","")),"draft cancel restores exact original");
        }
        a.cloud.pause();
        VehicleProfiles.add(a);
        pressDialog(a,"Только SMS · без онлайн-подключения");
        require("sms_settings".equals(a.page)&&VehicleProfiles.drafting(p)&&VehicleProfiles.draftId(p).equals(a.smsSettingsProfile)&&VehicleProfiles.current(p,before),"SMS-only detached setup");
        require(a.handleInternalBack(),"SMS-only cancel");
        pressDialog(a,"Отменить добавление");
        require(original.equals(VehicleProfiles.active(p))&&!VehicleProfiles.drafting(p)&&VehicleProfiles.ids(p).size()==count,"SMS draft cancelled");
        // Seed independent local profiles to exercise deletion and pending-read switches without real credentials.
        require(VehicleProfiles.swap(p,java.util.UUID.randomUUID().toString(),"Synthetic Tecel","tecel"),"seed Tecel chooser fixture");
        for(String provider:providers){
            a.cloud.pause();
            require(VehicleProfiles.swap(p,java.util.UUID.randomUUID().toString(),"Synthetic "+provider,provider),"seed deletion fixture");
        }
        a.cloud=new CloudScreen(a);
        a.restorePage="settings";a.settings();
        // Archived settings must not activate the profile or replace its credentials.
        String activeBefore=VehicleProfiles.token(p);String archivedSettings=null;
        for(String id:VehicleProfiles.ids(p))if(!id.equals(VehicleProfiles.active(p))){archivedSettings=id;break;}
        require(archivedSettings!=null,"archived settings fixture");
        ArchivedVehicleSettings.show(a,archivedSettings);
        require("archived_vehicle_settings".equals(a.page)&&VehicleProfiles.current(p,activeBefore),"archived settings context");
        a.smsSettingsFor(archivedSettings);
        require("sms_settings".equals(a.page)&&archivedSettings.equals(a.smsSettingsProfile)&&VehicleProfiles.current(p,activeBefore),"archived SMS context without swap");
        require(a.handleInternalBack()&&"archived_vehicle_settings".equals(a.page),"SMS back to archived profile");
        ArchivedVehicleSettings.commands(a,archivedSettings);
        require("archived_command_settings".equals(a.page)&&VehicleProfiles.current(p,activeBefore),"archived command preferences");
        require(a.handleInternalBack()&&"archived_vehicle_settings".equals(a.page),"commands back to archived profile");
        ProfileConnectionEdit.show(a,archivedSettings);
        require("archived_online_settings".equals(a.page)&&VehicleProfiles.current(p,activeBefore),"archived online settings context");
        OnlineSettings.tecel(a,archivedSettings);
        require("tecel_settings".equals(a.page)&&archivedSettings.equals(a.connectionProfile)&&VehicleProfiles.current(p,activeBefore),"archived Tecel form without swap");
        require(a.handleInternalBack()&&"archived_online_settings".equals(a.page),"Tecel back to archived online settings");
        a.cloud.pairing.showFor(archivedSettings);
        require("cloud_settings".equals(a.page)&&archivedSettings.equals(a.connectionProfile)&&VehicleProfiles.current(p,activeBefore),"archived HA QR form without swap");
        require(a.handleInternalBack()&&"archived_online_settings".equals(a.page),"HA back to archived online settings");
        require(a.handleInternalBack()&&"archived_vehicle_settings".equals(a.page),"online back to archived profile");
        a.settings();
        // Opening an existing HA form loads its encrypted addresses on a worker.
        // Return to the instrumentation thread before continuing; the main-thread
        // completion callback must clear the pairing busy guard naturally.
        return ()->{
        require(!a.cloud.pairing.busy.get(),"HA settings worker completed before removal");
        require(OnlineSettings.canSwitch(a),"profile operation available before deletion");
        // Drive the real chooser while each provider's foreground read and follow-active widget are pending.
        // No real provider credentials, vehicle commands, or writes to Home Assistant.
        String first=VehicleProfiles.active(p);
        ArrayList<String> itinerary=new ArrayList<>(VehicleProfiles.ids(p));itinerary.remove(first);itinerary.add(first);
        java.util.Set<String> switchedSources=new java.util.HashSet<>();
        for(String to:itinerary){
            String from=VehicleProfiles.token(p);switchedSources.add(OnlineSettings.source(p));
            CloudScreen previous=a.cloud;int oldGeneration=previous.gen;
            previous.manualRefresh=true; final int[] staleCallbacks={0};previous.settingsReadResult=(success,error)->staleCallbacks[0]++;
            VehicleReadScope.Read pending=WidgetRead.reads.begin(from);require(pending!=null,"synthetic read acquired");
            final boolean[] cancelled={false};pending.attach(()->cancelled[0]=true);
            a.dismissBanner();VehicleProfiles.choose(a);pressDialog(a,VehicleProfiles.label(p,to)+" · "+VehicleProfiles.summary(p,to));
            require(to.equals(VehicleProfiles.active(p))&&!VehicleProfiles.current(p,from)&&a.cloud!=previous,"switch during foreground read");
            require(!previous.active&&!previous.attached&&!previous.manualRefresh&&previous.gen>oldGeneration&&cancelled[0]&&!pending.current()&&staleCallbacks[0]==0,"old reads cancelled and isolated");
            require(a.actionBanner==null||findText(a.actionBanner,"Дождитесь завершения обновления данных")==null,"no read-blocking banner");
            require(a.actionBanner==null||findText(a.actionBanner,"Дождитесь завершения операции")==null,"no generic wait banner");
            previous.selected="same-id";previous.last=817L;
            previous.externalSnapshot(new DirectCloudModel.Vehicle("same-id","from old profile",new JSONObject(),Collections.emptySet()));
            previous.rakSnapshot(new JSONObject(),new JSONObject(),new JSONObject(),false,991L,false);
            require(previous.last==817L,"late direct/HA payload cannot touch retired state even for same device ID");
            previous.queue();require(!previous.queued,"retired screen cannot repaint");
        }
        require(first.equals(VehicleProfiles.active(p))&&switchedSources.containsAll(java.util.Arrays.asList("tecel","starline","pandora","zont","ha")),"every active provider and return to same car");
        String unchanged=VehicleProfiles.token(p);a.dismissBanner();WidgetCommand.appCommand.set(true);
        try{VehicleProfiles.switchTo(a,original,null,null);require(VehicleProfiles.current(p,unchanged)&&a.actionBanner!=null&&findText(a.actionBanner,"Дождитесь завершения команды")!=null,"actual command protected with distinct explanation");}
        finally{WidgetCommand.appCommand.set(false);a.dismissBanner();}
        // Delete the active profile directly in the chooser, including the cancel path.
        String removed=VehicleProfiles.active(p),oldToken=VehicleProfiles.token(p);
        VehicleProfiles.choose(a);
        pickerTrash(a,removed).performClick();pressDialog(a,"Отмена");
        require(VehicleProfiles.current(p,oldToken)&&VehicleProfiles.ids(p).contains(removed),"cancel preserves profile");
        pickerTrash(a,removed).performClick();pressDialog(a,"Удалить");
        require(!VehicleProfiles.ids(p).contains(removed)&&!VehicleProfiles.current(p,oldToken),"active deletion and invalidation");
        require(findButton(activeDialog(a).getWindow().getDecorView(),"Добавить автомобиль")!=null,"picker reopened after deletion");
        pressDialog(a,"Отмена");
        if(!original.equals(VehicleProfiles.active(p)))VehicleProfiles.switchTo(a,original,null,null);
        require(original.equals(VehicleProfiles.active(p))&&cipher.equals(p.getString("rak_pair_cipher",""))&&RakApiProfiles.configured(p),"original HA preserved");
        a.cloud.pause();
        // Dashboard owns global profile selection; connection settings must not expose it.
        require(a.screenTitle.performClick(),"dashboard profile picker");
        for(String id:VehicleProfiles.ids(p))pickerTrash(a,id);
        pressDialog(a,"Отмена");
        assertOnlineScope(a);
        String archived=null;for(String id:VehicleProfiles.ids(p))if(!id.equals(original)){archived=id;break;}
        require(archived!=null,"archived profile for dashboard picker");
        pickerTrash(a,archived).performClick();pressDialog(a,"Удалить");
        require(!VehicleProfiles.ids(p).contains(archived)&&original.equals(VehicleProfiles.active(p))&&cipher.equals(p.getString("rak_pair_cipher","")),"dashboard picker archived deletion isolated");
        pressDialog(a,"Отмена");
        VehicleProfiles.manage(a);
        for(String id:new java.util.ArrayList<>(VehicleProfiles.ids(p)))if(!id.equals(original)){
            View archivedTrash=findDescription(a.root,"Удалить автомобиль "+VehicleProfiles.label(p,id));
            require(archivedTrash!=null,"archived trash present");archivedTrash.performClick();pressDialog(a,"Удалить");
            require(!VehicleProfiles.ids(p).contains(id)&&original.equals(VehicleProfiles.active(p))&&cipher.equals(p.getString("rak_pair_cipher","")),"archived deletion isolated");
        }
        require(VehicleProfiles.ids(p).size()==count,"created profiles removed");
        };
    }
    private static final int WIDGET_HOST_ID=0x52414B;
    static int bindWidgetFixture(Context context){
        require(!LegalScreen.accepted(context)&&!RakApiProfiles.configured(SecureStorage.prefs(context)),"pre-bind only on clean emulator");
        android.appwidget.AppWidgetManager manager=android.appwidget.AppWidgetManager.getInstance(context);
        android.appwidget.AppWidgetHost host=new android.appwidget.AppWidgetHost(context,WIDGET_HOST_ID);
        int id=host.allocateAppWidgetId();
        android.content.ComponentName provider=new android.content.ComponentName(context,VehicleWidgets.Large.class);
        if(!manager.bindAppWidgetIdIfAllowed(id,provider)){host.deleteAppWidgetId(id);throw new AssertionError("bind synthetic system widget");}
        require(WidgetBinding.owns(context,id),"system owns the pre-bound widget");
        return id;
    }
    /** Bound system widget -> inflated RemoteViews -> genuine PendingIntent -> cancel. No command sent. */
    private void widgetHostCancel(MainActivity a,int id)throws Exception {
        android.appwidget.AppWidgetManager manager=android.appwidget.AppWidgetManager.getInstance(a);
        android.appwidget.AppWidgetHost host=new android.appwidget.AppWidgetHost(a,WIDGET_HOST_ID);
        Instrumentation.ActivityMonitor monitor=instrumentation.addMonitor(WidgetActionActivity.class.getName(),null,false);
        android.appwidget.AppWidgetHostView[] hosted={null};
        try{
            ui(()->{
                android.content.ComponentName provider=new android.content.ComponentName(a,VehicleWidgets.Large.class);
                android.appwidget.AppWidgetProviderInfo info=manager.getAppWidgetInfo(id);
                require(info!=null&&provider.equals(info.provider)&&WidgetBinding.owns(a,id),"system owns bound widget");
                require(!WidgetRead.running.get()&&!WidgetRead.queued(a),"pre-bound widget idle");
                require(!((android.app.KeyguardManager)a.getSystemService(Context.KEYGUARD_SERVICE)).isDeviceLocked(),"disposable emulator unlocked");
                hosted[0]=host.createView(a,id,info);
                a.bannerHost.addView(hosted[0],new FrameLayout.LayoutParams(a.dp(260),a.dp(240)));
                a.cloud.publishWidget();
                hosted[0].updateAppWidget(VehicleWidgets.layout(a,id,0,260,240));
                View guard=hosted[0].findViewById(R.id.widget_guard_action),engine=hosted[0].findViewById(R.id.widget_engine_action);
                require(guard!=null&&engine!=null&&"Автозапуск".contentEquals(engine.getContentDescription()),"hosted action label and touch target");
                require(engine.performClick(),"real widget PendingIntent");
            });
            android.app.Activity got=instrumentation.waitForMonitorWithTimeout(monitor,10000);
            require(got instanceof WidgetActionActivity,"widget opened its actual confirmation activity");
            WidgetActionActivity action=(WidgetActionActivity)got;
            long waiting=SystemClock.elapsedRealtime()+8000;
            AtomicBoolean dialogShown=new AtomicBoolean();
            while(SystemClock.elapsedRealtime()<waiting){
                ui(()->dialogShown.set(action.dialog!=null&&action.dialog.isShowing()));if(dialogShown.get())break;Thread.sleep(70);
            }
            ui(()->{
                require(action.dialog!=null&&action.dialog.isShowing()&&!action.submitted,"widget tap is not an implicit command");
                View decor=action.dialog.getWindow().getDecorView();
                require(findText(decor,"Запустить двигатель?")!=null&&findButton(decor,"Подтвердить")!=null,"widget exact confirmation");
                android.widget.Button cancel=findButton(decor,"Отмена");
                require(cancel!=null&&cancel.performClick()&&action.isFinishing()&&!action.submitted,"widget cancel submits nothing");
            });
        }finally{
            instrumentation.removeMonitor(monitor);
            ui(()->{if(hosted[0]!=null&&hosted[0].getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)hosted[0].getParent()).removeView(hosted[0]);host.deleteAppWidgetId(id);});
        }
    }
    void run(boolean restricted,int widgetId)throws Exception {
        // Pairing and legal acceptance have already been established by the synthetic harness.
        require(RakApiProfiles.configured(SecureStorage.prefs(context)),"paired");
        require(AppUpdates.prefs(context).edit().putBoolean("auto_check",false).putBoolean("auto_download",false).commit(),"disable updates");
        MainActivity a=(MainActivity)instrumentation.startActivitySync(
            new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            AtomicBoolean ready=new AtomicBoolean();
            long until=SystemClock.elapsedRealtime()+30000;
            while(SystemClock.elapsedRealtime()<until) {
                ui(()->ready.set(a.cloud.ready&&a.cloud.attached&&a.resumed&&"cloud".equals(a.page)));
                if(ready.get())break;
                Thread.sleep(200);
            }
            require(ready.get(),"dashboard live");
            if(!restricted){
                require(widgetId!=android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID,"pre-bound system widget supplied");widgetHostCancel(a,widgetId);ready.set(false);
                long restored=SystemClock.elapsedRealtime()+30000;
                // State marks the dashboard ready before a separate HTTPS reply restores the map.
                // Keep the strict coordinate and permission assertions below.
                while(SystemClock.elapsedRealtime()<restored){
                    ui(()->ready.set(a.cloud.ready&&a.cloud.attached&&a.resumed&&"cloud".equals(a.page)&&
                        a.cloud.connectionHelp!=null&&a.cloud.connectionHelp.getVisibility()==View.GONE&&a.cloud.mapCoordinates()!=null));
                    if(ready.get())break;Thread.sleep(200);
                }
                require(ready.get(),"healthy dashboard visibly restored after widget cancel");
            }
            ui(()->{
                CloudScreen c=a.cloud;
                require(c.diagram!=null&&c.actions!=null,"native dashboard");
                require(c.connectionHelp.getVisibility()==View.GONE,"healthy connection has no repair prompt");
                org.json.JSONObject caps=c.rakCaps;
                try{
                    c.rakCaps=new org.json.JSONObject();c.render();
                    require(c.connectionHelp.getVisibility()==View.VISIBLE,"dashboard gives a recovery path without data permission");
                    require(c.connectionHelp.performClick(),"open connection help");
                    android.app.Dialog recovery=activeDialog(a);
                    require(findButton(recovery.getWindow().getDecorView(),"Обновить данные")!=null,"connection help offers read-only refresh");
                    require(findButton(recovery.getWindow().getDecorView(),"Настройки подключения")!=null,"connection help offers settings");
                    recovery.dismiss();
                }finally{c.rakCaps=caps;c.render();}
                // A cached cold-start path must still attach the branded cover.
                require(c.hasDisplayCache(),"startup cache exists");
                c.stopStartup();c.startupSeen=false;c.startStartup();
                StartupCover cover=c.startup;
                require(cover!=null&&!cover.disposed&&cover.getParent()==a.bannerHost&&c.startupSeen,"cached startup cover attached");
                c.startStartup();require(c.startup==cover,"no duplicate startup cover");
                c.stopStartup();require(cover.disposed&&cover.getParent()==null,"startup cover removed");
                c.render();
                require(a.scenarioButton!=null&&a.serviceButton!=null&&a.scenarioButton.getParent()==a.serviceButton.getParent(),"adjacent header actions");
                require(a.scenarioButton.getVisibility()==(c.scenarios.available()?View.VISIBLE:View.GONE),"header respects scenario permissions");
                require("rak-v1:".equals(c.selected.substring(0,7)),"pair identity");
                require("on".equals(c.stateOf("binary_sensor","connection")),"synthetic connection");
                require(Double.parseDouble(c.stateOf("sensor","speed"))==0,"synthetic speed");
                require("unknown".equals(c.stateOf("binary_sensor","guard")),"unknown is not off");
                require("unknown".equals(c.stateOf("sensor","fuel_level")),"invalid is not zero");
                require(c.exactSensor("speed").equals(RakApiVehicle.id("speed")),"logical sensor");
                require(c.command("guard_off")==null,"ungranted guard action");
                require(c.command("autolaunch_on")!=null,"granted start action");
                double[] coords=c.mapCoordinates();
                if(restricted)require(coords==null,"revoked location not shown");
                else require(coords!=null&&coords[0]==52.0&&coords[1]==4.0,"synthetic map coordinates");
                if(c.entities.containsKey(RakApiVehicle.id("serial_no"))&&!restricted){
                    c.p.edit().putBoolean(c.visibilityPref()+":hide_missing",false).commit();
                    c.renderDashboard();
                    for(String key:RakApiVehicle.STATE){String id=RakApiVehicle.id(key);require(c.dashboardRows.containsKey(id)==(c.entities.containsKey(id)&&SensorVisibility.defaultVisible(id)),"default state row "+key);}
                    for(String key:RakApiVehicle.LOCATION){String id=RakApiVehicle.id(key);require(c.dashboardRows.containsKey(id)==SensorVisibility.defaultVisible(id),"default location row "+key);}
                    require(c.dashboardRows.containsKey(RakApiVehicle.id("latitude"))&&c.dashboardRows.containsKey(RakApiVehicle.id("longitude")),"coordinates visible by default");
                    require(!c.dashboardRows.containsKey(RakApiVehicle.id("driver_seat_heating")),"comfort disabled by default");
                    java.util.HashSet<String> hidden=new java.util.HashSet<>(),shown=new java.util.HashSet<>();
                    SensorVisibility.choose(RakApiVehicle.id("driver_seat_heating"),true,hidden,shown);
                    SensorVisibility.save(c.p,c.visibilityPref(),hidden,shown).commit();c.renderDashboard();
                    String serial=RakApiVehicle.id("serial_no"),speed=RakApiVehicle.id("speed"),hood=RakApiVehicle.id("hood");
                    require("On".equals(c.dashboardRows.get(RakApiVehicle.id("driver_seat_heating")).getText().toString()),"heating text");
                    require("—".equals(c.dashboardRows.get(hood).getText().toString()),"unavailable display");
                    require(!c.snapshot.values.containsKey(serial),"serial not cached");
                    c.p.edit().putStringSet(c.visibilityPref(),new java.util.HashSet<>(java.util.Arrays.asList(speed,RakApiVehicle.id("latitude")))).putBoolean(c.visibilityPref()+":hide_missing",true).commit();
                    c.renderDashboard();
                    require(!c.dashboardRows.containsKey(speed)&&!c.dashboardRows.containsKey(hood),"hidden rows");
                    require(c.mapCoordinates()!=null&&Double.parseDouble(c.stateOf("sensor","speed"))==0,"visibility does not alter live model");
                    require(c.command("autolaunch_on")!=null,"visibility does not alter command permission");
                    c.p.edit().remove(c.visibilityPref()).remove(c.visibilityPref()+":shown").remove(c.visibilityPref()+":hide_missing").commit();
                    c.renderDashboard();
                    require(c.dashboardRows.containsKey(speed)&&!c.dashboardRows.containsKey(hood),"default hides missing, available rows restored");
                    c.p.edit().putBoolean(c.visibilityPref()+":hide_missing",false).commit();
                    c.renderDashboard();require(c.dashboardRows.containsKey(hood),"explicit show missing restores rows");
                    c.p.edit().remove(c.visibilityPref()+":hide_missing").commit();
                }
                c.publishWidget();
                SharedPreferences cache=context.getSharedPreferences(VehicleWidgets.CACHE,0);
                require(c.selected.equals(cache.getString("device","")),"widget source");
                require("0".equals(cache.getString("rpm",""))||"0.0".equals(cache.getString("rpm","")),"widget RPM");
                require(cache.getString("cmd_guard_off","").isEmpty(),"widget permission");
                require("v1".equals(cache.getString("cmd_autolaunch_on","")),"widget logical command");
                for(int kind=0;kind<VehicleWidgets.PROVIDERS.length;kind++){
                    View view=VehicleWidgets.layout(a,9000+kind,kind,kind<2?260:100,kind<2?240:100)
                            .apply(a,new FrameLayout(a));
                    require(view!=null,"widget layout "+kind);
                }
                // Rendering actual RemoteViews must distinguish queued, reading and idle
                // without ever initiating a vehicle request.
                boolean wasReading=WidgetRead.running.get();
                String queuedProfile=WidgetRead.queuedProfile;long queuedUntil=WidgetRead.queuedUntil;
                try {
                    WidgetRead.queuedProfile=VehicleProfiles.token(a.prefs);
                    WidgetRead.queuedUntil=SystemClock.elapsedRealtime()+90000;
                    WidgetRead.running.set(false);
                    View queued=VehicleWidgets.layout(a,9010,0,260,240).apply(a,new FrameLayout(a));
                    require(findText(queued,"Ожидание обновления")!=null,"queued widget state");
                    require(queued.findViewById(R.id.widget_refresh_overlay).getVisibility()==View.GONE,"queued is not network read");
                    WidgetRead.queuedUntil=0;WidgetRead.running.set(true);
                    for(int kind=0;kind<VehicleWidgets.PROVIDERS.length;kind++){
                        for(int size=0;size<2;size++){
                            View v=VehicleWidgets.layout(a,9011+kind,kind,size==0?260:70,size==0?240:65).apply(a,new FrameLayout(a));
                            require(v.findViewById(R.id.widget_refresh_overlay).getVisibility()==View.VISIBLE,"whole widget dimmed during read");
                            require(v.findViewById(R.id.widget_refresh_spinner).getVisibility()==(MotionUi.enabled()?View.VISIBLE:View.GONE),"respect system animations");
                            require(v.findViewById(R.id.widget_refresh_static).getVisibility()==(MotionUi.enabled()?View.GONE:View.VISIBLE),"static refresh for reduced motion");
                        }
                    }
                    WidgetRead.running.set(false);
                    View idle=VehicleWidgets.layout(a,9020,0,260,240).apply(a,new FrameLayout(a));
                    require(idle.findViewById(R.id.widget_refresh_overlay).getVisibility()==View.GONE,"overlay removed after read");
                    a.prefs.edit().putString(WidgetBinding.PREFIX+9021,WidgetBinding.DELETED).commit();
                    View deleted=VehicleWidgets.layout(a,9021,2,100,100).apply(a,new FrameLayout(a));
                    require(findText(deleted,"Выберите авто · Автомобиль удалён")!=null,"deleted binding label");
                    a.prefs.edit().remove(WidgetBinding.PREFIX+9021).commit();
                }finally{
                    WidgetRead.running.set(wasReading);WidgetRead.queuedProfile=queuedProfile;WidgetRead.queuedUntil=queuedUntil;
                }
                if(!restricted){
                    // Exercise the real dashboard completion callback and buttons without starting a command worker.
                    String rpm=RakApiVehicle.id("rpm");
                    JSONObject saved=c.states.get(rpm);
                    require(saved!=null&&!saved.optString("last_changed").isEmpty(),"command baseline");
                    require(!RakApiVehicle.reportsAutostartPhase(c.rakAutostartFields)&&rpm.equals(c.confirmationEntity("autolaunch_on")),
                        "legacy synthetic command fixture confirms through RPM, not typed remote phase");
                    a.dismissBanner();
                    try{
                        for(boolean manual:new boolean[]{false,true})for(boolean changes:new boolean[]{false,true}){
                            // All synthetic instants are in the past, separated from the
                            // independent real UI deadline (monotonic elapsedRealtime).
                            long dispatch=System.currentTimeMillis()-2000;
                            long before=dispatch-1000,early=dispatch-500,after=dispatch+1000;
                            JSONObject idle=commandProbeRpm(0,before,null,null);
                            String baseline=idle.getString("last_changed");c.states.put(rpm,idle);
                            RakCommandJob job=new RakCommandJob(c,"autolaunch_on",2,manual);
                            c.rakCommand=job;c.beginAction(job.key);c.pendingAction.rakManualSession=manual;c.render();
                            require(c.pendingAction!=null&&WidgetCommand.appCommand.get(),"command waiting lock");
                            require(!a.getSharedPreferences("command_feedback",0).contains("profile"),"no persistent command feedback");
                            require(!c.usableCommand(2)&&!c.usableCommand(0),"both command groups locked");
                            LinearLayout buttons=c.primaryActionRow;
                            require(buttons.getChildCount()==2&&!buttons.getChildAt(0).isEnabled()&&!buttons.getChildAt(1).isEnabled(),"both actual buttons disabled");
                            job.baseline=baseline;job.attemptedWall=dispatch;job.mayHaveExecuted=true;job.status=changes?"sent":"unknown";
                            c.rakCommandFinished(job,RakApiVehicle.result(new JSONObject().put("status",job.status)));c.render();
                            require(c.pendingAction!=null&&c.pendingAction.sentWall==dispatch&&WidgetCommand.appCommand.get()&&a.actionBanner==null,"transport outcome alone is not success or failure");
                            if(changes){
                                c.states.put(rpm,commandProbeRpm(800,before,null,null));c.checkAction();
                                require(c.pendingAction!=null&&a.actionBanner==null,"stale target not confirmation");
                                c.states.put(rpm,commandProbeRpm(800,early,null,null));c.checkAction();
                                require(c.pendingAction!=null&&a.actionBanner==null,"newer than baseline but before dispatch is not confirmation");
                                c.states.put(rpm,commandProbeRpm(800,after,early,null));c.checkAction();
                                require(c.pendingAction!=null&&a.actionBanner==null,"post-dispatch receipt of old measurement is not confirmation");
                                c.states.put(rpm,commandProbeRpm(800,after,null,early));c.checkAction();
                                require(c.pendingAction!=null&&a.actionBanner==null,"post-dispatch receipt of old packet is not confirmation");
                                c.states.put(rpm,commandProbeRpm(800,after,null,JSONObject.NULL));c.checkAction();
                                require(c.pendingAction!=null&&a.actionBanner==null,"explicit unknown packet clock is not confirmation");
                                // Legacy providers genuinely lack both clocks. A known-clock
                                // provider must have both source and physical time after send.
                                c.states.put(rpm,commandProbeRpm(800,after,manual?after-200:null,manual?after-100:null));c.checkAction();
                                require(c.pendingAction==null&&!WidgetCommand.appCommand.get()&&a.actionBanner!=null,"target observation after dispatch succeeds");
                                a.dismissBanner();
                            }else{
                                c.expireAction(c.pendingAction.deadline-1);
                                require(c.pendingAction!=null&&a.actionBanner==null,"no premature timeout warning");
                                c.expireAction(c.pendingAction.deadline);
                                require(c.pendingAction==null&&!WidgetCommand.appCommand.get()&&a.actionBanner!=null,"one terminal timeout warning");
                                Object finalBanner=a.actionBanner;c.actionTimeout.run();
                                require(a.actionBanner==finalBanner,"no duplicate timeout warning");a.dismissBanner();
                            }
                            c.states.put(rpm,saved);c.render();
                            require(c.completionGroup==0&&c.completionAt>0&&c.usableCommand(2),"completion animation and restored button");
                            require(!a.getSharedPreferences("command_feedback",0).contains("profile"),"no receipt after result");
                        }
                        RakCommandJob denied=new RakCommandJob(c,"autolaunch_on",2,true);
                        c.rakCommand=denied;c.beginAction(denied.key);c.pendingAction.rakManualSession=true;
                        denied.status="blocked";denied.mayHaveExecuted=true;
                        c.rakCommandFinished(denied,"Команда заблокирована сервером");
                        require(c.pendingAction==null&&!WidgetCommand.appCommand.get()&&a.actionBanner!=null,"explicit rejection ends waiting once");
                        Object deniedBanner=a.actionBanner;c.actionTimeout.run();require(a.actionBanner==deniedBanner,"no timeout after rejection");a.dismissBanner();
                        c.beginAction("autolaunch_on");long interruptedDeadline=c.pendingAction.deadline;c.clearAction();
                        c.expireAction(interruptedDeadline+300000);require(a.actionBanner==null,"interrupted action never replays a warning on return");
                    }finally{c.states.put(rpm,saved);c.clearAction();a.dismissBanner();}
                }
                // Shared spacing remains part of the current dynamic scenario UI.
                LinearLayout spacing=a.vertical();
                android.widget.Button first=a.button("Первый",false),second=a.button("Второй",false);
                RakScenarioScreen.addSpacedButton(a,spacing,first);
                RakScenarioScreen.addSpacedButton(a,spacing,second);
                require(((LinearLayout.LayoutParams)second.getLayoutParams()).topMargin>=a.dp(DesignTokens.GAP),"dynamic scenario button gap");
                require(((LinearLayout.LayoutParams)first.getLayoutParams()).width==-1,"scenario button width");
            });
            if(!restricted){
                AtomicReference<HistoryClient.Reader> reader=new AtomicReference<>();
                ui(()->{
                    require(HistoryScreen.sensorAllowed(a.cloud),"history availability");
                    reader.set(new HistoryClient.Reader(a.cloud,Collections.singletonList(RakApiVehicle.id("speed"))));
                });
                try(HistoryClient.Reader r=reader.get()){
                    AtomicReference<HistoryClient.Result> result=new AtomicReference<>();
                    AtomicReference<Exception> error=new AtomicReference<>();
                    CountDownLatch finished=new CountDownLatch(1);
                    long end=System.currentTimeMillis();
                    r.read(end-300000,end,Collections.emptyMap(),(data,failure)->{result.set(data);error.set(failure);finished.countDown();});
                    require(finished.await(25,TimeUnit.SECONDS),"history completion");
                    require(error.get()==null&&result.get()!=null&&result.get().points.containsKey(RakApiVehicle.id("speed")),"logical history reader");
                }
            }
            // Exercise a live capability downgrade, including stale data included in a snapshot.
            AtomicReference<Check> finishProfileChecks=new AtomicReference<>();
            ui(()->{
                CloudScreen c=a.cloud;
                // The new catalog is deliberately independent of the old server's
                // fixed field list; exercise actual dashboard rows on this emulator.
                JSONObject catalogCaps=new JSONObject(c.rakCaps.toString()).put("sensor_catalog_version",1);
                JSONObject basic=new JSONObject().put("speed",RakSensorChecks.field(0,"unverified","km/h"));
                JSONObject geo=new JSONObject();
                org.json.JSONArray rows=new org.json.JSONArray()
                    .put(RakSensorChecks.catalogRow("future_metric","number",42,"%"))
                    .put(RakSensorChecks.catalogRow("fault_code","text","0001",JSONObject.NULL));
                java.util.ArrayList<RakSensorCatalog.Sensor> extras=RakSensorCatalog.parse(new JSONObject()
                    .put("sensor_catalog_version",1).put("sensors",rows));
                c.rakSnapshot(catalogCaps,basic,geo,extras,false,System.currentTimeMillis(),false);
                c.renderDashboard();
                String extra="sensor.rak_extra_future_metric", code="sensor.rak_extra_fault_code";
                require(!c.dashboardRows.containsKey(extra)&&!c.dashboardRows.containsKey(code),"new extras hidden by default");
                java.util.HashSet<String> hidden=new java.util.HashSet<>(),shown=new java.util.HashSet<>();
                SensorVisibility.choose(extra,true,hidden,shown);SensorVisibility.choose(code,true,hidden,shown);
                SensorVisibility.save(c.p,c.visibilityPref(),hidden,shown).commit();c.renderDashboard();
                require(c.dashboardRows.containsKey(extra)&&"42 %".equals(c.dashboardRows.get(extra).getText().toString()),"dynamic numeric row");
                require(c.dashboardRows.containsKey(code)&&"0001".equals(c.dashboardRows.get(code).getText().toString()),"dynamic text row");
                require(c.dashboardGroup(c.metric(c.entities.get(extra)))==7,"other sensors category");
                android.view.View groupHeader=c.dashboardHeaders.get(7);
                require(groupHeader!=null&&c.dashboardGroups.get(7).getVisibility()==android.view.View.VISIBLE,"initial category");
                groupHeader.performClick();
                require(c.dashboardGroups.get(7).getVisibility()==android.view.View.GONE&&!c.dashboardGroupExpanded(7),"category collapse");
                c.renderDashboard();
                require(c.dashboardHeaders.get(7)==groupHeader&&c.dashboardGroups.get(7).getVisibility()==android.view.View.GONE,"category retained on update");
                c.dashboardLayout="";c.renderDashboard();
                require(c.dashboardGroups.get(7).getVisibility()==android.view.View.GONE,"category retained on rebuild");
                c.dashboardHeaders.get(7).performClick();
                require(c.dashboardGroups.get(7).getVisibility()==android.view.View.VISIBLE&&c.dashboardGroupExpanded(7),"category reopen");
                c.p.edit().remove(c.groupPreference(7)).commit();
                require(!c.snapshot.entities.containsKey(extra)&&!c.snapshot.values.containsKey(code),"extras not persisted");
                c.p.edit().putStringSet(c.visibilityPref(),new java.util.HashSet<>(Collections.singleton(extra))).commit();
                c.renderDashboard();
                require(!c.dashboardRows.containsKey(extra)&&c.dashboardRows.containsKey(code),"dynamic visibility");
                c.p.edit().remove(c.visibilityPref()).commit();
                c.rakSnapshot(catalogCaps,basic,geo,Collections.emptyList(),false,System.currentTimeMillis(),false);
                c.renderDashboard();
                require(!c.dashboardRows.containsKey(extra)&&!c.dashboardRows.containsKey(code),"removed sensors disappear");
                c.rakSnapshot(catalogCaps,basic,geo,extras,false,System.currentTimeMillis(),false);
                c.renderDashboard();
                require(c.dashboardRows.containsKey(extra),"explicitly enabled sensor reappears");
                c.p.edit().remove(c.visibilityPref()).remove(c.visibilityPref()+":shown").commit();
                c.renderDashboard();require(!c.dashboardRows.containsKey(extra)&&!c.dashboardRows.containsKey(code),"default extras remain hidden");
                if(!restricted){
                    HistoryScreen journal=new HistoryScreen(c,Collections.emptyList(),true,"Synthetic journal","");
                    c.history=journal;
                    require(journal.valid(),"journal before permission loss");
                }
                android.app.Dialog map=new android.app.Dialog(a);
                a.vehicleMapDialog=map;
                map.setOnDismissListener(d->{if(a.vehicleMapDialog==map)a.vehicleMapDialog=null;});
                map.show();
                JSONObject denied=new JSONObject().put("permissions",new org.json.JSONArray())
                        .put("vehicle_data_available",false).put("location_available",false)
                        .put("history_available",false).put("commands_available",false);
                JSONObject stale=new JSONObject().put("value",52).put("quality","unverified").put("unit","km/h");
                c.rakSnapshot(denied,new JSONObject().put("speed",stale),
                        new JSONObject().put("latitude",stale).put("longitude",stale),extras,false,System.currentTimeMillis(),false);
                require(!c.entities.containsKey(extra)&&!c.states.containsKey(code),"revoked catalog ignored");
                require(!map.isShowing(),"map dismissed after capability downgrade");
                require(c.history==null,"history closed after capability downgrade");
                require(c.mapCoordinates()==null&&c.exactSensor("speed").isEmpty(),"denied scopes ignored");
                require(c.command("autolaunch_on")==null,"command removed on downgrade");
                SharedPreferences cache=context.getSharedPreferences(VehicleWidgets.CACHE,0);
                require(cache.getString("cmd_autolaunch_on","").isEmpty(),"widget command cleared on downgrade");
                require(cache.getString("speed","").isEmpty(),"widget telemetry cleared on downgrade");
                if(!restricted){lastKnownDirect(a);pandoraSpeedClock(a);finishProfileChecks.set(newVehicleChoices(a));}
            });
            if(!restricted){
                long waitUntil=SystemClock.elapsedRealtime()+15000;
                while(a.cloud.pairing.busy.get()&&SystemClock.elapsedRealtime()<waitUntil){instrumentation.waitForIdleSync();Thread.sleep(50);}
                require(finishProfileChecks.get()!=null,"profile checks continuation");
                ui(finishProfileChecks.get());
            }
        }finally{
            instrumentation.runOnMainSync(a::finish);
            instrumentation.waitForIdleSync();
        }
    }
}
