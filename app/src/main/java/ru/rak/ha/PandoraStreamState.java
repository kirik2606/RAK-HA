package ru.rak.ha;
import org.json.*;
import java.util.*;

/** Merge only known fields from the authenticated alarm; timestamps are per field. */
final class PandoraStreamState {
 private JSONObject device;
 private final JSONObject values=new JSONObject(),ages=new JSONObject(),times=new JSONObject();
 private long remoteStoppedAt;
 private long fixAt;private Double fixX,fixY;private boolean fixInvalid;
 private final Set<String> streamFields=new HashSet<>();
 private final JSONObject futureOnReceipt=new JSONObject();
 private final String id;
 private long linkRevision,linkStamp;private boolean streamLink;
 private long presenceAt;private Boolean presenceOnline;
 long linkRevision(){return linkRevision;}
 void streamLost(){streamLink=false;}
 private static final String[] FIELDS={"bit_state_1","engine_rpm","engine_remains","speed","voltage","cabin_temp","out_temp","engine_temp","mileage","fuel","x","y"};
 PandoraStreamState(JSONObject raw)throws JSONException{device=new JSONObject(raw.toString());id=DirectCloudModel.id(raw.opt("id"));}
 void updateDevice(JSONObject raw)throws JSONException{
  if(id.equals(DirectCloudModel.id(raw.opt("id")))&&"alarm".equals(raw.opt("type")))device=new JSONObject(raw.toString());
 }
 static String rawField(String key){
  if("remote_start_remaining_minutes".equals(key))return "engine_remains";
  switch(key){case "guard":case "central_lock":case "engine_running":case "remote_start":case "ignition":case "ignition_switch":case "alarm":case "driver_door":case "front_pass_door":case "rear_left_door":case "rear_right_door":case "hood":case "trunk":return "bit_state_1";
   case "rpm":return "engine_rpm";case "battery_voltage":return "voltage";case "temperature":return "cabin_temp";case "outside_temperature":return "out_temp";case "engine_temperature":return "engine_temp";case "odometer":return "mileage";case "fuel_level":case "fuel_percent":return "fuel";case "latitude":return "x";case "longitude":return "y";default:return key;}
 }
 void seed(JSONObject stats,JSONObject time)throws JSONException{seed(stats,time,linkRevision);}
 void seed(JSONObject stats,JSONObject time,long readRevision)throws JSONException{
  if(stats!=null){JSONObject flat=DirectCloudModel.pandoraStats(stats);long link=time==null?0:DirectCloudModel.epochMillis(time.opt("online"));merge(flat,false,link,readRevision);}
  if(time!=null)commandClock(DirectCloudModel.epochMillis(time.opt("command")));
 }
 private void merge(JSONObject patch,boolean ws)throws JSONException{merge(patch,ws,0,linkRevision);}
 private void merge(JSONObject patch,boolean ws,long httpLink,long readRevision)throws JSONException{
  long now=System.currentTimeMillis(),stamp=DirectCloudModel.epochMillis(patch.opt("state_utc"));if(ws&&stamp==0)stamp=DirectCloudModel.epochMillis(patch.opt("state"));
  String connection=ws?"online_mode":"online";
  Boolean online=DirectCloudModel.bitBoolean(patch.opt(connection));
   if(ws&&online==null&&patch.opt(connection) instanceof Number){double mode=((Number)patch.opt(connection)).doubleValue();if(Double.isFinite(mode)&&mode==Math.floor(mode)&&mode>=0)online=mode>0;}
  // Connectivity is not physical telemetry. Never infer offline from missing keys.
  long link=DirectCloudModel.epochMillis(patch.opt("online_utc"));
  // Each independently timestamped channel has its own high-water mark.
  // Never let an impossible timestamp poison the following valid samples.
  boolean linkClockInvalid=link>now+30000||httpLink>now+30000;
  if(!ws&&httpLink>link)link=httpLink;
  long oldLink=DirectCloudModel.epochMillis(times.opt("online"));
  // A HTTP response begun before a newer stream observation cannot replace that link state.
  boolean acceptLink=!linkClockInvalid&&(link>0||stamp<=now+30000)&&
   (ws?(link==0||link>=linkStamp):(readRevision==linkRevision&&(link==0||link>=linkStamp)&&(!streamLink||link>linkStamp)));
  if(acceptLink&&(online!=null||patch.has(connection)&&TecelModel.unavailable(patch.opt(connection))&&(link>0||stamp>0))){values.put("online",online==null?JSONObject.NULL:online);if(link>0)linkStamp=link;if(ws){streamLink=true;linkRevision++;}else streamLink=false;}
  // Keep the flag and its timestamp inseparable for vehicle presence. An
  // undated/missing flag can still affect session presentation, not proof.
  if(acceptLink&&online!=null&&link>0&&link<=now&&
    (link>presenceAt||link==presenceAt&&Boolean.FALSE.equals(online))){presenceAt=link;presenceOnline=online;}
  if(link>0&&link>=oldLink&&acceptLink&&(!patch.has(connection)||online!=null||TecelModel.unavailable(patch.opt(connection))))times.put("online",link/1000);
  commandClock(DirectCloudModel.epochMillis(patch.opt("command_utc")));
  if(stamp>now+30000)return;
  Set<String> accepted=new HashSet<>();
  for(String key:FIELDS)if(patch.has(key)){
   if("engine_remains".equals(key)&&(stamp==0||stamp<=remoteStoppedAt))continue;
   long prior=ages.optLong(key,0);
   Object incoming=patch.opt(key),previous=values.opt(key);
   if(!validField(key,incoming)&&(!TecelModel.unavailable(incoming)||stamp<=0))continue;
   if(stamp>prior||!values.has(key)&&stamp==0||
      stamp>0&&stamp==prior&&validField(key,previous)&&
      (ws&&!streamFields.contains(key)||!validField(key,incoming)&&(ws||!streamFields.contains(key)))){
    if(stamp>now)futureOnReceipt.put(key,true);else if(stamp>prior)futureOnReceipt.remove(key);
    values.put(key,incoming);ages.put(key,stamp);accepted.add(key);
    if(ws)streamFields.add(key);else streamFields.remove(key);
   }
  }
  if(accepted.contains("bit_state_1")){
   Long mask=DirectCloudModel.bits(values.opt("bit_state_1"));
   if(mask!=null&&!DirectCloudModel.bit(mask,4)&&stamp>0){
    remoteStoppedAt=Math.max(remoteStoppedAt,stamp);
    if(ages.optLong("engine_remains",0)<=remoteStoppedAt){
     values.remove("engine_remains");streamFields.remove("engine_remains");futureOnReceipt.remove("engine_remains");
    }
   }
  }
  // Keep the last complete fix until both axes of a new fix are observed.
  // Never publish (new x, old y), and never infer physical proof from a point.
  if(accepted.contains("x")||accepted.contains("y")){
   Double x=coordinate(values.opt("x"),90),y=coordinate(values.opt("y"),180);
   long xAt=ages.optLong("x",0),yAt=ages.optLong("y",0);
   boolean invalidX=accepted.contains("x")&&xAt==stamp&&x==null;
   boolean invalidY=accepted.contains("y")&&yAt==stamp&&y==null;
   if((invalidX||invalidY)&&stamp>=fixAt){fixAt=stamp;fixX=fixY=null;fixInvalid=true;}
   else if(x!=null&&y!=null&&xAt==yAt&&(xAt>fixAt||xAt==fixAt&&!fixInvalid)&&
       (xAt>0||accepted.contains("x")&&accepted.contains("y"))){
    fixAt=xAt;fixX=x;fixY=y;fixInvalid=false;
   }
  }
  // The aggregate state timestamp reflects the safety bitfield, not a GPS or temperature delta.
  if(ages.optLong("bit_state_1")>0)values.put("state_utc",ages.optLong("bit_state_1")/1000);
 }
 private void commandClock(long clock)throws JSONException{
  if(clock>0&&clock<=System.currentTimeMillis()+30000&&clock>=DirectCloudModel.epochMillis(times.opt("command")))times.put("command",clock/1000);
 }
 private static boolean validField(String key,Object v){
  if("bit_state_1".equals(key))return DirectCloudModel.bits(v)!=null;
  if("engine_remains".equals(key))return v instanceof Integer&&(Integer)v>=0&&(Integer)v<=1440;
  if("x".equals(key)||"y".equals(key))return coordinate(v,"x".equals(key)?90:180)!=null;
  Double d=DirectCloudModel.numeric(v,true);if(d==null)return false;
  if("fuel".equals(key))return d>=0&&d<=100;
  return !Arrays.asList("engine_rpm","speed","voltage","mileage").contains(key)||d>=0;
 }
 private static Double coordinate(Object v,double max){
  Double d=DirectCloudModel.numeric(v,true);return d!=null&&d>=-max&&d<=max?d:null;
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
  JSONObject projected=new JSONObject(values.toString()), clocks=new JSONObject(ages.toString());
  projected.remove("x");projected.remove("y");clocks.remove("x");clocks.remove("y");
  if(fixX!=null&&fixY!=null){projected.put("x",fixX);projected.put("y",fixY);clocks.put("x",fixAt);clocks.put("y",fixAt);}
  DirectCloudModel.Vehicle v=DirectCloudModel.pandora(device,projected,times);
  if(v!=null){v.state.put("provider_presence_at",presenceAt);if(presenceOnline!=null)v.state.put("provider_presence_online",presenceOnline);v.state.put("provider_field_at",new JSONObject(clocks.toString()));JSONObject ws=new JSONObject();for(String key:streamFields)ws.put(key,true);v.state.put("provider_stream_fields",ws);if(futureOnReceipt.length()>0)v.state.put("provider_future_on_receipt",new JSONObject(futureOnReceipt.toString()));}return v;
 }
}
