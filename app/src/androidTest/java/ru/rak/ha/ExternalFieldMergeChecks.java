package ru.rak.ha;
import org.json.*;
import java.util.*;

/** Selected-vehicle fixtures only. No account, network or vehicle commands. */
final class ExternalFieldMergeChecks {
 static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
 static JSONObject obj(Object... p)throws Exception{return DirectCloudModel.obj(p);}
 static void push(PandoraStreamState s,long seconds,Object... p)throws Exception{
  JSONObject data=obj(p).put("dev_id",17).put("dtime",seconds);
  check(s.accept(obj("type","point","data",data).toString()),"point accepted");
 }
 static void voltage()throws Exception{
  long now=200000;
  JSONObject newer=obj("ok",true,"ztc_state",obj("voltage",new JSONArray().put(new JSONArray().put(180).put(12.8))));
  JSONObject older=obj("ok",true,"ztc_state",obj("voltage",new JSONArray().put(new JSONArray().put(170).put(12.2))));
  JSONObject empty=obj("ok",true,"ztc_state",obj("voltage",new JSONArray()));
  JSONObject invalid=obj("ok",true,"ztc_state",obj("voltage",new JSONArray().put(new JSONArray().put(190).put(JSONObject.NULL))));
  JSONObject s=mergeVoltage(null,newer,now);
  s=mergeVoltage(s,older,now);check(s!=null&&s.getLong("at")==180000&&s.getDouble("value")==12.8,"older voltage does not replace newer");
  s=mergeVoltage(s,empty,now);check(s!=null&&s.getLong("at")==180000,"empty voltage history does not remove sample");
  s=mergeVoltage(s,invalid,now);check(s!=null&&s.getLong("at")==190000&&!s.has("value"),"new invalid sample invalidates");
  s=mergeVoltage(s,newer,now);check(s!=null&&!s.has("value")&&s.getLong("at")==190000,"old voltage cannot resurrect invalid sample");
 }
 static JSONObject mergeVoltage(JSONObject prior,JSONObject row,long now)throws Exception{
  return DirectCloudModel.mergeZontVoltage(prior,row,now);
 }
 static DirectCloudModel.Vehicle zontRead(DirectCloudModel.Vehicle prior,JSONObject raw,JSONObject modern,long received)throws Exception{
  return DirectCloudModel.reconcileZont(prior,raw,modern,received);
 }
 static void legacy()throws Exception{
  JSONObject base=obj("id",17,"devtype","ZTC-Test","io",obj("guard-state","enabled","engine-state",false,"gsm-state",obj("level",12,"operator","Test"),"auto-ignition",obj("available",true,"state","disabled")));
  DirectCloudModel.Vehicle v=zontRead(null,base,obj("online",true),100000);
  v=zontRead(v,obj("id",17,"devtype","ZTC-Test","io",obj("hood",true,"gsm-state",obj("level",14))),obj("online",true),110000);
  check("SafeGuardOn".equals(v.state.opt("guard"))&&Boolean.FALSE.equals(v.state.opt("engine_running"))&&"Test".equals(v.state.opt("sim_1_vendor")),"ZONT missing field or nested leaf preserves reading");
  check(DirectCloudModel.measuredAt(v,"zont","guard",110000)==100000,"ZONT guard keeps original receipt clock");
  check(!DirectCloudModel.zontFieldObserved(v,"guard")&&DirectCloudModel.zontFieldObserved(v,"hood"),"only actual data is command evidence");
  check(!v.commands.contains("autolaunch_on")&&!v.commands.contains("guard_on"),"ZONT cached data is not a recreated grant");
  v=zontRead(v,obj("id",17,"devtype","ZTC-Test","io",obj("guard-state",JSONObject.NULL)),obj("online",true),120000);
  check(DirectCloudModel.zontFieldKnown(v,"guard")&&DirectCloudModel.zontFieldObserved(v,"guard"),"explicit invalid has a clock");
  check(!v.state.has("guard")&&v.state.has("engine_running"),"ZONT explicit invalid clears only touched field");
  v=zontRead(v,obj("id",18,"devtype","ZTC-Test","io",obj("hood",true)),obj("online",true),130000);
  check(!v.state.has("engine_running")&&!v.state.has("guard"),"ZONT vehicle identity isolates caches");
 }
 static DirectCloudModel.Vehicle autoPatch(DirectCloudModel.Vehicle prior,long now,Object... fields)throws Exception{
  return zontRead(prior,obj("id",17,"devtype","ZTC-Test","io",obj("auto-ignition",obj(fields))),obj("online",true),now);
 }
 static void splitAuto()throws Exception{
  DirectCloudModel.Vehicle v=autoPatch(null,100000,"state","disabled","current_mode",obj("engine",true),"available",true);
  v=autoPatch(v,110000,"state","enabled","until",200);
  check(!v.state.has("remote_start"),"new ZONT session cannot borrow old engine mode");
  check(v.state.optLong("remote_until")==200,"newly supplied deadline retained, even while phase incomplete");
  v=autoPatch(v,120000,"current_mode",obj("engine",true));
  check(Boolean.TRUE.equals(v.state.opt("remote_start"))&&v.state.optLong("remote_until")==200,"split compatible session mode and state");
  check(DirectCloudModel.measuredAt(v,"zont","remote_start",0)==110000,"split proof clock uses older constituent");
  v=autoPatch(v,130000,"until",220);
  check(Boolean.TRUE.equals(v.state.opt("remote_start"))&&!DirectCloudModel.zontFieldObserved(v,"remote_start"),"timer-only update cannot renew proof");
  v=autoPatch(v,140000,"current_mode",obj("engine",JSONObject.NULL));
  check(!v.state.has("remote_start")&&!v.state.has("remote_until"),"explicit invalid engine clears inferred active and deadline");
  v=autoPatch(v,150000,"state","disabled");
  check(Boolean.FALSE.equals(v.state.opt("remote_start"))&&DirectCloudModel.measuredAt(v,"zont","remote_start",0)==150000,"explicit disabled is independent proof");
 }
 static PandoraStreamState pandora()throws Exception{return new PandoraStreamState(obj("id",17,"type","alarm"));}
 static void sameClockRest()throws Exception{
  PandoraStreamState p=pandora();
  p.seed(obj("state_utc",100,"bit_state_1",0,"engine_rpm",800),null);
  p.accept(obj("type","state","data",obj("dev_id",17,"state",100,"bit_state_1",1,"engine_rpm",900)).toString());
  p.seed(obj("state_utc",100,"bit_state_1",0,"engine_rpm",800,"cabin_temp",21),null);
  DirectCloudModel.Vehicle v=p.vehicle();
  check("SafeGuardOn".equals(v.state.opt("guard"))&&v.state.getDouble("rpm")==900&&v.state.getDouble("inside_temp")==21,"equal-clock delayed REST cannot revert WS, new independent leaf accepted");
 }
 static void futureLinkAndCommand()throws Exception{
  PandoraStreamState p=pandora();long now=System.currentTimeMillis()/1000,future=now+3600;
  p.seed(obj("state_utc",now-10,"online",0,"online_utc",now-10,"bit_state_1",0),obj("command",now-10));
  p.accept(obj("type","state","data",obj("dev_id",17,"state",future,"online_mode",1,"online_utc",future,"command_utc",future)).toString());
  p.seed(obj("state_utc",now,"online",0,"online_utc",now,"bit_state_1",1),obj("command",now));
  DirectCloudModel.Vehicle v=p.vehicle();
  check("Disconnected".equals(v.state.opt("connection_state"))&&v.state.optLong("provider_online_at")==now*1000,"future link cannot poison valid following observation");
  check(v.state.optLong("provider_command_at")==now*1000,"future command cannot poison valid command clock");
  p.seed(null,obj("command",future));
  check(p.vehicle().state.optLong("provider_command_at")==now*1000,"future command from REST metadata ignored");
 }
 static void equalInvalidFix()throws Exception{
  PandoraStreamState p=pandora();
  push(p,100,"x",50,"y",60);
  push(p,101,"x",51,"y",JSONObject.NULL);
  check(!p.vehicle().state.has("geo"),"explicit invalid fix");
  push(p,101,"x",52);push(p,101,"y",62);
  check(!p.vehicle().state.has("geo"),"equal-time invalid GPS does not resurrect from partial replay");
  push(p,102,"x",52,"y",62);
  check(p.vehicle().state.has("geo"),"new fix restores GPS");
 }
 static void verifyPandoraClock()throws Exception {
  int failed=0;
  for(String name:new String[]{"sameClockRest","futureLinkAndCommand","equalInvalidFix"})try{
   ExternalFieldMergeChecks.class.getDeclaredMethod(name).invoke(null);System.out.println("PASS "+name);
  }catch(java.lang.reflect.InvocationTargetException e){failed++;System.out.println("FAIL "+name+": "+e.getCause());}
  check(failed==0,"Pandora clock regressions: "+failed);
 }
 static void commandEvidence()throws Exception{
  DirectCloudModel.Vehicle v=new DirectCloudModel.Vehicle("17","Test",obj("remote_start",true,"engine_running",true,
    "provider_io_field_at",obj("remote_start",120L,"engine_running",90L),"provider_io_observed",obj("remote_start",true)),Collections.emptySet());
  check(!DirectCloudModel.zontCommandObservation(v,"autolaunch_on",100,125),"old engine cannot confirm start");
  v.state.getJSONObject("provider_io_field_at").put("engine_running",126L);
  v.state.put("provider_io_observed",obj("engine_running",true));
  check(DirectCloudModel.zontCommandObservation(v,"autolaunch_on",100,130),"two separate post-command observations can confirm");
  v.state.put("provider_io_observed",obj("hood",true));
  check(!DirectCloudModel.zontCommandObservation(v,"autolaunch_on",100,135),"unrelated frame is not proof");
  v.state.put("remote_start",false).put("provider_io_observed",obj("remote_start",true));
  check(DirectCloudModel.zontCommandObservation(v,"autolaunch_off",100,135),"explicit off can confirm stop");
  check(!DirectCloudModel.zontCommandObservation(v,"autolaunch_off",124,135),"old remote receipt cannot confirm stop");
 }
 static void run()throws Exception{
  verifyPandoraClock();splitAuto();legacy();voltage();commandEvidence();
  PandoraStreamState s=new PandoraStreamState(obj("id",17,"type","alarm","features",obj("autostart",1)));
  s.seed(obj("state_utc",100,"x",50,"y",60,"voltage",12.5,"bit_state_1",4),null);
  push(s,103,"x",51);
  DirectCloudModel.Vehicle v=s.vehicle();
  check(v.state.getJSONObject("geo").getDouble("lat")==50,"Pandora half point must not invent a new fix");
  check(DirectCloudModel.measuredAt(v,"pandora","latitude",0)==100000,"Pandora original fix time");
  push(s,103,"y",61);
  v=s.vehicle();check(v.state.getJSONObject("geo").getDouble("lat")==51&&v.state.getJSONObject("geo").getDouble("lon")==61,"Pandora same-time split joins");
  check(DirectCloudModel.measuredAt(v,"pandora","latitude",0)==103000&&DirectCloudModel.measuredAt(v,"pandora","longitude",0)==103000,"Pandora paired timestamp");
  s.seed(obj("state_utc",102,"x",49,"y",59,"voltage",12.8),null);
  v=s.vehicle();check(v.state.getJSONObject("geo").getDouble("lat")==51&&v.state.getDouble("accum_voltage")==12.8,"older GPS does not block unrelated newer voltage");
  push(s,104,"y",JSONObject.NULL);
  check(!s.vehicle().state.has("geo"),"explicit invalid new axis clears fix");
  push(s,104,"x",55);
  check(!s.vehicle().state.has("geo"),"invalid counterpart must not be reconstructed");
  push(s,105,"x",52,"y",62);
  check(s.vehicle().state.has("geo"),"new fix restores point");
 }
}
