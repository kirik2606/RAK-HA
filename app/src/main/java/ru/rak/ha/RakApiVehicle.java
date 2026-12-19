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
    static final String[] STATE = {"speed","rpm","battery_voltage","fuel_level","fuel_percent","temperature","outside_temperature",
            "engine_temperature","odometer","gsm_level","ignition","engine_running","remote_start","connection","guard","alarm","driver_door",
            "front_pass_door","rear_left_door","rear_right_door","trunk","hood","central_lock","parking_brake",
            "serial_no","last_update","last_device_exchange_time","sim_vendor","sim_balance",
            "driver_seat_heating","front_pass_seat_heating","rear_left_seat_heating","rear_right_seat_heating",
            "front_window_heating","rear_window_heating","mirror_heating","wheel_heating",
            "remote_start_session","remote_start_readiness","remote_start_reason","program_neutral",
            "remote_start_until","remote_start_remaining_seconds","remote_start_remaining_minutes"};
    static final String[] LOCATION = {"latitude","longitude","gps","gnss_speed","altitude","satellites","azimuth"};
    private static final Set<String> BINARY = new HashSet<>(Arrays.asList("ignition","engine_running","remote_start","remote_start_session","program_neutral","connection","guard","alarm",
            "driver_door","front_pass_door","rear_left_door","rear_right_door","trunk","hood","central_lock","parking_brake","gps"));
    private static final Set<String> TEXT = new HashSet<>(Arrays.asList("serial_no","sim_vendor",
            "driver_seat_heating","front_pass_seat_heating","rear_left_seat_heating","rear_right_seat_heating",
            "front_window_heating","rear_window_heating","mirror_heating","wheel_heating",
            "last_update","last_device_exchange_time","remote_start_readiness","remote_start_reason","remote_start_until"));
    static boolean textField(String key){return TEXT.contains(key);}
    static boolean timeField(String key){return "last_update".equals(key)||"last_device_exchange_time".equals(key)||"remote_start_until".equals(key);}
    static boolean knownField(String key){return Arrays.asList(STATE).contains(key)||Arrays.asList(LOCATION).contains(key);}
    static boolean numberField(String key){return knownField(key)&&!BINARY.contains(key)&&!textField(key);}
    private RakApiVehicle() {}
    static String device(RakApiIdentity.Profile p) { return "rak-v1:" + p.clientId; }
    static String id(String field) {
        if (!Arrays.asList(STATE).contains(field) && !Arrays.asList(LOCATION).contains(field))
            throw new IllegalArgumentException("Invalid logical field");
        return (BINARY.contains(field) ? "binary_sensor." : "sensor.") + "rak_v1_" + field;
    }
    static String field(String id) {
        for (String key : STATE) if (id(key).equals(id)) return key;
        for (String key : LOCATION) if (id(key).equals(id)) return key;
        throw new IllegalArgumentException("Not a RAK v1 field");
    }
    static boolean permitted(JSONObject caps, String permission) {
        JSONArray values = caps.optJSONArray("permissions");
        if (values != null) for (int i=0;i<values.length();i++) if (permission.equals(values.opt(i))) return true;
        return false;
    }
    static boolean available(JSONObject caps, String key) { return Boolean.TRUE.equals(caps.opt(key)); }
    static JSONObject fields(JSONObject response) throws Exception { return response.getJSONObject("fields"); }
    static String value(String key, JSONObject field) {
        if (field == null || !("valid".equals(field.opt("quality")) || "unverified".equals(field.opt("quality")))) return "unknown";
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
    static int autostartAction(JSONObject fields,JSONObject caps,long now){
        return autostart(fields,now).action(available(caps,"tecel_session_independent")&&explicitManualAction(caps,"start"));
    }
    static Integer quantity(JSONObject fields,String key,String expectedUnit,long now,boolean receipt,int max){
        JSONObject field=fields.optJSONObject(key);
        if(!expectedUnit.equals(unit(field)))return null;
        try{int n=Integer.parseInt(freshValue(fields,key,now,receipt));return n>0&&n<=max?n:null;}
        catch(NumberFormatException invalid){return null;}
    }
    static AutostartState autostart(JSONObject fields,long now){
        String remote=remoteSessionField(fields), read="remote_start_readiness";
        Boolean active=AutostartState.flag(freshValue(fields,remote,now,false));
        Boolean ignition=AutostartState.flag(freshValue(fields,"ignition",now,false));
        Boolean neutral=AutostartState.flag(freshValue(fields,"program_neutral",now,false));
        Boolean running=AutostartState.flag(freshValue(fields,"engine_running",now,false));
        JSONObject sensor=fields.optJSONObject("rpm"), engine=fields.optJSONObject("engine_running");
        long rpmAt=VehicleSafety.observedMillis(evidenceTime(sensor)),engineAt=VehicleSafety.observedMillis(evidenceTime(engine));
        String rpm=freshValue(fields,"rpm",now,false);
        running=AutostartState.physical(running,engineAt,rpm,rpmAt);
        boolean online="on".equals(value("connection",fields.optJSONObject("connection")));
        Integer seconds=null,minutes=null;
        if(Boolean.TRUE.equals(active)&&online){
            int amount=AutostartState.exactDeadlineSeconds(VehicleSafety.observedMillis(freshValue(fields,"remote_start_until",now,true)),now);
            if(amount>=0)seconds=amount;
            if(seconds==null){
                String key="remote_start_remaining_seconds";
                Integer n=quantity(fields,key,"s",now,true,86400);
                long at=VehicleSafety.observedMillis(observed(fields.optJSONObject(key)));
                if(n!=null&&at>0){int left=n-(int)(Math.max(0,now-at)/1000);if(left>0)seconds=left;}
            }
            if(seconds==null)minutes=quantity(fields,"remote_start_remaining_minutes","min",now,false,1440);
        }
        return new AutostartState(ignition,running,active,neutral,AutostartState.phase(active,false),
          AutostartState.readiness(freshValue(fields,read,now,false),fields.has(read)),online,fields.has(remote),seconds,minutes);
    }
    static boolean autostartExtend(JSONObject fields,long now){
        AutostartState live=autostart(fields,now);
        String until="remote_start_until",min="remote_start_remaining_minutes";
        int dedicated=AutostartState.exactDeadlineSeconds(VehicleSafety.observedMillis(freshValue(fields,until,now,true)),now);
        if(dedicated<=0&&live.seconds!=null&&live.seconds<=AutostartState.STARLINE_REUSE_MARGIN_SECONDS)return false;
        long coarseAt=VehicleSafety.observedMillis(evidenceTime(fields.optJSONObject(min)));
        return AutostartState.canExtend(live.connected,Boolean.TRUE.equals(live.active),live.seconds,dedicated>0,live.minutes,
          coarseAt>0&&coarseAt<=now?now-coarseAt:-1);
    }
    static String unit(JSONObject field) {
        Object unit = field == null ? null : field.opt("unit");
        return unit instanceof String ? (String)unit : "";
    }
    static String observed(JSONObject field) {
        return timestamp(field,"ha_observed_at");
    }
    static String measured(JSONObject field){return timestamp(field,"vehicle_measured_at");}
    private static String timestamp(JSONObject field,String key){
        Object t = field == null ? null : field.opt(key);
        if (!(t instanceof String)) return "";
        try { return java.time.OffsetDateTime.parse((String)t).toInstant().toString(); } catch (Exception e) { return ""; }
    }
    // The last-known display channel must never replace state used by commands, history or widgets.
    static String lastKnownValue(String key,JSONObject field){
        if(field==null||!Arrays.asList(STATE).contains(key)||!"unavailable".equals(field.opt("quality"))||field.opt("value")!=JSONObject.NULL||observed(field).isEmpty())return "unknown";
        return typedValue(key,field.opt("last_known_value"));
    }
    static JSONObject displayProjection(JSONObject live){
        if(live==null||!"unavailable".equals(live.optString("quality"))||!"unknown".equals(live.optString("state")))return live;
        String known=live.optString("display_state","");if(known.isEmpty()||"unknown".equals(known))return live;
        try{return new JSONObject(live.toString()).put("state",known).put("quality","stale");}catch(Exception invalid){return live;}
    }
    static JSONObject presentation(String key, JSONObject field) throws Exception {
        return new JSONObject().put("entity_id", id(key)).put("state", value(key,field)).put("display_state",lastKnownValue(key,field))
                .put("last_updated", observed(field)).put("last_changed", observed(field))
                .put("attributes",new JSONObject().put("unit_of_measurement",unit(field)))
                .put("quality", field == null ? "unknown" : field.optString("quality","unknown"))
                .put("vehicle_measured_at", measured(field).isEmpty()?JSONObject.NULL:measured(field));
    }
    static boolean extraAction(String key){return ExtraVehicleActions.known(key);}
    static boolean additionalCatalog(JSONObject caps,String key,boolean requireAvailable){
        if(caps==null||!extraAction(key)||!Integer.valueOf(1).equals(caps.opt("additional_action_catalog_version"))||!permitted(caps,"vehicle.read")||!permitted(caps,"command."+key))return false;
        JSONArray rows=caps.optJSONArray("additional_actions");if(rows==null)return false;
        JSONObject found=null;for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null&&key.equals(row.opt("id"))){if(found!=null)return false;found=row;}}
        return found!=null&&found.opt("available") instanceof Boolean&&(!requireAvailable||available(caps,"commands_available")&&Boolean.TRUE.equals(found.opt("available")));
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
        RakApiSession connect() throws Exception {
            RakApiSession s=RakApiSession.connect(context,profile());
            if (!current()) { s.close(); throw new IOException("RAK HA profile changed"); }
            return s;
        }
    }
}
