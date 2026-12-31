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
 // Provider display tolerances are deliberately not command proof. Rounded seconds at/before
 // the dispatch are ambiguous, and a future provider clock must never claim completion.
 static long externalProofAt(Vehicle v,String provider,String field){
  if(v==null)return 0;
  if(STARLINE.equals(provider))return starlineProofAt(v,field);
  if(PANDORA.equals(provider))return object(v.state,"provider_future_on_receipt").optBoolean(PandoraStreamState.rawField(field))?0:measuredAt(v,PANDORA,field,0);
  return 0;
 }
 static boolean externalCommandProof(Vehicle v,String provider,String field,long baseline,long sent,long received){
  long at=externalProofAt(v,provider,field);
  return sent>0&&received>sent&&at>sent&&at<=received&&at>baseline;
 }
 /** Readout only, scoped to field-timed Pandora telemetry. No command/session proof. */
 static boolean observedPandoraRunningAfter(Vehicle v,String provider,long after,long now){
  if(v==null||!PANDORA.equals(provider)||v.state.optJSONObject("provider_field_at")==null||after<=0||after>=now)return false;
  long rpmAt=externalProofAt(v,provider,"rpm"),engineAt=externalProofAt(v,provider,"engine_running");
  int rpm=VehicleSafety.rpm(v.state.optString("rpm",""));Boolean engine=bool(v.state.opt("engine_running"));
  long positive=0;
  if(rpm>0&&rpmAt>after&&HaVehicleLink.currentStamp(rpmAt,now))positive=rpmAt;
  if(Boolean.TRUE.equals(engine)&&engineAt>after&&HaVehicleLink.currentStamp(engineAt,now))positive=Math.max(positive,engineAt);
  if(positive<=0)return false;
  if(rpm==0&&(rpmAt<=0||rpmAt>=positive))return false;
  if(Boolean.FALSE.equals(engine)&&(engineAt<=0||engineAt>=positive))return false;
  return true;
 }
 static boolean postCommandSample(Vehicle v,String field,long sent,long now){
  return externalCommandProof(v,PANDORA,field,0,sent,now);
 }
 static boolean commandFresh(Vehicle v,String provider,long now){
  if(STARLINE.equals(provider))return starlineFresh(v.activity,now);
  if(PANDORA.equals(provider))return pandoraFresh(v,now);
  return true; // ZONT legacy IO does not report a measurement timestamp.
 }
 static long measuredAt(Vehicle v,String provider,String field,long received){
  if(PANDORA.equals(provider)&&"connection".equals(field))return v.state.optLong("provider_presence_at",v.state.optLong("provider_online_at",0));
  if(PANDORA.equals(provider)){
   JSONObject ages=v.state.optJSONObject("provider_field_at");
   if(ages!=null){String raw=PandoraStreamState.rawField(field);return ages.optLong(raw,0);}
   return v.state.optLong("provider_state_at",0);
  }
  if(STARLINE.equals(provider)){
   JSONObject ages=v.state.optJSONObject("starline_field_at");
   if(ages!=null)return ages.optLong(starlineFieldKey(field),0);
  }
  if(STARLINE.equals(provider)&&Arrays.asList("fuel_level","fuel_percent","odometer").contains(field))return v.state.optLong("starline_obd_at",0);
  if(STARLINE.equals(provider)&&Arrays.asList("remote_start","engine_running","ignition","program_neutral").contains(field))return v.state.optLong("starline_state_at",v.activity);
  if(ZONT.equals(provider)&&ZontGps.field(field))return v.state.optLong("provider_gps_at",0);
  if(ZONT.equals(provider)&&"battery_voltage".equals(field))return v.state.optLong("provider_voltage_at",0);
  if(ZONT.equals(provider)&&v.state.has("provider_io_field_at"))return object(v.state,"provider_io_field_at").optLong(zontField(field),0);
  return received;
 }
 // ZONT documented Delta-time Array: positive absolute timestamp, negative offset.
 static JSONObject zontVoltage(JSONObject response,long now)throws JSONException{
  JSONObject observation=zontVoltageObservation(response,now);
  return observation!=null&&observation.has("value")&&now-observation.getLong("at")<=660000?observation:null;
 }
 static JSONObject mergeZontVoltage(JSONObject prior,JSONObject response,long now)throws JSONException{
  JSONObject sample=zontVoltageObservation(response,now);
  if(sample==null)return prior;
  if(prior==null)return sample;
  long at=sample.getLong("at"),old=prior.getLong("at");
  if(at<old)return prior;
  if(at>old)return sample;
  if(!prior.has("value"))return prior;
  return sample.has("value")&&Double.compare(sample.getDouble("value"),prior.getDouble("value"))==0?prior:obj("at",at);
 }
 private static JSONObject zontVoltageObservation(JSONObject response,long now)throws JSONException{
  if(response==null||!Boolean.TRUE.equals(response.opt("ok")))return null;
  JSONArray samples=object(response,"ztc_state").optJSONArray("voltage");if(samples==null)return null;
  long stamp=0,acceptedAt=0;Double voltage=null;
  for(int i=0;i<samples.length();i++){
   JSONArray pair=samples.optJSONArray(i);if(pair==null||pair.length()!=2)return null;
   Object raw=pair.opt(0);if(!(raw instanceof Integer)&&!(raw instanceof Long))return null;
   long delta=((Number)raw).longValue();long next;
   if(delta>0&&delta<4102444800L)next=delta;
   else if(delta<0&&delta>=-4102444800L&&stamp>0)next=stamp-delta;
   else return null;
   if(next<stamp||next>=4102444800L)return null;
   stamp=next;Object rawValue=pair.opt(1);Double parsed=numeric(rawValue,false);
   if(stamp*1000L<=now&&(parsed!=null&&parsed>=0||TecelModel.unavailable(rawValue))){
    if(stamp>acceptedAt){acceptedAt=stamp;voltage=parsed;}
    else if(!java.util.Objects.equals(voltage,parsed))voltage=null;
   }
  }
  if(acceptedAt<=0)return null;
  return voltage!=null?obj("value",voltage,"at",acceptedAt*1000L):obj("at",acceptedAt*1000L);
 }
 static JSONObject pandoraStats(JSONObject original)throws JSONException{
  JSONObject stats=new JSONObject(original.toString());
  for(String layer:new String[]{"can","heater"}){JSONObject nested=original.optJSONObject(layer);if(nested!=null){Iterator<String> it=nested.keys();while(it.hasNext()){String k=it.next();stats.put(k,nested.opt(k));}}}
  return stats;
 }
 // The observation clocks also record explicit invalidations; absence never creates a tombstone.
 static String starlineFieldKey(String field){
  switch(field){
   case "ignition":return "ignition_switch";
   case "odometer":return "route";
   case "temperature":return "inside_temp";
   case "engine_temperature":return "engine_temp";
   case "outside_temperature":return "outside_temp";
   case "battery_voltage":return "accum_voltage";
   case "latitude":case "longitude":return "geo";
   case "satellites":return "geo_ext";
   case "sim_balance":return "balance";
   case "connection":return "connection_state";
   default:return field;
  }
 }
 // Display-only tie breaker. Do not feed snapshot provenance into command authorization.
 static int widgetRank(Vehicle v,String provider,String key){
  if(STARLINE.equals(provider)&&starlineFieldKnown(v,key))
   return object(v.state,"starline_field_precise").optBoolean(starlineFieldKey(key))?2:1;
  if("pandora".equals(provider)&&object(v.state,"provider_field_at").has(PandoraStreamState.rawField(key)))
   return object(v.state,"provider_stream_fields").optBoolean(PandoraStreamState.rawField(key))?2:1;
  // Voltage collisions at the same provider clock are resolved to a tombstone in
  // mergeZontVoltage. Only the canonical stamped series may withdraw widget paint.
  if(ZONT.equals(provider)&&"battery_voltage".equals(key)&&v.state.optLong("provider_voltage_at",0)>0&&!v.state.optBoolean("provider_voltage_expired"))return 1;
  return 0;
 }
 static boolean starlineFieldKnown(Vehicle v,String field){
  JSONObject ages=v.state.optJSONObject("starline_field_at");
  return ages!=null&&ages.has(starlineFieldKey(field));
 }
 static long starlineProofAt(Vehicle v,String field){
  JSONObject precise=v.state.optJSONObject("starline_field_precise");
  return precise!=null&&precise.optBoolean(starlineFieldKey(field),false)&&!object(v.state,"starline_future_on_receipt").optBoolean(starlineFieldKey(field))?
    measuredAt(v,STARLINE,field,0):0;
 }
 static void starlineObserved(JSONObject projected,String key,long at,boolean precise)throws JSONException{
  JSONObject ages=projected.optJSONObject("starline_field_at"),quality=projected.optJSONObject("starline_field_precise");
  if(ages==null){ages=new JSONObject();projected.put("starline_field_at",ages);}
  if(quality==null){quality=new JSONObject();projected.put("starline_field_precise",quality);}
  ages.put(key,at);quality.put(key,precise);
 }
 static void markFutureFields(JSONObject state,long received)throws JSONException{
  JSONObject block=object(state,"starline_future_on_receipt"),ages=object(state,"starline_field_at");
  Iterator<String> fields=ages.keys();while(fields.hasNext()){String k=fields.next();if(ages.optLong(k)>received)block.put(k,true);}
  if(block.length()>0)state.put("starline_future_on_receipt",block);
 }
 static boolean starlineUnavailable(Object value){
  return value==JSONObject.NULL||value instanceof String&&"unavailable".equalsIgnoreCase(((String)value).trim());
 }
 static boolean starlineHasPreciseFields(JSONObject projected){
  JSONObject quality=object(projected,"starline_field_precise");Iterator<String> keys=quality.keys();
  while(keys.hasNext())if(quality.optBoolean(keys.next(),false))return true;
  return false;
 }
 static void starlinePresence(JSONObject projected,JSONObject original,String raw,long at,boolean precise,String... fields)throws JSONException{
  if(!original.has(raw))return;
  // Only an accepted typed value or a dated explicit unavailable marker is an observation.
  // An unknown enum, wrong type or out-of-range value must not erase a field or raise its watermark.
  boolean unavailable=at>0&&starlineUnavailable(original.opt(raw));
  for(String field:fields)if(projected.has(field)||unavailable)starlineObserved(projected,field,at,precise);
 }
 // Independent provider values are ordered by their own clock. A same-time detailed measurement
 // has precedence over an account activity projection; equal conflicting replay cannot replace it.
 static boolean sameProjection(Object a,Object b){
  if(a==b)return true;
  if(a instanceof JSONObject&&b instanceof JSONObject){
   JSONObject x=(JSONObject)a,y=(JSONObject)b;if(x.length()!=y.length())return false;
   Iterator<String> i=x.keys();while(i.hasNext()){String k=i.next();if(!y.has(k)||!sameProjection(x.opt(k),y.opt(k)))return false;}return true;
  }
  if(a instanceof JSONArray&&b instanceof JSONArray){
   JSONArray x=(JSONArray)a,y=(JSONArray)b;if(x.length()!=y.length())return false;
   for(int i=0;i<x.length();i++)if(!sameProjection(x.opt(i),y.opt(i)))return false;return true;
  }
  if(a instanceof Number&&b instanceof Number)try{return new java.math.BigDecimal(a.toString()).compareTo(new java.math.BigDecimal(b.toString()))==0;}catch(NumberFormatException invalid){return false;}
  return Objects.equals(a,b);
 }
 static void starlineVehiclePresence(JSONObject state,Boolean online,long activity,long receipt)throws JSONException{
  if(online==null||activity<=0||activity>receipt)return;
  state.put("starline_presence_online",online).put("starline_presence_activity_at",activity).put("starline_presence_at",receipt);
 }
 static void mergeStarlinePresence(JSONObject out,JSONObject patch)throws JSONException{
  Boolean next=bool(patch.opt("starline_presence_online"));long activity=patch.optLong("starline_presence_activity_at",0),receipt=patch.optLong("starline_presence_at",0);
  Boolean prior=bool(out.opt("starline_presence_online"));long oldActivity=out.optLong("starline_presence_activity_at",0);
  if(next==null||receipt<=0||activity<=0||activity>receipt||prior!=null&&(activity<oldActivity||activity==oldActivity&&(Objects.equals(prior,next)||next)))return;
  starlineVehiclePresence(out,next,activity,receipt);
 }
 static JSONObject mergeStarlineFields(JSONObject before,JSONObject patch)throws JSONException{
  JSONObject out=new JSONObject(before.toString());
  mergeStarlinePresence(out,patch);
  JSONObject ages=patch.optJSONObject("starline_field_at"),precise=patch.optJSONObject("starline_field_precise");
  if(ages!=null){
   Iterator<String> keys=ages.keys();
   while(keys.hasNext()){
    String key=keys.next();long newer=ages.optLong(key),older=object(out,"starline_field_at").optLong(key);
    boolean known=object(out,"starline_field_at").has(key),exact=precise!=null&&precise.optBoolean(key,false),
      oldExact=object(out,"starline_field_precise").optBoolean(key,false);
    Object value=patch.opt(key),previous=out.opt(key);
    boolean same=sameProjection(value,previous);
    // ts_activity is a proxy for account row ordering, not a physical field measurement.
    // Repeated identical account reads cannot renew the clock of the retained observation.
    boolean timerDecrease="starline_timer_raw".equals(key)&&exact&&oldExact&&value instanceof Integer&&previous instanceof Integer&&
      (Integer)value<(Integer)previous;
    boolean measuredInvalidation=exact&&oldExact&&value==null&&previous!=null;
    if(known&&(!exact&&same&&value!=null||newer<older||newer==older&&(!exact||oldExact)&&!timerDecrease&&!measuredInvalidation))continue;
    if(value==null||value==JSONObject.NULL)out.remove(key);else out.put(key,value);
    starlineObserved(out,key,newer,exact);
    boolean blocked=object(patch,"starline_future_on_receipt").optBoolean(key)||newer==older&&object(out,"starline_future_on_receipt").optBoolean(key);
    JSONObject b=object(out,"starline_future_on_receipt");if(blocked)b.put(key,true);else b.remove(key);
    if(b.length()>0)out.put("starline_future_on_receipt",b);else out.remove("starline_future_on_receipt");
   }
  }
  for(String key:new String[]{"starline_state_at","starline_obd_at"})
   if(patch.has(key))out.put(key,Math.max(out.optLong(key),patch.optLong(key)));
  return out;
 }
 static JSONObject starlineObd(JSONObject response,String device,long now)throws JSONException{
  JSONObject data=response.optJSONObject("data");if(data==null||!device.equals(id(data.opt("device_id"))))return null;
  JSONObject obd=data.optJSONObject("obd");if(obd==null)return null;
  long at=epochMillis(obd.opt("ts"));if(at<=0||at>now+30000)return null;
  JSONObject values=new JSONObject();
  for(String[] pair:new String[][]{{"fuel_level","fuel_litres"},{"fuel_percent","fuel_percent"},{"route","mileage"}}){
   if(!obd.has(pair[1]))continue;
   number(values,pair[0],obd.opt(pair[1]),false,0,"fuel_percent".equals(pair[0])?100:Double.MAX_VALUE);
   starlinePresence(values,obd,pair[1],at,true,pair[0]);
  }
  markFutureFields(values,now);
  if(starlineHasPreciseFields(values))values.put("starline_obd_at",at);
  return values;
 }
 static void cacheStarlineObd(Map<String,JSONObject> cache,String id,JSONObject sample)throws JSONException{
  // Missing response/optional read error is not a measurement or revoked capability.
  if(sample!=null)cache.put(id,mergeStarlineFields(cache.getOrDefault(id,new JSONObject()),sample));
 }
 static void attachStarlineObd(Vehicle v,JSONObject sample)throws JSONException{
  if(sample==null)return;
  JSONObject merged=mergeStarlineFields(v.state,sample);
  Iterator<String> keys=object(sample,"starline_field_at").keys();
  while(keys.hasNext()){String k=keys.next();if(merged.has(k))v.state.put(k,merged.opt(k));else v.state.remove(k);}
  for(String k:new String[]{"starline_field_at","starline_field_precise","starline_future_on_receipt","starline_obd_at"})if(merged.has(k))v.state.put(k,merged.opt(k));
 }
 static void clearStarlineObd(Vehicle v){
  for(String field:new String[]{"fuel_level","fuel_percent","route"}){
   v.state.remove(field);object(v.state,"starline_field_at").remove(field);object(v.state,"starline_field_precise").remove(field);
  }
  v.state.remove("starline_obd_at");
 }
 static long starlineActivity(JSONObject raw){Double seconds=numeric(raw.opt("ts_activity"),true);return seconds!=null&&seconds>0&&seconds<4102444800L?(long)(seconds*1000):0;}
 static boolean starlineFresh(long activity,long now){return activity>0&&now-activity>=-30000&&now-activity<=660000;}
 static void retainOwnedStarlineCatalog(JSONArray own,Map<String,?> catalog,Map<String,?> expires){
  Set<String> eligible=new HashSet<>();
  for(int i=0;i<own.length();i++){
   JSONObject row=own.optJSONObject(i);if(row==null||!contains(row.optJSONArray("functions"),"state"))continue;
   String id=id(row.opt("device_id"));if(!id.isEmpty())eligible.add(id);
  }
  catalog.keySet().retainAll(eligible);expires.keySet().retainAll(eligible);
 }
 static Map<String,String> starlineControls(JSONObject raw,boolean owned){
  Map<String,String> out=new HashMap<>();
  if(!owned||!contains(raw.optJSONArray("functions"),"state"))return out;
  Set<String> types=new HashSet<>();Object controls=raw.opt("controls");
  if(controls instanceof JSONArray){JSONArray items=(JSONArray)controls;for(int i=0;i<items.length();i++){Object value=items.opt(i);if(value instanceof String)types.add((String)value);else if(value instanceof JSONObject&&((JSONObject)value).opt("type") instanceof String)types.add(((JSONObject)value).optString("type"));}}
  else if(controls instanceof JSONObject){JSONObject items=(JSONObject)controls;Iterator<String> it=items.keys();while(it.hasNext()){String k=it.next();if(items.opt(k) instanceof JSONObject)types.add(k);}}
  String[][] mapping={{"guard_on","arm","arm_start"},{"guard_off","arm","arm_stop"},{"autolaunch_on","ign","ign_start"},{"autolaunch_off","ign","ign_stop"}};
  // State bits determine current observations, not the current authenticated catalogue's grants.
  for(String[] m:mapping){if(types.contains(m[1]))out.put(m[0],m[1]);else if(types.contains(m[2]))out.put(m[0],m[2]);}
  // A declared native start command can support Extend; actual dispatch still requires a live active timer.
  if(types.contains("ign_start"))out.put("autolaunch_extend","ign_start");
  if(types.contains("disarm_trunk"))out.put("trunk_open","disarm_trunk");
  if(types.contains("poke"))out.put("search_on","poke");
  if(types.contains("dvr")){out.put("video_on","dvr");out.put("video_off","dvr");}
  if(types.contains("webasto")){out.put("heater_on","webasto");out.put("heater_off","webasto");}
  else{if(types.contains("webasto_on"))out.put("heater_on","webasto_on");if(types.contains("webasto_off"))out.put("heater_off","webasto_off");}
  return out;
 }
 static Vehicle starline(JSONObject raw,boolean owned)throws JSONException{
  String id=id(raw.opt("device_id"));if(id.isEmpty())return null;
  Boolean online=bitBoolean(raw.opt("status"));
  long now=System.currentTimeMillis();
  long activity=starlineActivity(raw),physical=epochMillis(object(raw,"car_state").opt("ts"));
  if(activity>now+30000)activity=0;
  if(physical>now+30000)physical=0;
  JSONObject state=new JSONObject(),car=object(raw,"car_state");Set<String> commands=new HashSet<>();
  toggle(state,"connection_state",online,"Connected","Disconnected");
  starlineVehiclePresence(state,online,activity,now);
  starlinePresence(state,raw,"status",activity,false,"connection_state");
  starlineStateProjection(state,car,physical>0?physical:activity,physical>0);
  markFutureFields(state,now);
  if(physical>0&&starlineHasPreciseFields(state))state.put("starline_state_at",physical);
  number(state,"accum_voltage",raw.opt("battery"),false,0,100);number(state,"inside_temp",raw,"ctemp",false);number(state,"engine_temp",raw,"etemp",false);
  for(String[] p:new String[][]{{"battery","accum_voltage"},{"ctemp","inside_temp"},{"etemp","engine_temp"}})
   starlinePresence(state,raw,p[0],activity,false,p[1]);
  JSONObject position=object(raw,"position");
  if(position.has("x")&&position.has("y"))coords(state,position.opt("x"),position.opt("y"),false);
  boolean unavailablePosition=activity>0&&starlineUnavailable(raw.opt("position"));
  // A location is a complete pair. A malformed half is ignored; an explicitly unavailable
  // axis invalidates that pair only, and the independent satellite reading is preserved.
  if(state.has("geo")||unavailablePosition||activity>0&&(starlineUnavailable(position.opt("x"))||starlineUnavailable(position.opt("y"))))
   starlineObserved(state,"geo",activity,false);
  Double sats=numeric(position.opt("sat_qty"),false);if(sats!=null&&sats>=0)state.put("geo_ext",obj("gnss_sat_used",sats));
  if(unavailablePosition)starlineObserved(state,"geo_ext",activity,false);
  else starlinePresence(state,position,"sat_qty",activity,false,"geo_ext");
  Double gsm=numeric(raw.opt("gsm_lvl"),false);if(Boolean.TRUE.equals(online)&&gsm!=null&&gsm>=1&&gsm<=30)state.put("gsm_level",(gsm-1)*10/29);
  starlinePresence(state,raw,"gsm_lvl",activity,false,"gsm_level");
  JSONObject balanceRoot=object(raw,"balance"),balance=object(balanceRoot,"active");
  Double b=numeric(balance.opt("value"),false);if(b!=null)state.put("balance",obj("value",b));
  if(activity>0&&(starlineUnavailable(raw.opt("balance"))||starlineUnavailable(balanceRoot.opt("active"))))
   starlineObserved(state,"balance",activity,false);
  else starlinePresence(state,balance,"value",activity,false,"balance");
  Map<String,String> controls=starlineControls(raw,owned);commands.addAll(controls.keySet());
  return new Vehicle(id,name(raw,"alias","Автомобиль StarLine"),state,commands,controls,activity);
 }
 static Boolean starlineBit(Object value){
  if("0".equals(value))return Boolean.FALSE;
  if("1".equals(value))return Boolean.TRUE;
  return bool(value);
 }
 static void starlineEngineBits(JSONObject state,JSONObject car)throws JSONException{
  toggle(state,"ignition_switch",starlineBit(car.opt("run")),"EngineOn","EngineOff");
  for(String[] pair:new String[][]{{"ign","engine_running"},{"r_start","remote_start"},{"neutral","program_neutral"}}){
   Boolean value=starlineBit(car.opt(pair[0]));if(value!=null)state.put(pair[1],value);
  }
 }
 static void starlineStateProjection(JSONObject state,JSONObject car,long stamp,boolean precise)throws JSONException{
  starlineEngineBits(state,car);guard(state,starlineBit(car.opt("arm")));
  toggle(state,"hood",bool(car.opt("hood")),"Open","Close");toggle(state,"trunk",bool(car.opt("trunk")),"Open","Close");
  toggle(state,"alarm",bool(car.opt("alarm")),"On","Off");toggle(state,"parking_brake",bool(car.opt("hbrake")),"On","Off");
  if(car.opt("door") instanceof Boolean)state.put("doors",car.opt("door"));
  Object timer=car.opt("r_start_timer");
  if(timer instanceof Integer&&(Integer)timer>=0&&(Integer)timer<=86400)state.put("starline_timer_raw",timer);
  starlinePresence(state,car,"arm",stamp,precise,"guard","central_lock","central_lock_source");
  for(String[] pair:new String[][]{{"run","ignition_switch"},{"ign","engine_running"},{"r_start","remote_start"},
    {"neutral","program_neutral"},{"hood","hood"},{"trunk","trunk"},{"alarm","alarm"},{"hbrake","parking_brake"},
    {"door","doors"},{"r_start_timer","starline_timer_raw"}})
   starlinePresence(state,car,pair[0],stamp,precise,pair[1]);
 }
 /** Selected-vehicle detail is a patch; it never carries command grants. */
 static Vehicle starlineDetail(Vehicle before,JSONObject reply,long now)throws JSONException{
  if(before==null||reply==null)return null;
  JSONObject data=reply.optJSONObject("data");if(data==null||!before.id.equals(id(data.opt("device_id"))))return null;
  JSONObject car=data.optJSONObject("state");
  long activity=epochMillis(data.opt("activity_ts")),measured=car==null?0:epochMillis(car.opt("ts"));
  if(measured<=0||measured>now+30000||activity>now+30000)return null;
  JSONObject patch=new JSONObject();
  Object status=data.opt("status");
  if(status instanceof Integer&&((Integer)status==1||(Integer)status==2))
   {toggle(patch,"connection_state",(Integer)status==1,"Connected","Disconnected");starlineVehiclePresence(patch,(Integer)status==1,activity,now);}
  if(activity>0)starlinePresence(patch,data,"status",activity,false,"connection_state");
  starlineStateProjection(patch,car,measured,true);
  markFutureFields(patch,now);
  if(starlineHasPreciseFields(patch))patch.put("starline_state_at",measured);
  JSONObject state=mergeStarlineFields(before.state,patch);
  return new Vehicle(before.id,before.name,state,before.commands,before.starControls,Math.max(activity,before.activity));
 }
 /** Account rows supply current permissions independently of carried telemetry. */
 static Vehicle reconcileStarline(Vehicle prior,Vehicle incoming)throws JSONException{
  if(prior==null||!prior.id.equals(incoming.id))return incoming;
  JSONObject state=mergeStarlineFields(prior.state,incoming.state);
  return new Vehicle(incoming.id,incoming.name,state,incoming.commands,incoming.starControls,Math.max(incoming.activity,prior.activity));
 }
 // Read-only vehicle status with two independent clocks. Receipt of a cloud read
 // is not a measurement; provider status has its documented scoped clock only.
 static HaVehicleLink.Snapshot presenceSnapshot(Vehicle v,String provider,long now){
  if(v==null)return new HaVehicleLink.Snapshot(false,0,0);
  long physical=0;
  for(String key:new String[]{"guard","ignition","engine_running","rpm","speed","battery_voltage"}){
   if(STARLINE.equals(provider)&&(!object(v.state,"starline_field_precise").optBoolean(starlineFieldKey(key))||object(v.state,"starline_future_on_receipt").optBoolean(starlineFieldKey(key))))continue;
   if(PANDORA.equals(provider)&&object(v.state,"provider_future_on_receipt").optBoolean(PandoraStreamState.rawField(key)))continue;
   if(ZONT.equals(provider)&&!"battery_voltage".equals(key))continue;
   String field="ignition".equals(key)?"ignition_switch":"battery_voltage".equals(key)?"accum_voltage":key;
   Object value=v.state.opt(field);
   boolean present="guard".equals(key)?"SafeGuardOn".equals(value)||"SafeGuardOff".equals(value):
      "ignition".equals(key)?"EngineOn".equals(value)||"EngineOff".equals(value):
      "engine_running".equals(key)?value instanceof Boolean:numeric(value,true)!=null;
   if(!present)continue;
   long at=measuredAt(v,provider,key,0);
   if(at>0&&at<=now)physical=Math.max(physical,at);
  }
  long statusAt=measuredAt(v,provider,"connection",0);
  String status=v.state.optString("connection_state");
  if(PANDORA.equals(provider)&&v.state.has("provider_presence_at")){
    Boolean explicit=bool(v.state.opt("provider_presence_online"));
    status=explicit==null?"":explicit?"Connected":"Disconnected";
  }
  long activity=0;
  if(STARLINE.equals(provider)){
    Boolean explicit=bool(v.state.opt("starline_presence_online"));
    activity=v.state.optLong("starline_presence_activity_at",0);statusAt=v.state.optLong("starline_presence_at",0);
    status=explicit==null||activity<=0||activity>statusAt?"":explicit?"Connected":"Disconnected";
  }
  if(statusAt>now)statusAt=0;
  // online_utc may be a transition clock, so old true never acts as live.
  return new HaVehicleLink.Snapshot(true,physical,physical,
    "Disconnected".equals(status)?statusAt:0,0,"Connected".equals(status)?statusAt:0,
    "Disconnected".equals(status)?activity:0,"Connected".equals(status)?activity:0);
 }
 static long presenceWindow(String provider){return PANDORA.equals(provider)?180000L:STARLINE.equals(provider)?660000L:AutostartState.SAMPLE_MS;}
 static HaVehicleLink.View presence(Vehicle v,String provider,long now){
  HaVehicleLink.Snapshot sample=presenceSnapshot(v,provider,now);
  return HaVehicleLink.presenceView(sample.latestAt,sample.offlineAt,sample.onlineAt,sample.onlineActivity,now,presenceWindow(provider));
 }
 // Explicit human Start is a bound capability, not a proof of vehicle state.
 // The stricter live reducer still owns Stop, Extend, display and observations.
 static int manualEngineAction(Vehicle v,String provider,long now,long elapsed){return manualEngineAction(v,provider,now,elapsed,true);}
 static HaVehicleLink.WidgetCacheAction widgetEngineAction(Vehicle v,String provider,long now,long elapsed){return new HaVehicleLink.WidgetCacheAction(manualEngineAction(v,provider,now,elapsed,false));}
 private static int manualEngineAction(Vehicle v,String provider,long now,long elapsed,boolean checkPresence){
  if(v==null||!(STARLINE.equals(provider)||PANDORA.equals(provider)||ZONT.equals(provider)))return AutostartState.NONE;
  AutostartState live=autostart(v,provider,now,elapsed);
  if(live.action()==AutostartState.STOP)return v.commands.contains("autolaunch_off")?AutostartState.STOP:AutostartState.NONE;
  JSONObject s=v.state;
  if(checkPresence&&presence(v,provider,now).blocksStart(AutostartState.START))return AutostartState.NONE;
  if(!v.commands.contains("autolaunch_on")||Boolean.TRUE.equals(s.opt("remote_start"))
      ||"starting".equals(s.opt("remote_start_phase"))||"on".equals(s.opt("remote_start_phase"))
      ||"blocked".equals(s.opt("remote_start_readiness"))
      ||(STARLINE.equals(provider)||PANDORA.equals(provider))&&"Open".equals(s.opt("hood")))return AutostartState.NONE;
  Boolean reported=bool(s.opt("engine_running"));String rpm=s.optString("rpm","");
  Boolean inferred=AutostartState.runningFromRpm(rpm,null);
  Boolean running=AutostartState.physical(reported,measuredAt(v,provider,"engine_running",0),rpm,measuredAt(v,provider,"rpm",0));
  if(Boolean.TRUE.equals(running)||running==null&&(Boolean.TRUE.equals(reported)||Boolean.TRUE.equals(inferred)))return AutostartState.NONE;
  return AutostartState.START;
 }
 static AutostartState autostart(Vehicle v,String provider,long now,long elapsed){
  if(v==null)return new AutostartState(null,null,null,null,AutostartState.Phase.UNKNOWN,AutostartState.Readiness.UNKNOWN,false,true,null,null);
  JSONObject s=v.state;
  boolean online="Connected".equals(s.opt("connection_state"))&&commandFresh(v,provider,now);
  long core=measuredAt(v,provider,"remote_start",now);
  boolean current=online&&AutostartState.recent(core,now,AutostartState.SAMPLE_MS);
  boolean ignitionCurrent=online&&AutostartState.recent(measuredAt(v,provider,"ignition",now),now,AutostartState.SAMPLE_MS);
  boolean neutralCurrent=online&&AutostartState.recent(measuredAt(v,provider,"program_neutral",now),now,AutostartState.SAMPLE_MS);
  Boolean active=current?bool(s.opt("remote_start")):null, neutral=neutralCurrent?bool(s.opt("program_neutral")):null;
  long physicalAt=measuredAt(v,provider,"engine_running",now),rpmAt=measuredAt(v,provider,"rpm",now);
  Boolean explicit=online&&AutostartState.recent(physicalAt,now,AutostartState.SAMPLE_MS)?bool(s.opt("engine_running")):null;
  String rpm=online&&AutostartState.recent(rpmAt,now,AutostartState.SAMPLE_MS)?s.optString("rpm"):"";
  Boolean running=AutostartState.physical(explicit,physicalAt,rpm,rpmAt);
  Boolean ignition=ignitionCurrent?"EngineOn".equals(s.opt("ignition_switch"))?Boolean.TRUE:"EngineOff".equals(s.opt("ignition_switch"))?Boolean.FALSE:null:null;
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
  JSONObject auto=object(io,"auto-ignition");
  if(Boolean.TRUE.equals(auto.opt("available"))){engineCommands(commands);if(fw>=236)commands.add("autolaunch_extend");
   JSONObject config=object(auto,"configuration");
   if(fw>=241&&Boolean.TRUE.equals(config.opt("engine"))&&Boolean.TRUE.equals(config.opt("webasto"))){commands.add("autolaunch_combined");state.put("zont_combined_supported",true);}
   Object status=auto.opt("state");
   if(status instanceof String&&state.opt("engine_running") instanceof Boolean)state.put("zont_autostart_idle","disabled".equals(status)&&Boolean.FALSE.equals(state.opt("engine_running")));
  }
  // Telemetry and command capability are separate contracts. A partial reply
  // can report the actual state/deadline without repeating "available".
  if(!auto.has("available")||Boolean.TRUE.equals(auto.opt("available"))){
   Object status=auto.opt("state"),motor=object(auto,"current_mode").opt("engine");
   if("disabled".equals(status)||Boolean.FALSE.equals(motor)&&Arrays.asList("webasto","webasto-confirmed","enabled").contains(status))state.put("remote_start",false);
   if("enabled".equals(status)&&Boolean.TRUE.equals(motor))state.put("remote_start",true);
   if("enabling".equals(status)||Arrays.asList("webasto","webasto-confirmed").contains(status)&&Boolean.TRUE.equals(motor))state.put("remote_start_phase","starting");
   long until=epochMillis(auto.opt("until"));if(until>0)state.put("remote_until",until/1000);
  }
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
 // ZONT legacy IO does not include physical measurement time. Preserve
 // receipt-of-field clocks independently and label carried observations as
 // carried; the previous catalogue / safety grants must never be copied.
 static String zontField(String field){
  switch(field){
  case "ignition":return "ignition_switch";
  case "connection":return "connection_state";
  case "temperature":return "inside_temp";
  case "outside_temperature":return "outside_temp";
  case "engine_temperature":return "engine_temp";
  case "sim_vendor":return "sim_1_vendor";
  case "sim_balance":return "balance";
  default:return field;
  }
 }
 static boolean zontFieldKnown(Vehicle v,String field){
  return object(v.state,"provider_io_field_at").has(zontField(field));
 }
 static boolean zontFieldObserved(Vehicle v,String field){
  return Boolean.TRUE.equals(object(v.state,"provider_io_observed").opt(zontField(field)));
 }
 // ZONT legacy reports IO observations, not vehicle measurement time. A carried value
 // may be displayed, but cannot independently attest to an action sent afterwards.
 static boolean zontCommandObservation(Vehicle v,String command,long sent,long now){
  if(v==null||sent<=0||now<sent)return false;
  boolean start="autolaunch_on".equals(command),stop="autolaunch_off".equals(command);
  String field=start||stop?"remote_start":command.startsWith("guard_")?"guard":"";
  if(field.isEmpty())return false;
  long at=measuredAt(v,ZONT,field,0);
  if(at<=sent||at>now)return false;
  if(start){
   long engine=measuredAt(v,ZONT,"engine_running",0);
   return Boolean.TRUE.equals(v.state.opt("remote_start"))&&Boolean.TRUE.equals(v.state.opt("engine_running"))
       &&engine>sent&&engine<=now&&(zontFieldObserved(v,field)||zontFieldObserved(v,"engine_running"));
  }
  return zontFieldObserved(v,field)&&(stop?Boolean.FALSE.equals(v.state.opt(field))
    :("guard_on".equals(command)?"SafeGuardOn":"SafeGuardOff").equals(v.state.opt(field)));
 }
 static Vehicle reconcileZont(Vehicle prior,JSONObject raw,JSONObject modern,long received)throws JSONException{
  // Never reuse another vehicle's evidence, privilege or temperature mapping.
  String id=id(raw.has("id")?raw.opt("id"):raw.opt("device_id"));
  if(prior!=null&&!prior.id.equals(id))prior=null;
  JSONObject effective=raw;
  Object rawSlots=TecelModel.component(raw,"temperature_conf.assignments");
  boolean newSlots=rawSlots instanceof JSONArray||TecelModel.unavailable(rawSlots);
  if(rawSlots instanceof JSONArray)for(int i=0;i<((JSONArray)rawSlots).length();i++){
   Object slot=((JSONArray)rawSlots).opt(i);
   if(!(slot instanceof String)&&!TecelModel.unavailable(slot)){newSlots=false;break;}
  }
  if(!newSlots&&prior!=null){
   JSONArray old=prior.state.optJSONArray("provider_temperature_slots");
   if(old!=null){
    effective=new JSONObject(raw.toString());
    JSONObject conf=effective.optJSONObject("temperature_conf");
    if(conf==null){conf=new JSONObject();effective.put("temperature_conf",conf);}
    conf.put("assignments",old);
   }
  }
  Vehicle live=zont(effective,modern);if(live==null)return null;
  JSONObject state=live.state,clocks=new JSONObject(),observed=new JSONObject();
  String[][] fields={{"guard","io.guard-state"},{"central_lock","io.guard-state"},{"central_lock_source","io.guard-state"},
    {"hood","io.hood"},{"trunk","io.trunk"},{"ignition_switch","io.ignition-state"},{"engine_running","io.engine-state"},
    {"doors","io.doors"},{"siren","io.siren"},{"gsm_level","io.gsm-state.level"},{"sim_1_vendor","io.gsm-state.operator"},{"balance","io.balance-value"}};
  for(String[] pair:fields)copyZontField(prior,state,clocks,observed,pair[0],TecelModel.touched(raw,pair[1])&&(state.has(pair[0])||TecelModel.unavailable(TecelModel.component(raw,pair[1]))),received);
  copyZontField(prior,state,clocks,observed,"connection_state",modern.has("online")&&(state.has("connection_state")||TecelModel.unavailable(modern.opt("online"))),received);
  // A partial config can omit engine:false without revoking that explicit restriction.
  Object configured=TecelModel.component(raw,"io.auto-ignition.configuration.engine");
  copyZontField(prior,state,clocks,observed,"zont_engine_enabled",configured instanceof Boolean,received);
  if(configured instanceof Boolean&&received>=clocks.optLong("zont_engine_enabled",0))
   state.put("zont_engine_enabled",configured);
  if(Boolean.FALSE.equals(state.opt("zont_engine_enabled")))state.put("remote_start_readiness","blocked");
  zontRemoteFields(prior,raw,state,clocks,observed,received);
  JSONArray slots=object(effective,"temperature_conf").optJSONArray("assignments"),readings=object(raw,"io").optJSONArray("temperature");
  if(slots!=null)state.put("provider_temperature_slots",slots);
  JSONArray oldSlots=prior==null?null:prior.state.optJSONArray("provider_temperature_slots");
  boolean remapped=newSlots&&(oldSlots==null||slots==null||!oldSlots.toString().equals(slots.toString()));
  for(String[] temp:new String[][]{{"inside_temp","cabin"},{"engine_temp","engine"},{"outside_temp","outside"}}){
   boolean touched=remapped||TecelModel.unavailable(TecelModel.component(raw,"io.temperature"));
   if(slots!=null&&readings!=null)for(int i=0;i<Math.min(slots.length(),readings.length());i++)if(temp[1].equals(slots.optString(i))){
    Object entry=readings.opt(i);JSONObject rec=readings.optJSONObject(i);
    touched|=state.has(temp[0])||TecelModel.unavailable(entry)||rec!=null&&(
      TecelModel.unavailable(rec.opt("state"))||Arrays.asList("error","disconnected").contains(rec.opt("state"))
      ||"ok".equals(rec.opt("state"))&&TecelModel.unavailable(rec.opt("value")));
   }
   copyZontField(prior,state,clocks,observed,temp[0],touched,received);
  }
  state.put("provider_io_field_at",clocks);state.put("provider_io_observed",observed);
  // This authenticated device row reports the existing port's state but may
  // omit its unchanged metadata. A complete row with NO such port, explicit
  // null/false/malformed available, loss of the device, or new API instance
  // never inherits the prior grant. Never synthesize Stop, Extend or Combined.
  JSONObject autoPort=object(raw,"io").optJSONObject("auto-ignition");
  if(prior!=null&&prior.commands.contains("autolaunch_on")&&autoPort!=null&&!autoPort.has("available")
      &&(Arrays.asList("disabled","enabled","enabling","webasto","webasto-confirmed").contains(autoPort.opt("state"))
        ||object(autoPort,"current_mode").opt("engine") instanceof Boolean
        ||object(autoPort,"configuration").opt("engine") instanceof Boolean)){
   Set<String> bounded=new HashSet<>(live.commands);bounded.add("autolaunch_on");
   return new Vehicle(live.id,live.name,state,bounded);
  }
  return live;
 }
 // The legacy protocol can report a phase and engine mode separately.
 // Track the two authenticated fields; only infer a result when both agree.
 // A transition out of disabled (or explicit invalidation) is a new episode:
 // even a true mode from the previous engine session is not its evidence.
 private static void zontRemoteFields(Vehicle prior,JSONObject raw,JSONObject state,JSONObject clocks,JSONObject observed,long received)throws JSONException{
  JSONObject auto=object(object(raw,"io"),"auto-ignition");
  JSONObject old=prior==null?new JSONObject():object(prior.state,"provider_zont_auto");
  JSONObject evidence=new JSONObject(old.toString());
  String before=old.optString("status","");
  long statusAt=old.optLong("status_at",0),motorAt=old.optLong("motor_at",0);
  Object rawStatus=TecelModel.component(raw,"io.auto-ignition.state"),rawMotor=TecelModel.component(raw,"io.auto-ignition.current_mode.engine");
  boolean touchedStatus=TecelModel.touched(raw,"io.auto-ignition.state")&&(Arrays.asList("disabled","enabled","enabling","webasto","webasto-confirmed").contains(rawStatus)||TecelModel.unavailable(rawStatus))&&received>=statusAt;
  boolean touchedMotor=TecelModel.touched(raw,"io.auto-ignition.current_mode.engine")&&(rawMotor instanceof Boolean||TecelModel.unavailable(rawMotor))&&received>=motorAt;
  boolean invalidCapability=TecelModel.touched(raw,"io.auto-ignition.available")&&(Boolean.FALSE.equals(auto.opt("available"))||TecelModel.unavailable(TecelModel.component(raw,"io.auto-ignition.available")))&&received>=Math.max(statusAt,motorAt);
  boolean reset=invalidCapability;
  if(touchedStatus){
   String status=auto.optString("state","");
   if(!Arrays.asList("disabled","enabled","enabling","webasto","webasto-confirmed").contains(status))status="";
   // Do not infer a new session from a previous disabled/unknown episode.
   reset=reset||status.isEmpty()||"disabled".equals(status)&&!"disabled".equals(before)||before.isEmpty()||"disabled".equals(before)&&!"disabled".equals(status);
   evidence.put("status",status).put("status_at",received);statusAt=received;
  }
  if(reset){evidence.remove("motor");evidence.put("motor_at",received);motorAt=received;}
  if(touchedMotor&&!invalidCapability){
   Boolean motor=bool(object(auto,"current_mode").opt("engine"));
   if(motor==null)evidence.remove("motor");else evidence.put("motor",motor);
   evidence.put("motor_at",received);motorAt=received;
  }
  if(invalidCapability){evidence.remove("status");evidence.put("status_at",received);statusAt=received;}
  String status=evidence.optString("status","");
  Boolean motor=bool(evidence.opt("motor"));
  Boolean active="disabled".equals(status)?Boolean.FALSE:
    Arrays.asList("enabled","webasto","webasto-confirmed").contains(status)&&Boolean.FALSE.equals(motor)?Boolean.FALSE:
    "enabled".equals(status)&&Boolean.TRUE.equals(motor)?Boolean.TRUE:null;
  boolean starting="enabling".equals(status)||Arrays.asList("webasto","webasto-confirmed").contains(status)&&Boolean.TRUE.equals(motor);
  long activeAt="disabled".equals(status)?statusAt:active!=null?Math.min(statusAt,motorAt):Math.max(statusAt,motorAt);
  long phaseAt="enabling".equals(status)?statusAt:starting?Math.min(statusAt,motorAt):Math.max(statusAt,motorAt);
  state.remove("remote_start");state.remove("remote_start_phase");
  if(active!=null)state.put("remote_start",active);
  if(starting)state.put("remote_start_phase","starting");
  if(activeAt>0)clocks.put("remote_start",activeAt);
  if(phaseAt>0)clocks.put("remote_start_phase",phaseAt);
  if(touchedStatus||touchedMotor||invalidCapability){observed.put("remote_start",true);observed.put("remote_start_phase",true);}
  if(evidence.length()>0)state.put("provider_zont_auto",evidence);
  // A new/invalid/stopped episode invalidates the old deadline. The raw
  // deadline supplied in the same new reply can still be the new timer.
  boolean clearTimer=invalidCapability||status.isEmpty()&&touchedStatus||
    Boolean.FALSE.equals(active)&&(touchedStatus||touchedMotor)||touchedMotor&&motor==null;
  if(clearTimer||reset&&!auto.has("until"))state.remove("remote_until");
  copyZontField(prior,state,clocks,observed,"remote_until",TecelModel.touched(raw,"io.auto-ignition.until")&&(state.has("remote_until")||TecelModel.unavailable(TecelModel.component(raw,"io.auto-ignition.until")))||clearTimer||reset,received);
 }
 private static void copyZontField(Vehicle prior,JSONObject state,JSONObject clocks,JSONObject observed,String key,boolean touched,long received)throws JSONException{
  JSONObject old=prior==null?new JSONObject():object(prior.state,"provider_io_field_at");
  if(touched||state.has(key)){
   if(received>=old.optLong(key,0)){clocks.put(key,received);observed.put(key,true);return;}
   // A reordered local result cannot replace even a previous invalidation.
   state.remove(key);
  }
  if(prior!=null&&old.has(key)){
   clocks.put(key,old.getLong(key));if(prior.state.has(key))state.put(key,prior.state.get(key));
  }
 }
 static Long bits(Object raw){if(!(raw instanceof Number)&&!(raw instanceof String))return null;String s=String.valueOf(raw);if(!s.matches("[0-9]{1,19}"))return null;try{return Long.parseLong(s);}catch(NumberFormatException e){return null;}}
 static boolean bit(long n,int bit){return (n&(1L<<bit))!=0;}
 static Vehicle pandora(JSONObject raw,JSONObject stats)throws JSONException{return pandora(raw,stats,null);}
 static Vehicle pandora(JSONObject raw,JSONObject stats,JSONObject times)throws JSONException{
  String id=id(raw.opt("id"));if(id.isEmpty()||!"alarm".equals(raw.opt("type")))return null;
  JSONObject state=new JSONObject();Set<String> commands=new HashSet<>();
  // Account device features are independent of whether /updates returned a bitmask.
  JSONObject declared=object(raw,"features");
  if(feature(declared,"autostart")&&!feature(declared,"no_autorun"))commands.add("autolaunch_on");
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
