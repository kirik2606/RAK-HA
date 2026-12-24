package ru.rak.ha;
import java.time.Instant;
import org.json.JSONObject;

/** Synthetic fixtures only: does not construct an Android or provider transport. */
final class TecelHumanStartChecks {
 static final long W=1800000000000L;
 static void ok(boolean b,String why){if(!b)throw new AssertionError(why);}
 static JSONObject frame(String key,Object value,long at)throws Exception{
  JSONObject f=new JSONObject().put(key,value);
  if(at>0)f.put("last_device_exchange_time",Instant.ofEpochMilli(at).toString());return f;
 }
 static JSONObject ha(String key,Object value,long at)throws Exception{
  return new JSONObject().put(key,new JSONObject().put("value",value).put("quality","stale").put("last_known",true)
    .put("ha_observed_at",Instant.ofEpochMilli(at).toString()));
 }
 static void run()throws Exception{
  TecelManualStart s=new TecelManualStart("");
  ok(s.choice(1,true,false)!=null,"authenticated human manual Start, no telemetry");
  ok(s.choice(1,false,false)==null&&s.choice(1,true,true)==null,"no authority while pending or ungranted");
  Object rendered=s.choice(1,true,false);
  s.direct(1,new JSONObject().put("connection_state","ConnectFailed").put("connected",true).put("autolaunch",JSONObject.NULL)
      .put("autolaunch_ready","unknown").put("rpm","not a number").put("hood",JSONObject.NULL),W,false);
  ok(s.choice(1,true,false)==rendered,"missing/malformed/partial/vehicle link failure alone is not a veto");
  s.direct(1,new JSONObject().put("autolaunch_not_ready_code","new_unknown_enum").put("ignition_switch","EngineOn")
      .put("program_neutral","Off").put("autolaunch","Disabled"),W+1,true);
  ok(!s.blocked(),"ignition-only and unsupported provider enums aren't explicit start denials");
  for(Object[] test:new Object[][]{{"rpm",750,0},{"rpm","902","0"},{"engine_running",true,false},
      {"ignition_switch","EngineStarted","EngineOffNoKey"},{"hood","Open","Closed"},{"speed",25,0},
      {"program_neutral",false,true},{"autolaunch_ready","Off","On"},{"autolaunch_not_ready_code","NotReady",""},
      {"autolaunch","EnabledStarting","EnabledNormalStop"},{"autolaunch","EnabledStarted","EnabledNormalStop"}}){
   String key=(String)test[0];TecelManualStart q=new TecelManualStart("");
   q.direct(1,frame(key,test[1],W),W,false);
   ok(q.choice(1,true,false)==null,"explicit blocked "+key);
   q.direct(1,new JSONObject().put("accum_voltage",12.5).put(key,JSONObject.NULL),W+900000,true);
   q=new TecelManualStart(q.saved());
   ok(q.choice(2,true,false)==null,"aged veto persists across reconnect/recreation "+key);
   q.direct(2,frame(key,test[2],W-1),W+901000,true);
   q.direct(2,frame(key,test[2],W),W+901001,true);
   q.direct(2,frame(key,test[2],0),W+901002,false);
   ok(q.blocked(),"older, same-stamp conflict or refresh replay cannot clear "+key);
   q.direct(2,frame(key,test[2],W+901003),W+901003,true);
   ok(!q.blocked(),"authoritative same-fact update clears "+key);
  }
  s.direct(1,frame("engine_running",true,W),W,true);
  s.direct(1,frame("rpm",0,W+1),W+1,true);
  ok(s.blocked(),"RPM=0 does not erase explicit running");
  s.direct(1,frame("engine_running",false,0),W+2,true);
  ok(!s.blocked()&&rendered!=s.choice(1,true,false),"new normal changed delta clears its fact and invalidates earlier confirmation");
  Object first=s.choice(1,true,false);s.newWatch();ok(first!=s.choice(1,true,false),"new watch invalidates captured local intent");
  s.gateway(7,ha("remote_start_session",true,W),W+900000);
  s.gateway(7,new JSONObject(),W+900100);
  ok(s.blocked(),"reported old HA active session remains a veto across omission");
  s.gateway(7,ha("remote_start_session",false,W-1),W+900200);
  ok(s.blocked(),"older HA correction cannot lower the veto");
  s.gateway(7,ha("remote_start_session",false,W+100),W+900300);
  ok(!s.blocked(),"newer matching HA source clears its own field");
  TecelManualStart cycle=new TecelManualStart("");
  ok(!cycle.newCycle(frame("autolaunch","EnabledStarted",W-1),W+1,W),"old ON is not a new cycle");
  ok(!cycle.newCycle(frame("autolaunch","EnabledStarted",W+10).put("rpm",0),W+10,W),"conflicting ON with zero RPM cannot rearm");
  ok(!cycle.newCycle(frame("autolaunch","EnabledNormalStop",W+20).put("rpm",0),W+20,W),"OFF by itself cannot rearm uncertain request");
  ok(!cycle.newCycle(frame("autolaunch","EnabledStarted",W+30).put("rpm",800),W+30,W),"positive ON is not by itself a retry grant");
  ok(cycle.newCycle(frame("autolaunch","EnabledNormalStop",W+40).put("rpm",0),W+40,W),"subsequent stamped stopped cycle may clear exact bound receipt");
  TecelManualStart phaseOnly=new TecelManualStart("");
  ok(!phaseOnly.newCycle(frame("autolaunch","EnabledStarted",W+11),W+11,W), "phase marker is no dispatch");
  ok(phaseOnly.newCycle(frame("autolaunch","EnabledNormalStop",W+22),W+22,W),
      "later provider-stamped completed remote cycle does not require the unrelated physical engine to be returned again");
  TecelManualStart replay=new TecelManualStart("");
  ok(!replay.newCycle(frame("autolaunch","EnabledStarted",W+11),W+11,W,false)
      &&!replay.newCycle(frame("autolaunch","EnabledNormalStop",W+22).put("rpm",0),W+22,W,true),
      "Watch snapshot ON cannot seed an uncertain-attempt cycle");
  TecelManualStart physicalCycle=new TecelManualStart("");
  ok(!physicalCycle.newCycle(frame("engine_running",true,W+11),W+11,W)
      &&physicalCycle.newCycle(frame("autolaunch","EnabledNormalStop",W+22).put("rpm",0),W+22,W),
      "genuine separately stamped physical cycle plus explicit inactive phase qualifies");
  TecelManualStart reconnect=new TecelManualStart("");
  JSONObject began=frame("autolaunch","EnabledStarted",W+11).put("rpm",800);
  reconnect.direct(1,began,W+11,true);
  ok(!reconnect.newCycle(began,W+11,W,true),"ordinary run does not rearm");
  String persisted=reconnect.saved();
  reconnect=new TecelManualStart(persisted); // new app process and subscription
  JSONObject ended=frame("autolaunch","EnabledNormalStop",W+22).put("rpm",0);
  reconnect.direct(2,ended,W+22,false);
  ok(reconnect.newCycle(ended,W+22,W,false),"newer explicit stop may settle bound, previously observed run after recreation");
  TecelManualStart otherAttempt=new TecelManualStart(persisted);
  otherAttempt.direct(2,ended,W+22,false);
  ok(!otherAttempt.newCycle(ended,W+22,W+15,false),"old cycle cannot settle different receipt");
  TecelManualStart oldSnapshot=new TecelManualStart(persisted);
  JSONObject oldStop=frame("autolaunch","EnabledNormalStop",W+10).put("rpm",0);
  oldSnapshot.direct(2,oldStop,W+22,false);
  ok(!oldSnapshot.newCycle(oldStop,W+22,W,false),"older cached OFF cannot settle");
  TecelManualStart stillBlocked=new TecelManualStart(persisted);
  stillBlocked.direct(2,ended.put("hood","Open"),W+22,false);
  ok(!stillBlocked.newCycle(ended,W+22,W,false),"real hood veto survives restart");
  TecelManualStart split=new TecelManualStart("");
  split.direct(1,frame("hood","Open",W),W,false);
  JSONObject prior=frame("accum_voltage",12.6,W+10).put("hood","Open");
  JSONObject incoming=frame("hood","Closed",W+10);
  java.util.Map<String,Long> clocks=new java.util.HashMap<>();
  clocks.put("hood",W);
  JSONObject accepted=TecelModel.orderedCacheFields(incoming,clocks,W+10,W+11,true);
  JSONObject delta=TecelModel.changedCacheFieldsWithExchange(prior,accepted);
  split.direct(1,delta,W+11,false);
  ok(!split.blocked(),"newer per-field closure retains source stamp despite equal global exchange");
  ok(TecelModel.changedCacheFieldsWithExchange(incoming,incoming).length()==0,"exact duplicate still cannot refresh telemetry");
  TecelRetainedStart receipt=new TecelRetainedStart();
  ok(receipt.reserveHuman(W,t->true)&&!receipt.reserveHuman(W+100,t->true)&&receipt.ordinary(AutostartState.START)==AutostartState.NONE,
      "persist before I/O, no blind repeat from same/different control");
  receipt.settledHuman(W-1);ok(!receipt.reserveHuman(W+200,t->true),"wrong refusal must not unlock intent");
  receipt.settledHuman(W);ok(receipt.reserveHuman(W+11000,t->true),"only explicit exact settlement permits a later independent user action");
  JSONObject row=new JSONObject().put("device_id",42).put("permissions",new JSONObject().put("Control",true))
      .put("possible_commands",new JSONObject().put("autolaunchOnSettings",true).put("autolaunchOffSettings",false));
  ok(TecelManualStart.authoritativeRow(row,42)&&!TecelManualStart.authoritativeRow(row,21),"known schema + exact account rights, not inferred capability");
  row.put("possible_commands",new JSONObject().put("autolaunchOn",new JSONObject().put("allowed",true)));
  ok(TecelManualStart.authoritativeRow(row,42),"exact lower-camel affirmative action with Control and bound device");
  for(Object denial:new Object[]{false,JSONObject.NULL,"unknown",new JSONObject(),new JSONObject().put("allowed",false),new JSONObject().put("enabled","mistyped")}){
   JSONObject bad=new JSONObject().put("AutolaunchOn",true).put("autolaunchOn",denial);
   ok(!TecelManualStart.exactStartAction(bad),"any denied/invalid alias prevents explicit grant");
  }
  TecelManualStart.StreamRights rights=new TecelManualStart.StreamRights();
  ok(!rights.observe(42,frame("connection_state","ConnectFailed",0))&&!rights.denied(42),"vehicle link telemetry is not an ACL");
  ok(rights.observe(42,new JSONObject().put("permissions",new JSONObject().put("Control",false)))&&rights.denied(42)&&!rights.denied(43),
     "immediate same-device Control revocation in authenticated stream");
  ok(!rights.observe(42,row)&&rights.denied(42),"telemetry cannot restore revoked rights, even from a favorable-looking row");
  rights.freshDiscovery();ok(!rights.denied(42),"new authenticated catalog may recover according to its independently bound rights");
  ok(!rights.observe(42,new JSONObject().put("possible_commands",new JSONObject().put("autolaunchOnSettings",true))),
     "settings-only telemetry is neither permission nor denial");
  for(Object listing:new Object[]{new org.json.JSONArray().put("AutolaunchOff"),JSONObject.NULL,
      new JSONObject().put("autolaunchOn",false),new JSONObject().put("AutolaunchOn",new JSONObject())}){
   rights.freshDiscovery();
   ok(rights.observe(42,new JSONObject().put("possible_commands",listing)),"explicit exclusion or malformed action immediately fences Start");
  }
  row.put("permissions",new JSONObject().put("Control",false));ok(!TecelManualStart.authoritativeRow(row,42),"no Control");
  ok(!TecelModel.manualCapability(new JSONObject().put("autolaunchOn",false),"AutolaunchOn"),"explicit lower-case denial cannot enter via generic live path");
 }
}
