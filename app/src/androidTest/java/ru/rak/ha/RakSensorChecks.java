package ru.rak.ha;

import org.json.JSONObject;
import java.util.HashSet;
import java.util.Arrays;

/** Pure typed projection using synthetic values only; no server or vehicle. */
final class RakSensorChecks {
    static void require(boolean value){if(!value)throw new AssertionError("Sensor projection");}
    static JSONObject field(Object value,String quality,Object unit)throws Exception{
        return new JSONObject().put("value",value).put("quality",quality).put("unit",unit)
            .put("ha_observed_at","2026-01-01T10:00:00Z").put("vehicle_measured_at",JSONObject.NULL);
    }
    static void server(android.content.Context c,String expectedServer)throws Exception{
        try(RakApiSession s=RakApiSession.connect(c,RakApiProfiles.active(c))){
            require("2.0.9".equals(expectedServer)||"2.0.10".equals(expectedServer)||"2.0.11".equals(expectedServer)||"2.0.12".equals(expectedServer)||"2.0.13".equals(expectedServer)||"2.0.14".equals(expectedServer)||"2.0.15".equals(expectedServer)||"2.0.16".equals(expectedServer)||"2.0.17".equals(expectedServer)||"26.12.25.1".equals(expectedServer)||"26.12.30.1".equals(expectedServer)||"2.0.8".equals(expectedServer)||"2.0.7".equals(expectedServer)||"2.0.6".equals(expectedServer)||"2.0.6rc1".equals(expectedServer)||"2.0.5".equals(expectedServer)||"2.0.4".equals(expectedServer)||"2.0.4rc5".equals(expectedServer)||"2.0.4rc6".equals(expectedServer)||"2.0.4rc7".equals(expectedServer));
            boolean extended=RakSensorCatalog.enabled(s.capabilities());
            require(extended);
            JSONObject payload=extended?s.stateExtended():s.state();
            if(extended){
                require(payload.getInt("sensor_catalog_version")==1&&payload.getJSONArray("sensors").length()==0);
                require(RakSensorCatalog.parse(payload).isEmpty());
            }
            JSONObject state=payload.getJSONObject("fields"),location=s.location().getJSONObject("fields");
            require(state.length()==34&&location.length()==7);
            require("0.0".equals(RakApiVehicle.value("speed",state.getJSONObject("speed")))||Double.parseDouble(RakApiVehicle.value("speed",state.getJSONObject("speed")))==0);
            {
                require("SYNTHETIC-synthetic-a".equals(RakApiVehicle.value("serial_no",state.getJSONObject("serial_no"))));
                require("On".equals(RakApiVehicle.value("driver_seat_heating",state.getJSONObject("driver_seat_heating"))));
                require("Off".equals(RakApiVehicle.value("mirror_heating",state.getJSONObject("mirror_heating"))));
                require("2026-01-01T07:00:00Z".equals(RakApiVehicle.value("last_update",state.getJSONObject("last_update"))));
                require(Double.parseDouble(RakApiVehicle.value("outside_temperature",state.getJSONObject("outside_temperature")))==-8);
                require(Double.parseDouble(RakApiVehicle.value("sim_balance",state.getJSONObject("sim_balance")))==-12.5);
                require(RakApiVehicle.unit(state.getJSONObject("sim_balance")).isEmpty());
                require(Double.parseDouble(RakApiVehicle.value("latitude",location.getJSONObject("latitude")))==52);
                require("unknown".equals(RakApiVehicle.value("fuel_level",state.getJSONObject("fuel_level"))));
                require("unknown".equals(RakApiVehicle.value("hood",state.getJSONObject("hood"))));
            }
            JSONObject snapshot=s.subscribe("state");require(snapshot.getJSONObject("fields").length()==state.length());
            s.events();s.unsubscribe();
            java.time.Instant end=java.time.Instant.now();
            for(String key:new String[]{"serial_no","sim_balance","driver_seat_heating","last_update"}){
                JSONObject reply=s.history(key,end.minusSeconds(300),end);require(key.equals(reply.optString("field"))&&reply.has("points"));
            }
            s.finish();
        }
    }
    static JSONObject catalogRow(String key,String kind,Object value,Object unit)throws Exception{
        return field(value,"unverified",unit).put("id",key).put("name","Synthetic "+key).put("kind",kind).put("category","other");
    }
    static void catalogChecks()throws Exception{
        require(TecelModel.manualCapability(new org.json.JSONArray().put("GuardOn"),"GuardOn"));
        require(!TecelModel.manualCapability(new org.json.JSONArray().put("GuardOn"),"GuardOff"));
        require(!TecelModel.manualCapability(new JSONObject().put("GuardOn",false),"GuardOn"));
        require(!TecelModel.manualCapability(new JSONObject().put("GuardOn",new JSONObject().put("allowed",true).put("enabled",false)),"GuardOn"));
        require(!TecelModel.manualCapability(null,"GuardOn")&&!TecelModel.manualCapability(new JSONObject(),"Other"));
        require(TecelModel.manualCapability(new JSONObject(),"GuardOn"));
        JSONObject manualCaps=new JSONObject().put("commands_available",true).put("tecel_session_closed",true).put("permissions",new org.json.JSONArray().put("command.guard_on")).put("manual_session_actions",new org.json.JSONArray().put("guard_on").put("guard_off"));
        require(RakApiVehicle.manualSessionAction(manualCaps,"guard_on"));
        require(!RakApiVehicle.manualSessionAction(manualCaps,"guard_off"));
        require(!RakApiVehicle.manualSessionAction(manualCaps.put("tecel_session_closed",false),"guard_on"));
        require(!RakApiVehicle.manualSessionAction(new JSONObject(),"guard_on"));
        manualCaps.put("manual_command_actions",new org.json.JSONArray().put("guard_on").put("guard_off"));
        require(RakApiVehicle.explicitManualAction(manualCaps,"guard_on"));
        require(!RakApiVehicle.explicitManualAction(manualCaps,"guard_off"));
        manualCaps.put("manual_command_actions",new org.json.JSONArray());
        require(!RakApiVehicle.explicitManualAction(manualCaps,"guard_on"));
        org.json.JSONArray rows=new org.json.JSONArray();
        rows.put(catalogRow("future_metric","number",42,"%").put("vehicle_measured_at","2026-01-01T10:00:00+02:00"));
        rows.put(catalogRow("fault_code","text","0001",JSONObject.NULL));
        rows.put(catalogRow("stale_metric","number",99,JSONObject.NULL).put("quality","unavailable"));
        rows.put(catalogRow("speed","number",50,JSONObject.NULL));
        rows.put(catalogRow("bad/key","text","bad",JSONObject.NULL));
        rows.put(catalogRow("duplicate","number",1,JSONObject.NULL));
        rows.put(catalogRow("duplicate","number",2,JSONObject.NULL));
        JSONObject response=new JSONObject().put("sensor_catalog_version",1).put("sensors",rows);
        java.util.ArrayList<RakSensorCatalog.Sensor> result=RakSensorCatalog.parse(response);
        require(result.size()==3);
        require(result.get(0).id.equals("sensor.rak_extra_future_metric")&&result.get(0).value.equals("42")&&result.get(0).unit.equals("%"));
        require(result.get(1).value.equals("0001")&&result.get(1).kind.equals("text"));
        require(result.get(2).value.equals("unknown"));
        JSONObject staleRow=catalogRow("stale_extra","number",JSONObject.NULL,JSONObject.NULL).put("quality","unavailable").put("last_known_value",12);
        RakSensorCatalog.Sensor stale=RakSensorCatalog.parse(new JSONObject().put("sensor_catalog_version",1).put("sensors",new org.json.JSONArray().put(staleRow))).get(0);
        require(stale.value.equals("12")&&stale.quality.equals("stale"));
        JSONObject staleFixed=field(JSONObject.NULL,"unavailable","V").put("last_known_value",12);
        JSONObject live=RakApiVehicle.presentation("battery_voltage",staleFixed);
        require("unknown".equals(live.optString("state"))&&"12".equals(RakApiVehicle.displayProjection(live).optString("state")));
        require("unknown".equals(RakApiVehicle.value("battery_voltage",staleFixed)));
        require("unknown".equals(RakApiVehicle.lastKnownValue("battery_voltage",staleFixed.put("ha_observed_at",JSONObject.NULL))));
        require(result.get(0).observed.equals("2026-01-01T10:00:00Z")&&result.get(0).measured.equals("2026-01-01T08:00:00Z"));
        require(result.get(1).presentation().isNull("vehicle_measured_at"));
        require(!RakApiVehicle.knownField("future_metric")&&RakSensorCatalog.extra(result.get(0).id));
        require(RakSensorCatalog.parse(new JSONObject()).isEmpty());
        require(!RakSensorCatalog.enabled(new JSONObject())&&RakSensorCatalog.enabled(response));
    }
    static TecelTelemetry.Definition definition(String key){
        for(TecelTelemetry.Definition d:TecelTelemetry.DEFINITIONS)if(d.key.equals(key))return d;
        throw new AssertionError("Missing definition");
    }
    static void tecelChecks()throws Exception{
        require(TecelModel.commandRejected(new JSONObject().put("result",false)));
        require(TecelModel.commandRejected(new JSONObject().put("result",new JSONObject().put("success",false))));
        require(TecelModel.commandRejected(new JSONObject().put("result",new JSONObject().put("error","rejected"))));
        require(TecelModel.commandRejected(new JSONObject().put("error","rejected")));
        require(!TecelModel.commandRejected(new JSONObject().put("result",true)));
        require(!TecelModel.commandRejected(new JSONObject().put("result",new JSONObject().put("success",true))));
        JSONObject state=new JSONObject().put("geo",new JSONObject().put("lat",52).put("lon",3))
                .put("gsm_level",4).put("rpm",800).put("autolaunch_fault_code","0001")
                .put("is_dual_sim",true).put("sim_2_is_plugged",true)
                .put("balance_sim2",new JSONObject().put("value",-12.5)).put("gsm_level_sim2",7)
                .put("ev_battery_level_percent",84).put("motohour","8");
        JSONObject patch=new JSONObject().put("geo",new JSONObject().put("lat",53));
        require(TecelModel.touched(patch,"geo.lat")&&!TecelModel.touched(patch,"geo.lon")&&!TecelModel.touched(patch,"rpm"));
        TecelModel.merge(state,patch);
        require("53".equals(TecelModel.sensorValue(state,"latitude","geo.lat"))&&"3".equals(TecelModel.sensorValue(state,"longitude","geo.lon")));
        require("40".equals(TecelModel.sensorValue(state,"gsm_level","gsm_level")));
        require("800".equals(TecelModel.sensorValue(state,"rpm","rpm")));
        require("unknown".equals(TecelModel.sensorValue(new JSONObject().put("rpm",-1),"rpm","rpm")));
        require("unknown".equals(TecelModel.sensorValue(new JSONObject().put("gsm_level",11),"gsm_level","gsm_level")));
        require("unknown".equals(TecelModel.sensorValue(new JSONObject().put("rpm",false),"rpm","rpm")));
        require(TecelTelemetry.DEFINITIONS.length==55);
        require("0001".equals(definition("autolaunch_fault").value(state)));
        require("84".equals(definition("ev_battery_level").value(state))&&"%".equals(definition("ev_battery_level").unit));
        require("unknown".equals(definition("motor_hours_raw").value(state)));
        require(definition("sim2_balance").allowed(state)&&"-12.5".equals(definition("sim2_balance").value(state)));
        require("7".equals(definition("sim2_signal_level").value(state))&&definition("sim2_signal_level").unit.isEmpty());
        require(!TecelModel.secondSimPresent(new JSONObject().put("is_dual_sim","true").put("sim_2_is_plugged",true)));
        state.put("sim_2_is_plugged",false);TecelTelemetry.clearAbsentSim2(state);
        require(!definition("sim2_balance").allowed(state)&&!state.has("balance_sim2")&&!state.has("gsm_level_sim2"));
        state.put("sim_2_is_plugged",true);
        require("unknown".equals(definition("sim2_balance").value(state)));
        JSONObject clear=new JSONObject().put("geo",JSONObject.NULL);
        require(TecelModel.touched(clear,"geo.lon"));TecelModel.merge(state,clear);
        require("unknown".equals(TecelModel.sensorValue(state,"longitude","geo.lon")));
    }
    static void run()throws Exception{
        catalogChecks();tecelChecks();
        require(CloudScreen.doorStatusSummary(java.util.Collections.emptyList(),6,false).equals("Всё закрыто"));
        require(CloudScreen.doorStatusSummary(java.util.Collections.emptyList(),2,false).isEmpty());
        require(CloudScreen.doorStatusSummary(java.util.Collections.emptyList(),0,false).isEmpty());
        require(CloudScreen.doorStatusSummary(java.util.Arrays.asList("капот","багажник"),2,false).equals("Открыто: капот, багажник"));
        require(CloudScreen.doorStatusSummary(java.util.Arrays.asList("капот"),1,true).equals("Открыто: капот"));
        require(CloudScreen.doorStatusSummary(java.util.Collections.emptyList(),6,true).isEmpty());
        HashSet<String> hidden=new HashSet<>(),shown=new HashSet<>();
        for(String id:new String[]{"sensor.rak_v1_battery_voltage","sensor.starline_12_latitude","sensor.tecel_12_longitude","binary_sensor.rak_v1_gps","binary_sensor.pandora_12_guard","sensor.rak_custom_test"})
            require(SensorVisibility.visible(id,hidden,shown));
        for(String id:new String[]{"sensor.rak_v1_satellites","sensor.rak_v1_sim_balance","sensor.rak_v1_driver_seat_heating","sensor.rak_extra_tecel_12_future_speed","sensor.rak_extra_new_metric","sensor.rak_v1_serial_no"})
            require(!SensorVisibility.visible(id,hidden,shown));
        SensorVisibility.choose("sensor.rak_extra_new_metric",true,hidden,shown);
        require(SensorVisibility.visible("sensor.rak_extra_new_metric",hidden,shown));
        require(!SensorVisibility.visible("sensor.rak_extra_next_metric",hidden,shown));
        SensorVisibility.choose("sensor.rak_v1_battery_voltage",false,hidden,shown);
        require(!SensorVisibility.visible("sensor.rak_v1_battery_voltage",hidden,shown));
        SensorVisibility.choose("sensor.rak_v1_battery_voltage",true,hidden,shown);
        require(SensorVisibility.visible("sensor.rak_v1_battery_voltage",hidden,shown));
        require(SensorVisibility.visible("sensor.rak_v1_latitude",hidden,shown));
        require(!StartupCover.canClose(1199,true,true,true));
        require(StartupCover.canClose(1200,true,true,true));
        require(!StartupCover.canClose(1200,false,true,true));
        require(!StartupCover.canClose(1200,true,false,true));
        require(StartupCover.canClose(120,true,true,false));
        require(!StartupCover.canClose(5999,false,false,true));
        require(StartupCover.canClose(6000,false,false,true));
        require(RakApiVehicle.STATE.length==45&&RakApiVehicle.LOCATION.length==7);
        HashSet<String> fields=new HashSet<>(Arrays.asList(RakApiVehicle.STATE));fields.addAll(Arrays.asList(RakApiVehicle.LOCATION));require(fields.size()==52);
        require(fields.contains("fuel_percent")&&fields.contains("remote_start"));
        require(fields.containsAll(Arrays.asList("remote_start_session","remote_start_phase","program_neutral","remote_start_until",
                "remote_start_remaining_seconds","remote_start_remaining_minutes","remote_start_readiness","remote_start_reason")));
        for(String key:fields){
            require(RakApiVehicle.field(RakApiVehicle.id(key)).equals(key));
            Object sample=RakApiVehicle.textField(key)?(RakApiVehicle.timeField(key)?"2026-01-01T10:00:00+00:00":"0001"):RakApiVehicle.numberField(key)?(Object)0:(Object)false;
            String expected=RakApiVehicle.timeField(key)?"2026-01-01T10:00:00Z":RakApiVehicle.textField(key)?"0001":RakApiVehicle.numberField(key)?"0":"off";
            for(String quality:new String[]{"valid","unverified"})require(expected.equals(RakApiVehicle.value(key,field(sample,quality,JSONObject.NULL))));
            for(String quality:new String[]{"unknown","unavailable","invalid"})require("unknown".equals(RakApiVehicle.value(key,field(sample,quality,JSONObject.NULL))));
            require("unknown".equals(RakApiVehicle.value(key,null)));
            require("unknown".equals(RakApiVehicle.value(key,field(JSONObject.NULL,"valid",JSONObject.NULL))));
        }
        JSONObject caps=new JSONObject().put("tecel_session_independent",true);
        JSONObject oldRpm=field(0,"unverified","RPM");
        JSONObject started=field(true,"unverified",JSONObject.NULL).put("ha_observed_at","2026-01-01T10:00:15Z");
        JSONObject partial=new JSONObject().put("rpm",oldRpm).put("engine_running",started);
        require("engine_running".equals(RakApiVehicle.engineField(caps,partial)));
        require("1".equals(RakApiVehicle.commandValue("engine_running",started)));
        require("0".equals(RakApiVehicle.value("rpm",oldRpm)));
        require("rpm".equals(RakApiVehicle.engineField(caps,new JSONObject().put("rpm",oldRpm))));
        JSONObject sameTimeRpm=field(850,"unverified","RPM").put("ha_observed_at","2026-01-01T10:00:15Z");
        JSONObject ambiguous=field(JSONObject.NULL,"unknown",JSONObject.NULL).put("ha_observed_at","2026-01-01T10:00:15Z");
        require("rpm".equals(RakApiVehicle.engineField(caps,new JSONObject().put("rpm",sameTimeRpm).put("engine_running",ambiguous))));
        require("-8".equals(RakApiVehicle.value("outside_temperature",field(-8,"unverified","°C"))));
        require("Off".equals(RakApiVehicle.value("driver_seat_heating",field("Off","unverified",JSONObject.NULL))));
        require("unknown".equals(RakApiVehicle.value("driver_seat_heating",field(false,"valid",JSONObject.NULL))));
        require("unknown".equals(RakApiVehicle.value("last_update",field("not a time","valid",JSONObject.NULL))));
        require("-12.5".equals(RakApiVehicle.value("sim_balance",field(-12.5,"unverified",JSONObject.NULL))));
        require(RakApiVehicle.unit(field(-12.5,"unverified",JSONObject.NULL)).isEmpty());
        require(new HistoryLogic.Point(1,"0001","",false,true).number()==null);
        require(new HistoryLogic.Point(1,"0","").number().signum()==0);
    }
}
