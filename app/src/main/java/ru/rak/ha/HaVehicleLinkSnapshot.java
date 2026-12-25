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
    static HaVehicleLink.Snapshot read(JSONObject caps,JSONObject fields,long now){
        if(!nativeSource(caps,fields)||fields==null)return new HaVehicleLink.Snapshot(false,0,0);
        long coreAt=0,latestAt=0;
        for(String key:CORE){
            long at=measuredField(fields,key,now);
            latestAt=Math.max(latestAt,at);
            if(HaVehicleLink.currentStamp(at,now))coreAt=Math.max(coreAt,at);
        }
        // A newly reported door is real data for that door, not a way to
        // change refresh admission (coreAt), infer engine state or grant a command.
        for(String key:DISPLAY_ONLY)latestAt=Math.max(latestAt,measuredField(fields,key,now));
        for(String key:DOORS)latestAt=Math.max(latestAt,measuredField(fields,key,now));
        // A sleeping Tecel session can be closed while its scoped vehicle
        // observations are current. Connection=on is never proof by itself.
        boolean independent=caps!=null&&RakApiVehicle.available(caps,"tecel_session_independent");
        long offlineAt=!independent&&"off".equals(RakApiVehicle.value("connection",fields.optJSONObject("connection")))?
            currentField(fields,"connection",now):0;
        return new HaVehicleLink.Snapshot(true,coreAt,latestAt,offlineAt,tecelExchange(caps,fields,now));
    }
}
