package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Only logical v1 fields cross the wire. Presentation IDs are local, not HA entity IDs. */
final class RakApiVehicle {
    static final String REMOTE_PHASE="remote_start_phase";
    static final String[] STATE = {"speed","rpm","battery_voltage","fuel_level","fuel_percent","temperature","outside_temperature",
            "engine_temperature","odometer","gsm_level","ignition","engine_running","remote_start","connection","guard","alarm","driver_door",
            "front_pass_door","rear_left_door","rear_right_door","trunk","hood","central_lock","parking_brake",
            "serial_no","last_update","last_device_exchange_time","sim_vendor","sim_balance",
            "driver_seat_heating","front_pass_seat_heating","rear_left_seat_heating","rear_right_seat_heating",
            "front_window_heating","rear_window_heating","mirror_heating","wheel_heating",
            "remote_start_session",REMOTE_PHASE,"remote_start_readiness","remote_start_reason","program_neutral",
            "remote_start_until","remote_start_remaining_seconds","remote_start_remaining_minutes"};
    // Optional aggregate sensors are display-only: not refresh observation/history/command keys.
    static final String[] PRESENTATION_ONLY={"doors","siren"};
    static boolean presentationOnly(String key){return Arrays.asList(PRESENTATION_ONLY).contains(key);}
    static boolean aggregateClock(JSONObject row){
        long receipt=VehicleSafety.observedMillis(observed(row));
        if(receipt<=0||receipt>System.currentTimeMillis())return false;
        if(row.isNull("vehicle_measured_at"))return true;
        long measured=VehicleSafety.observedMillis(measured(row));
        return measured>0&&measured<=receipt;
    }
    static boolean presentationOnlyId(String id){return "binary_sensor.rak_v1_doors".equals(id)||"binary_sensor.rak_v1_siren".equals(id);}
    static java.util.List<String> presentationKeys(JSONObject fields){
        java.util.ArrayList<String> keys=new java.util.ArrayList<>();
        for(String key:STATE)if(fields.has(key))keys.add(key);
        for(String key:PRESENTATION_ONLY)if(fields.optJSONObject(key)!=null)keys.add(key);
        return keys;
    }
    static final String[] LOCATION = {"latitude","longitude","gps","gnss_speed","altitude","satellites","azimuth"};
    private static final Set<String> BINARY = new HashSet<>(Arrays.asList("ignition","engine_running","remote_start","remote_start_session","program_neutral","connection","guard","alarm",
            "driver_door","front_pass_door","rear_left_door","rear_right_door","trunk","hood","central_lock","parking_brake","gps","doors","siren"));
    private static final Set<String> TEXT = new HashSet<>(Arrays.asList("serial_no","sim_vendor",
            "driver_seat_heating","front_pass_seat_heating","rear_left_seat_heating","rear_right_seat_heating",
            "front_window_heating","rear_window_heating","mirror_heating","wheel_heating",
            "last_update","last_device_exchange_time",REMOTE_PHASE,"remote_start_readiness","remote_start_reason","remote_start_until"));
    static boolean textField(String key){return TEXT.contains(key);}
    static boolean timeField(String key){return "last_update".equals(key)||"last_device_exchange_time".equals(key)||"remote_start_until".equals(key);}
    static boolean knownField(String key){return Arrays.asList(STATE).contains(key)||Arrays.asList(LOCATION).contains(key);}
    static boolean numberField(String key){return knownField(key)&&!BINARY.contains(key)&&!textField(key);}
    private RakApiVehicle() {}
    static String device(RakApiIdentity.Profile p) { return "rak-v1:" + p.clientId; }
    static String id(String field) {
        if (!knownField(field)&&!presentationOnly(field))
            throw new IllegalArgumentException("Invalid logical field");
        return (BINARY.contains(field) ? "binary_sensor." : "sensor.") + "rak_v1_" + field;
    }
    static String field(String id) {
        for (String key : STATE) if (id(key).equals(id)) return key;
        for (String key : LOCATION) if (id(key).equals(id)) return key;
        for (String key : PRESENTATION_ONLY) if (id(key).equals(id)) return key;
        throw new IllegalArgumentException("Not a RAK v1 field");
    }
    static boolean permitted(JSONObject caps, String permission) {
        JSONArray values = caps.optJSONArray("permissions");
        if (values != null) for (int i=0;i<values.length();i++) if (permission.equals(values.opt(i))) return true;
        return false;
    }
    // Gateway vehicle.history reads DISPLAY_FIELDS + LOCATION, not the live autostart projection.
    static final Set<String> HISTORY_FIELDS=java.util.Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "speed","rpm","battery_voltage","fuel_level","fuel_percent","temperature","outside_temperature","engine_temperature","odometer","gsm_level",
            "ignition","engine_running","connection","guard","alarm","driver_door","front_pass_door","rear_left_door","rear_right_door","trunk","hood","central_lock","parking_brake",
            "serial_no","last_update","last_device_exchange_time","sim_vendor","sim_balance","driver_seat_heating","front_pass_seat_heating","rear_left_seat_heating","rear_right_seat_heating",
            "front_window_heating","rear_window_heating","mirror_heating","wheel_heating")));
    static boolean historyId(String id){try{String key=field(id);return HISTORY_FIELDS.contains(key)||Arrays.asList(LOCATION).contains(key);}catch(IllegalArgumentException unknown){return false;}}
    static boolean available(JSONObject caps, String key) { return Boolean.TRUE.equals(caps.opt(key)); }
    static JSONObject fields(JSONObject response) throws Exception { return response.getJSONObject("fields"); }
    static String value(String key, JSONObject field) {
        if (field == null || !("valid".equals(field.opt("quality")) || "unverified".equals(field.opt("quality")))) return "unknown";
        if(presentationOnly(key)&&!aggregateClock(field))return "unknown";
        return typedValue(key,field.opt("value"));
    }
    private static String typedValue(String key,Object v){
        if (BINARY.contains(key)) return v instanceof Boolean ? ((Boolean)v ? "on" : "off") : "unknown";
        if (textField(key)) {
            if (!(v instanceof String)) return "unknown";
            String raw=(String)v;
            if(raw.trim().isEmpty()||raw.length()>128||Arrays.asList("unknown","unavailable","none","null").contains(raw.trim().toLowerCase(java.util.Locale.ROOT)))return "unknown";
            for(int i=0;i<raw.length();i++)if(Character.isISOControl(raw.charAt(i)))return "unknown";
            if(timeField(key))try{return java.time.OffsetDateTime.parse(raw).toInstant().toString();}catch(java.time.DateTimeException invalid){return "unknown";}
            return raw;
        }
        if (!numberField(key)||!(v instanceof Number)) return "unknown";
        double n = ((Number)v).doubleValue();
        return Double.isFinite(n) ? v.toString() : "unknown";
    }
    static String engineField(JSONObject caps,JSONObject fields){
        JSONObject engine=fields.optJSONObject("engine_running");
        String remote=remoteSessionField(fields);if(fields.has(remote))return remote;
        return VehicleSafety.haEngineField(false, evidenceTime(fields.optJSONObject("rpm")), evidenceTime(engine), value("engine_running",engine));
    }
    static String baseline(String field,JSONObject before){
        if("guard".equals(field)||"remote_start".equals(field)||"remote_start_session".equals(field))return observed(before.optJSONObject(field));
        return RakCommandObservation.latest(observed(before.optJSONObject("rpm")),observed(before.optJSONObject("engine_running")));
    }
    static String evidenceTime(JSONObject field){
        String measured=measured(field);return measured.isEmpty()?observed(field):measured;
    }
    static String commandValue(String field,JSONObject data){return VehicleSafety.commandValue(field,value(field,data));}
    static String remoteSessionField(JSONObject fields){return fields.has("remote_start_session")?"remote_start_session":"remote_start";}
    static String freshValue(JSONObject fields,String key,long now,boolean receipt){
        JSONObject field=fields.optJSONObject(key);
        long stamp=VehicleSafety.observedMillis(receipt?observed(field):evidenceTime(field));
        return AutostartState.recent(stamp,now,AutostartState.SAMPLE_MS)?value(key,field):"unknown";
    }
    static int autostartAction(JSONObject fields,JSONObject caps,long now){return autostartAction(fields,caps,now,true);}
    static HaVehicleLink.WidgetCacheAction widgetAutostartAction(JSONObject fields,JSONObject caps,long now){return new HaVehicleLink.WidgetCacheAction(autostartAction(fields,caps,now,false));}
    private static int autostartAction(JSONObject fields,JSONObject caps,long now,boolean checkPresence){
        boolean independent=available(caps,"tecel_session_independent");
        AutostartState live=autostart(fields,caps,now);
        int action=live.action(independent&&explicitManualAction(caps,"start"));
        if(independent)return action;
        if(action==AutostartState.STOP)return permittedCommand(caps,"stop")?action:AutostartState.NONE;
        return nonTecelManualStart(fields,caps,now,checkPresence)?AutostartState.START:AutostartState.NONE;
    }
    // A user-confirmed START has its own authorization; lack of fresh vehicle
    // telemetry is not a provider veto. Known positive interlocks are retained
    // for denial only, never for command proof or a successful result.
    static boolean nonTecelManualStart(JSONObject fields,JSONObject caps,long now){return nonTecelManualStart(fields,caps,now,true);}
    private static boolean nonTecelManualStart(JSONObject fields,JSONObject caps,long now,boolean checkPresence){
        if(available(caps,"tecel_session_independent")||!available(caps,"vehicle_data_available")
            ||!permitted(caps,"vehicle.read")||!permittedCommand(caps,"start"))return false;
        if(checkPresence&&HaVehicleLinkSnapshot.presence(fields,caps,now).blocksStart(AutostartState.START))return false;
        String engine=interlock(fields,"engine_running",now),rpm=interlock(fields,"rpm",now);
        Boolean running=AutostartState.physical(AutostartState.flag(engine),interlockStamp(fields,"engine_running",now),
            rpm,interlockStamp(fields,"rpm",now));
        if(Boolean.TRUE.equals(running))return false;
        // Resolve separated phase/session rows by observation order. A newer
        // explicit OFF supersedes an older ON; unknown rows cannot clear a veto.
        long sessionOn=0,sessionOff=0;
        for(String key:Arrays.asList("remote_start","remote_start_session",REMOTE_PHASE)){
            String flag=interlock(fields,key,now);
            long stamp=interlockStamp(fields,key,now);
            if("on".equals(flag)||"starting".equals(flag))sessionOn=Math.max(sessionOn,stamp);
            else if("off".equals(flag))sessionOff=Math.max(sessionOff,stamp);
        }
        if(sessionOn>0&&sessionOn>=sessionOff)return false;
        return !"blocked".equals(interlock(fields,"remote_start_readiness",now));
    }
    private static long interlockStamp(JSONObject fields,String key,long now){
        JSONObject row=fields.optJSONObject(key);
        if(!directEvidence(row))return 0;
        long at=VehicleSafety.observedMillis(evidenceTime(row));
        if("invalid".equals(proofMeasured(row))||at<=0||at>now)return 0;
        return at;
    }
    private static String interlock(JSONObject fields,String key,long now){
        if(interlockStamp(fields,key,now)==0)return "unknown";
        JSONObject row=fields.optJSONObject(key);
        // Unavailable/unknown is not a veto, but an explicitly retained positive
        // observation may deny START until an authoritative correction arrives.
        if("stale".equals(row.opt("quality")))return typedValue(key,row.opt("value"));
        if("unavailable".equals(row.opt("quality")))return lastKnownValue(key,row);
        return value(key,row);
    }
    static Integer quantity(JSONObject fields,String key,String expectedUnit,long now,boolean receipt,int max){
        JSONObject field=fields.optJSONObject(key);
        if(!expectedUnit.equals(unit(field)))return null;
        try{int n=Integer.parseInt(freshValue(fields,key,now,receipt));return n>0&&n<=max?n:null;}
        catch(NumberFormatException invalid){return null;}
    }
    static Integer rawTecelMinutes(JSONObject row){
        if(row==null||!"min".equals(unit(row)))return null;
        Object n=row.opt("value");
        if(!(n instanceof Number))return null;
        double v=((Number)n).doubleValue();
        return v>=1&&v<=1440&&v==Math.rint(v)?(int)v:null;
    }
    static long tecelTimerReference(JSONObject row){
        if(row==null)return 0;
        long at=VehicleSafety.observedMillis(observed(row));if(at<=0)return 0;
        if(row.has("tecel_timer_reference_at")){
            if(!Boolean.TRUE.equals(row.opt("tecel_active_timer")))return 0;
            long ref=VehicleSafety.observedMillis(row.optString("tecel_timer_reference_at",""));
            if(ref<=0||ref>at)return 0;
            at=ref;
        }
        if(!row.isNull("vehicle_measured_at")){
            long measuredAt=VehicleSafety.observedMillis(measured(row));
            if(measuredAt<=0||measuredAt>VehicleSafety.observedMillis(observed(row)))return 0;
            at=Math.min(at,measuredAt);
        }
        return at;
    }
    static boolean scopedTecelTimer(JSONObject fields,JSONObject caps){
        if(!available(caps,"tecel_session_independent")||!available(caps,"vehicle_data_available")||!permitted(caps,"vehicle.read"))return false;
        JSONObject row=fields.optJSONObject("remote_start_remaining_minutes"),phase=fields.optJSONObject(REMOTE_PHASE),
            session=fields.optJSONObject("remote_start_session");
        if(row==null||!Boolean.TRUE.equals(row.opt("tecel_active_timer"))||tecelTimerReference(row)<=0
            ||!java.util.Arrays.asList("valid","stale","unverified").contains(row.optString("quality","")))return false;
        return clearedPhaseRow(phase)&&clearedPhaseRow(session)
            ||phase!=null&&session!=null&&"on".equals(value(REMOTE_PHASE,phase))&&"on".equals(value("remote_start_session",session))
            &&!observed(phase).isEmpty()&&observed(phase).equals(observed(session));
    }
    private static Integer tecelMinutes(JSONObject fields,long now){
        String key="remote_start_remaining_minutes";JSONObject row=fields.optJSONObject(key);
        if(row==null)return null;
        boolean continuing=Boolean.TRUE.equals(row.opt("tecel_active_timer"));
        String quality=row.optString("quality","");
        if(!"unverified".equals(quality)&&!"valid".equals(quality)&&!(continuing&&"stale".equals(quality)))return null;
        if(!continuing&&!currentSample(row,now))return null;
        long at=tecelTimerReference(row);if(at<=0)return null;
        return AutostartState.remainingMinutes(rawTecelMinutes(row),now-at);
    }
    // New native provider phase and canonical Boolean must be one current authenticated sample.
    // The field is strictly additive; legacy gateways and other providers omit it.
    static boolean reportsAutostartPhase(JSONObject fields){return fields.has(REMOTE_PHASE);}
    private static boolean currentSample(JSONObject field,long now){
        long at=VehicleSafety.observedMillis(observed(field));
        if(at<=0||at>now||now-at>AutostartState.SAMPLE_MS)return false;
        Object measurement=field.opt("vehicle_measured_at");
        if(measurement!=null&&measurement!=JSONObject.NULL){
            if(!(measurement instanceof String))return false;
            long measuredAt=VehicleSafety.observedMillis(measured(field));
            return measuredAt>0&&measuredAt<=now&&now-measuredAt<=AutostartState.SAMPLE_MS;
        }
        return true;
    }
    private static boolean clearedPhaseRow(JSONObject row){
        return row!=null&&"unavailable".equals(row.opt("quality"))&&row.opt("value")==JSONObject.NULL
            &&row.opt("ha_observed_at")==JSONObject.NULL&&row.opt("vehicle_measured_at")==JSONObject.NULL;
    }
    private static AutostartState.Phase pairedRemotePhase(JSONObject fields,long now){
        JSONObject phase=fields.optJSONObject(REMOTE_PHASE),session=fields.optJSONObject("remote_start_session");
        if(!currentSample(phase,now)||!currentSample(session,now)||!observed(phase).equals(observed(session)))
            return AutostartState.Phase.UNKNOWN;
        String raw=value(REMOTE_PHASE,phase),active=value("remote_start_session",session);
        if("off".equals(raw)&&"off".equals(active))return AutostartState.Phase.OFF;
        if("on".equals(raw)&&"on".equals(active))return AutostartState.Phase.ON;
        if("starting".equals(raw)&&session.opt("value")==JSONObject.NULL&&"unknown".equals(session.opt("quality")))
            return AutostartState.Phase.STARTING;
        return AutostartState.Phase.UNKNOWN;
    }
    static boolean phaseMatchesCommand(JSONObject fields,String key,long now){
        if(!reportsAutostartPhase(fields)||!key.startsWith("autolaunch_"))return true;
        AutostartState.Phase phase=pairedRemotePhase(fields,now);
        return "autolaunch_on".equals(key)&&phase==AutostartState.Phase.ON
            ||"autolaunch_off".equals(key)&&phase==AutostartState.Phase.OFF;
    }
    static final String OBSERVED_ENGINE_MESSAGE="Двигатель работает · по данным HA";
    static String observedEngineMessage(String key,JSONObject fields,long since,boolean bound,long now){
        return bound&&"autolaunch_on".equals(key)&&observedRunningAfter(fields,since,now)?OBSERVED_ENGINE_MESSAGE:"";
    }
    /** Observation-only readout. Never establishes a remote session or command permission. */
    static boolean observedRunningAfter(JSONObject fields,long since,long now){
        if(fields==null||since<=0||since>=now)return false;
        String[] physical={"engine_running","rpm"};
        long positiveAt=0,positiveReceipt=0;
        for(String key:physical){
            JSONObject row=fields.optJSONObject(key);
            if(!displayPhysicalRow(row)||physicalValue(key,row)!=1)continue;
            long at=displayPhysicalClock(row,now),receipt=VehicleSafety.observedMillis(observed(row));
            if(at<=since||receipt<=since||!HaVehicleLink.currentStamp(at,now))continue;
            if(at>positiveAt||at==positiveAt&&receipt>positiveReceipt){positiveAt=at;positiveReceipt=receipt;}
        }
        if(positiveAt<=0)return false;
        for(String key:physical){
            JSONObject row=fields.optJSONObject(key);
            if(row==null||!directEvidence(row)||row.optBoolean("last_known",false))continue;
            long receipt=VehicleSafety.observedMillis(observed(row));
            if(row.optBoolean("measurement_conflict",false)){
                // A source conflict is not ordered by the HA receipt. Only a strictly
                // newer validated field packet of positive RPM resolves conflict, as
                // for the existing dashboard engine readout.
                JSONObject rpm=fields.optJSONObject("rpm");
                if(!displayPhysicalRow(rpm)||physicalValue("rpm",rpm)!=1||displayPhysicalClock(rpm,now)<=since)return false;
                try{
                    java.time.Instant origin=java.time.Instant.parse(row.optString("measurement_conflict_at",""));
                    if(receipt<=0||origin.toEpochMilli()<=0||origin.isAfter(java.time.Instant.ofEpochMilli(receipt))||
                            !java.time.Instant.parse(sourcePacket(rpm)).isAfter(origin))return false;
                }catch(RuntimeException invalid){return false;}
                continue;
            }
            if(!displayPhysicalRow(row)||physicalValue(key,row)!=0)continue;
            long at=displayPhysicalClock(row,now);
            if(at>0){if(at>=positiveAt)return false;}
            else if(receipt<=0||receipt>=positiveReceipt)return false;
        }
        return true;
    }
    private static boolean displayPhysicalRow(JSONObject row){
        return directEvidence(row)&&!row.optBoolean("last_known",false)
                &&("valid".equals(row.opt("quality"))||"unverified".equals(row.opt("quality")));
    }
    private static int physicalValue(String key,JSONObject row){
        String raw=value(key,row);
        if("rpm".equals(key))return VehicleSafety.rpm(raw);
        return "on".equals(raw)?1:"off".equals(raw)?0:-1;
    }
    private static long displayPhysicalClock(JSONObject row,long now){
        long receipt=VehicleSafety.observedMillis(observed(row));
        if(receipt<=0||receipt>now)return 0;
        String measured=proofMeasured(row),packet=sourcePacket(row);
        long m=VehicleSafety.observedMillis(measured),p=VehicleSafety.observedMillis(packet);
        // Missing source clocks differ from explicit invalid ones. A field's
        // validated provider packet time is an observation clock, not a proof of execution.
        if(!measured.isEmpty()&&(m<=0||m>receipt)||!packet.isEmpty()&&(p<=0||p>receipt))return 0;
        if(m>0&&p>0)return Math.min(m,p);
        return Math.max(m,p);
    }
    static AutostartState autostart(JSONObject fields,long now){return autostart(fields,null,now);}
    static AutostartState autostart(JSONObject fields,JSONObject caps,long now){
        String remote=remoteSessionField(fields), read="remote_start_readiness";
        Boolean active=AutostartState.flag(freshValue(fields,remote,now,false));
        Boolean ignition=AutostartState.flag(freshValue(fields,"ignition",now,false));
        Boolean neutral=AutostartState.flag(freshValue(fields,"program_neutral",now,false));
        Boolean running=AutostartState.flag(freshValue(fields,"engine_running",now,false));
        JSONObject sensor=fields.optJSONObject("rpm"), engine=fields.optJSONObject("engine_running");
        long rpmAt=VehicleSafety.observedMillis(evidenceTime(sensor)),engineAt=VehicleSafety.observedMillis(evidenceTime(engine));
        String rpm=freshValue(fields,"rpm",now,false);
        running=AutostartState.physical(running,engineAt,rpm,rpmAt);
        boolean typed=reportsAutostartPhase(fields);
        boolean independent=typed&&caps!=null&&available(caps,"tecel_session_independent");
        // Tecel's sleeping vehicle session is not a disconnected authenticated HA gateway.
        boolean online="on".equals(value("connection",fields.optJSONObject("connection")))
            ||independent&&available(caps,"vehicle_data_available");
        AutostartState.Phase phase=typed?pairedRemotePhase(fields,now):AutostartState.phase(active,false);
        if(typed)active=phase==AutostartState.Phase.ON?Boolean.TRUE:phase==AutostartState.Phase.OFF?Boolean.FALSE:null;
        Integer seconds=null,minutes=null;
        if(Boolean.TRUE.equals(active)&&online){
            if(independent){
                minutes=tecelMinutes(fields,now);
            }else if(!typed||caps!=null){
                int amount=typed&&!currentSample(fields.optJSONObject("remote_start_until"),now)?-1:
                    AutostartState.exactDeadlineSeconds(VehicleSafety.observedMillis(freshValue(fields,"remote_start_until",now,true)),now);
                if(amount>=0)seconds=amount;
                if(seconds==null&&!typed){
                    String key="remote_start_remaining_seconds";
                    Integer n=quantity(fields,key,"s",now,true,86400);
                    long at=VehicleSafety.observedMillis(observed(fields.optJSONObject(key)));
                    if(n!=null&&at>0){int left=n-(int)(Math.max(0,now-at)/1000);if(left>0)seconds=left;}
                }
                if(seconds==null&&!typed)minutes=quantity(fields,"remote_start_remaining_minutes","min",now,false,1440);
            }
        }
        if(independent&&online&&phase==AutostartState.Phase.UNKNOWN&&permitted(caps,"vehicle.read")){
            JSONObject timer=fields.optJSONObject("remote_start_remaining_minutes");
            if(timer!=null&&Boolean.TRUE.equals(timer.opt("tecel_active_timer"))
                &&clearedPhaseRow(fields.optJSONObject(REMOTE_PHASE))&&clearedPhaseRow(fields.optJSONObject("remote_start_session")))
                minutes=tecelMinutes(fields,now);
        }
        String reportedReadiness=freshValue(fields,read,now,false);
        boolean scopedBlock=typed&&currentSample(fields.optJSONObject(read),now)&&"blocked".equals(reportedReadiness);
        // A cleared pair is not OFF. Only the exact native adapter's freshly checked
        // explicit Start capability can preserve the ordinary sleeping-car path.
        boolean manualStart=independent&&available(caps,"vehicle_data_available")&&Boolean.FALSE.equals(running)
            &&phase==AutostartState.Phase.UNKNOWN&&clearedPhaseRow(fields.optJSONObject(REMOTE_PHASE))
            &&clearedPhaseRow(fields.optJSONObject("remote_start_session"))
            &&caps.has("manual_command_actions")&&explicitManualAction(caps,"start");
        AutostartState.Readiness readiness;
        if(scopedBlock)readiness=AutostartState.Readiness.BLOCKED;
        else if(manualStart)readiness=AutostartState.Readiness.LEGACY;
        else if(typed&&phase==AutostartState.Phase.UNKNOWN)readiness=AutostartState.Readiness.UNKNOWN;
        else if(typed&&caps!=null&&!independent)
            readiness=AutostartState.Readiness.LEGACY; // ZONT does not claim Ready.
        else readiness=AutostartState.readiness(reportedReadiness,fields.has(read));
        return new AutostartState(ignition,running,active,neutral,phase,readiness,online,typed||fields.has(remote),seconds,minutes);
    }
    static AutostartState engineReadout(AutostartState baseline,JSONObject fields){
        JSONObject engine=fields.optJSONObject("engine_running"),rpm=fields.optJSONObject("rpm");
        if(engine==null||!Boolean.TRUE.equals(engine.opt("measurement_conflict"))||!"unknown".equals(value("engine_running",engine)))return baseline;
        // Gateway's conflict origin is a source packet clock, not a local receipt or physical field clock.
        // Compare Instants without truncating sub-millisecond wire timestamps.
        try{
            java.time.Instant origin=java.time.Instant.parse(engine.optString("measurement_conflict_at",""));
            if(java.time.Instant.parse(sourcePacket(rpm)).isAfter(origin))return baseline;
        }catch(java.time.DateTimeException unknownOrder){/* Conflict is explicit; ordering is not. */}
        return new AutostartState(baseline.ignition,null,baseline.active,baseline.neutral,baseline.phase,baseline.readiness,baseline.connected,baseline.sessionReported,baseline.seconds,baseline.minutes);
    }
    /** The native adapter attests only this deadline; it never confirms physical running or the current phase. */
    static long zontDisplayDeadline(JSONObject fields,long now){
        JSONObject row=fields.optJSONObject("remote_start_until");
        if(row==null||!Boolean.TRUE.equals(row.opt("zont_active_deadline"))||!"on".equals(value("connection",fields.optJSONObject("connection"))))return 0;
        JSONObject phase=fields.optJSONObject(REMOTE_PHASE),session=fields.optJSONObject("remote_start_session");
        boolean quiet=clearedPhaseRow(phase)&&clearedPhaseRow(session);
        if(!quiet&&pairedRemotePhase(fields,now)!=AutostartState.Phase.ON)return 0;
        long source=VehicleSafety.observedMillis(evidenceTime(row)),received=VehicleSafety.observedMillis(observed(row));
        long until=VehicleSafety.observedMillis(value("remote_start_until",row));
        return source>0&&source<=received&&received<=now&&until>source&&until-source<=86_400_000L?until:0;
    }
    static boolean hasTecelStartUiPermission(JSONObject caps){
        return available(caps,"tecel_session_independent")&&available(caps,"vehicle_data_available")
            &&permitted(caps,"vehicle.read")&&caps.has("manual_command_actions")&&explicitManualAction(caps,"start");
    }
    /** The oldest of the supporting observations, never the latest response timestamp. */
    static boolean nativeCachedAutostart(JSONObject caps,String action){
        if(!"start".equals(action)&&!"stop".equals(action)||!available(caps,"tecel_session_independent")
            ||!available(caps,"vehicle_data_available")||!permitted(caps,"vehicle.read")
            ||!caps.has("manual_command_actions")||!explicitManualAction(caps,action))return false;
        JSONArray actions=caps.optJSONArray("native_cached_autostart_actions");
        if(actions==null||actions.length()!=1)return false; // Native phases are mutually exclusive.
        return action.equals(actions.opt(0));
    }
    static final String MANUAL_TECEL_START_BASIS="native_manual_tecel_start_v1";
    /** Fixed human-only Start offered by this authenticated bound Gateway. No telemetry or legacy list is a grant. */
    static String manualTecelStartGeneration(JSONObject caps){
        if(caps==null||!available(caps,"tecel_session_independent")
            ||!permitted(caps,"vehicle.read")||!permitted(caps,"command.start"))return "";
        JSONObject offer=caps.optJSONObject("native_manual_tecel_start");
        if(offer==null||offer.length()!=3||!MANUAL_TECEL_START_BASIS.equals(offer.opt("basis"))
            ||!"start".equals(offer.opt("action")))return "";
        Object generation=offer.opt("proof_generation");
        return generation instanceof String&&((String)generation).matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
            ?(String)generation:"";
    }
    static final String RETAINED_START_BASIS="native_retained_start_v1";
    private static JSONObject retainedStartOffer(JSONObject caps){
        if(caps==null||!available(caps,"tecel_session_independent")
            ||!available(caps,"vehicle_data_available")||!permitted(caps,"vehicle.read")
            ||!permitted(caps,"command.start"))return null;
        JSONObject offer=caps.optJSONObject("native_retained_start");
        return offer!=null&&RETAINED_START_BASIS.equals(offer.opt("basis"))
            &&"start".equals(offer.opt("action"))&&"off".equals(offer.opt("phase"))
            &&Boolean.FALSE.equals(offer.opt("session"))?offer:null;
    }
    static boolean nativeRetainedStart(JSONObject caps,long now){return !retainedStartGeneration(caps,now).isEmpty();}
    static String retainedStartGeneration(JSONObject caps,long now){
        JSONObject offer=retainedStartOffer(caps);
        long stamp=VehicleSafety.observedMillis(timestamp(offer,"observed_at"));
        if(stamp<=0||stamp>now)return "";
        String generation=offer.optString("proof_generation","");
        return generation.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")?generation:"";
    }
    // This additive offer does not modify any canonical vehicle data.
    static int tecelAdvertisedFixedAction(JSONObject fields,JSONObject caps,long now){
        if(fields==null||!nativeRetainedStart(caps,now))return AutostartState.NONE;
        boolean phaseMissing=absentTelemetry(fields,REMOTE_PHASE);
        boolean sessionMissing=absentTelemetry(fields,"remote_start_session");
        if(phaseMissing!=sessionMissing||!phaseMissing
           &&(!"off".equals(typedRetainedNative(fields,REMOTE_PHASE,now))
               ||!"off".equals(typedRetainedNative(fields,"remote_start_session",now))
               ||!observed(fields.optJSONObject(REMOTE_PHASE)).equals(observed(fields.optJSONObject("remote_start_session")))))
            return AutostartState.NONE;
        String engine=typedRetainedNative(fields,"engine_running",now);
        int rpm=VehicleSafety.rpm(typedRetainedNative(fields,"rpm",now));
        if((!absentTelemetry(fields,"engine_running")&&!"off".equals(engine))
            ||(!absentTelemetry(fields,"rpm")&&rpm!=0)
            ||(!"off".equals(engine)&&rpm!=0))return AutostartState.NONE;
        if(!absentTelemetry(fields,"ignition")&&!"off".equals(typedRetainedNative(fields,"ignition",now))
            ||!absentTelemetry(fields,"remote_start")&&!"off".equals(typedRetainedNative(fields,"remote_start",now))
            ||!absentTelemetry(fields,"remote_start_readiness")&&!"ready".equals(typedRetainedNative(fields,"remote_start_readiness",now))
            ||!absentTelemetry(fields,"remote_start_reason")
            ||!absentTelemetry(fields,"program_neutral")&&!"on".equals(typedRetainedNative(fields,"program_neutral",now))
            ||!absentTelemetry(fields,"connection")&&"unknown".equals(typedRetainedNative(fields,"connection",now)))
            return AutostartState.NONE;
        return AutostartState.START;
    }
    private static String typedRetainedNative(JSONObject fields,String key,long now){
        JSONObject row=fields.optJSONObject(key);
        if(row==null)return "unknown";
        Object quality=row.opt("quality");
        boolean lastKnown=row.optBoolean("last_known",false);
        if(!(lastKnown?"stale".equals(quality):"valid".equals(quality)||"unverified".equals(quality)))return "unknown";
        long receipt=VehicleSafety.observedMillis(observed(row));
        if(receipt<=0||receipt>now)return "unknown";
        Object measurement=row.opt("vehicle_measured_at");
        if(measurement!=null&&measurement!=JSONObject.NULL){
            long at=VehicleSafety.observedMillis(measured(row));
            if(at<=0||at>receipt)return "unknown";
        }
        return typedValue(key,row.opt("value"));
    }
    static long tecelStopUiProof(JSONObject fields,JSONObject caps,long now){
        AutostartState auto=autostart(fields,caps,now);
        if(auto.phase!=AutostartState.Phase.ON||auto.action()!=AutostartState.STOP)return 0;
        return Math.min(HaVehicleLinkSnapshot.currentField(fields,REMOTE_PHASE,now),
                        HaVehicleLinkSnapshot.currentField(fields,"remote_start_session",now));
    }
    static long tecelStartUiProof(JSONObject fields,JSONObject caps,long now){
        AutostartState auto=autostart(fields,caps,now);
        if(auto.phase!=AutostartState.Phase.OFF||auto.action()!=AutostartState.START||Boolean.TRUE.equals(auto.ignition))return 0;
        long phase=HaVehicleLinkSnapshot.currentField(fields,REMOTE_PHASE,now);
        long session=HaVehicleLinkSnapshot.currentField(fields,"remote_start_session",now);
        long engine=HaVehicleLinkSnapshot.currentField(fields,"engine_running",now);
        long rpm=HaVehicleLinkSnapshot.currentField(fields,"rpm",now);
        String explicit=freshValue(fields,"engine_running",now,false), rev=freshValue(fields,"rpm",now,false);
        // Keep only verifiable non-contradictory stopped-engine data in this
        // narrow display fallback. The full command path evaluates fresh data separately.
        if("on".equals(explicit)||VehicleSafety.rpm(rev)>0)return 0;
        long physical=Math.max("off".equals(explicit)?engine:0,VehicleSafety.rpm(rev)==0?rpm:0);
        return Math.min(physical,Math.min(phase,session));
    }
    static boolean tecelStartUiProjectionMissing(JSONObject fields,long now){
        if(!absentTelemetry(fields,"engine_running")||!absentTelemetry(fields,"rpm"))return false;
        if(!absentTelemetry(fields,"ignition")&&!"off".equals(freshValue(fields,"ignition",now,false)))return false;
        if(fields.has("remote_start")&&!absentTelemetry(fields,"remote_start")
            &&!"off".equals(freshValue(fields,"remote_start",now,false)))return false;
        // An explicitly erased phase pair can hide a contradiction on the
        // source and must never be treated like simple omission.
        if((fields.has(REMOTE_PHASE)||fields.has("remote_start_session"))&&pairedRemotePhase(fields,now)!=AutostartState.Phase.OFF)return false;
        if(!absentTelemetry(fields,"remote_start_readiness")&&!"ready".equals(freshValue(fields,"remote_start_readiness",now,false)))return false;
        if(!absentTelemetry(fields,"remote_start_reason"))return false;
        if(!absentTelemetry(fields,"program_neutral")&&!"on".equals(freshValue(fields,"program_neutral",now,false)))return false;
        // For this exact independent source a normal connection OFF is just
        // a sleeping session; a timestamped unavailability is not that state.
        return absentTelemetry(fields,"connection")||!"unknown".equals(freshValue(fields,"connection",now,false));
    }
    private static boolean absentTelemetry(JSONObject fields,String key){
        if(!fields.has(key))return true;
        JSONObject row=fields.optJSONObject(key);
        return clearedPhaseRow(row)&&!row.has("last_known_value")&&!row.optBoolean("last_known",false);
    }
    static boolean autostartExtend(JSONObject fields,long now){return autostartExtend(fields,null,now);}
    static boolean autostartExtend(JSONObject fields,JSONObject caps,long now){
        boolean typed=reportsAutostartPhase(fields);
        if(typed&&caps==null)return false;
        AutostartState live=autostart(fields,caps,now);
        if(typed&&available(caps,"tecel_session_independent"))
            return live.activeMinuteTimer()
                &&additionalCatalog(caps,"autolaunch_extend",true); // dedicated provider operation only
        String until="remote_start_until",min="remote_start_remaining_minutes";
        int dedicated=AutostartState.exactDeadlineSeconds(VehicleSafety.observedMillis(freshValue(fields,until,now,true)),now);
        if(typed&&(dedicated<=0||live.seconds==null))return false;
        if(dedicated<=0&&live.seconds!=null&&live.seconds<=AutostartState.STARLINE_REUSE_MARGIN_SECONDS)return false;
        long coarseAt=VehicleSafety.observedMillis(evidenceTime(fields.optJSONObject(min)));
        return AutostartState.canExtend(live.connected,Boolean.TRUE.equals(live.active),live.seconds,dedicated>0,live.minutes,
          coarseAt>0&&coarseAt<=now?now-coarseAt:-1);
    }
    static String unit(JSONObject field) {
        Object unit = field == null ? null : field.opt("unit");
        return unit instanceof String ? (String)unit : "";
    }
    static long serviceObservation(JSONObject row,boolean nativeSource,long now){
        if(row==null||Boolean.TRUE.equals(row.opt("last_known"))||!("unverified".equals(row.opt("quality"))||"valid".equals(row.opt("quality"))))return 0;
        long source=VehicleSafety.observedMillis(row.optString("vehicle_measured_at",""));
        long received=VehicleSafety.observedMillis(row.optString("last_updated",""));
        // Native Tecel may provide only the individual odometer's provider packet time.
        // Use it as the observation of that reading, not a physical measurement clock.
        // An explicitly old/malformed measurement can never be promoted by a newer packet.
        if(nativeSource&&row.isNull("vehicle_measured_at"))source=VehicleSafety.observedMillis(sourcePacket(row));
        // Legacy Prizrak does not supply a vehicle measurement time. Its ordinary HA state.last_updated
        // is the observation of this entity, not the current dashboard/network read time.
        if(!nativeSource&&row.isNull("vehicle_measured_at")&&!row.has("source_packet_at"))source=received;
        return source>0&&source<=received&&received<=now&&HaVehicleLink.currentStamp(source,now)?source:0;
    }
    static String observed(JSONObject field) {
        return timestamp(field,"ha_observed_at");
    }
    static String sourcePacket(JSONObject field){return field==null||!field.has("source_packet_at")?"":field.opt("source_packet_at") instanceof String&&!field.optString("source_packet_at").isEmpty()?field.optString("source_packet_at"):"invalid";}
    // A malformed explicit measurement must not acquire the semantics of an omitted legacy clock.
    static String proofMeasured(JSONObject row){
        if(row==null||row.isNull("vehicle_measured_at"))return "";
        String time=measured(row);return time.isEmpty()?"invalid":time;
    }
    static boolean directEvidence(JSONObject row){
        return row!=null&&!row.optBoolean("assumed_state",false)&&!"derived_from_guard".equals(row.optString("state_source"));
    }
    static String measured(JSONObject field){return timestamp(field,"vehicle_measured_at");}
    private static String timestamp(JSONObject field,String key){
        Object t = field == null ? null : field.opt(key);
        if (!(t instanceof String)) return "";
        try { return java.time.OffsetDateTime.parse((String)t).toInstant().toString(); } catch (Exception e) { return ""; }
    }
    // The last-known display channel must never replace state used by commands, history or widgets.
    static String lastKnownValue(String key,JSONObject field){
        if(field==null||(!Arrays.asList(STATE).contains(key)&&!presentationOnly(key))||!"unavailable".equals(field.opt("quality"))||field.opt("value")!=JSONObject.NULL||observed(field).isEmpty())return "unknown";
        if(presentationOnly(key)&&!aggregateClock(field))return "unknown";
        return typedValue(key,field.opt("last_known_value"));
    }
    static JSONObject displayProjection(JSONObject live){
        if(live==null||!"unavailable".equals(live.optString("quality"))||!"unknown".equals(live.optString("state")))return live;
        String known=live.optString("display_state","");if(known.isEmpty()||"unknown".equals(known))return live;
        try{return new JSONObject(live.toString()).put("state",known).put("quality","stale");}catch(Exception invalid){return live;}
    }
    static JSONObject presentation(String key, JSONObject field) throws Exception {
        // Canonical UTC for valid wire dates; explicit malformed stays non-null
        // so physical confirmation cannot mistake it for a missing legacy clock.
        String proof=proofMeasured(field);
        return new JSONObject().put("entity_id", id(key)).put("state", value(key,field)).put("display_state",lastKnownValue(key,field))
                .put("last_updated", observed(field)).put("last_changed", observed(field))
                .put("last_known",field!=null&&Boolean.TRUE.equals(field.opt("last_known"))?Boolean.TRUE:null)
                .put("attributes",new JSONObject().put("unit_of_measurement",unit(field)))
                .put("quality", field == null ? "unknown" : field.optString("quality","unknown"))
                .put("source_packet_at", field==null||!field.has("source_packet_at")?null:field.opt("source_packet_at"))
                .put("state_source",field==null?null:field.opt("state_source")).put("assumed_state",field==null?null:field.opt("assumed_state"))
                .put("vehicle_measured_at",proof.isEmpty()?JSONObject.NULL:proof);
    }
    static boolean extraAction(String key){return ExtraVehicleActions.known(key);}
    static boolean additionalCatalog(JSONObject caps,String key,boolean requireAvailable){
        if(caps==null||!extraAction(key)||!Integer.valueOf(1).equals(caps.opt("additional_action_catalog_version"))||!permitted(caps,"vehicle.read")||!permitted(caps,"command."+key))return false;
        JSONArray rows=caps.optJSONArray("additional_actions");if(rows==null)return false;
        JSONObject found=null;for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null&&key.equals(row.opt("id"))){if(found!=null)return false;found=row;}}
        return found!=null&&found.opt("available") instanceof Boolean&&(!requireAvailable||available(caps,"commands_available")&&Boolean.TRUE.equals(found.opt("available")));
    }
    /** Only explicit parking-search commands on the bound, session-independent Tecel adapter. */
    static boolean haParkingWithoutVehicleSession(JSONObject caps,String key){
        return caps!=null&&("search_on".equals(key)||"search_off".equals(key))
            &&available(caps,"tecel_session_independent")&&available(caps,"vehicle_data_available")
            &&additionalCatalog(caps,key,true);
    }
    static String action(String key) {
        if(extraAction(key))return key;
        switch (key) {
            case "guard_on": case "guard_off": return key;
            case "autolaunch_on": return "start";
            case "autolaunch_off": return "stop";
            default: throw new IllegalArgumentException("Invalid action");
        }
    }
    static boolean permittedCommand(JSONObject caps, String action) {
        return available(caps,"commands_available") && permitted(caps,"command."+action);
    }
    static boolean manualSessionAction(JSONObject caps,String action) {
        if(!available(caps,"tecel_session_closed")||!permittedCommand(caps,action))return false;
        if(!Arrays.asList("guard_on","guard_off","start","stop").contains(action))return false;
        JSONArray allowed=caps.optJSONArray("manual_session_actions");
        if(allowed!=null)for(int i=0;i<allowed.length();i++)if(action.equals(allowed.opt(i)))return true;
        return false;
    }
    static boolean explicitManualAction(JSONObject caps,String action) {
        if(!permittedCommand(caps,action)||!Arrays.asList("guard_on","guard_off","start","stop").contains(action))return false;
        if(!caps.has("manual_command_actions"))return manualSessionAction(caps,action);
        JSONArray allowed=caps.optJSONArray("manual_command_actions");
        if(allowed!=null)for(int i=0;i<allowed.length();i++)if(action.equals(allowed.opt(i)))return true;
        return false;
    }
    static String result(JSONObject response) {
        switch (response.optString("status")) {
            case "sent": return "Вызов HA принят · выполнение не подтверждено";
            case "blocked": return "Команда заблокирована сервером";
            default: return "Результат неизвестен · не повторяйте команду";
        }
    }
    static final class Access {
        final Context context;
        final SharedPreferences prefs;
        final String cipher,iv,selected,vehicleProfile;
        Access(Context c,String requested) {
            context=c.getApplicationContext();prefs=SecureStorage.prefs(context);
            cipher=prefs.getString(SecureStorage.Kind.RAK_PAIR.cipher,"");
            iv=prefs.getString(SecureStorage.Kind.RAK_PAIR.iv,"");
            selected=requested;vehicleProfile=VehicleProfiles.token(prefs);
            if (!current()) throw new IllegalStateException("RAK HA pairing unavailable");
        }
        boolean current() {
            return VehicleProfiles.current(prefs,vehicleProfile) && !DemoSession.enabled(context) && LegalScreen.accepted(prefs) && !OnlineSettings.direct(prefs)
                    && selected!=null && selected.startsWith("rak-v1:") && selected.equals(prefs.getString("cloud_device",""))
                    && !cipher.isEmpty() && !iv.isEmpty()
                    && cipher.equals(prefs.getString(SecureStorage.Kind.RAK_PAIR.cipher,""))
                    && iv.equals(prefs.getString(SecureStorage.Kind.RAK_PAIR.iv,""));
        }
        RakApiIdentity.Profile profile() throws Exception {
            if (!current()) throw new IOException("RAK HA profile changed");
            RakApiIdentity.Profile p=RakApiProfiles.active(context);
            if (p==null || !selected.equals(device(p)) || !current()) throw new IOException("RAK HA identity changed");
            return p;
        }
        RakApiSession connect() throws Exception {return connect(null);}
        RakApiSession connectReadOnly(VehicleReadScope.Read read) throws Exception {
            RakApiSession s=RakApiSession.connectReadOnly(context,profile(),read);
            if (!current()) { s.close(); throw new IOException("RAK HA profile changed"); }
            return s;
        }
        RakApiSession connect(VehicleReadScope.Read read) throws Exception {
            RakApiSession s=RakApiSession.connect(context,profile(),read);
            if (!current()) { s.close(); throw new IOException("RAK HA profile changed"); }
            return s;
        }
    }
}
