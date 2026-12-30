package ru.rak.ha;

import org.json.JSONObject;

/** Extract only provider-scoped HA evidence already on the dashboard wire. */
final class HaVehicleLinkSnapshot {
    private static final String[] CORE={"ignition","engine_running","rpm","speed","battery_voltage"};
    private static final String[] DISPLAY_ONLY={"fuel_percent","fuel_level","remote_start","remote_start_session","remote_start_phase","remote_start_remaining_seconds","remote_start_remaining_minutes","remote_start_until","temperature","outside_temperature","engine_temperature","odometer","guard","alarm","central_lock","parking_brake"};
    private static final String[] DOORS={"driver_door","front_pass_door","rear_left_door","rear_right_door","hood","trunk"};
    private static final String[] NATIVE_ROWS={"engine_running","fuel_percent","remote_start_session","remote_start_phase"};

    private HaVehicleLinkSnapshot(){}

    static boolean nativeSource(JSONObject caps,JSONObject fields){
        // These capabilities/row memberships are emitted by the supported
        // gateways only for registered, exactly bound RAK Car sources.
        if(caps!=null&&RakApiVehicle.available(caps,"tecel_session_independent"))return true;
        if(fields==null)return false;
        for(String key:NATIVE_ROWS)if(fields.optJSONObject(key)!=null)return true;
        // Provider measurement time is emitted only for RAK Car. Old gateway
        // sources may still label HA's last_updated as ha_observed_at; it is
        // insufficient to qualify that source on its own.
        for(String key:CORE){
            JSONObject row=fields.optJSONObject(key);
            long receipt=VehicleSafety.observedMillis(RakApiVehicle.observed(row));
            long measured=VehicleSafety.observedMillis(RakApiVehicle.measured(row));
            if(measured>0&&receipt>=measured&&!"unknown".equals(RakApiVehicle.value(key,row)))return true;
        }
        return false;
    }

    static long currentField(JSONObject fields,String key,long now){
        long at=observedField(fields,key,now);
        return HaVehicleLink.currentStamp(at,now)?at:0;
    }

    /** Preserve the original timestamp for display, even when it is old. */
    private static long observedField(JSONObject fields,String key,long now){
        JSONObject row=fields==null?null:fields.optJSONObject(key);
        if(row==null||row.optBoolean("last_known",false))return 0;
        String value=RakApiVehicle.value(key,row);
        if("unknown".equals(value))return 0;
        if("fuel_percent".equals(key)){try{double pct=Double.parseDouble(value);if(!Double.isFinite(pct)||pct<0||pct>100)return 0;}catch(NumberFormatException e){return 0;}}
        if("remote_start_phase".equals(key)&&!java.util.Arrays.asList("on","off","starting").contains(value))return 0;
        if(!RakApiVehicle.directEvidence(row))return 0;
        if(("rpm".equals(key)||"speed".equals(key)||"battery_voltage".equals(key))&&VehicleSafety.rpm(value)<0)return 0;
        long receipt=VehicleSafety.observedMillis(RakApiVehicle.observed(row));
        if(receipt<=0||receipt>now)return 0;
        Object in=row.opt("vehicle_measured_at");
        if(in==null||in==JSONObject.NULL)return receipt;
        if(!(in instanceof String))return 0;
        long measured=VehicleSafety.observedMillis(RakApiVehicle.measured(row));
        return measured>0&&measured<=receipt?measured:0;
    }

