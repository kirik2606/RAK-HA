package ru.rak.ha;
import org.json.*;
import java.util.*;

final class ExternalCommandClockChecks {
 private static int failures;
 private static void check(boolean ok,String name){if(!ok){failures++;System.err.println("FAIL: "+name);}else System.out.println("PASS: "+name);}
 private static JSONObject obj(Object... rows)throws JSONException{return DirectCloudModel.obj(rows);}
 private static DirectCloudModel.Vehicle star(long at,boolean active,long now)throws Exception{
  // Use measured provider seconds, not the app/API receive time.
  DirectCloudModel.Vehicle base=DirectCloudModel.starline(obj("device_id",12,"status",1,
    "ts_activity",at/1000,"functions",new JSONArray().put("state"),"controls",new JSONArray().put("ign_start").put("ign_stop")),true);
  return DirectCloudModel.starlineDetail(base,obj("data",obj("device_id",12,"status",1,"activity_ts",at/1000,
    "state",obj("ts",at/1000,"r_start",active,"ign",active))),now);
 }
 private static DirectCloudModel.Vehicle pandora(long at,boolean active)throws Exception{
  JSONObject raw=obj("id",12,"type","alarm","features",obj("autostart",1));
  JSONObject stats=obj("online",true,"state_utc",at/1000,"bit_state_1",active?20:0);
  return DirectCloudModel.pandora(raw,stats,obj("online",at/1000));
 }
 static void run()throws Exception{
  long old=43200000,sent=43210900,received=43216000,before=43210000,after=43212000,future=43219000;
  DirectCloudModel.Vehicle start=star(old,false,received);
  DirectCloudModel.Vehicle futureAtReceipt=star(future,true,received);
  check(!DirectCloudModel.externalCommandProof(futureAtReceipt,DirectCloudModel.STARLINE,"remote_start",old,sent,future+6000),"retained StarLine future-on-receipt sample cannot become proof later");
  PandoraStreamState ps=new PandoraStreamState(obj("id",12,"type","alarm"));long real=System.currentTimeMillis()/1000;
  ps.seed(obj("state_utc",real+10,"bit_state_1",20),null);
  check(!DirectCloudModel.externalCommandProof(ps.vehicle(),DirectCloudModel.PANDORA,"remote_start",0,(real-1)*1000,(real+15)*1000),"retained Pandora future-on-receipt sample cannot become proof later");
  check(!WidgetExternal.observedTransition(start,star(before,true,received),"starline",2,sent,received),"StarLine rounded second BEFORE dispatch must never confirm");
  check(!WidgetExternal.observedTransition(start,star(future,true,received),"starline",2,sent,received),"StarLine timestamp in tolerated future must not confirm");
  check(WidgetExternal.observedTransition(start,star(after,true,received),"starline",2,sent,received),"StarLine actually newer measurement confirms");
  check(!WidgetExternal.observedTransition(star(after,false,received),star(after,true,received),"starline",2,sent,received),"StarLine equal target timestamp cannot confirm");
  DirectCloudModel.Vehicle p0=pandora(old,false);
  check(!DirectCloudModel.postCommandSample(pandora(future,true),"remote_start",sent,received),"Pandora future sample is not command proof");
  check(!DirectCloudModel.postCommandSample(pandora(after,true),"remote_start",after,received),"Pandora sample equal to send time is not proof");
  check(!WidgetExternal.observedTransition(p0,pandora(future,true),"pandora",2,sent,received),"Pandora widget future sample cannot confirm");
  check(WidgetExternal.observedTransition(p0,pandora(after,true),"pandora",2,sent,received),"Pandora actually newer sample confirms");
  // Dashboard and widget share this exact predicate. A scoped baseline is mandatory even
  // if provider time is later than the app's dispatch.
  check(!DirectCloudModel.externalCommandProof(star(before,true,received),"starline","remote_start",old,sent,received),
    "dashboard common proof rejects StarLine rounded pre-dispatch time");
  check(!DirectCloudModel.externalCommandProof(pandora(after,true),"pandora","remote_start",after,sent,received),
    "dashboard common proof rejects Pandora baseline-equal timestamp");
  check(!DirectCloudModel.externalCommandProof(pandora(future,true),"pandora","remote_start",old,sent,received),
    "dashboard common proof rejects future clock without changing display");
  check(DirectCloudModel.externalCommandProof(pandora(after,true),"pandora","remote_start",old,sent,received),
    "dashboard common proof accepts new in-window Pandora measurement");
  Map<String,JSONObject> cache=new HashMap<>();
  JSONObject complete=DirectCloudModel.starlineObd(obj("data",obj("device_id",12,"obd",obj("ts",43200,"fuel_litres",20,"fuel_percent",45,"mileage",12345))),"12",received);
  JSONObject sparse=DirectCloudModel.starlineObd(obj("data",obj("device_id",12,"obd",obj("ts",43201,"fuel_percent",46))),"12",received);
  DirectCloudModel.cacheStarlineObd(cache,"12",complete);DirectCloudModel.cacheStarlineObd(cache,"12",sparse);
  JSONObject sample=cache.get("12");
  check(sample.optDouble("fuel_level")==20&&sample.optDouble("route")==12345&&sample.optDouble("fuel_percent")==46
    &&sample.getJSONObject("starline_field_at").optLong("fuel_level")==43200000&&sample.getJSONObject("starline_field_at").optLong("fuel_percent")==43201000,
    "common OBD cache updater preserves sibling observations and clocks");
  DirectCloudModel.cacheStarlineObd(cache,"12",null);
  check(cache.get("12")==sample,"missing OBD data is a no-op");
  JSONObject invalid=DirectCloudModel.starlineObd(obj("data",obj("device_id",12,"obd",obj("ts",43202,"fuel_litres",JSONObject.NULL))),"12",received);
  DirectCloudModel.cacheStarlineObd(cache,"12",invalid);
  check(!cache.get("12").has("fuel_level")&&cache.get("12").optDouble("route")==12345&&cache.get("12").getJSONObject("starline_field_at").optLong("fuel_level")==43202000,
    "shared OBD updater retains explicit tombstone and independent sibling");
  if(failures!=0)throw new AssertionError(failures+" external clock failures");
 }
 public static void main(String[] args)throws Exception{run();}
}
