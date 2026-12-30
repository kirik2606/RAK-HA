package ru.rak.ha;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;

/** Disposable synthetic RAK Car, real HTTPS and real dashboard; read-only. */
final class RakCarReadProbe {
    final Instrumentation i; final Context c;
    static boolean modern(String server){return "2.0.7".equals(server)||"2.0.8".equals(server)||"2.0.9".equals(server)||"2.0.10".equals(server)||"2.0.11".equals(server)||"2.0.12".equals(server)||"2.0.13".equals(server)||"2.0.14".equals(server)||"2.0.15".equals(server)||"2.0.16".equals(server)||"2.0.17".equals(server)||"26.12.25.1".equals(server)||"26.12.30.1".equals(server);}
    // No credentials, connection metadata or payload contents: bounded lab evidence only.
    private static String nativePhaseAge(JSONObject sample,long now,boolean measured){
        long at=VehicleSafety.observedMillis(measured?RakApiVehicle.measured(sample):RakApiVehicle.observed(sample));
        return at<=0?"missing":Long.toString(now-at);
    }
    private static String nativeQuality(JSONObject row){
        String q=row==null?"missing":row.optString("quality","");
        return java.util.Arrays.asList("valid","unverified","unknown","unavailable","missing").contains(q)?q:"other";
    }
    private static void nativePhaseEvidence(android.os.Bundle report,JSONObject fields,JSONObject caps,AutostartState view,long now){
        JSONObject phase=fields.optJSONObject("remote_start_phase"),session=fields.optJSONObject("remote_start_session"),
            engine=fields.optJSONObject("engine_running"),rpm=fields.optJSONObject("rpm");
        String raw=RakApiVehicle.value("remote_start_phase",phase);
        if(!java.util.Arrays.asList("on","off","starting","unknown").contains(raw))raw="other";
        report.putString("native_lab_evidence","phase="+raw+"/"+nativeQuality(phase)+"/"+nativePhaseAge(phase,now,false)+"/"+nativePhaseAge(phase,now,true)
            +" session="+RakApiVehicle.value("remote_start_session",session)+"/"+nativeQuality(session)+"/"+nativePhaseAge(session,now,false)+"/"+nativePhaseAge(session,now,true)
            +" engine="+RakApiVehicle.value("engine_running",engine)+"/"+nativeQuality(engine)+"/"+nativePhaseAge(engine,now,false)+"/"+nativePhaseAge(engine,now,true)
            +" rpm_age="+nativePhaseAge(rpm,now,false)+"/"+nativePhaseAge(rpm,now,true)
            +" view="+view.phase+"/"+view.readiness+"/"+view.running+"/"+view.action(true)
            +" independent="+RakApiVehicle.available(caps,"tecel_session_independent")
            +" source_data="+RakApiVehicle.available(caps,"vehicle_data_available")
            +" start_permitted="+RakApiVehicle.permittedCommand(caps,"start"));
    }
    void nativePhase(String provider,String stage,android.os.Bundle report)throws Exception{
        boolean tecel="prizrak".equals(provider);
        require(tecel||"zont".equals(provider),"explicit native provider");
        RakApiIdentity.Profile p="off".equals(stage)?RakApiProfiles.pending(c):RakApiProfiles.active(c);
        boolean remoteOffer="native_cached_stop_offer".equals(stage);
        if(remoteOffer)p=p.withAddresses("","https://10.0.2.2:18443");
        try(RakApiSession session=RakApiSession.connect(c,p)){
            if(remoteOffer)require(session.external(),"cached Stop negotiated through the HTTPS external route");
            if("off".equals(stage))RakApiProfiles.promote(c,p,session);
            JSONObject caps=session.capabilities();
            require(RakApiVehicle.available(caps,"tecel_session_independent")==tecel,"separate native source authority");
            boolean nativeCachedOffer="native_cached_offer".equals(stage)||"native_cached_stop_offer".equals(stage);
            boolean offerStage="empty_physics".equals(stage)||"recovery_offer".equals(stage)||nativeCachedOffer;
            if(nativeCachedOffer){
                String action=remoteOffer?"stop":"start";
                require(session.external()==remoteOffer,"use exact local/remote test transport");
                require(RakApiVehicle.nativeCachedAutostart(caps,action),"exact authenticated new-mode offer advertised");
                require(!RakApiVehicle.nativeCachedAutostart(caps,"start".equals(action)?"stop":"start"),"inverse never admitted");
                // No vehicle.state or command.check call; real authenticated
                // preparation only. The disposable fixture cannot dispatch.
                require(session.prepareConfirmedCommand(action,true,true)!=null,"cached-only Gateway offer");
                report.putString("native_lab_evidence","native_cached_offer_without_state="+action);
                session.finish();
                return;
            }
            require(RakApiVehicle.permittedCommand(caps,"start")==offerStage&&!RakApiVehicle.permittedCommand(caps,"stop"),"scope-specific offer trial only");
            JSONObject fields=RakApiVehicle.fields(session.state());
            long now=System.currentTimeMillis();
            require(RakApiVehicle.reportsAutostartPhase(fields),"typed provider phase received from live HA Gateway");
            AutostartState view=RakApiVehicle.autostart(fields,caps,now);
            HaVehicleLink.Snapshot vehicleEvidence=HaVehicleLinkSnapshot.read(caps,fields,now);
            require(vehicleEvidence.nativeSource,"provider-scoped vehicle clock also identified through actual Gateway");
            if("stale".equals(stage)||"future".equals(stage))require(vehicleEvidence.coreAt==0,"Gateway stale/future numeric values cannot prove the vehicle live");
            if("on".equals(stage))require(vehicleEvidence.coreAt>0,"Gateway recent engine and RPM are genuine scoped evidence");
            nativePhaseEvidence(report,fields,caps,view,now);
            if(offerStage){
                require(tecel&&RakApiVehicle.hasTecelStartUiPermission(caps),"exact native adapter currently advertises Start");
                String failure=RakCommandJob.autostartPreflightMessage(view,AutostartState.START,true);
                if("empty_physics".equals(stage)){
                    require(view.running==null&&"Не удалось подтвердить, что двигатель выключен".equals(failure),
                        "persistent absence must refuse before command check, prepare or execute");
                }else{
                    require(Boolean.FALSE.equals(view.running)&&failure==null,"restored physical sample admits preflight");
                    require(session.commandCheck("start").getBoolean("available"),"exact current Gateway check");
                    require(session.prepareConfirmedCommand("start",true)!=null,"verified offer: never execute");
                }
                session.finish();
                return;
            }
            boolean validStage="off".equals(stage)||"blocked".equals(stage)||"starting".equals(stage)||"on".equals(stage);
            if(validStage){
                JSONObject phase=fields.getJSONObject("remote_start_phase"),canonical=fields.getJSONObject("remote_start_session");
                require(!RakApiVehicle.observed(phase).isEmpty()
                    &&RakApiVehicle.observed(phase).equals(RakApiVehicle.observed(canonical)),"same scoped receipt from the gateway");
                long receipt=VehicleSafety.observedMillis(RakApiVehicle.observed(phase));
                require(receipt<=now&&now-receipt<=AutostartState.SAMPLE_MS,"fresh receipt on the emulator's clock");
                require(view.connected,"usable authenticated data even for a sleeping Tecel device");
            }
            switch(stage){
                case "off":
                    require(view.phase==AutostartState.Phase.OFF,"native OFF phase pairs with the observed canonical Boolean");
                    require(Boolean.FALSE.equals(view.running),"independently observed engine is stopped");
                    require(view.action(true)==AutostartState.START,"known off permits decision, not a read-only command");
                    break;
                case "blocked":require(view.phase==AutostartState.Phase.OFF&&view.readiness==AutostartState.Readiness.BLOCKED
                    &&view.action(true)==AutostartState.NONE,"provider explicitly blocked Start");
                    break;
                case "disabled":require(view.phase==AutostartState.Phase.UNKNOWN&&view.readiness==AutostartState.Readiness.BLOCKED
                    &&view.action(true)==AutostartState.NONE,"blocked readiness remains visible without inventing phase");
                    break;
                case "starting":require(view.phase==AutostartState.Phase.STARTING&&view.active==null&&view.action(true)==AutostartState.NONE,"queued session is not running or eligible for another Start");
                    break;
                case "on":require(view.phase==AutostartState.Phase.ON&&view.action(true)==AutostartState.STOP,"known session uses Stop");
                    if(tecel)require(Integer.valueOf(19).equals(view.minutes)&&view.seconds==null
                        &&!RakApiVehicle.autostartExtend(fields,caps,now),"calibrated Tecel minutes display only");
                    else require(view.minutes==null&&view.seconds!=null&&view.seconds>=480&&view.seconds<=520
                        &&RakApiVehicle.autostartExtend(fields,caps,now),"ZONT exact absolute deadline allowed for eligibility");
                    break;
                case "stale":case "conflict":case "future":require(view.phase==AutostartState.Phase.UNKNOWN&&view.action(true)==AutostartState.NONE
                    &&view.seconds==null&&view.minutes==null,"no state/control authority from stale or disagreeing sample");
                    break;
                default:throw new AssertionError("Unknown fixture stage");
            }
            session.finish();
        }
        if(!"on".equals(stage))return;
        MainActivity activity=(MainActivity)i.startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            AtomicBoolean shown=new AtomicBoolean();long until=SystemClock.elapsedRealtime()+25000;
            while(SystemClock.elapsedRealtime()<until){
                ui(()->shown.set(activity.cloud.ready&&activity.cloud.attached&&activity.resumed
                    &&activity.cloud.autostartStatus().phase==AutostartState.Phase.ON));
                if(shown.get())break;
                Thread.sleep(150);
            }
            require(shown.get(),"native phase reached the actual dashboard");
            ui(()->{
                CloudScreen cloud=activity.cloud;cloud.render();
                require(cloud.status.getText().toString().contains("данные авто")
                    &&cloud.vehicleLinkStatus.getVisibility()==android.view.View.GONE,"native recent samples label vehicle time independently of HA route");
                String rendered=cloud.remoteStatus.getText().toString().toLowerCase(java.util.Locale.ROOT);
                CharSequence content=cloud.remoteStatus.getContentDescription();
                String announced=content==null?rendered:content.toString().toLowerCase(java.util.Locale.ROOT);
                // Compact rows put the timer beneath the title, while accessibility announces Active.
                require(rendered.contains("автозапуск")&&announced.contains("активен"),"native phase is visible and announced");
                if(tecel)require(rendered.contains("19 мин"),"coarse Tecel timer rendered");
                else require(rendered.matches("(?s).*\\d{2}:\\d{2}.*"),"ZONT countdown rendered");
                require(!cloud.usableCommand(AutostartState.STOP),"read-only grant cannot send a visible phase's action");
            });
        }finally{
            ui(activity::finish);
            i.waitForIdleSync();
        }
    }

    RakCarReadProbe(Instrumentation i,Context c){this.i=i;this.c=c;}
    static void require(boolean value,String label){if(!value)throw new AssertionError(label);}
    void ui(Runnable check){
        AtomicReference<Throwable> error=new AtomicReference<>();
        i.runOnMainSync(()->{try{check.run();}catch(Throwable e){error.set(e);}});
        if(error.get()!=null)throw new AssertionError("RAK Car UI",error.get());
    }
    void pull(MainActivity a,boolean requireInline)throws Exception{
        ui(()->{a.cloud.manualUpdate();require(a.cloud.manualRefresh,"manual refresh entered");a.cloud.manualUpdate();});
        long limit=SystemClock.elapsedRealtime()+17_000;
        AtomicBoolean finished=new AtomicBoolean();
        while(SystemClock.elapsedRealtime()<limit){
            ui(()->{
                finished.set(!a.cloud.manualRefresh);
                if(finished.get()&&requireInline){
                    a.cloud.render();
                    require(a.cloud.status.getText().toString().contains("Новых данных нет"),"accepted quiet provider read is visible inline");
                    require(a.actionBanner==null,"no alert overlay for an admitted quiet read");
                }
            });
            if(finished.get())return;
            Thread.sleep(150);
        }
        throw new AssertionError("manual refresh did not settle");
    }
    void run(boolean stale,String server)throws Exception{
        RakApiIdentity.Profile p=stale?RakApiProfiles.active(c):RakApiProfiles.pending(c);
        try(RakApiSession s=RakApiSession.connect(c,p)){
            if(!stale)RakApiProfiles.promote(c,p,s);
            JSONObject caps=s.capabilities();
            require(RakApiVehicle.available(caps,"vehicle_data_available")&&RakSensorCatalog.enabled(caps),"RAK Car read grant");
            require(!RakApiVehicle.available(caps,"commands_available"),"read only");
            require(RakApiVehicle.available(caps,"vehicle_refresh_available")==modern(server),"scoped refresh only on new Gateway");
            JSONObject reply=s.stateExtended(),fields=reply.getJSONObject("fields"),battery=fields.getJSONObject("battery_voltage");
            require(battery.getDouble("value")==13.1&&"unverified".equals(battery.optString("quality"))&&!battery.has("last_known_value"),"RAK Car battery retained after 24h");
            require(Double.parseDouble(RakApiVehicle.value("battery_voltage",battery))==13.1,"RAK Car Android decode");
            require("on".equals(RakApiVehicle.value("connection",fields.optJSONObject("connection"))),"known connection retained");
            require(RakSensorCatalog.parse(reply).stream().anyMatch(x->x.id.equals("sensor.rak_extra_future_metric")&&Double.parseDouble(x.value)==42),"live dynamic catalog");
            JSONObject summary=RakTelemetrySummary.of(caps,fields,new JSONObject(),reply);
            int expectedStateFields=34;
            if(fields.has("engine_running")){
                expectedStateFields++;
                require("off".equals(RakApiVehicle.value("engine_running",fields.getJSONObject("engine_running"))),
                        "explicit engine state is available in extended telemetry");
                require("off".equals(RakApiVehicle.value("engine_running",RakApiVehicle.fields(s.state()).optJSONObject("engine_running"))),
                        "explicit engine state is available in the regular telemetry read");
            }
            if("2.0.6rc1".equals(server)||"2.0.6".equals(server)||modern(server)){
                expectedStateFields += 2;
                require("on".equals(RakApiVehicle.value("remote_start",fields.getJSONObject("remote_start"))),"separate StarLine autostart field");
                require(Double.parseDouble(RakApiVehicle.value("fuel_percent",fields.getJSONObject("fuel_percent")))==42,"fuel percentage stays separate");
                require("2026-01-01T00:00:00Z".equals(RakApiVehicle.measured(fields.getJSONObject("rpm"))),"separate vehicle measurement timestamp");
            }
            require(!fields.has("remote_start_phase"),"non-native legacy fixture cannot expose a native phase");
            java.util.Set<String> allowedAutostart=new java.util.HashSet<>(java.util.Arrays.asList(
                    "remote_start_session","program_neutral","remote_start_remaining_seconds","remote_start_remaining_minutes",
                    "remote_start_until","remote_start_readiness","remote_start_reason"));
            java.util.Set<String> actualAutostart=new java.util.HashSet<>();
            for(java.util.Iterator<String> it=fields.keys();it.hasNext();){String field=it.next();if(allowedAutostart.contains(field))actualAutostart.add(field);}
            if(modern(server)){
                require(actualAutostart.equals(allowedAutostart),"new exact optional autostart field set");
                expectedStateFields+=allowedAutostart.size();
                require(fields.getJSONObject("remote_start_session").getBoolean("value")&&!fields.getJSONObject("program_neutral").getBoolean("value"),"independent typed flags");
                require(fields.getJSONObject("remote_start_remaining_seconds").getInt("value")==520&&"s".equals(RakApiVehicle.unit(fields.getJSONObject("remote_start_remaining_seconds"))),"exact numeric seconds");
                require(fields.getJSONObject("remote_start_remaining_minutes").getInt("value")==18&&"min".equals(RakApiVehicle.unit(fields.getJSONObject("remote_start_remaining_minutes"))),"coarse numeric minutes");
                require(!"unknown".equals(RakApiVehicle.value("remote_start_until",fields.getJSONObject("remote_start_until"))),"absolute UTC time");
                require("blocked".equals(fields.getJSONObject("remote_start_readiness").getString("value"))&&
                  "program_neutral_required".equals(fields.getJSONObject("remote_start_reason").getString("value")),"typed readiness and reason");
            }else require(actualAutostart.isEmpty(),"legacy exact state receives none of the new optional fields");
            require(summary.getBoolean("read_available")&&summary.getInt("state_fields")==expectedStateFields,"diagnostic counters");
            s.finish();
        }
        require(AppUpdates.prefs(c).edit().putBoolean("auto_check",false).putBoolean("auto_download",false).commit(),"disable updates");
        MainActivity a=(MainActivity)i.startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            AtomicBoolean ready=new AtomicBoolean();long until=SystemClock.elapsedRealtime()+25000;
            while(SystemClock.elapsedRealtime()<until){ui(()->ready.set(a.cloud.ready&&a.cloud.attached&&a.resumed));if(ready.get())break;Thread.sleep(150);}
            require(ready.get(),"RAK Car dashboard ready");
            if(!stale){
                // Same dashboard handler as the gesture. Synthetic Car does not advance field clocks.
                long outsideThrottle=SystemClock.elapsedRealtime()+12_000;
                pull(a,false); // Joins the cold request if supported; legacy Gateway only reads its snapshot.
                if(modern(server)){
                    long wait=outsideThrottle-SystemClock.elapsedRealtime();if(wait>0)Thread.sleep(wait);
                    ui(()->a.cloud.resume()); // Same foreground; a reconnect check is not a new cold request.
                    pull(a,true);
                }
            }
            ui(()->{
                CloudScreen cloud=a.cloud;cloud.render();require(cloud.name.isClickable(),"vehicle name selector");int dialogs=a.dialogs.size();require(cloud.name.performClick()&&a.dialogs.size()>dialogs,"vehicle picker opens from dashboard title");for(android.app.Dialog dialog:new java.util.ArrayList<>(a.dialogs))dialog.dismiss();String value=cloud.stateOf("sensor","battery_voltage");
                require(Double.parseDouble(value)==13.1,"RAK Car live model");
                String slot=cloud.slotValue("battery_voltage",true);
                require(slot.contains("13,1")||slot.contains("13.1"),"RAK Car visible battery");
                require(!cloud.displayStale(RakApiVehicle.id("battery_voltage"))&&"on".equals(cloud.stateOf("binary_sensor","connection")),"no age-only stale UI");
                require(cloud.command("autolaunch_on")==null&&!cloud.usableCommand(2),"read only dashboard");
                String extra="sensor.rak_extra_future_metric",text="sensor.rak_extra_heater_state";
                require(cloud.slotOptions().containsAll(java.util.Arrays.asList(extra,text,"connection","guard","sim_balance","last_update","gnss_speed","altitude")),"full catalog for slots");
                require(cloud.slotValue(extra,false).startsWith("42")&&"Off".equals(cloud.slotValue(text,true)),"typed extra formatting");
                for(boolean car:new boolean[]{true,false}){
                    int count=car?CloudScreen.CAR_DEFAULTS.length:CloudScreen.HERO_COUNT;
                    for(int n=0;n<count;n++){
                        String pref=cloud.slotPref(car,n);
                        cloud.p.edit().putString(pref,extra).apply();
                        require(extra.equals(cloud.slotKey(car,n)),"extra selectable in every slot");
                        cloud.p.edit().putString(pref,text).apply();
                        require("Off".equals(cloud.slotValue(cloud.slotKey(car,n),car)),"text selectable in every slot");
                        cloud.p.edit().putString(pref,"sensor.rak_extra_temporarily_missing").apply();
                        require("sensor.rak_extra_temporarily_missing".equals(cloud.slotKey(car,n))&&"—".equals(cloud.slotValue(cloud.slotKey(car,n),car)),"missing selection retained");
                        cloud.p.edit().remove(pref).apply();
                    }
                }
                cloud.p.edit().putStringSet(cloud.visibilityPref(),java.util.Collections.singleton(extra)).apply();
                require(cloud.slotOptions().contains(extra),"list visibility does not restrict explicit slots");
                cloud.p.edit().remove(cloud.visibilityPref()).apply();
                try{
                    cloud.entities.put("sensor.synthetic_other_car",cloud.obj("entity_id","sensor.synthetic_other_car","device_id","other"));
                    cloud.entities.put("button.synthetic",cloud.obj("entity_id","button.synthetic","device_id",cloud.selected));
                    require(!cloud.slotOptions().contains("sensor.synthetic_other_car")&&!cloud.slotOptions().contains("button.synthetic"),"vehicle and read-only domains");
                }catch(Exception e){throw new AssertionError(e);}
                finally{cloud.entities.remove("sensor.synthetic_other_car");cloud.entities.remove("button.synthetic");}
                if(!stale){
                    cloud.renderDashboard();require(!cloud.dashboardRows.containsKey(extra),"real extra hidden by default");
                    java.util.HashSet<String> hidden=new java.util.HashSet<>(),shown=new java.util.HashSet<>();
                    SensorVisibility.choose(extra,true,hidden,shown);
                    SensorVisibility.save(cloud.p,cloud.visibilityPref(),hidden,shown).commit();
                    cloud.renderDashboard();require(cloud.dashboardRows.containsKey(extra),"explicitly enabled extra row");
                    cloud.p.edit().remove(cloud.visibilityPref()).remove(cloud.visibilityPref()+":shown").apply();
                }
            });
        }finally{i.runOnMainSync(a::finish);i.waitForIdleSync();}
    }
}
