package ru.rak.ha;
import org.json.*;
import java.time.Instant;
public class HaStartPermissionRegressions {
 static int failures;
 static long now=1798100000000L;
 static JSONObject row(Object val,long age,String quality) {
  return new JSONObject().put("value",val).put("quality",quality).put("ha_observed_at",Instant.ofEpochMilli(now-age).toString()).put("vehicle_measured_at",Instant.ofEpochMilli(now-age).toString());
 }
 static JSONObject cap(boolean allowed) {
  return new JSONObject().put("commands_available",true).put("vehicle_data_available",true).put("permissions",new JSONArray().put("vehicle.read").put(allowed?"command.start":"command.guard_on").put("command.stop"));
 }
 static void test(String key,JSONObject fields,JSONObject caps,int expected) {
  int got=RakApiVehicle.autostartAction(fields,caps,now);System.out.println((got==expected?"PASS ":"FAIL ")+ key +" | "+got+" expected "+expected);if(got!=expected)failures++;
 }
 static int widgetAction(JSONObject fields,JSONObject caps)throws Exception{
  try{return ((HaVehicleLink.WidgetCacheAction)RakApiVehicle.class.getDeclaredMethod("widgetAutostartAction",JSONObject.class,JSONObject.class,long.class).invoke(null,fields,caps,now)).cacheValue();}
  catch(NoSuchMethodException previous){return RakApiVehicle.autostartAction(fields,caps,now);}
 }
 static void expect(boolean good,String label){System.out.println((good?"PASS ":"FAIL ")+label);if(!good)failures++;}
 static boolean observedRunning(JSONObject fields,long since)throws Exception {
  // The added projection reports physical observations, not command/session completion.
  try {return (boolean)RakApiVehicle.class.getDeclaredMethod("observedRunningAfter",JSONObject.class,long.class,long.class).invoke(null,fields,since,now);}
  catch(NoSuchMethodException absent){return false;}
 }
 static String observedMessage(String action,JSONObject fields,long since,boolean bound)throws Exception {
  try {return (String)RakApiVehicle.class.getDeclaredMethod("observedEngineMessage",String.class,JSONObject.class,long.class,boolean.class,long.class).invoke(null,action,fields,since,bound,now);}
  catch(NoSuchMethodException absent){return "";}
 }
 static void observationDisplay()throws Exception {
  long since=now-20_000;
  JSONObject pending=new JSONObject().put("remote_start_phase",row("starting",3000,"valid")).put("remote_start_session",row(JSONObject.NULL,3000,"unknown"));
  JSONObject rpm=new JSONObject(pending.toString()).put("rpm",row(1100,2000,"valid"));
  expect(!RakApiVehicle.phaseMatchesCommand(rpm,"autolaunch_on",now),"pending remote phase does not prove command execution");
  expect(observedRunning(rpm,since),"fresh RPM is physical readout independently of remote phase");
  expect(observedRunning(new JSONObject(pending.toString()).put("engine_running",row(true,2000,"valid")),since),"fresh measured running flag is physical readout");
  expect(!observedRunning(rpm,0),"missing original observation boundary rejects readout");
  expect(!observedRunning(new JSONObject().put("rpm",row(1100,21_000,"valid")),since),"pre-boundary RPM not accepted");
  expect(!observedRunning(new JSONObject().put("rpm",row(1100,2000,"stale")),since),"stale quality not accepted");
  expect(!observedRunning(new JSONObject().put("rpm",row(1100,2000,"valid").put("last_known",true)),since),"retained RPM not accepted");
  expect(!observedRunning(new JSONObject().put("rpm",row(1100,2000,"valid").put("vehicle_measured_at",JSONObject.NULL)),since),"receipt-only RPM not accepted");
  expect(!observedRunning(new JSONObject().put("rpm",row(1100,2000,"valid").put("vehicle_measured_at","invalid")),since),"malformed measurement not accepted");
  expect(observedRunning(new JSONObject().put("rpm",row(1100,2000,"unverified").put("vehicle_measured_at",JSONObject.NULL).put("source_packet_at",Instant.ofEpochMilli(now-3000).toString())),since),"validated field packet may report an observed value, not command execution");
  expect(!observedRunning(new JSONObject().put("rpm",row(1100,2000,"valid").put("source_packet_at",JSONObject.NULL)),since),"explicit invalid packet not promoted by measured timestamp");
  expect(!observedRunning(new JSONObject(rpm.toString()).put("engine_running",row(JSONObject.NULL,1000,"unknown").put("measurement_conflict",true)),since),"explicit source conflict vetoes positive");
  expect(!observedRunning(new JSONObject(rpm.toString()).put("engine_running",row(JSONObject.NULL,3000,"unknown").put("measurement_conflict",true)),since),"older receipt cannot resolve unorderable explicit conflict");
  JSONObject packetRpm=new JSONObject(rpm.toString());packetRpm.getJSONObject("rpm").put("source_packet_at",Instant.ofEpochMilli(now-3000).toString());
  expect(!observedRunning(new JSONObject(packetRpm.toString()).put("engine_running",row(JSONObject.NULL,1000,"unknown").put("measurement_conflict",true).put("measurement_conflict_at",Instant.ofEpochMilli(now-3000).toString())),since),"equal source packet conflict vetoes positive");
  expect(observedRunning(new JSONObject(packetRpm.toString()).put("engine_running",row(JSONObject.NULL,1000,"unknown").put("measurement_conflict",true).put("measurement_conflict_at",Instant.ofEpochMilli(now-4000).toString())),since),"strictly newer field packet can resolve older explicit conflict");
  expect(!observedRunning(new JSONObject(packetRpm.toString()).put("engine_running",row(JSONObject.NULL,2500,"unknown").put("measurement_conflict",true).put("measurement_conflict_at",Instant.ofEpochMilli(now-2500).toString())),since),"reordered receipt cannot hide later conflict packet");
  expect(!observedRunning(new JSONObject().put("rpm",row(1100,-1000,"valid")),since),"future receipt not accepted");
  expect(!observedRunning(new JSONObject().put("rpm",row(1100,2000,"valid").put("vehicle_measured_at",Instant.ofEpochMilli(now-1000).toString())),since),"measurement after its receipt not accepted");
  expect(!observedRunning(new JSONObject().put("rpm",row(1100,2000,"valid").put("source_packet_at",Instant.ofEpochMilli(since-1).toString())),since),"replayed source packet not accepted");
  expect(!observedRunning(new JSONObject().put("rpm",row(1100,2000,"valid").put("assumed_state",true)),since),"assumed RPM not accepted");
  expect(!observedRunning(new JSONObject().put("rpm",row(0,2000,"valid")),since),"stopped engine not accepted");
  expect(!observedRunning(new JSONObject(rpm.toString()).put("engine_running",row(false,1000,"valid")),since),"newer negative observation vetoes positive");
  expect(!observedRunning(new JSONObject(rpm.toString()).put("engine_running",row(false,2000,"valid")),since),"equal clock conflict vetoes positive");
  expect(observedRunning(new JSONObject(rpm.toString()).put("engine_running",row(false,3000,"valid")),since),"older negative does not veto newer measurement");
  expect(!observedRunning(new JSONObject(rpm.toString()).put("engine_running",row(false,1000,"valid").put("vehicle_measured_at",JSONObject.NULL)),since),"newer clockless negative prevents uncertain readout");
  expect(observedRunning(new JSONObject(rpm.toString()).put("engine_running",row(false,1000,"valid").put("vehicle_measured_at",Instant.ofEpochMilli(now-3000).toString())),since),"late delivery of known older negative does not veto newer measured value");
  expect(observedRunning(new JSONObject(rpm.toString()).put("engine_running",row(false,1000,"valid").put("assumed_state",true)),since),"assumed negative does not veto measured value");
  expect(RakApiVehicle.autostartAction(rpm,cap(true),now)==AutostartState.NONE,"physical running does not grant remote-session controls");
  expect("Двигатель работает · по данным HA".equals(observedMessage("autolaunch_on",rpm,since,true)),"widget receives observation text, not command confirmation");
  expect(observedMessage("autolaunch_on",rpm,since,false).isEmpty(),"widget binding loss prevents readout");
  expect(observedMessage("autolaunch_off",rpm,since,true).isEmpty(),"widget STOP feedback unchanged");
  expect(observedMessage("autolaunch_on",new JSONObject(),since,true).isEmpty(),"widget empty evidence remains unresolved");
 }
 public static void main(String[] args)throws Exception {
  JSONObject c=cap(true);JSONObject base=new JSONObject().put("connection",row(true,0,"valid"));
  test("missing fields/connection",new JSONObject(),c,2);
  test("missing engine/session",base,c,2);
  test("partial idle",new JSONObject(base.toString()).put("engine_running",row(false,0,"valid")),c,2);
  test("old OFF",new JSONObject(base.toString()).put("engine_running",row(false,600000,"valid")).put("remote_start",row(false,600000,"valid")),c,2);
  test("old ON",new JSONObject(base.toString()).put("engine_running",row(true,600000,"valid")),c,-1);
  test("old denied",new JSONObject(base.toString()).put("remote_start_readiness",row("blocked",600000,"valid")),c,-1);
  test("known running",new JSONObject(base.toString()).put("engine_running",row(true,0,"valid")),c,-1);
  test("fresh active remote",new JSONObject(base.toString()).put("engine_running",row(true,0,"valid")).put("remote_start",row(true,0,"valid")),c,3);
  test("revoked",base,cap(false),-1);
  test("separate phase OFF supersedes old ON",new JSONObject(base.toString()).put("remote_start_session",row(true,600000,"valid")).put("remote_start_phase",row("off",0,"valid")),c,2);
  test("old remote session ON",new JSONObject(base.toString()).put("remote_start",row(true,600000,"stale")),c,-1);
  test("unavailable with last-known engine ON",new JSONObject(base.toString()).put("engine_running",row(JSONObject.NULL,600000,"unavailable").put("last_known_value",true)),c,-1);
  test("tecel not relaxed",base,new JSONObject(c.toString()).put("tecel_session_independent",true),-1);
  JSONObject reported=row(false,10_000,"valid").put("vehicle_presence",new JSONObject().put("online",false).put("observed_at",Instant.ofEpochMilli(now-10_000).toString()).put("basis","pandora_status"));
  JSONObject explicit=new JSONObject().put("connection",reported).put("engine_running",row(false,600_000,"valid"));
  test("authoritative native offline prohibits START",explicit,c,-1);
  int cache=widgetAction(explicit,c);
  expect(cache==AutostartState.START,"HA widget caches base START without treating offline veto as permanent");
  expect(HaVehicleLinkSnapshot.presence(explicit,c,now).blocksStart(cache),"current offline greys HA cached START");
  expect(cache==AutostartState.START&&!HaVehicleLinkSnapshot.presence(explicit,c,now+120_001).blocksStart(cache),"HA offline expires without new snapshot and restores cached START");
  expect(widgetAction(new JSONObject(explicit.toString()).put("remote_start_readiness",row("blocked",1000,"valid")),c)==AutostartState.NONE,"HA readiness veto remains in widget projection");
  expect(widgetAction(new JSONObject(base.toString()).put("engine_running",row(true,0,"valid")).put("remote_start",row(true,0,"valid")),c)==AutostartState.STOP,"HA widget STOP stays unchanged");
  test("older physical read cannot clear native offline",new JSONObject(explicit.toString()).put("rpm",row(0,20_000,"valid")),c,-1);
  test("newer measured physical state restores existing START",new JSONObject(explicit.toString()).put("rpm",row(0,5_000,"valid")),c,2);
  test("legacy off without explicit provider evidence is unknown",new JSONObject().put("connection",row(false,0,"valid")),c,2);
  JSONObject stale=row(false,10,"valid").put("vehicle_presence",new JSONObject().put("online",false).put("observed_at",Instant.ofEpochMilli(now-600_000).toString()).put("basis","pandora_status"));
  test("advanced HA receipt cannot refresh old provider offline",new JSONObject().put("connection",stale),c,2);
  test("retained/last_known status cannot establish current offline",new JSONObject().put("connection",new JSONObject(reported.toString()).put("last_known",true)),c,2);
  test("unknown basis cannot establish current offline",new JSONObject().put("connection",new JSONObject(reported.toString()).put("vehicle_presence",new JSONObject().put("online",false).put("observed_at",Instant.ofEpochMilli(now-10_000).toString()).put("basis","unknown"))),c,2);
  test("future provider clock cannot establish current offline",new JSONObject().put("connection",new JSONObject(reported.toString()).put("vehicle_presence",new JSONObject().put("online",false).put("observed_at",Instant.ofEpochMilli(now+1).toString()).put("basis","pandora_status"))),c,2);
  JSONObject mismatch=new JSONObject(reported.toString()).put("vehicle_measured_at",Instant.ofEpochMilli(now-20_000).toString());
  test("Pandora presence does not match the source-status timestamp",new JSONObject().put("connection",mismatch),c,2);
  JSONObject starReport=new JSONObject().put("online",false).put("observed_at",Instant.ofEpochMilli(now-10_000).toString()).put("basis","starline_status").put("activity_at",Instant.ofEpochMilli(now-100_000).toString());
  test("StarLine explicit status with exact receipt and activity",new JSONObject().put("connection",row(false,10_000,"valid").put("vehicle_measured_at",JSONObject.NULL).put("vehicle_presence",starReport)),c,-1);
  test("StarLine inconsistent receipt cannot veto",new JSONObject().put("connection",row(false,5000,"valid").put("vehicle_measured_at",JSONObject.NULL).put("vehicle_presence",starReport)),c,2);
  observationDisplay();
  if(failures!=0)throw new AssertionError(failures+" HA START regressions");
 }
}
