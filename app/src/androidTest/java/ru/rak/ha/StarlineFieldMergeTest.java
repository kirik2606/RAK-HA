package ru.rak.ha;
import org.json.*;
import java.util.*;

public final class StarlineFieldMergeTest {
 private static int failures;
 private static void check(boolean ok,String name){if(!ok){failures++;System.err.println("FAIL: "+name);}else System.out.println("PASS: "+name);}
 private static JSONObject obj(Object... rows)throws JSONException{return DirectCloudModel.obj(rows);}
 private static DirectCloudModel.Vehicle v2(int id,long at,JSONObject body,boolean owned)throws Exception {
  return DirectCloudModel.starline(obj("device_id",id,"status",1,"ts_activity",at,"functions",new JSONArray().put("state"),"controls",new JSONArray().put("arm").put("ign_start").put("ign_stop"),"car_state",body),owned);
 }
 private static DirectCloudModel.Vehicle v3(DirectCloudModel.Vehicle before,long stamp,long activity,JSONObject body)throws Exception {
  body.put("ts",stamp);return DirectCloudModel.starlineDetail(before,obj("data",obj("device_id",Integer.parseInt(before.id),"status",1,"activity_ts",activity,"state",body)),1200000);
 }
 public static void run()throws Exception{
  long start=1000;
  DirectCloudModel.Vehicle base=v2(12,start,obj("arm",true,"hood",false,"ign",true,"r_start",true),true);
  DirectCloudModel.Vehicle full=v3(base,1001,1001,obj("arm",true,"hood",false,"ign",true,"r_start",true,"r_start_timer",520));
  DirectCloudModel.Vehicle sparse=v3(full,1005,1005,obj("arm",false));
  check(sparse!=null&&Boolean.TRUE.equals(sparse.state.opt("remote_start"))&&Boolean.TRUE.equals(sparse.state.opt("engine_running"))&&"Close".equals(sparse.state.opt("hood"))&&sparse.state.optInt("starline_timer_raw")==520,"sparse detail retains independent fields");
  check(sparse!=null&&DirectCloudModel.measuredAt(sparse,"starline","remote_start",0)==1001000,"remote timestamp not renewed by guard delta");
  DirectCloudModel.Vehicle cleared=v3(full,1006,1006,obj("r_start",JSONObject.NULL,"ign",9));
  check(cleared!=null&&cleared.state.opt("remote_start")==null&&Boolean.TRUE.equals(cleared.state.opt("engine_running"))&&"Close".equals(cleared.state.opt("hood")),"explicit unavailable clears only itself; malformed engine bit is ignored");
  DirectCloudModel.Vehicle delayed=v2(12,1000,obj("arm",false,"hood",true,"r_start",false,"run",true),false);
  DirectCloudModel.Vehicle reconciled=DirectCloudModel.reconcileStarline(full,delayed);
  check("SafeGuardOn".equals(reconciled.state.opt("guard"))&&"Close".equals(reconciled.state.opt("hood"))&&"EngineOn".equals(reconciled.state.opt("ignition_switch")),"earlier account frame cannot roll back detail but fills unseen ignition");
  check(reconciled.commands.isEmpty()&&reconciled.starControls.isEmpty(),"revoked ownership never borrows prior commands");
  DirectCloudModel.Vehicle sparseAccount=DirectCloudModel.reconcileStarline(full,v2(12,1010,obj("arm",false),true));
  check(Boolean.TRUE.equals(sparseAccount.state.opt("remote_start"))&&DirectCloudModel.measuredAt(sparseAccount,"starline","remote_start",0)==1001000,"newer account patch preserves untouched detail and its timestamp");
  DirectCloudModel.Vehicle older=v3(full,999,1002,obj("ign",false,"trunk",true));
  check(older!=null&&Boolean.TRUE.equals(older.state.opt("engine_running"))&&"Open".equals(older.state.opt("trunk")),"earlier detail delivers unseen field but cannot overwrite newer field");
  DirectCloudModel.Vehicle different=DirectCloudModel.reconcileStarline(full,v2(13,1005,obj("arm",false),false));
  check(!different.state.has("remote_start")&&!different.state.has("hood")&&different.commands.isEmpty(),"different vehicle gets no carried telemetry or grants");
  check(DirectCloudModel.starlineProofAt(full,"remote_start")==1001000&&DirectCloudModel.starlineProofAt(sparse,"remote_start")==1001000
    &&DirectCloudModel.starlineProofAt(v2(12,1010,obj("r_start",true),true),"remote_start")==0,"only precise measurement is command evidence");
  check(DirectCloudModel.starlineFieldKnown(cleared,"remote_start")&&!DirectCloudModel.starlineFieldKnown(base,"rpm"),
    "explicit tombstone distinguishable from omitted field");
  DirectCloudModel.Vehicle repeated=DirectCloudModel.reconcileStarline(full,v2(12,1011,obj("r_start",true,"hood",false),true));
  check(DirectCloudModel.measuredAt(repeated,"starline","remote_start",0)==1001000&&DirectCloudModel.starlineProofAt(repeated,"remote_start")==1001000,
    "identical unmeasured account activity cannot renew or replace physical timestamp");
  DirectCloudModel.Vehicle equalConflict=v3(full,1001,1007,obj("r_start",false));
  check(Boolean.TRUE.equals(equalConflict.state.opt("remote_start")),"equal-time conflicting measured replay cannot roll back");
  DirectCloudModel.Vehicle decreasingTimer=v3(full,1001,1007,obj("r_start_timer",496));
  check(decreasingTimer.state.optInt("starline_timer_raw")==496,"same-ts advancing documented countdown survives");
  JSONObject obd1=DirectCloudModel.starlineObd(obj("data",obj("device_id",12,"obd",obj("ts",1000,"fuel_litres",23,"fuel_percent",45,"mileage",12345))),"12",1200000);
  JSONObject obd2=DirectCloudModel.starlineObd(obj("data",obj("device_id",12,"obd",obj("ts",1010,"fuel_percent",46))),"12",1200000);
  JSONObject mergedObd=DirectCloudModel.mergeStarlineFields(obd1,obd2);
  DirectCloudModel.Vehicle obdVehicle=v2(12,1010,obj("arm",true),true);
  DirectCloudModel.attachStarlineObd(obdVehicle,mergedObd);
  check(obdVehicle.state.optDouble("fuel_level")==23&&obdVehicle.state.optDouble("fuel_percent")==46
    &&DirectCloudModel.measuredAt(obdVehicle,"starline","fuel_level",0)==1000000
    &&DirectCloudModel.measuredAt(obdVehicle,"starline","fuel_percent",0)==1010000,"OBD delta retains siblings with original clocks");
  JSONObject obdOld=DirectCloudModel.starlineObd(obj("data",obj("device_id",12,"obd",obj("ts",1005,"fuel_percent",2))),"12",1200000);
  DirectCloudModel.attachStarlineObd(obdVehicle,obdOld);
  check(obdVehicle.state.optDouble("fuel_percent")==46,"old OBD cannot roll back newer fuel");
  JSONObject obdInvalid=DirectCloudModel.starlineObd(obj("data",obj("device_id",12,"obd",obj("ts",1015,"fuel_litres",JSONObject.NULL))),"12",1200000);
  DirectCloudModel.attachStarlineObd(obdVehicle,obdInvalid);
  check(!obdVehicle.state.has("fuel_level")&&DirectCloudModel.starlineFieldKnown(obdVehicle,"fuel_level")
    &&obdVehicle.state.optDouble("route")==12345,"explicit invalid OBD litres clears that reading only");
  DirectCloudModel.clearStarlineObd(obdVehicle);
  check(!obdVehicle.state.has("route")&&!DirectCloudModel.starlineFieldKnown(obdVehicle,"fuel_level"),"OBD permission invalidation removes values and metadata");
  DirectCloudModel.Vehicle unrelated=v3(full,1190,1190,obj("run",true,"neutral",true));
  AutostartState separateCurrent=DirectCloudModel.autostart(unrelated,"starline",1200000,1000);
  check(Boolean.TRUE.equals(separateCurrent.ignition)&&Boolean.TRUE.equals(separateCurrent.neutral)
    &&separateCurrent.active==null,"fresh ignition and neutral survive stale independent remote state");
  DirectCloudModel.Vehicle remoteOnly=v3(unrelated,1194,1194,obj("r_start",true));
  // v3 helper admits at most 30 seconds in the future, so use a separate realistic timestamp envelope.
  DirectCloudModel.Vehicle expiredIgnition=DirectCloudModel.starlineDetail(remoteOnly,obj("data",obj("device_id",12,"status",1,
    "activity_ts",1340,"state",obj("ts",1340,"r_start",true))),1350000);
  AutostartState separateStale=DirectCloudModel.autostart(expiredIgnition,"starline",1350000,1000);
  check(Boolean.TRUE.equals(separateStale.active)&&separateStale.ignition==null&&separateStale.neutral==null,
    "fresh independent remote state cannot make carried stale ignition or neutral current");
  DirectCloudModel.Vehicle onlyIgnition=v3(v2(12,1190,obj(),true),1190,1190,obj("run",true,"neutral",false));
  AutostartState withoutRemote=DirectCloudModel.autostart(onlyIgnition,"starline",1200000,1000);
  check(Boolean.TRUE.equals(withoutRemote.ignition)&&Boolean.FALSE.equals(withoutRemote.neutral)&&withoutRemote.active==null,
    "ignition and neutral are displayed even if no remote field was ever received");
  DirectCloudModel.Vehicle noStatus=DirectCloudModel.starline(obj("device_id",12,"ts_activity",1010,"car_state",obj("arm",false)),false);
  check(noStatus!=null&&!DirectCloudModel.starlineFieldKnown(noStatus,"connection")&&DirectCloudModel.starlineFieldKnown(noStatus,"guard")
    &&!DirectCloudModel.starlineFieldKnown(noStatus,"rpm"),"absent status means no connection observation, not offline");
  DirectCloudModel.Vehicle carriedLink=DirectCloudModel.reconcileStarline(full,noStatus);
  check("Connected".equals(carriedLink.state.opt("connection_state"))&&DirectCloudModel.starlineFieldKnown(carriedLink,"connection")
    &&carriedLink.commands.isEmpty()&&carriedLink.starControls.isEmpty(),"missing status preserves old link but never grants prior command permissions");
  DirectCloudModel.Vehicle invalidStatus=DirectCloudModel.starline(obj("device_id",12,"ts_activity",1011,"status",JSONObject.NULL,
    "battery",12.6,"car_state",obj()),false);
  DirectCloudModel.Vehicle clearedLink=DirectCloudModel.reconcileStarline(carriedLink,invalidStatus);
  check(!clearedLink.state.has("connection_state")&&DirectCloudModel.starlineFieldKnown(clearedLink,"connection")
    &&DirectCloudModel.starlineFieldKnown(clearedLink,"battery_voltage")&&DirectCloudModel.measuredAt(clearedLink,"starline","battery_voltage",0)==1011000,
    "explicit status invalidation classified separately and dashboard voltage alias retains observation clock");
  DirectCloudModel.Vehicle catalogSparse=v2(12,1012,obj(),true);
  check(catalogSparse.commands.containsAll(Arrays.asList("guard_on","guard_off","autolaunch_on","autolaunch_off","autolaunch_extend")),
    "authoritative catalogue grants are independent of absent state fields");
  check(!DirectCloudModel.extendAllowed(catalogSparse,1012000),"unknown active/timer never grants actual extension dispatch");
  JSONObject catalogRow=obj("device_id",12,"status",1,"ts_activity",1013,"functions",new JSONArray().put("state"),
    "controls",obj("arm_start",obj("title","arm"),"ign_stop",obj("title","stop")),"car_state",obj("arm",JSONObject.NULL,"r_start","invalid"));
  DirectCloudModel.Vehicle onlyDeclared=DirectCloudModel.starline(catalogRow,true);
  check(onlyDeclared.commands.equals(new HashSet<>(Arrays.asList("guard_on","autolaunch_off"))),
    "malformed telemetry grants only current catalogued directions, not missing start/extend");
  DirectCloudModel.Vehicle noOwner=DirectCloudModel.starline(catalogRow,false);
  check(noOwner.commands.isEmpty()&&noOwner.starControls.isEmpty(),"shared vehicle never inherits owner command access");
  catalogRow.put("functions",new JSONArray().put("obd_params"));
  check(DirectCloudModel.starline(catalogRow,true).commands.isEmpty(),"missing state feature revokes current command access");
  catalogRow.put("functions",new JSONArray().put("state")).put("controls",new JSONArray());
  DirectCloudModel.Vehicle removedCatalog=DirectCloudModel.reconcileStarline(full,DirectCloudModel.starline(catalogRow,true));
  check(removedCatalog.commands.isEmpty()&&removedCatalog.starControls.isEmpty(),"explicitly removed catalog cannot inherit prior grants through telemetry merge");
  catalogRow.put("controls",obj("arm",false,"ign_start",JSONObject.NULL));
  check(DirectCloudModel.starline(catalogRow,true).commands.isEmpty(),"non-catalogue null/false entries never become capabilities");
  catalogRow.remove("controls");
  check(DirectCloudModel.starline(catalogRow,true).commands.isEmpty(),"unknown catalogue never infers capabilities from vehicle state");
  Map<String,String> oldCatalog=new HashMap<>();oldCatalog.put("12","current");oldCatalog.put("13","withdrawn feature");oldCatalog.put("14","former owner");
  Map<String,Long> oldTTL=new HashMap<>();for(String id:oldCatalog.keySet())oldTTL.put(id,120L);
  JSONArray ownedRows=new JSONArray().put(obj("device_id",12,"functions",new JSONArray().put("state")))
    .put(obj("device_id",13,"functions",new JSONArray().put("obd_params")));
  DirectCloudModel.retainOwnedStarlineCatalog(ownedRows,oldCatalog,oldTTL);
  check(oldCatalog.keySet().equals(Collections.singleton("12"))&&oldTTL.keySet().equals(Collections.singleton("12")),
    "removed ownership or state feature evicts cached catalogue and expiry; reacquisition must recheck");
  DirectCloudModel.Vehicle badV3=v3(full,1014,1014,obj("arm",false,"ign",9,"hood","wrong","r_start_timer",90000));
  check(Boolean.TRUE.equals(badV3.state.opt("engine_running"))&&"Close".equals(badV3.state.opt("hood"))
    &&badV3.state.optInt("starline_timer_raw")==520&&"SafeGuardOff".equals(badV3.state.opt("guard"))
    &&DirectCloudModel.measuredAt(badV3,"starline","engine_running",0)==1001000,"malformed v3 fields neither erase values nor advance clocks; valid sibling still applies");
  DirectCloudModel.Vehicle repairedV3=v3(badV3,1013,1013,obj("ign",false,"hood",true,"r_start_timer",496));
  check(Boolean.FALSE.equals(repairedV3.state.opt("engine_running"))&&"Open".equals(repairedV3.state.opt("hood"))
    &&repairedV3.state.optInt("starline_timer_raw")==496&&"SafeGuardOff".equals(repairedV3.state.opt("guard")),
    "valid T3 observation is not blocked by malformed T4 field");
  DirectCloudModel.Vehicle tombstoneV3=v3(full,1014,1014,obj("r_start",JSONObject.NULL));
  DirectCloudModel.Vehicle lateV3=v3(tombstoneV3,1013,1013,obj("r_start",true,"ign",false));
  check(!lateV3.state.has("remote_start")&&DirectCloudModel.measuredAt(lateV3,"starline","remote_start",0)==1014000
    &&Boolean.FALSE.equals(lateV3.state.opt("engine_running")),"dated explicit null stays cleared against older valid remote state while sibling updates");
  DirectCloudModel.Vehicle futureMalformed=v3(full,1210,1210,obj("r_start","invalid","ign",42));
  check(Boolean.TRUE.equals(futureMalformed.state.opt("remote_start"))&&DirectCloudModel.measuredAt(futureMalformed,"starline","remote_start",0)==1001000
    &&futureMalformed.state.optLong("starline_state_at")==1001000,"future malformed state cannot prolong field or aggregate detail watermark");
  DirectCloudModel.Vehicle fixedFuture=v3(futureMalformed,1013,1013,obj("r_start",false));
  check(Boolean.FALSE.equals(fixedFuture.state.opt("remote_start")),"valid earlier observation succeeds after future malformed frame");
  DirectCloudModel.Vehicle gpsBase=DirectCloudModel.starline(obj("device_id",12,"status",1,"ts_activity",1001,"battery",12.6,
    "position",obj("x",30.0,"y",50.0,"sat_qty",5)),true);
  DirectCloudModel.Vehicle gpsBad=DirectCloudModel.reconcileStarline(gpsBase,DirectCloudModel.starline(obj("device_id",12,"status","bad",
    "ts_activity",1014,"battery",-1,"position",obj("x","bad","sat_qty",7)),true));
  check("Connected".equals(gpsBad.state.opt("connection_state"))&&gpsBad.state.optDouble("accum_voltage")==12.6&&gpsBad.state.optJSONObject("geo")!=null
    &&DirectCloudModel.measuredAt(gpsBad,"starline","latitude",0)==1001000,"malformed v2 status/voltage/half GPS cannot remove independent known values or clocks");
  DirectCloudModel.Vehicle gpsRecovered=DirectCloudModel.reconcileStarline(gpsBad,DirectCloudModel.starline(obj("device_id",12,"status",1,
    "ts_activity",1013,"battery",13.1,"position",obj("x",31.0,"y",51.0)),true));
  check(gpsRecovered.state.optJSONObject("geo")!=null&&gpsRecovered.state.getJSONObject("geo").optDouble("lat")==31
    &&gpsRecovered.state.optDouble("accum_voltage")==13.1&&gpsRecovered.state.getJSONObject("geo_ext").optDouble("gnss_sat_used")==7,
    "older valid complete fix and voltage survive malformed later half; valid sat sibling preserved");
  DirectCloudModel.Vehicle gpsNull=DirectCloudModel.reconcileStarline(gpsBase,DirectCloudModel.starline(obj("device_id",12,"status",1,"ts_activity",1014,
    "position",obj("x",JSONObject.NULL)),true));
  check(!gpsNull.state.has("geo")&&gpsNull.state.has("geo_ext")&&DirectCloudModel.measuredAt(gpsNull,"starline","latitude",0)==1014000,
    "explicit unavailable GPS axis invalidates only pair and leaves satellite observation");
  JSONObject badObd=DirectCloudModel.starlineObd(obj("data",obj("device_id",12,"obd",obj("ts",1014,"fuel_percent",105,"mileage",12400))),"12",1200000);
  JSONObject recoveredObd=DirectCloudModel.mergeStarlineFields(DirectCloudModel.mergeStarlineFields(obd1,badObd),
    DirectCloudModel.starlineObd(obj("data",obj("device_id",12,"obd",obj("ts",1013,"fuel_percent",50))),"12",1200000));
  check(recoveredObd.optDouble("fuel_level")==23&&recoveredObd.optDouble("fuel_percent")==50&&recoveredObd.optDouble("route")==12400
    &&recoveredObd.getJSONObject("starline_field_at").optLong("fuel_percent")==1013000,"out-of-range OBD percent does not poison T3 valid field or siblings");
  JSONObject nullObd=DirectCloudModel.starlineObd(obj("data",obj("device_id",12,"obd",obj("ts",1014,"fuel_percent","unavailable"))),"12",1200000);
  JSONObject clearObd=DirectCloudModel.mergeStarlineFields(obd1,nullObd);
  JSONObject lateObd=DirectCloudModel.mergeStarlineFields(clearObd,obd2);
  check(!lateObd.has("fuel_percent")&&lateObd.getJSONObject("starline_field_at").optLong("fuel_percent")==1014000
    &&lateObd.optDouble("fuel_level")==23,"explicit unavailable OBD tombstone rejects older valid field");
  DirectCloudModel.Vehicle coarseNull1=DirectCloudModel.reconcileStarline(full,v2(12,1012,obj("hood",JSONObject.NULL),true));
  DirectCloudModel.Vehicle coarseNull2=DirectCloudModel.reconcileStarline(coarseNull1,v2(12,1014,obj("hood",JSONObject.NULL),true));
  DirectCloudModel.Vehicle coarseLate=DirectCloudModel.reconcileStarline(coarseNull2,v2(12,1013,obj("hood",true),true));
  check(!coarseLate.state.has("hood")&&DirectCloudModel.measuredAt(coarseLate,"starline","hood",0)==1014000,
    "repeated dated unavailable account value advances tombstone, preventing stale resurrection");
  if(failures!=0)throw new AssertionError(failures+" StarLine merge failures");
 }
 public static void main(String[] args)throws Exception{run();}
}
