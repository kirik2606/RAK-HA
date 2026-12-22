package ru.rak.ha;

import org.json.*;
import java.util.*;

/** Typed projection of the RAK Car provider contracts. Unknown never becomes zero or off. */
final class DirectCloudModel {
 static final String PANDORA="pandora",STARLINE="starline",ZONT="zont";
 static final String[] ACTIONS={"guard_on","guard_off","autolaunch_on","autolaunch_off","autolaunch_extend","trunk_open","search_on","search_off","heater_on","heater_off","video_on","video_off"};
 static final class Vehicle {
  final String id,name;final JSONObject state;final Set<String> commands;final Map<String,String> starControls;final long activity;
  Vehicle(String id,String name,JSONObject state,Set<String> commands){this(id,name,state,commands,Collections.emptyMap(),0);}
  Vehicle(String id,String name,JSONObject state,Set<String> commands,Map<String,String> starControls,long activity){
   this.id=id;this.name=name;this.state=state;this.commands=Collections.unmodifiableSet(new HashSet<>(commands));this.starControls=Collections.unmodifiableMap(new HashMap<>(starControls));this.activity=activity;
  }
 }
 static JSONObject obj(Object... pairs)throws JSONException{JSONObject result=new JSONObject();for(int i=0;i<pairs.length;i+=2)result.put((String)pairs[i],pairs[i+1]);return result;}
 static JSONObject object(JSONObject row,String key){JSONObject v=row.optJSONObject(key);return v==null?new JSONObject():v;}
 static String id(Object raw){String s=raw instanceof String||raw instanceof Number?String.valueOf(raw):"";return s.matches("[1-9][0-9]{0,17}")?s:"";}
 static String name(JSONObject row,String key,String fallback){Object raw=row.opt(key);if(!(raw instanceof String))return fallback;String s=((String)raw).trim();return s.isEmpty()||s.length()>128||s.matches("(?s).*[\\p{Cntrl}].*")?fallback:s;}
 static Double numeric(Object raw,boolean strings){
  if(!(raw instanceof Number)&&!(strings&&raw instanceof String&&((String)raw).matches("-?[0-9]+(?:\\.[0-9]+)?")))return null;
  try{double v=Double.parseDouble(raw.toString());return Double.isFinite(v)?v:null;}catch(RuntimeException invalid){return null;}
 }
 static void number(JSONObject out,String dest,Object raw,boolean strings,double min,double max)throws JSONException{
  Double v=numeric(raw,strings);if(v!=null&&v>=min&&v<=max)out.put(dest,v);
 }
 static void number(JSONObject out,String dest,JSONObject from,String field,boolean strings)throws JSONException{number(out,dest,from.opt(field),strings,-Double.MAX_VALUE,Double.MAX_VALUE);}
 static Boolean bool(Object raw){return raw instanceof Boolean?(Boolean)raw:null;}
 static Boolean bitBoolean(Object raw){if(raw instanceof Boolean)return (Boolean)raw;if(raw instanceof Number||raw instanceof String){String s=String.valueOf(raw);if("0".equals(s))return false;if("1".equals(s))return true;}return null;}
 static void toggle(JSONObject out,String field,Boolean value,String on,String off)throws JSONException{if(value!=null)out.put(field,value?on:off);}
 static void guard(JSONObject out,Boolean armed)throws JSONException{
  if(armed!=null){toggle(out,"guard",armed,"SafeGuardOn","SafeGuardOff");toggle(out,"central_lock",armed,"Close","Open");out.put("central_lock_source","derived_from_guard");}
 }
 static void coords(JSONObject out,Object x,Object y,boolean strings)throws JSONException{
  Double lat=numeric(x,strings),lon=numeric(y,strings);if(lat!=null&&lon!=null&&lat>=-90&&lat<=90&&lon>=-180&&lon<=180)out.put("geo",obj("lat",lat,"lon",lon));
 }
 static boolean contains(JSONArray a,String value){if(a!=null)for(int i=0;i<a.length();i++)if(value.equals(a.opt(i)))return true;return false;}
 static boolean feature(JSONObject features,String name){Object v=features.opt(name);return Boolean.TRUE.equals(v)||v instanceof Number&&((Number)v).doubleValue()>0;}
 static void guardCommands(Set<String> s){s.add("guard_on");s.add("guard_off");}
 static void engineCommands(Set<String> s){s.add("autolaunch_on");s.add("autolaunch_off");}
 static long epochMillis(Object raw){Double seconds=numeric(raw,true);return seconds!=null&&seconds>0&&seconds<4102444800L&&seconds==Math.floor(seconds)?(long)(seconds*1000):0;}
 static boolean pandoraFresh(Vehicle v,long now){long at=measuredAt(v,PANDORA,"guard",0);return at>0&&now>=at-30000&&now-at<=180000;}
 static boolean postCommandSample(Vehicle v,String field,long sent,long now){long at=measuredAt(v,PANDORA,field,0);return sent>0&&at>=sent&&at<=now+30000;}
 static boolean commandFresh(Vehicle v,String provider,long now){
  if(STARLINE.equals(provider))return starlineFresh(v.activity,now);
  if(PANDORA.equals(provider))return pandoraFresh(v,now);
  return true; // ZONT legacy IO does not report a measurement timestamp.
 }
 static long measuredAt(Vehicle v,String provider,String field,long received){
  if(PANDORA.equals(provider)&&!"connection".equals(field)){
   JSONObject ages=v.state.optJSONObject("provider_field_at");
   if(ages!=null){String raw=PandoraStreamState.rawField(field);return ages.optLong(raw,0);}
   return v.state.optLong("provider_state_at",0);
  }
  if(STARLINE.equals(provider)&&Arrays.asList("fuel_level","fuel_percent","odometer").contains(field))return v.state.optLong("starline_obd_at",0);
  if(STARLINE.equals(provider)&&Arrays.asList("remote_start","engine_running","ignition","program_neutral").contains(field))return v.state.optLong("starline_state_at",v.activity);
  if(ZONT.equals(provider)&&ZontGps.field(field))return v.state.optLong("provider_gps_at",0);
  if(ZONT.equals(provider)&&"battery_voltage".equals(field))return v.state.optLong("provider_voltage_at",0);
  return received;
 }
 // ZONT documented Delta-time Array: positive absolute timestamp, negative offset.
 static JSONObject zontVoltage(JSONObject response,long now)throws JSONException{
  if(response==null||!Boolean.TRUE.equals(response.opt("ok")))return null;
  JSONArray samples=object(response,"ztc_state").optJSONArray("voltage");if(samples==null)return null;
  long stamp=0;Double voltage=null;
  for(int i=0;i<samples.length();i++){
   JSONArray pair=samples.optJSONArray(i);if(pair==null||pair.length()!=2)return null;
   Object raw=pair.opt(0);if(!(raw instanceof Integer)&&!(raw instanceof Long))return null;
   long delta=((Number)raw).longValue();long next;
   if(delta>0&&delta<4102444800L)next=delta;
   else if(delta<0&&delta>=-4102444800L&&stamp>0)next=stamp-delta;
   else return null;
   if(next<stamp||next>=4102444800L)return null;
   stamp=next;voltage=numeric(pair.opt(1),false);
  }
  long age=now-stamp*1000L;
  return voltage!=null&&voltage>=0&&stamp>0&&age>=0&&age<=660000?obj("value",voltage,"at",stamp*1000L):null;
 }
 static JSONObject pandoraStats(JSONObject original)throws JSONException{
  JSONObject stats=new JSONObject(original.toString());
  for(String layer:new String[]{"can","heater"}){JSONObject nested=original.optJSONObject(layer);if(nested!=null){Iterator<String> it=nested.keys();while(it.hasNext()){String k=it.next();stats.put(k,nested.opt(k));}}}
  return stats;
 }
 static JSONObject starlineObd(JSONObject response,String device,long now)throws JSONException{
  JSONObject data=response.optJSONObject("data");if(data==null||!device.equals(id(data.opt("device_id"))))return null;
  JSONObject obd=data.optJSONObject("obd");if(obd==null)return null;
  long at=epochMillis(obd.opt("ts"));if(at<=0||at>now+30000)return null;
  JSONObject values=obj("starline_obd_at",at);
  number(values,"fuel_level",obd.opt("fuel_litres"),false,0,Double.MAX_VALUE);
  number(values,"fuel_percent",obd.opt("fuel_percent"),false,0,100);
  number(values,"route",obd.opt("mileage"),false,0,Double.MAX_VALUE);
  return values;
 }
 static long starlineActivity(JSONObject raw){Double seconds=numeric(raw.opt("ts_activity"),true);return seconds!=null&&seconds>0&&seconds<4102444800L?(long)(seconds*1000):0;}
 static boolean starlineFresh(long activity,long now){return activity>0&&now-activity>=-30000&&now-activity<=660000;}
 static Map<String,String> starlineControls(JSONObject raw,boolean owned){
  Map<String,String> out=new HashMap<>();JSONObject car=object(raw,"car_state");
  if(!owned||!contains(raw.optJSONArray("functions"),"state"))return out;
  Set<String> types=new HashSet<>();Object controls=raw.opt("controls");
  if(controls instanceof JSONArray){JSONArray items=(JSONArray)controls;for(int i=0;i<items.length();i++){Object value=items.opt(i);if(value instanceof String)types.add((String)value);else if(value instanceof JSONObject&&((JSONObject)value).opt("type") instanceof String)types.add(((JSONObject)value).optString("type"));}}
  else if(controls instanceof JSONObject){JSONObject items=(JSONObject)controls;Iterator<String> it=items.keys();while(it.hasNext()){String k=it.next();if(items.opt(k) instanceof JSONObject)types.add(k);}}
  String[][] mapping={{"guard_on","arm","arm_start"},{"guard_off","arm","arm_stop"},{"autolaunch_on","ign","ign_start"},{"autolaunch_off","ign","ign_stop"}};
  for(String[] m:mapping){Object observed=m[0].startsWith("guard_")?car.opt("arm"):car.opt("r_start");if(bool(observed)==null)continue;if(types.contains(m[1]))out.put(m[0],m[1]);else if(types.contains(m[2]))out.put(m[0],m[2]);}
  if(types.contains("ign_start")&&bool(car.opt("r_start"))!=null)out.put("autolaunch_extend","ign_start");
  if(types.contains("disarm_trunk"))out.put("trunk_open","disarm_trunk");
  if(types.contains("poke"))out.put("search_on","poke");
  if(types.contains("dvr")){out.put("video_on","dvr");out.put("video_off","dvr");}
  if(types.contains("webasto")){out.put("heater_on","webasto");out.put("heater_off","webasto");}
  else{if(types.contains("webasto_on"))out.put("heater_on","webasto_on");if(types.contains("webasto_off"))out.put("heater_off","webasto_off");}
  return out;
 }
 static Vehicle starline(JSONObject raw,boolean owned)throws JSONException{
  String id=id(raw.opt("device_id"));Boolean online=bitBoolean(raw.opt("status"));if(id.isEmpty()||online==null)return null;
  JSONObject state=new JSONObject(),car=object(raw,"car_state");Set<String> commands=new HashSet<>();
  toggle(state,"connection_state",online,"Connected","Disconnected");
  guard(state,bool(car.opt("arm")));starlineEngineBits(state,car);
  toggle(state,"hood",bool(car.opt("hood")),"Open","Close");toggle(state,"trunk",bool(car.opt("trunk")),"Open","Close");
  toggle(state,"alarm",bool(car.opt("alarm")),"On","Off");toggle(state,"parking_brake",bool(car.opt("hbrake")),"On","Off");
  if(bool(car.opt("door"))!=null)state.put("doors",car.opt("door"));
  number(state,"accum_voltage",raw.opt("battery"),false,0,100);number(state,"inside_temp",raw,"ctemp",false);number(state,"engine_temp",raw,"etemp",false);
  JSONObject position=object(raw,"position");coords(state,position.opt("x"),position.opt("y"),false);
  Double sats=numeric(position.opt("sat_qty"),false);if(sats!=null&&sats>=0)state.put("geo_ext",obj("gnss_sat_used",sats));
  Double gsm=numeric(raw.opt("gsm_lvl"),false);if(online&&gsm!=null&&gsm>=1&&gsm<=30)state.put("gsm_level",(gsm-1)*10/29);
  JSONObject balance=object(object(raw,"balance"),"active");Double b=numeric(balance.opt("value"),false);if(b!=null)state.put("balance",obj("value",b));
  Map<String,String> controls=starlineControls(raw,owned);commands.addAll(controls.keySet());
  return new Vehicle(id,name(raw,"alias","Автомобиль StarLine"),state,commands,controls,starlineActivity(raw));
 }
 static void starlineEngineBits(JSONObject state,JSONObject car)throws JSONException{
  toggle(state,"ignition_switch",bool(car.opt("run")),"EngineOn","EngineOff");
  for(String[] pair:new String[][]{{"ign","engine_running"},{"r_start","remote_start"},{"neutral","program_neutral"}}){
   Boolean value=bool(car.opt(pair[0]));if(value!=null)state.put(pair[1],value);
  }
 }
 /** Official v3 selected-vehicle data can replace one read; never carries command grants. */
 static Vehicle starlineDetail(Vehicle before,JSONObject reply,long now)throws JSONException{
  if(before==null||reply==null)return null;
  JSONObject data=reply.optJSONObject("data");if(data==null||!before.id.equals(id(data.opt("device_id"))))return null;
  JSONObject car=data.optJSONObject("state");
  Object status=data.opt("status");long activity=epochMillis(data.opt("activity_ts"));
  if(car==null||!(status instanceof Integer)||((Integer)status!=1&&(Integer)status!=2)||activity<=0||activity>now+30000)return null;
  long measured=epochMillis(car.opt("ts")),prior=before.state.optLong("starline_state_at",0);
  if(measured<=0||measured>now+30000||measured<prior||before.activity>0&&activity<before.activity)return null;
  JSONObject state=new JSONObject(before.state.toString());
  for(String k:new String[]{"starline_timer_raw","starline_timer_observed","starline_timer_deadline_elapsed","ignition_switch","engine_running","remote_start","program_neutral","guard","central_lock","central_lock_source","hood","trunk","alarm","parking_brake","doors"})state.remove(k);
  state.put("starline_state_at",measured);
  toggle(state,"connection_state",(Integer)status==1,"Connected","Disconnected");
  starlineEngineBits(state,car);
  guard(state,bool(car.opt("arm")));toggle(state,"hood",bool(car.opt("hood")),"Open","Close");
  toggle(state,"trunk",bool(car.opt("trunk")),"Open","Close");toggle(state,"alarm",bool(car.opt("alarm")),"On","Off");
  toggle(state,"parking_brake",bool(car.opt("hbrake")),"On","Off");
  if(car.opt("door") instanceof Boolean)state.put("doors",car.opt("door"));
  Object timer=car.opt("r_start_timer");
  if(timer instanceof Integer&&(Integer)timer>=0&&(Integer)timer<=86400)state.put("starline_timer_raw",timer);
  return new Vehicle(before.id,before.name,state,before.commands,before.starControls,activity);
 }
 /** A delayed account response is not newer evidence than the same vehicle's detailed state. */
 static Vehicle reconcileStarline(Vehicle prior,Vehicle incoming)throws JSONException{
  if(prior==null||!prior.id.equals(incoming.id)||incoming.activity>prior.activity||prior.state.optLong("starline_state_at",0)<=0)return incoming;
  JSONObject state=new JSONObject(incoming.state.toString());
  state.put("starline_state_at",prior.state.optLong("starline_state_at"));
  for(String key:new String[]{"ignition_switch","engine_running","remote_start","program_neutral"}){
   Object earlier=incoming.state.opt(key),detail=prior.state.opt(key);
   state.remove(key);
   if(detail!=null&&(incoming.activity<prior.activity||Objects.equals(earlier,detail)))state.put(key,detail);
  }
  return new Vehicle(incoming.id,incoming.name,state,incoming.commands,incoming.starControls,prior.activity);
 }
 static AutostartState autostart(Vehicle v,String provider,long now,long elapsed){
  if(v==null)return new AutostartState(null,null,null,null,AutostartState.Phase.UNKNOWN,AutostartState.Readiness.UNKNOWN,false,true,null,null);
  JSONObject s=v.state;
  boolean online="Connected".equals(s.opt("connection_state"))&&commandFresh(v,provider,now);
  long core=measuredAt(v,provider,"remote_start",now);
  boolean current=online&&AutostartState.recent(core,now,AutostartState.SAMPLE_MS);
  Boolean active=current?bool(s.opt("remote_start")):null, neutral=current?bool(s.opt("program_neutral")):null;
  long physicalAt=measuredAt(v,provider,"engine_running",now),rpmAt=measuredAt(v,provider,"rpm",now);
  Boolean explicit=online&&AutostartState.recent(physicalAt,now,AutostartState.SAMPLE_MS)?bool(s.opt("engine_running")):null;
  String rpm=online&&AutostartState.recent(rpmAt,now,AutostartState.SAMPLE_MS)?s.optString("rpm"):"";
  Boolean running=AutostartState.physical(explicit,physicalAt,rpm,rpmAt);
  Boolean ignition=current?"EngineOn".equals(s.opt("ignition_switch"))?Boolean.TRUE:"EngineOff".equals(s.opt("ignition_switch"))?Boolean.FALSE:null:null;
  boolean starting=current&&"starting".equals(s.opt("remote_start_phase"));
  AutostartState.Readiness readiness=AutostartState.readiness(s.optString("remote_start_readiness"),s.has("remote_start_readiness"));
  Integer seconds=null,minutes=null;
  if(Boolean.TRUE.equals(active)){
   if(STARLINE.equals(provider)){
    long seen=s.optLong("starline_timer_observed",0),expiry=s.optLong("starline_timer_deadline_elapsed",0);
    if(seen>0&&elapsed>=seen&&elapsed-seen<=AutostartState.SAMPLE_MS&&expiry>elapsed)seconds=(int)((expiry-elapsed+999)/1000);
   }else if(ZONT.equals(provider)){
    int amount=AutostartState.exactDeadlineSeconds(s.optLong("remote_until",0)*1000L,now);if(amount>=0)seconds=amount;
   }else if(PANDORA.equals(provider)&&AutostartState.recent(measuredAt(v,provider,"remote_start_remaining_minutes",0),now,AutostartState.SAMPLE_MS)){
    int amount=s.optInt("remote_start_remaining_minutes",-1);if(amount>0)minutes=amount;
   }
  }
  return new AutostartState(ignition,running,active,neutral,AutostartState.phase(active,starting),readiness,online,true,seconds,minutes);
 }
 static Vehicle zont(JSONObject raw,JSONObject modern)throws JSONException{
  String id=id(raw.has("id")?raw.opt("id"):raw.opt("device_id"));if(id.isEmpty())return null;
  JSONObject info=object(modern,"device_info");String model=name(info,"model",name(raw,"devtype","")),widget=name(info,"widget_type",name(raw,"widget_type",""));
  if(!"ztc".equals(widget)&&!model.toUpperCase(Locale.ROOT).startsWith("ZTC-"))return null;
  JSONObject state=new JSONObject(),io=object(raw,"io");Set<String> commands=new HashSet<>();
  toggle(state,"connection_state",bool(modern.opt("online")),"Connected","Disconnected");
  Object arm=io.opt("guard-state");if("enabled".equals(arm)||"disabled".equals(arm)){guard(state,"enabled".equals(arm));guardCommands(commands);}
  toggle(state,"hood",bool(io.opt("hood")),"Open","Close");toggle(state,"trunk",bool(io.opt("trunk")),"Open","Close");
  toggle(state,"ignition_switch",bool(io.opt("ignition-state")),"EngineOn","EngineOff");
  for(String key:new String[]{"engine-state","doors","siren"}){Boolean value=bool(io.opt(key));if(value!=null)state.put("engine-state".equals(key)?"engine_running":key,value);}
  JSONArray firmware=raw.optJSONArray("firmware_version");Object build=firmware==null?null:firmware.opt(1);int fw=build instanceof Integer?((Integer)build):-1;
  if(fw>=0)state.put("zont_firmware_build",fw);
  if(io.opt("siren") instanceof Boolean){commands.add("siren_on");commands.add("siren_off");}
  JSONObject auto=object(io,"auto-ignition");if(Boolean.TRUE.equals(auto.opt("available"))){engineCommands(commands);if(fw>=236)commands.add("autolaunch_extend");
   JSONObject config=object(auto,"configuration");
   if(fw>=241&&Boolean.TRUE.equals(config.opt("engine"))&&Boolean.TRUE.equals(config.opt("webasto"))){commands.add("autolaunch_combined");state.put("zont_combined_supported",true);}
   Object status=auto.opt("state"),motor=object(auto,"current_mode").opt("engine");
   if(status instanceof String&&state.opt("engine_running") instanceof Boolean)state.put("zont_autostart_idle","disabled".equals(status)&&Boolean.FALSE.equals(state.opt("engine_running")));
   if("disabled".equals(status)||Boolean.FALSE.equals(motor)&&Arrays.asList("webasto","webasto-confirmed","enabled").contains(status))state.put("remote_start",false);
   if("enabled".equals(status)&&Boolean.TRUE.equals(motor))state.put("remote_start",true);
   if("enabling".equals(status)||Arrays.asList("webasto","webasto-confirmed").contains(status)&&Boolean.TRUE.equals(motor))state.put("remote_start_phase","starting");
   long until=epochMillis(auto.opt("until"));if(until>0)state.put("remote_until",until/1000);}
  if(Boolean.FALSE.equals(auto.opt("available"))||Boolean.FALSE.equals(object(auto,"configuration").opt("engine")))state.put("remote_start_readiness","blocked");
  if(Boolean.TRUE.equals(auto.opt("available"))){
   JSONObject config=object(auto,"configuration"),mode=object(auto,"current_mode");
   if(Boolean.TRUE.equals(config.opt("webasto"))){
    state.put("zont_heater_port","auto-ignition");
    if("disabled".equals(auto.opt("state"))&&Boolean.FALSE.equals(state.opt("engine_running")))state.put("zont_heater_session","idle");
    else if(Arrays.asList("webasto","webasto-confirmed").contains(auto.opt("state"))&&Boolean.FALSE.equals(mode.opt("engine"))&&Boolean.TRUE.equals(mode.opt("webasto"))&&Boolean.FALSE.equals(state.opt("engine_running")))state.put("zont_heater_session","heater_only");
   }
  }else if(io.opt("webasto") instanceof Boolean)state.put("zont_heater_port","webasto");
  if(state.has("zont_heater_port")){commands.add("heater_on");commands.add("heater_off");}
  JSONArray assignments=object(raw,"temperature_conf").optJSONArray("assignments"),readings=io.optJSONArray("temperature");
  if(assignments!=null&&readings!=null)for(int i=0;i<Math.min(assignments.length(),readings.length());i++){
   JSONObject reading=readings.optJSONObject(i);String slot=assignments.optString(i);
   String field="cabin".equals(slot)?"inside_temp":"engine".equals(slot)?"engine_temp":"outside".equals(slot)?"outside_temp":"";
   if(reading!=null&&!field.isEmpty()&&"ok".equals(reading.opt("state")))number(state,field,reading,"value",false);
  }
  JSONObject gsm=object(io,"gsm-state");Double level=numeric(gsm.opt("level"),false);if(level!=null&&level>=0&&level<=31)state.put("gsm_level",level*10/31);
  String operator=name(gsm,"operator","");if(!operator.isEmpty())state.put("sim_1_vendor",operator);
  Double balance=numeric(io.opt("balance-value"),true);if(balance!=null)state.put("balance",obj("value",balance));
  return new Vehicle(id,name(raw,"name",name(modern,"name","Автомобиль ZONT")),state,commands);
 }
 static Long bits(Object raw){if(!(raw instanceof Number)&&!(raw instanceof String))return null;String s=String.valueOf(raw);if(!s.matches("[0-9]{1,19}"))return null;try{return Long.parseLong(s);}catch(NumberFormatException e){return null;}}
 static boolean bit(long n,int bit){return (n&(1L<<bit))!=0;}
 static Vehicle pandora(JSONObject raw,JSONObject stats)throws JSONException{return pandora(raw,stats,null);}
 static Vehicle pandora(JSONObject raw,JSONObject stats,JSONObject times)throws JSONException{
  String id=id(raw.opt("id"));if(id.isEmpty()||!"alarm".equals(raw.opt("type")))return null;
  JSONObject state=new JSONObject();Set<String> commands=new HashSet<>();
  if(stats!=null){
   toggle(state,"connection_state",bitBoolean(stats.opt("online")),"Connected","Disconnected");
   stats=pandoraStats(stats);
   long measured=epochMillis(stats.opt("state_utc"));if(measured>0)state.put("provider_state_at",measured);
   Object remains=stats.opt("engine_remains");if(remains instanceof Integer&&(Integer)remains>=0&&(Integer)remains<=1440)state.put("remote_start_remaining_minutes",remains);
   long online=epochMillis(times==null?stats.opt("online_utc"):times.opt("online"));if(online>0)state.put("provider_online_at",online);
   long command=epochMillis(times==null?stats.opt("command_utc"):times.opt("command"));if(command>0)state.put("provider_command_at",command);
   String[][] fields={{"accum_voltage","voltage"},{"inside_temp","cabin_temp"},{"outside_temp","out_temp"},{"engine_temp","engine_temp"},{"rpm","engine_rpm"},{"speed","speed"},{"route","mileage"}};
   for(String[] pair:fields){double min=Arrays.asList("rpm","speed","route","accum_voltage").contains(pair[0])?0:-Double.MAX_VALUE;number(state,pair[0],stats.opt(pair[1]),true,min,Double.MAX_VALUE);}
   coords(state,stats.opt("x"),stats.opt("y"),true);number(state,"fuel_percent",stats.opt("fuel"),true,0,100);
   Long mask=bits(stats.opt("bit_state_1"));if(mask!=null){
    guard(state,bit(mask,0));toggle(state,"alarm",bit(mask,1),"On","Off");
    state.put("engine_running",bit(mask,2));state.put("remote_start",bit(mask,4));toggle(state,"ignition_switch",bit(mask,3),"EngineOn","EngineOff");
    String[] doors={"driver_door","front_pass_door","rear_left_door","rear_right_door","trunk","hood"};
    for(int i=0;i<doors.length;i++)toggle(state,doors[i],bit(mask,21+i),"Open","Close");
    guardCommands(commands);
    JSONObject features=object(raw,"features");if(feature(features,"autostart")&&!feature(features,"no_autorun")){engineCommands(commands);commands.add("autolaunch_extend");}
    if(feature(features,"trunk"))commands.add("trunk_open");
    // Upstream exposes a momentary horn on alarm devices. No invented stop RPC.
    commands.add("search_on");
    if(feature(features,"heater")&&!feature(features,"no_heat")&&!feature(features,"nav12")){commands.add("heater_on");commands.add("heater_off");}
   }
  }
  return new Vehicle(id,name(raw,"name","Автомобиль Pandora"),state,commands);
 }
 static JSONObject zontCommand(String id,String action)throws JSONException{
  if(id(id).isEmpty()||!Arrays.asList(ACTIONS).contains(action))throw new IllegalArgumentException("Invalid command");
  if(action.startsWith("guard_"))return obj("device_id",Long.parseLong(id),"portname","guard-state","type","string","value",action.endsWith("_on")?"enabled":"disabled");
  if(!action.equals("autolaunch_on")&&!action.equals("autolaunch_off"))throw new IllegalArgumentException("Unsupported ZONT command");
  return obj("device_id",Long.parseLong(id),"portname","auto-ignition","type","auto-ignition","value",obj("state",action.endsWith("_on")?"engine":"disabled"));
 }
 static boolean zontExtraAllowed(Vehicle v,String action){
  if(v==null||!v.commands.contains(action))return false;
  if("siren_on".equals(action)||"siren_off".equals(action))return v.state.opt("siren") instanceof Boolean;
  return "autolaunch_combined".equals(action)&&Boolean.TRUE.equals(v.state.opt("zont_combined_supported"))&&Boolean.TRUE.equals(v.state.opt("zont_autostart_idle"));
 }
 static JSONObject zontExtraCommand(Vehicle v,String action)throws JSONException{
  if(!zontExtraAllowed(v,action))throw new IllegalArgumentException("ZONT action unavailable");
  if(action.startsWith("siren_"))return obj("device_id",Long.parseLong(v.id),"portname","siren","type","bool","value","siren_on".equals(action));
  return obj("device_id",Long.parseLong(v.id),"portname","auto-ignition","type","auto-ignition","value",obj("state","enabled"));
 }
 static boolean zontHeaterAllowed(Vehicle v,String action){
  if(v==null||!Arrays.asList("heater_on","heater_off").contains(action)||!v.commands.contains(action))return false;
  Object port=v.state.opt("zont_heater_port");
  return "webasto".equals(port)||"auto-ignition".equals(port)&&Boolean.FALSE.equals(v.state.opt("engine_running"))&&(action.equals("heater_on")?"idle":"heater_only").equals(v.state.opt("zont_heater_session"));
 }
 static JSONObject zontHeaterCommand(Vehicle v,String action)throws JSONException{
  if(!zontHeaterAllowed(v,action))throw new IllegalArgumentException("Heater-only action unavailable");
  if("auto-ignition".equals(v.state.opt("zont_heater_port")))return obj("device_id",Long.parseLong(v.id),"portname","auto-ignition","type","auto-ignition","value",obj("state",action.equals("heater_on")?"webasto":"disabled"));
  return obj("device_id",Long.parseLong(v.id),"portname","webasto","type","bool","value",action.equals("heater_on"));
 }
 static JSONObject starlineCommand(Vehicle vehicle,String action)throws JSONException{
  String field=vehicle.starControls.get(action);
  if(field==null||!Arrays.asList(ACTIONS).contains(action))throw new IllegalArgumentException("Unsupported StarLine command");
  boolean toggle="arm".equals(field)||"ign".equals(field)||"webasto".equals(field)||"dvr".equals(field);
  return obj("type",field,field,toggle?(action.endsWith("_on")?1:0):1);
 }
 // Extension reuses a start command only when a current remote run is observed.
 static boolean extendAllowed(Vehicle v,long now){
  if(v==null||!v.commands.contains("autolaunch_extend")||!Boolean.TRUE.equals(v.state.opt("remote_start")))return false;
  if(v.state.has("remote_until")){long until=v.state.optLong("remote_until",0);long remaining=until-now/1000;return Boolean.TRUE.equals(v.state.opt("engine_running"))&&remaining>0&&remaining<300&&v.state.optInt("zont_firmware_build",-1)>=236;}
  return !v.state.has("engine_running")||Boolean.TRUE.equals(v.state.opt("engine_running"));
 }
 static boolean extendCommandAllowed(Vehicle v,String provider,long now,long elapsed){
  if(!extendAllowed(v,now))return false;
  AutostartState live=autostart(v,provider,now,elapsed);
  if(STARLINE.equals(provider)&&(live.seconds==null||live.seconds<=AutostartState.STARLINE_REUSE_MARGIN_SECONDS))return false;
  long coarseAt=PANDORA.equals(provider)?measuredAt(v,provider,"remote_start_remaining_minutes",0):0;
  return AutostartState.canExtend(live.connected,Boolean.TRUE.equals(live.active),live.seconds,ZONT.equals(provider),live.minutes,
   coarseAt>0&&coarseAt<=now?now-coarseAt:-1);
 }
 static JSONObject zontExtension(Vehicle v,long now)throws JSONException{
  if(!extendAllowed(v,now)||!v.state.has("remote_until"))throw new IllegalArgumentException("No active remote start timer");
  return obj("device_id",Long.parseLong(v.id),"portname","auto-ignition","type","auto-ignition","value",obj("state","delay","time",300));
 }
 static int pandoraCommand(String action){switch(action){case "guard_on":return 1;case "guard_off":return 2;case "autolaunch_on":return 4;case "autolaunch_off":return 8;case "autolaunch_extend":return 4;case "trunk_open":return 35;case "search_on":return 23;case "heater_on":return 21;case "heater_off":return 22;default:throw new IllegalArgumentException("Invalid command");}}
}
