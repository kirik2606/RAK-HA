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
 public static void main(String[] args) {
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
  if(failures!=0)throw new AssertionError(failures+" HA START regressions");
 }
}
