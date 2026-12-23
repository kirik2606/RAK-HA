package ru.rak.ha;
import org.json.*;
import java.util.*;
/** Maps raw server values to the existing dashboard model. No fabricated zero/off. */
final class TecelModel {
 static final String[][] SENSORS={
  {"serial_no","serial_no",""},{"last_update","last_update",""},{"last_device_exchange_time","last_device_exchange_time",""},
  {"latitude","geo.lat","°"},{"longitude","geo.lon","°"},{"gnss_speed","geo_ext.gnss_speed","km/h"},{"altitude","geo_ext.gnss_height","m"},{"satellites","geo_ext.gnss_sat_used",""},{"azimuth","geo_ext.gnss_azimuth","°"},
  {"battery_voltage","accum_voltage","V"},{"fuel_level","fuel_level",""},{"temperature","inside_temp","°C"},{"outside_temperature","outside_temp","°C"},{"engine_temperature","engine_temp","°C"},{"speed","speed","km/h"},{"rpm","rpm","RPM"},{"odometer","route","km"},{"gsm_level","gsm_level","%"},{"sim_vendor","sim_1_vendor",""},{"sim_balance","balance.value",""},
  {"driver_seat_heating","driver_seat_heating_state",""},{"front_pass_seat_heating","front_pass_seat_heating_state",""},{"rear_left_seat_heating","rear_left_seat_heating_state",""},{"rear_right_seat_heating","rear_right_seat_heating_state",""},{"front_window_heating","front_window_heating_state",""},{"rear_window_heating","rear_window_heating_state",""},{"mirror_heating","mirror_heating_state",""},{"wheel_heating","wheel_heating_state",""}
 };
 static final String[][] BINARY={{"driver_door","driver_door"},{"front_pass_door","front_pass_door"},{"rear_left_door","rear_left_door"},{"rear_right_door","rear_right_door"},{"trunk","trunk"},{"hood","hood"},{"central_lock","central_lock"},{"connection","connection_state"},{"guard","guard"},{"alarm","alarm"},{"ignition","ignition_switch"},{"engine_running","ignition_switch"},{"parking_brake","parking_brake"},{"gps","geo.gps_state"}};
 static final Set<String> MERGE_OBJECTS=new HashSet<>(Arrays.asList("geo","geo_ext","balance","balance_sim2"));
 static Object raw(JSONObject data,String path){Object v=data;for(String key:path.split("\\.")){if(!(v instanceof JSONObject))return null;v=((JSONObject)v).opt(key);}return v==JSONObject.NULL?null:v;}
 /** Missing nested key is not a new observation. Explicit null/replacement of its parent is. */
 static boolean touched(JSONObject patch,String path){Object value=patch;String[] keys=path.split("\\.");for(String key:keys){if(!(value instanceof JSONObject))return true;JSONObject object=(JSONObject)value;if(!object.has(key))return false;value=object.opt(key);}return true;}
 static boolean unknown(String text){if(text==null)return true;String token=text.trim().toLowerCase(Locale.ROOT);return Arrays.asList("","unknown","null","none","unavailable","unrecognized","unsupported","not supported","not available","not installed","undefined","invalid","no data","n/a").contains(token);}
 static String value(JSONObject data,String path){Object v=raw(data,path);return v instanceof String&&!unknown((String)v)||v instanceof Number||v instanceof Boolean?String.valueOf(v):"";}
 static String number(Object v,double min,double max,boolean numericOnly){if(!(v instanceof Number)&&!(v instanceof String&&!numericOnly))return "unknown";try{double n=Double.parseDouble(v.toString());return Double.isFinite(n)&&n>=min&&n<=max?v.toString():"unknown";}catch(RuntimeException invalid){return "unknown";}}
 static String sensorValue(JSONObject data,String key,String path){
  Object raw=raw(data,path);
  if("gsm_level".equals(key)){String level=number(raw,0,10,false);return "unknown".equals(level)?level:java.math.BigDecimal.valueOf(Double.parseDouble(level)*10).stripTrailingZeros().toPlainString();}
  if(Arrays.asList("serial_no","last_update","last_device_exchange_time","sim_vendor","driver_seat_heating","front_pass_seat_heating","rear_left_seat_heating","rear_right_seat_heating","front_window_heating","rear_window_heating","mirror_heating","wheel_heating").contains(key))return raw instanceof String&&!unknown((String)raw)?(String)raw:"unknown";
  double min=Arrays.asList("speed","gnss_speed","rpm","fuel_level","battery_voltage","odometer","satellites").contains(key)?0:Double.NEGATIVE_INFINITY;
  double max=Double.POSITIVE_INFINITY;if("latitude".equals(key)){min=-90;max=90;}if("longitude".equals(key)){min=-180;max=180;}
  return number(raw,min,max,false);
 }
 // Deliberately exclude server, link, SIM, IDs, permissions and command notices:
 // receiving a subscription or "Connected" alone is not telemetry from this car.
 static boolean vehicleTelemetry(JSONObject s){
  for(String[] m:BINARY)if(!Arrays.asList("connection","alarm","gps").contains(m[0])&&
    !unknown(binary(m[0],value(s,m[1]))))return true;
  if(Arrays.asList("EnabledStarted","EnabledStarting","EnabledNormalStop").contains(value(s,"autolaunch")))return true;
  if(!unknown(number(raw(s,"autolaunch_remaining_time"),0,1440,false)))return true;
  for(String[] m:SENSORS){
   String k=m[0];if(Arrays.asList("serial_no","last_update","last_device_exchange_time","gsm_level","sim_vendor","sim_balance").contains(k)||
      k.endsWith("_heating"))continue;
   if(!unknown(sensorValue(s,k,m[1])))return true;
  }
  return false;
 }
 static final Set<String> CACHE_PATHS=new LinkedHashSet<>();
 static {for(String[] m:SENSORS)if(!m[0].equals("last_update")&&!m[0].equals("last_device_exchange_time"))CACHE_PATHS.add(m[1]);
  for(String[] m:BINARY)CACHE_PATHS.add(m[1]);CACHE_PATHS.add("autolaunch");CACHE_PATHS.add("autolaunch_remaining_time");}
 // A cache event has no reliable request ID. Inside this one read window,
 // protect fields that have a strictly newer measured push; never discard an
 // unrelated first field merely because a different field arrived earlier.
 static JSONObject orderedCacheFields(JSONObject frame,Map<String,Long> newest,long source,long wall,long floor,boolean inWindow)throws JSONException{
  JSONObject out=frame;
  for(String path:CACHE_PATHS){
   if(!touched(frame,path))continue;
   long high=newest.getOrDefault(path,0L);
   if(inWindow&&high>0&&(source>0&&source<high||high>floor&&(source<=0||source<=high))){
    if(out==frame)out=new JSONObject(frame.toString());
    int dot=path.indexOf('.');
    if(dot<0)out.remove(path);
    else {String root=path.substring(0,dot);JSONObject part=out.optJSONObject(root);
     if(part==null)out.remove(root);else{part.remove(path.substring(dot+1));if(part.length()==0)out.remove(root);}}
   }else if(source>0&&source<=wall&&source>high)newest.put(path,source);
  }
  if(out!=frame&&out.length()==1&&out.has("last_device_exchange_time"))out.remove("last_device_exchange_time");
  return out;
 }
 static boolean secondSimPresent(JSONObject data){return Boolean.TRUE.equals(data.opt("is_dual_sim"))&&Boolean.TRUE.equals(data.opt("sim_2_is_plugged"));}
 static boolean secondSimAbsent(JSONObject data){return Boolean.FALSE.equals(data.opt("is_dual_sim"))||Boolean.FALSE.equals(data.opt("sim_2_is_plugged"));}
 static String binary(String key,String value){if(unknown(value))return "unknown";
  switch(key){case "connection":return "Connected".equals(value)?"on":Arrays.asList("Disconnected","ConnectFailed","WaitingForConnect").contains(value)?"off":"unknown";
   case "guard":return VehicleSafety.guard(value);
   case "alarm":return "Off".equals(value)?"off":"on";
   case "engine_running":return VehicleSafety.tecelEngine(value);
   case "ignition":return "EngineOffNoKey".equals(value)||"EngineOff".equals(value)?"off":"EngineOn".equals(value)||"EngineStarted".equals(value)?"on":"unknown";
   case "parking_brake":return "On".equals(value)?"on":"Off".equals(value)?"off":"unknown";
   case "gps":return "Actual".equals(value)?"on":"NotActual".equals(value)||"Invalid".equals(value)?"off":"unknown";
   default:return "Open".equals(value)?"on":"Closed".equals(value)||"Close".equals(value)?"off":"unknown";
  }}
 static boolean extendRevoked(JSONObject row){
  if(row==null)return false;
  JSONObject rights=row.optJSONObject("permissions");Object caps=row.opt("possible_commands");
  if(rights!=null&&rights.has("Control")&&!Boolean.TRUE.equals(rights.opt("Control")))return true;
  if(caps instanceof JSONArray)return !extraCapability(caps,"AutolaunchProlongate");
  if(caps instanceof JSONObject){JSONObject x=(JSONObject)caps;
   if(x.has("AutolaunchProlongate")||x.has("autolaunchProlongate"))return !extraCapability(x,"AutolaunchProlongate");}
  return false;
 }
 static boolean extraCapability(Object capabilities,String command){
  if(command.isEmpty())return false;
  if(capabilities instanceof JSONArray){JSONArray rows=(JSONArray)capabilities;boolean found=false;for(int i=0;i<rows.length();i++){Object row=rows.opt(i);if(!(row instanceof String))return false;if(command.equals(row))found=true;}return found;}
  if(!(capabilities instanceof JSONObject))return false;
  JSONObject caps=(JSONObject)capabilities;boolean allowed=false;
  String alias=Character.toLowerCase(command.charAt(0))+command.substring(1);
  for(String name:new String[]{command,alias}){
   Object entry=caps.opt(name);if(Boolean.FALSE.equals(entry))return false;if(Boolean.TRUE.equals(entry))allowed=true;
   if(entry instanceof JSONObject){JSONObject row=(JSONObject)entry;for(String flag:new String[]{"enabled","allowed","available","supported"}){if(Boolean.FALSE.equals(row.opt(flag)))return false;if(Boolean.TRUE.equals(row.opt(flag)))allowed=true;}}
  }
  // Native parking search has no optional hardware flag. Explicit denials still win.
  return allowed||"ParkingSearchOn".equals(command)||"ParkingSearchOff".equals(command);
 }
 // The retained observation may not inherit the legacy opaque-object allowance.
 static boolean uniqueWatchedDevice(JSONArray watched,long device){
  if(device<=0)return false;int count=0;
  for(int i=0;i<watched.length();i++)if(watched.optLong(i,-1)==device&&++count>1)return false;
  return count==1;
 }
 static boolean affirmativeStart(Object capabilities){
  String command="AutolaunchOn";
  if(!manualCapability(capabilities,command))return false;
  if(capabilities instanceof JSONArray)return true;
  if(!extraCapability(capabilities,command))return false; // Also honor a denial in the known alias.
  Object entry=((JSONObject)capabilities).opt(command);
  if(Boolean.TRUE.equals(entry))return true;
  if(!(entry instanceof JSONObject))return false;
  JSONObject row=(JSONObject)entry;
  for(String flag:new String[]{"enabled","allowed","available","supported"})
   if(Boolean.TRUE.equals(row.opt(flag)))return true;
  return false;
 }
 // Distinct from affirmativeStart: this known schema describes settings, not an action grant.
 // Only the ordinary, explicit user-initiated provider RPC may decide this case.
 static boolean serverDecidedStartRow(JSONObject row,long selected){
  if(row==null||selected<=0)return false;
  Object exact=row.opt("device_id");
  if(!(exact instanceof Integer||exact instanceof Long)||((Number)exact).longValue()!=selected)return false;
  JSONObject rights=row.optJSONObject("permissions"),caps=row.optJSONObject("possible_commands");
  return rights!=null&&Boolean.TRUE.equals(rights.opt("Control"))&&caps!=null
      &&!caps.has("AutolaunchOn")&&!caps.has("autolaunchOn")
      &&caps.opt("autolaunchOnSettings") instanceof Boolean&&caps.opt("autolaunchOffSettings") instanceof Boolean
      &&manualCapability(caps,"AutolaunchOn");
 }
 static boolean manualCapability(Object capabilities,String command){
  if(!Arrays.asList("GuardOn","GuardOff","AutolaunchOn","AutolaunchOff").contains(command))return false;
  if(capabilities instanceof JSONArray){JSONArray rows=(JSONArray)capabilities;boolean found=false;for(int i=0;i<rows.length();i++){Object row=rows.opt(i);if(!(row instanceof String))return false;if(command.equals(row))found=true;}return found;}
  if(!(capabilities instanceof JSONObject))return false;
  if("AutolaunchOn".equals(command)){
   Object alias=((JSONObject)capabilities).opt("autolaunchOn");
   if(Boolean.FALSE.equals(alias))return false;
   if(alias instanceof JSONObject)for(String key:new String[]{"enabled","allowed","available","supported"})
      if(Boolean.FALSE.equals(((JSONObject)alias).opt(key)))return false;
  }
  Object entry=((JSONObject)capabilities).opt(command);
  if(Boolean.FALSE.equals(entry))return false;
  if(entry instanceof JSONObject){JSONObject row=(JSONObject)entry;for(String flag:new String[]{"enabled","allowed","available","supported"})if(Boolean.FALSE.equals(row.opt(flag)))return false;}
  // Opaque object: the ordinary provider RPC decides authorization, never bypass a denial.
  return true;
 }
 // A completion acknowledgement is not proof of physical execution.
 static boolean commandRejected(JSONObject reply){
  Object error=reply.opt("error"),result=reply.opt("result");
  if(error!=null&&error!=JSONObject.NULL&&!String.valueOf(error).isEmpty())return true;
  if(Boolean.FALSE.equals(result))return true;
  if(result instanceof JSONObject){JSONObject row=(JSONObject)result;Object inner=row.opt("error");return Boolean.FALSE.equals(row.opt("success"))||inner!=null&&inner!=JSONObject.NULL&&!String.valueOf(inner).isEmpty();}
  return false;
 }
 static boolean sameCacheValue(Object a,Object b)throws JSONException{
  if(a==b)return true;if(a==null||b==null||a==JSONObject.NULL||b==JSONObject.NULL)return false;
  if(a instanceof Number&&b instanceof Number){try{return new java.math.BigDecimal(a.toString()).compareTo(new java.math.BigDecimal(b.toString()))==0;}catch(NumberFormatException e){return false;}}
  if(a instanceof JSONObject&&b instanceof JSONObject){JSONObject x=(JSONObject)a,y=(JSONObject)b;if(x.length()!=y.length())return false;Iterator<String> keys=x.keys();while(keys.hasNext()){String k=keys.next();if(!y.has(k)||!sameCacheValue(x.get(k),y.get(k)))return false;}return true;}
  if(a instanceof JSONArray&&b instanceof JSONArray){JSONArray x=(JSONArray)a,y=(JSONArray)b;if(x.length()!=y.length())return false;for(int j=0;j<x.length();j++)if(!sameCacheValue(x.get(j),y.get(j)))return false;return true;}
  return a.equals(b);
 }
 // Preserve explicit nulls and nested partials; identical cached values have no new sample clock.
 static JSONObject changedCacheFields(JSONObject before,JSONObject patch)throws JSONException{
  JSONObject out=new JSONObject();Iterator<String> it=patch.keys();
  while(it.hasNext()){String k=it.next();Object v=patch.get(k),old=before.opt(k);
   if(MERGE_OBJECTS.contains(k)&&old instanceof JSONObject&&v instanceof JSONObject){JSONObject part=changedCacheFields((JSONObject)old,(JSONObject)v);if(part.length()>0)out.put(k,part);}
   else if(!before.has(k)||!sameCacheValue(v,old))out.put(k,v);
  }return out;
 }
 static JSONObject merge(JSONObject into,JSONObject patch)throws JSONException{Iterator<String> keys=patch.keys();while(keys.hasNext()){String k=keys.next();Object v=patch.get(k);if(MERGE_OBJECTS.contains(k)&&v instanceof JSONObject&&into.optJSONObject(k)!=null){JSONObject target=into.optJSONObject(k),nested=(JSONObject)v;Iterator<String> child=nested.keys();while(child.hasNext()){String name=child.next();target.put(name,nested.get(name));}}else into.put(k,v);}return into;}
}
