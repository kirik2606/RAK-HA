package ru.rak.ha;

import java.time.Instant;
import org.json.JSONObject;

/** Fixed observations shaped as the two approved Gateways; never contacts any vehicle. */
final class HaVehicleLinkProbe {
    private static final long NOW=1_800_000_000_000L;
    private static String time(long millis){return Instant.ofEpochMilli(millis).toString();}
    private static void require(boolean valid,String label){if(!valid)throw new AssertionError(label);}
    private static JSONObject row(Object value,long receipt,Object measurement)throws Exception{
        return new JSONObject().put("value",value).put("quality","unverified")
            .put("ha_observed_at",time(receipt)).put("vehicle_measured_at",measurement);
    }
    private static JSONObject current(Object value)throws Exception{return row(value,NOW-2000,JSONObject.NULL);}
    private static JSONObject measuredCurrent(Object value)throws Exception{return row(value,NOW-1000,time(NOW-2000));}
    private static HaVehicleLink.Snapshot read(JSONObject caps,JSONObject fields){return HaVehicleLinkSnapshot.read(caps,fields,NOW);}
    static void run(){
        try{
            JSONObject noMarker=new JSONObject();
            JSONObject tecel=new JSONObject().put("tecel_session_independent",true);
            JSONObject tecelFields=new JSONObject().put("connection",current(false)).put("battery_voltage",current(14.6));
            HaVehicleLink.Snapshot tecelView=read(tecel,tecelFields);
            require(tecelView.nativeSource&&tecelView.coreAt==0&&tecelView.latestAt==0&&tecelView.offlineAt==0,
                    "Tecel closed session is not an explicit provider outage; receipt-only voltage cannot attest contact");
            tecelFields.put("battery_voltage",measuredCurrent(14.6));
            tecelView=read(tecel,tecelFields);
            require(tecelView.nativeSource&&tecelView.coreAt==NOW-2000&&tecelView.latestAt==NOW-2000&&tecelView.offlineAt==0,
                    "Tecel closed session and current native measured voltage; use measurement time, not later receipt");
            JSONObject exchange=new JSONObject().put("last_device_exchange_time",row(time(NOW-3000),NOW-1000,JSONObject.NULL));
            HaVehicleLink.Snapshot exchangeView=read(tecel,exchange);
            require(exchangeView.coreAt==0&&exchangeView.latestAt==0&&exchangeView.exchangeAt==NOW-3000,
                    "Tecel scoped exchange independently confirms contact, not a sensor measurement");
            JSONObject tecelNoCore=new JSONObject().put("connection",current(true))
                .put("remote_start_phase",current("on")).put("remote_start_remaining_minutes",current(18))
                .put("guard",current(true)).put("central_lock",current(false)).put("last_update",current(time(NOW)))
                .put("last_device_exchange_time",current(time(NOW))).put("serial_no",current("synthetic"))
                .put("temperature",current(15)).put("gsm_level",current(56)).put("latitude",current(30.0))
                .put("program_neutral",current(true));
            require(read(tecel,tecelNoCore).coreAt==0,"current optional, configuration and HA metadata cannot sustain live");
            JSONObject starline=new JSONObject().put("remote_start",current(false)).put("remote_start_session",current(false))
                .put("ignition",row(true,NOW-2000,time(NOW-5000))).put("connection",row(false,NOW-1000,time(NOW-1000)));
            HaVehicleLink.Snapshot star=read(noMarker,starline);
            require(star.nativeSource&&star.coreAt==NOW-5000&&star.offlineAt==0,
                    "Legacy gateway connection state alone is not authoritative vehicle outage");
            starline.optJSONObject("connection").put("vehicle_presence",new JSONObject().put("online",false)
                .put("observed_at",time(NOW-1000)).put("basis","starline_status").put("activity_at",time(NOW-3000)));
            require(read(noMarker,starline).offlineAt==NOW-1000,"native provider report establishes separate loss clock");
            JSONObject pandora=new JSONObject().put("engine_running",current(true)).put("speed",current(0));
            require(read(noMarker,pandora).nativeSource&&read(noMarker,pandora).coreAt==0&&read(noMarker,pandora).latestAt==0,
                    "Pandora native receipt alone does not date vehicle observations");
            pandora.put("engine_running",measuredCurrent(true));
            require(read(noMarker,pandora).nativeSource&&read(noMarker,pandora).coreAt==NOW-2000,
                    "Pandora native measured state, no optional data");
            JSONObject zont=new JSONObject().put("remote_start_phase",current("starting"))
                .put("remote_start_session",current(JSONObject.NULL)).put("ignition",current(false));
            require(read(noMarker,zont).nativeSource&&read(noMarker,zont).coreAt==0,
                    "ZONT receipt-only ignition and transition do not date a physical observation");
            zont.put("ignition",measuredCurrent(false));
            require(read(noMarker,zont).nativeSource&&read(noMarker,zont).coreAt==NOW-2000,
                    "ZONT recognizes exact native proof and uses measured ignition, not transition/timer");
            JSONObject oldCarGateway=new JSONObject().put("engine_running",current(JSONObject.NULL)).put("rpm",current(1200));
            require(read(noMarker,oldCarGateway).nativeSource&&read(noMarker,oldCarGateway).coreAt==0
                    &&HaVehicleLinkSnapshot.currentField(oldCarGateway,"rpm",NOW)==NOW-2000,
                    "older native Gateway keeps original receipt-only RPM for permitted field display, never physical contact time");
            JSONObject legacy=new JSONObject().put("connection",current(true)).put("rpm",current(1850))
                .put("last_update",current(time(NOW)));
            require(!read(noMarker,legacy).nativeSource&&read(noMarker,legacy).coreAt==0,
                    "legacy HA last_updated cannot prove live provider telemetry");
            JSONObject old=new JSONObject().put("rpm",row(1850,NOW-1000,time(NOW-121_001)));
            require(read(tecel,old).coreAt==0,"old provider measurement cannot be rescued by renewed receipt");
            old.put("rpm",row(1850,NOW-1000,"not-a-clock"));
            require(read(tecel,old).coreAt==0,"malformed measurement cannot fall back");
            old.put("rpm",row(1850,NOW-1000,time(NOW+1)));
            require(read(tecel,old).coreAt==0,"future or impossible measurement cannot fall back");
            old.put("rpm",row(1850,NOW+1,JSONObject.NULL));
            require(read(tecel,old).coreAt==0,"future original receipt cannot qualify");
            old.put("rpm",row(1850,NOW-120_001,JSONObject.NULL));
            require(read(tecel,old).coreAt==0,"old scoped receipt cannot qualify");
            old.put("rpm",current(1850).put("last_known",true));
            require(read(tecel,old).coreAt==0,"cached marker never current");
            old.put("rpm",current(-1));
            require(read(tecel,old).coreAt==0,"malformed RPM does not attest link");
            JSONObject doors=new JSONObject().put("driver_door",current(false))
                .put("front_pass_door",row(false,NOW-1,time(NOW-120_001)));
            require(HaVehicleLinkSnapshot.currentField(doors,"driver_door",NOW)==NOW-2000&&
                HaVehicleLinkSnapshot.currentField(doors,"front_pass_door",NOW)==0,
                "doors read per-field existing source freshness; an old one must not become currently all closed");
            JSONObject partial=new JSONObject(doors.toString()).put("driver_door",measuredCurrent(true)).put("last_update",current(time(NOW)));
            HaVehicleLink.Snapshot partialSnapshot=read(tecel,partial);
            require(partialSnapshot.latestAt==NOW-2000&&partialSnapshot.coreAt==0,
                    "the real door delta is display evidence, not core or refresh authority");
            partial.put("driver_door",current(JSONObject.NULL).put("quality","unknown"));
            require(read(tecel,partial).latestAt==NOW-120_001,"explicit unknown cannot borrow a new source clock");
            partial.put("front_pass_door",current(true).put("ha_observed_at",JSONObject.NULL));
            require(read(tecel,partial).latestAt==0,"missing receipt and HA metadata cannot attest vehicle state");

            org.json.JSONArray parking=new org.json.JSONArray()
                    .put(new JSONObject().put("id","search_on").put("available",true))
                    .put(new JSONObject().put("id","search_off").put("available",true))
                    .put(new JSONObject().put("id","autolaunch_extend").put("available",true));
            JSONObject parked=new JSONObject().put("tecel_session_independent",true).put("vehicle_data_available",true)
                    .put("commands_available",true).put("additional_action_catalog_version",1).put("additional_actions",parking)
                    .put("permissions",new org.json.JSONArray().put("vehicle.read").put("command.search_on")
                            .put("command.search_off").put("command.autolaunch_extend").put("command.start"));
            require(RakApiVehicle.haParkingWithoutVehicleSession(parked,"search_on")
                    &&RakApiVehicle.haParkingWithoutVehicleSession(parked,"search_off")
                    &&!RakApiVehicle.haParkingWithoutVehicleSession(parked,"autolaunch_extend")
                    &&!RakApiVehicle.haParkingWithoutVehicleSession(parked,"autolaunch_on"),
                    "only standalone parking commands can ignore this Tecel session indicator");
            require(!RakApiVehicle.haParkingWithoutVehicleSession(new JSONObject(parked.toString())
                    .put("tecel_session_independent",false),"search_on")
                    &&!RakApiVehicle.haParkingWithoutVehicleSession(new JSONObject(parked.toString())
                    .put("vehicle_data_available",false),"search_on")
                    &&!RakApiVehicle.haParkingWithoutVehicleSession(new JSONObject(parked.toString())
                    .put("permissions",new org.json.JSONArray().put("vehicle.read")),"search_on")
                    &&!RakApiVehicle.haParkingWithoutVehicleSession(new JSONObject(parked.toString())
                    .put("additional_actions",new org.json.JSONArray().put(new JSONObject()
                            .put("id","search_on").put("available",false))),"search_on"),
                    "no exemption for another adapter, revoked access, missing permission or explicit denial");

            JSONObject caps=new JSONObject().put("tecel_session_independent",true).put("vehicle_data_available",true)
                .put("commands_available",true).put("permissions",new org.json.JSONArray().put("vehicle.read").put("command.start"))
                .put("manual_command_actions",new org.json.JSONArray().put("start"));
            JSONObject missingRow=new JSONObject().put("quality","unavailable").put("value",JSONObject.NULL)
                .put("ha_observed_at",JSONObject.NULL).put("vehicle_measured_at",JSONObject.NULL);
            JSONObject phaseOff=new JSONObject().put("remote_start_phase",current("off")).put("remote_start_session",current(false));
            JSONObject stopped=new JSONObject(phaseOff.toString()).put("rpm",row(0,NOW-1000,time(NOW-3000)))
                .put("connection",current(false));
            require(RakApiVehicle.hasTecelStartUiPermission(caps)&&RakApiVehicle.tecelStartUiProof(stopped,caps,NOW)==NOW-3000,
                "original oldest observation supports Start; Tecel sleep is not an explicit provider outage");
            require(!RakApiVehicle.hasTecelStartUiPermission(new JSONObject(caps.toString()).put("manual_command_actions",new org.json.JSONArray())),
                "display fallback does not trust a stale cached command catalog");
            JSONObject emptyPhysics=new JSONObject(phaseOff.toString()).put("rpm",missingRow);
            require(RakApiVehicle.tecelStartUiProjectionMissing(emptyPhysics,NOW),"no physical fields in authenticated projection");
            require(!RakApiVehicle.tecelStartUiProjectionMissing(new JSONObject(emptyPhysics.toString()).put("rpm",current(800)),NOW),
                "positive RPM wins over prior stopped presentation");
            require(!RakApiVehicle.tecelStartUiProjectionMissing(new JSONObject(emptyPhysics.toString()).put("ignition",current(true)),NOW)
                &&!RakApiVehicle.tecelStartUiProjectionMissing(new JSONObject(emptyPhysics.toString()).put("remote_start_readiness",current("blocked")),NOW)
                &&!RakApiVehicle.tecelStartUiProjectionMissing(new JSONObject(emptyPhysics.toString()).put("remote_start_phase",missingRow),NOW)
                &&!RakApiVehicle.tecelStartUiProjectionMissing(new JSONObject(emptyPhysics.toString()).put("connection",current(JSONObject.NULL)),NOW),
                "clear the hint on newer ignition, provider denial, phase clear, or unavailable connectivity");
            require(RakApiVehicle.tecelStartUiProof(new JSONObject(stopped.toString()).put("rpm",current(0).put("last_known",true)),caps,NOW)==0,
                "previous RPM is not an authoritative current stop");
            long oldAt=NOW-121_000;
            String proof="5ffcddeb-6ec1-483f-a520-2fca2f559a8a",replacement="8a5ae27f-4fa2-4c12-8d61-332366170de1";
            JSONObject positiveStart=new JSONObject(caps.toString())
                .put("commands_available",false).put("manual_command_actions",new org.json.JSONArray())
                .put("native_retained_start",new JSONObject().put("action","start").put("phase","off")
                    .put("session",false).put("basis",RakApiVehicle.RETAINED_START_BASIS).put("observed_at",time(oldAt)).put("proof_generation",proof));
            JSONObject oldOff=new JSONObject().put("remote_start_phase",missingRow)
                .put("remote_start_session",missingRow).put("engine_running",row(false,oldAt,JSONObject.NULL));
            require(RakApiVehicle.tecelStartUiProof(oldOff,positiveStart,NOW)==0
                &&RakApiVehicle.tecelAdvertisedFixedAction(oldOff,positiveStart,NOW)==AutostartState.START,
                "additive retained permission authorizes only the fixed start even though canonical phase is unavailable");
            require(RakApiVehicle.tecelAdvertisedFixedAction(oldOff,caps,NOW)==AutostartState.NONE
                &&RakApiVehicle.tecelAdvertisedFixedAction(oldOff,new JSONObject(positiveStart.toString())
                    .put("native_retained_start",JSONObject.NULL),NOW)==AutostartState.NONE
                &&RakApiVehicle.tecelAdvertisedFixedAction(oldOff,new JSONObject(positiveStart.toString())
                    .put("vehicle_data_available",false),NOW)==AutostartState.NONE
                &&RakApiVehicle.tecelAdvertisedFixedAction(oldOff,new JSONObject(positiveStart.toString())
                    .put("permissions",new org.json.JSONArray().put("vehicle.read")),NOW)==AutostartState.NONE
                &&RakApiVehicle.tecelAdvertisedFixedAction(oldOff,new JSONObject(caps.toString())
                    .put("native_cached_autostart_actions",new org.json.JSONArray().put("start")),NOW)==AutostartState.NONE,
                "withdrawn, revoked and old basis cannot create retained authority");
            require(RakApiVehicle.tecelAdvertisedFixedAction(new JSONObject(oldOff.toString())
                    .put("engine_running",current(true)),positiveStart,NOW)==AutostartState.NONE
                &&RakApiVehicle.tecelAdvertisedFixedAction(new JSONObject(oldOff.toString())
                    .put("rpm",current(800)),positiveStart,NOW)==AutostartState.NONE
                &&RakApiVehicle.tecelAdvertisedFixedAction(new JSONObject(oldOff.toString())
                    .put("engine_running",current(JSONObject.NULL).put("quality","unknown")),positiveStart,NOW)==AutostartState.NONE
                &&RakApiVehicle.tecelAdvertisedFixedAction(new JSONObject(oldOff.toString())
                    .put("remote_start_session",current(false)),positiveStart,NOW)==AutostartState.NONE
                &&RakApiVehicle.tecelAdvertisedFixedAction(new JSONObject(oldOff.toString())
                    .put("remote_start_readiness",row("blocked",oldAt,JSONObject.NULL)),positiveStart,NOW)==AutostartState.NONE,
                "explicit running/unknown, an unmatched phase and a denial cannot be ignored");
            JSONObject route=new JSONObject().put("basis",RakApiVehicle.MANUAL_TECEL_START_BASIS)
                .put("action","start").put("proof_generation",proof);
            JSONObject manualCaps=new JSONObject().put("tecel_session_independent",true)
                .put("permissions",new org.json.JSONArray().put("vehicle.read").put("command.start"))
                .put("native_manual_tecel_start",route)
                .put("vehicle_data_available",false).put("commands_available",false);
            require(proof.equals(RakApiVehicle.manualTecelStartGeneration(manualCaps)),
                "manual fixed Start does not require legacy vehicle telemetry or legacy command list");
            require(RakApiVehicle.manualTecelStartGeneration(positiveStart).isEmpty()
                &&RakApiVehicle.manualTecelStartGeneration(null).isEmpty(),
                "old server/retained offer never grants a manual telemetry-independent route");
            for(JSONObject deniedCaps:new JSONObject[]{
                new JSONObject(manualCaps.toString()).put("permissions",new org.json.JSONArray().put("vehicle.read")),
                new JSONObject(manualCaps.toString()).put("permissions",new org.json.JSONArray().put("command.start")),
                new JSONObject(manualCaps.toString()).put("tecel_session_independent",false),
                new JSONObject(manualCaps.toString()).put("tecel_session_independent","true"),
                new JSONObject(manualCaps.toString()).put("native_manual_tecel_start",JSONObject.NULL)}){
                require(RakApiVehicle.manualTecelStartGeneration(deniedCaps).isEmpty(),"missing grant must not authorize manual Start");
            }
            for(JSONObject wrong:new JSONObject[]{new JSONObject(route.toString()).put("action","stop"),
                new JSONObject(route.toString()).put("basis",RakApiVehicle.RETAINED_START_BASIS),
                new JSONObject(route.toString()).put("proof_generation","bad"),
                new JSONObject(route.toString()).put("proof_generation",JSONObject.NULL),
                new JSONObject(route.toString()).put("available",false)}){
                require(RakApiVehicle.manualTecelStartGeneration(new JSONObject(manualCaps.toString())
                    .put("native_manual_tecel_start",wrong)).isEmpty(),"malformed/denied manual route must fail closed");
            }
            NativeCachedAutostart shown=NativeCachedAutostart.captureRetainedStart(NOW,proof);
            NativeCachedAutostart restored=NativeCachedAutostart.captureRetainedStart(NOW+1,proof);
            NativeCachedAutostart replaced=NativeCachedAutostart.captureRetainedStart(NOW+1,replacement);
            require(!shown.current(restored,NOW+1)&&!shown.current(replaced.continuing(shown,NOW+1),NOW+1)
                &&shown.current(restored.continuing(shown,NOW+1),NOW+1)
                &&!shown.current(NativeCachedAutostart.capture(AutostartState.START,NOW+1,NOW+1,true)
                      .continuing(shown,NOW+1),NOW+1),
                "revocation or switching bases cannot revive an old confirmation");

            JSONObject active=new JSONObject().put("remote_start_phase",current("on")).put("remote_start_session",current(true))
                .put("remote_start_remaining_minutes",current(19).put("unit","min"));
            require(Integer.valueOf(19).equals(RakApiVehicle.autostart(active,caps,NOW).minutes),
                "existing calibrated HA wire field continues to render as minutes");
            require(ReadRecovery.optional(true,503,false,false)==ReadRecovery.OptionalOutcome.RENEW
                    &&ReadRecovery.optional(true,429,false,false)==ReadRecovery.OptionalOutcome.FAIL,
                    "optional transport 503 preserves primary; distinct 429 keeps the existing protected stop");
        }catch(Exception e){throw new AssertionError(e);}
    }
}