    private static long measuredField(JSONObject fields,String key,long now){
        JSONObject row=fields.optJSONObject(key);
        return row!=null&&!row.isNull("vehicle_measured_at")?observedField(fields,key,now):0;
    }
    /** Tecel's scoped exchange clock establishes contact, not a sensor measurement.
     * Gate on the exact native provider capability; HA receipt only bounds the value.
     */
    private static long tecelExchange(JSONObject caps,JSONObject fields,long now){
        if(caps==null||!RakApiVehicle.available(caps,"tecel_session_independent"))return 0;
        JSONObject row=fields.optJSONObject("last_device_exchange_time");
        if(row==null||row.optBoolean("last_known",false)||!RakApiVehicle.directEvidence(row))return 0;
        long at=VehicleSafety.observedMillis(RakApiVehicle.value("last_device_exchange_time",row));
        long received=VehicleSafety.observedMillis(RakApiVehicle.observed(row));
        return at>0&&at<=received&&received<=now?at:0;
    }
    /** New optional native provider report. Never reinterpret legacy HA connection state. */
    private static long reportAt(JSONObject caps,JSONObject fields,long now,boolean online){
        if(fields==null||caps!=null&&RakApiVehicle.available(caps,"tecel_session_independent"))return 0;
        JSONObject row=fields.optJSONObject("connection");
        if(row==null||row.optBoolean("last_known",false)||!RakApiVehicle.directEvidence(row))return 0;
        JSONObject report=row.optJSONObject("vehicle_presence");
        if(report==null||!(report.opt("online") instanceof Boolean)||!Boolean.valueOf(online).equals(report.opt("online"))||
            !java.util.Arrays.asList("pandora_status","starline_status","zont_status").contains(report.optString("basis"))||
            !(online?"on":"off").equals(RakApiVehicle.value("connection",row)))return 0;
        Object stamp=report.opt("observed_at");
        long at=stamp instanceof String?VehicleSafety.observedMillis((String)stamp):0;
        long receipt=VehicleSafety.observedMillis(RakApiVehicle.observed(row));
        if("pandora_status".equals(report.optString("basis"))){
            if(at!=VehicleSafety.observedMillis(RakApiVehicle.measured(row)))return 0;
        }else if(at!=receipt)return 0;
        if("starline_status".equals(report.optString("basis"))&&!report.has("activity_at"))return 0;
        if(report.has("activity_at")){
            Object a=report.opt("activity_at");long activity=a instanceof String?VehicleSafety.observedMillis((String)a):0;
            if(activity<=0||activity>at)return 0;
        }
        return at>0&&at<=receipt&&receipt<=now?at:0;
    }
    static HaVehicleLink.Snapshot read(JSONObject caps,JSONObject fields,long now){
        long offlineAt=reportAt(caps,fields,now,false),onlineAt=reportAt(caps,fields,now,true);
        if(fields==null||!nativeSource(caps,fields)&&offlineAt==0&&onlineAt==0)return new HaVehicleLink.Snapshot(false,0,0);
        long coreAt=0,latestAt=0;
        for(String key:CORE){
            long at=measuredField(fields,key,now);
            latestAt=Math.max(latestAt,at);
            if(HaVehicleLink.currentStamp(at,now))coreAt=Math.max(coreAt,at);
        }
        for(String key:DISPLAY_ONLY)latestAt=Math.max(latestAt,measuredField(fields,key,now));
        for(String key:DOORS)latestAt=Math.max(latestAt,measuredField(fields,key,now));
        JSONObject row=fields.optJSONObject("connection"),report=row==null?null:row.optJSONObject("vehicle_presence");
        long activity=report!=null&&"starline_status".equals(report.optString("basis"))?VehicleSafety.observedMillis(report.optString("activity_at")):0;
        return new HaVehicleLink.Snapshot(true,coreAt,latestAt,offlineAt,tecelExchange(caps,fields,now),onlineAt,offlineAt>0?activity:0,onlineAt>0?activity:0);
    }
    static HaVehicleLink.View presence(JSONObject fields,JSONObject caps,long now){
        HaVehicleLink.Snapshot sample=read(caps,fields,now);
        return HaVehicleLink.presenceView(Math.max(sample.latestAt,sample.exchangeAt),sample.offlineAt,sample.onlineAt,sample.onlineActivity,now,AutostartState.SAMPLE_MS);
    }

}
