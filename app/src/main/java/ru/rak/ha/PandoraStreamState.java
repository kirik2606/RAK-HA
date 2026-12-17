package ru.rak.ha;
import org.json.*;
import java.util.*;

/** Merge only known fields from the authenticated alarm; timestamps are per field. */
final class PandoraStreamState {
 private final JSONObject device,values=new JSONObject(),ages=new JSONObject(),times=new JSONObject();
 private final String id;
 private static final String[] FIELDS={"bit_state_1","engine_rpm","speed","voltage","cabin_temp","out_temp","engine_temp","mileage","fuel","x","y"};
 PandoraStreamState(JSONObject raw)throws JSONException{device=new JSONObject(raw.toString());id=DirectCloudModel.id(raw.opt("id"));}
 static String rawField(String key){
  switch(key){case "guard":case "central_lock":case "engine_running":case "remote_start":case "ignition":case "ignition_switch":case "alarm":case "driver_door":case "front_pass_door":case "rear_left_door":case "rear_right_door":case "hood":case "trunk":return "bit_state_1";
   case "rpm":return "engine_rpm";case "battery_voltage":return "voltage";case "temperature":return "cabin_temp";case "outside_temperature":return "out_temp";case "engine_temperature":return "engine_temp";case "odometer":return "mileage";case "fuel_level":return "fuel";case "latitude":return "x";case "longitude":return "y";default:return key;}
 }
 void seed(JSONObject stats,JSONObject time)throws JSONException{
  if(time!=null){for(String k:new String[]{"online","command"})if(time.has(k)&&DirectCloudModel.epochMillis(time.opt(k))>=DirectCloudModel.epochMillis(times.opt(k)))times.put(k,time.opt(k));}
  if(stats==null)return;JSONObject flat=DirectCloudModel.pandoraStats(stats);merge(flat,false);
 }
 private void merge(JSONObject patch,boolean ws)throws JSONException{
  long stamp=DirectCloudModel.epochMillis(patch.opt("state_utc")),previous=ages.optLong("bit_state_1");
  String connection=ws?"online_mode":"online";
  Boolean online=DirectCloudModel.bitBoolean(patch.opt(connection));
  // Connectivity is not physical telemetry. Never infer offline from missing keys.
  long link=DirectCloudModel.epochMillis(patch.opt("online_utc"));long oldLink=DirectCloudModel.epochMillis(times.opt("online"));
  if(online!=null&&(!ws||link==0||link>=oldLink))values.put("online",online);
  if(link>0&&link>=oldLink)times.put("online",link/1000);
  long command=DirectCloudModel.epochMillis(patch.opt("command_utc"));if(command>0&&command>=DirectCloudModel.epochMillis(times.opt("command")))times.put("command",command/1000);
  if(stamp>System.currentTimeMillis()+30000)return;
  for(String key:FIELDS)if(patch.has(key)){
   long prior=ages.optLong(key,0);
   if((stamp>0&&stamp>=prior)||(!values.has(key)&&stamp==0)){
    values.put(key,patch.opt(key));ages.put(key,stamp);
   }
  }
  // The aggregate state timestamp reflects the safety bitfield, not a GPS or temperature delta.
  if(ages.optLong("bit_state_1")>0)values.put("state_utc",ages.optLong("bit_state_1")/1000);
 }
 boolean accept(String message)throws JSONException{
  if(message==null||message.length()>262144)return false;
  JSONObject frame=new JSONObject(message);String type=frame.optString("type");JSONObject data=frame.optJSONObject("data");if(data==null||!id.equals(DirectCloudModel.id(data.has("dev_id")?data.opt("dev_id"):data.opt("id"))))return false;
  if(!"state".equals(type)&&!"initial-state".equals(type)&&!"point".equals(type))return false;
  if("point".equals(type)){
   // A tracking point does not refresh the guard/engine observation.
   JSONObject point=new JSONObject();long stamp=DirectCloudModel.epochMillis(data.opt("dtime"));if(stamp==0)return false;point.put("state_utc",stamp/1000);
   for(String k:new String[]{"x","y","fuel","speed"})if(data.has(k))point.put(k,data.opt(k));merge(point,true);
  }else merge(data,true);
  return true;
 }
 DirectCloudModel.Vehicle vehicle()throws JSONException{
  DirectCloudModel.Vehicle v=DirectCloudModel.pandora(device,values,times);
  if(v!=null)v.state.put("provider_field_at",new JSONObject(ages.toString()));return v;
 }
}
