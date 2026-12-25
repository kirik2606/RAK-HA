package ru.rak.ha;
import org.json.*;
/** Malformed after T1 must not erase the field or block valid T3; dated null is an isolated tombstone. */
final class MalformedFieldChecks {
 static JSONObject o(Object... args)throws Exception{return DirectCloudModel.obj(args);}
 static void ok(boolean b,String m){if(!b)throw new AssertionError(m);}
 static void state(PandoraStreamState p,long t,Object... kv)throws Exception{p.accept(o("type","state","data",o(kv).put("dev_id",17).put("state",t)).toString());}
 static JSONObject volt(long t,Object v)throws Exception{return o("ok",true,"ztc_state",o("voltage",new JSONArray().put(new JSONArray().put(t).put(v))));}
 static void run()throws Exception{
  long t=System.currentTimeMillis()/1000-60;JSONObject bad=o("wrong",0);
  PandoraStreamState p=new PandoraStreamState(o("id",17,"type","alarm"));
  state(p,t+1,"bit_state_1",20,"x",51,"y",37,"voltage",12,"fuel",50,"engine_remains",20);
  state(p,t+4,"bit_state_1",bad,"x",199,"voltage",bad,"fuel",105,"out_temp",-6,"engine_remains",-1);
  state(p,t+3,"bit_state_1",21,"x",53,"y",38,"voltage",13.4,"fuel",49,"engine_remains",18);
  JSONObject s=p.vehicle().state;
  ok(Boolean.TRUE.equals(s.opt("remote_start"))&&"SafeGuardOn".equals(s.opt("guard"))&&s.getDouble("accum_voltage")==13.4&&s.getJSONObject("geo").getDouble("lat")==53&&s.getDouble("fuel_percent")==49&&s.getInt("remote_start_remaining_minutes")==18&&s.getDouble("outside_temp")==-6,"Pandora typed leaves, independent and WS state timestamp");
  PandoraStreamState stopped=new PandoraStreamState(o("id",17,"type","alarm"));
  state(stopped,t+1,"bit_state_1",0,"engine_remains",20);
  state(stopped,t+3,"bit_state_1",1,"engine_remains",18);
  ok(Boolean.FALSE.equals(stopped.vehicle().state.opt("remote_start"))&&!stopped.vehicle().state.has("remote_start_remaining_minutes"),"Explicit OFF must not retain old minutes");
  p.seed(o("state_utc",t+6,"voltage",JSONObject.NULL),null);state(p,t+5,"voltage",13.5);
  ok(!p.vehicle().state.has("accum_voltage"),"Pandora older value cannot resurrect newer explicit null");
  long now=(t+60)*1000;JSONObject z=DirectCloudModel.mergeZontVoltage(null,volt(t+1,12),now);
  z=DirectCloudModel.mergeZontVoltage(z,volt(t+4,bad),now);z=DirectCloudModel.mergeZontVoltage(z,volt(t+3,13.4),now);
  ok(z.getDouble("value")==13.4&&z.getLong("at")==(t+3)*1000,"ZONT malformed voltage cannot poison clock");
  z=DirectCloudModel.mergeZontVoltage(z,volt(t+5,JSONObject.NULL),now);z=DirectCloudModel.mergeZontVoltage(z,volt(t+4,15),now);
  ok(!z.has("value")&&z.getLong("at")==(t+5)*1000,"ZONT null is authoritative");
  JSONObject initial=o("id",17,"devtype","ZTC-Test","temperature_conf",o("assignments",new JSONArray().put("cabin")),"io",o("temperature",new JSONArray().put(o("state","ok","value",18)),"guard-state","enabled"));
  DirectCloudModel.Vehicle vehicle=DirectCloudModel.reconcileZont(null,initial,o(),10000);
  vehicle=DirectCloudModel.reconcileZont(vehicle,o("id",17,"devtype","ZTC-Test","temperature_conf",o("assignments",bad),"io",o("guard-state",bad,"temperature",new JSONArray().put(o("state","ok","value",bad)))),o(),13000);
  ok("SafeGuardOn".equals(vehicle.state.opt("guard"))&&vehicle.state.getDouble("inside_temp")==18,"bad ZONT slots or values cannot clear telemetry");
 }
}
