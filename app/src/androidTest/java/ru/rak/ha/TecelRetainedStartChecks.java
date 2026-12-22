package ru.rak.ha;

import java.time.Instant;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs only against disposable provider frames; never creates a transport. */
final class TecelRetainedStartChecks {
 static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
 static final long E=1000000,W=1800000000000L;
 static int live(AutostartState.TecelObservation sample,long now){
  String rpm=LinkStatus.observationRecent(E,now)?"0":"";
  Boolean physical=AutostartState.physical(null,0,rpm,E);
  return sample.state(false,physical,true,now).action(true);
 }
 static JSONObject frame(long source,String phase,Object rpm,Object ready,String link)throws Exception{
  return new JSONObject().put("last_device_exchange_time",Instant.ofEpochMilli(source).toString())
      .put("autolaunch",phase).put("rpm",rpm).put("autolaunch_ready",ready).put("connection_state",link);
 }
 static JSONObject stopped(long stamp)throws Exception{
  return frame(stamp,"EnabledNormalStop",0,"On","Disconnected").put("ignition_switch","EngineOffNoKey").put("hood","Closed");
 }
 static JSONObject anchor(long at)throws Exception{
  return new JSONObject().put("last_device_exchange_time",Instant.ofEpochMilli(at).toString())
      .put("autolaunch","EnabledNormalStop");
 }
 static JSONObject rest()throws Exception{return new JSONObject().put("autolaunch_ready","On").put("rpm",0);}
 static void splitFrames()throws Exception{
  TecelRetainedStart ordered=new TecelRetainedStart();
  ordered.observe(1,anchor(W),W);
  ordered.observe(1,new JSONObject().put("autolaunch_ready","On"),W+400);
  require(ordered.offer(1)==0,"phase and readiness alone do not prove physical OFF");
  ordered.observe(1,new JSONObject().put("rpm",0),W+900);
  require(ordered.offer(1)==W,"ordered stamped phase then unstamped readiness/RPM must form one scoped offer");
  ordered.observe(1,new JSONObject().put("last_device_exchange_time",Instant.ofEpochMilli(W+900000).toString())
      .put("accum_voltage",12.5),W+900000);
  require(ordered.offer(1)==W,"an unrelated later exchange never re-dates the observed OFF");
  require(ordered.consume(1,W,W+900001,at->true),"the manual offer may be spent once");
  ordered.observe(1,anchor(W+900002),W+900002);
  ordered.observe(1,rest(),W+900003);
  require(ordered.offer(1)==0,"split OFF must not rearm an attempted Start without a genuine subsequent cycle");
  TecelRetainedStart same=new TecelRetainedStart();
  same.observe(1,anchor(W),W);
  same.observe(1,rest().put("last_device_exchange_time",Instant.ofEpochMilli(W).toString()),W+500);
  require(same.offer(1)==W,"same exchange timestamp may be repeated on complementary packets");
  for(String scenario:new String[]{"unanchored","late","newer-stamp","malformed","older","future","reconnect","hood","link","unknown","rpm-running","ambiguous-ready","replay"}){
   TecelRetainedStart no=new TecelRetainedStart();
   if(!"unanchored".equals(scenario))no.observe(1,anchor(W),W);
   int session=1;long end=W+900;
   if("late".equals(scenario))end=W+120001;
   if("reconnect".equals(scenario))session=2;
   if("newer-stamp".equals(scenario))no.observe(1,new JSONObject().put("last_device_exchange_time",Instant.ofEpochMilli(W+300).toString()),W+300);
   if("malformed".equals(scenario))no.observe(1,new JSONObject().put("last_device_exchange_time","invalid"),W+320);
   if("older".equals(scenario))no.observe(1,anchor(W-100),W+320);
   if("future".equals(scenario))no.observe(1,anchor(W+6000),W+320);
   if("hood".equals(scenario))no.observe(1,new JSONObject().put("hood","Open"),W+320);
   if("link".equals(scenario))no.observe(1,new JSONObject().put("connection_state","ConnectFailed").put("connected",true),W+320);
   if("unknown".equals(scenario))no.observe(1,new JSONObject().put("rpm",JSONObject.NULL),W+320);
   if("rpm-running".equals(scenario))no.observe(1,new JSONObject().put("rpm",900),W+320);
   if("ambiguous-ready".equals(scenario))no.observe(1,new JSONObject().put("autolaunch_ready","unknown"),W+320);
   if("replay".equals(scenario)){no.observe(1,new JSONObject().put("hood","Open"),W+100);no.observe(1,anchor(W),W+200);}
   no.observe(session,rest(),end);
   require(no.offer(session)==0,"reject split case: "+scenario);
  }
  for(int age:new int[]{4999,5000,5001}){
   TecelRetainedStart timed=new TecelRetainedStart();
   timed.observe(1,anchor(W),W,E);
   timed.observe(1,new JSONObject().put("autolaunch_ready","On"),W+50,E+100);
   timed.observe(1,new JSONObject().put("rpm",0),W+100,E+age);
   require((timed.offer(1)==W)==(age<5000),"receipt envelope boundary, not wall-clock drift: "+age);
  }
  TecelRetainedStart expiredAnchor=new TecelRetainedStart();
  expiredAnchor.observe(1,anchor(W),W+119000,E);
  expiredAnchor.observe(1,rest(),W+120001,E+1001);
  require(expiredAnchor.offer(1)==0,"each added fragment still requires a recent original source stamp");
  TecelRetainedStart rewatch=new TecelRetainedStart();
  rewatch.observe(1,anchor(W),W,E);
  rewatch.endGroup();
  rewatch.observe(1,rest().put("last_device_exchange_time",Instant.ofEpochMilli(W).toString()),W+100,E+100);
  require(rewatch.offer(1)==0,"renewed WatchDevice cannot join earlier pending facts, even if it replays the exchange");
  TecelRetainedStart.WatchReplay watch=new TecelRetainedStart.WatchReplay();
  require(watch.splitAllowed(E,true),"initial subscription is not a repeat Watch replay");
  watch.renewal(E);
  require(!watch.splitAllowed(E+9999,false)&&!watch.splitAllowed(E+14000,true)
      &&watch.splitAllowed(E+10000,false),"ACK cannot lift the 10-second replay guard, nor pending RPC expire it early");
  TecelRetainedStart duringWatch=new TecelRetainedStart();
  duringWatch.endGroup();
  duringWatch.observe(1,anchor(W),W,E,watch.splitAllowed(E,true));
  duringWatch.observe(1,rest(),W+100,E+100,watch.splitAllowed(E+100,false));
  require(duringWatch.offer(1)==0,"a partial anchor INSIDE the renewal replay window cannot seed new evidence");
  duringWatch.observe(1,rest(),W+10000,E+10000,watch.splitAllowed(E+10000,false));
  require(duringWatch.offer(1)==0,"the end of replay cannot revive a blocked seed");
  duringWatch.observe(1,anchor(W+10100),W+10100,E+10100,watch.splitAllowed(E+10100,false));
  duringWatch.observe(1,rest(),W+10200,E+10200,watch.splitAllowed(E+10200,false));
  require(duringWatch.offer(1)==W+10100,"ordinary newer exchange after replay may form a new manual offer");
  watch.renewal(E+10300);
  duringWatch.observe(1,stopped(W+10300),W+10300,E+10300,watch.splitAllowed(E+10300,true));
  require(duringWatch.offer(1)==W+10300,"existing complete single-frame path is not a split attempt");
  duringWatch.observe(1,new JSONObject().put("connection_state","ConnectFailed"),W+10400,E+10400,watch.splitAllowed(E+10400,true));
  require(duringWatch.offer(1)==0,"a failure during replay still immediately revokes the existing offer");
  TecelRetainedStart stampOnly=new TecelRetainedStart();
  stampOnly.observe(1,new JSONObject().put("last_device_exchange_time",Instant.ofEpochMilli(W).toString()),W,E);
  stampOnly.observe(1,stopped(W),W+100,E+100);
  require(stampOnly.offer(1)==0,"stamp-only frame does not authorize or renew later same-stamp complete fields");
  TecelRetainedStart backward=new TecelRetainedStart();
  backward.observe(1,anchor(W),W,E);
  backward.observe(1,new JSONObject().put("rpm",0),W+100,E+300);
  backward.observe(1,new JSONObject().put("autolaunch_ready","On"),W+200,E+200);
  require(backward.offer(1)==0,"regressed receive clock cannot combine different deliveries");
  TecelRetainedStart readinessFirst=new TecelRetainedStart();
  readinessFirst.observe(1,rest().put("last_device_exchange_time",Instant.ofEpochMilli(W).toString()),W,E);
  readinessFirst.observe(1,new JSONObject().put("autolaunch","EnabledNormalStop"),W+100,E+100);
  require(readinessFirst.offer(1)==W,"a qualifying readiness/physical-OFF anchor can also be followed by the phase");
  TecelRetainedStart a=new TecelRetainedStart(), b=new TecelRetainedStart();
  a.observe(1,anchor(W),W);b.observe(1,rest(),W+100);
  require(a.offer(1)==0&&b.offer(1)==0,"fragments from different vehicle/profile accumulators cannot combine");
 }
 static void run()throws Exception{
  splitFrames();
  TecelHumanStartChecks.run();
  AutostartState.TecelObservation sample=new AutostartState.TecelObservation();
  sample.observe("EnabledNormalStop",E,W,W);
  require(live(sample,E)==AutostartState.START,"fresh same-vehicle Start unchanged");
  require(live(sample,E+120001)==AutostartState.NONE,"source model still expires display evidence");
  require(TecelRetainedStart.select(AutostartState.STOP,W)==AutostartState.STOP,"no retained Stop or Extend");
  TecelRetainedStart proof=new TecelRetainedStart();
  proof.observe(1,stopped(W),W);
  require(TecelRetainedStart.select(live(sample,E+120001),proof.offer(1))==AutostartState.START,
      "age alone no longer removes the proved ordinary dashboard Start");
  require(proof.offer(2)==0,"another transport generation cannot use the proof");
  long attemptWall=W+120001;
  long[] storedAttempt={0};int attempts=0;
  if(proof.consume(1,W,attemptWall,at->{storedAttempt[0]=at;return true;}))attempts++;
  if(proof.consume(1,W,attemptWall,at->{storedAttempt[0]=at;return true;}))attempts++;
  require(attempts==1&&proof.offer(1)==0&&storedAttempt[0]==attemptWall,"one pre-I/O receipt even before an ACK");
  TecelRetainedStart otherView=new TecelRetainedStart();
  otherView.observe(1,stopped(W),W);otherView.syncAttempt(storedAttempt[0]);
  require(otherView.offer(1)==0&&otherView.ordinary(AutostartState.START)==AutostartState.NONE,
      "another already-open view also sees the spent action before a second tap");
  proof.observe(1,stopped(W),W+121000);
  proof.observe(2,frame(W+119000,"EnabledStarted",900,"On","Connected"),W+121100);
  proof.observe(2,stopped(W+121500),W+121500);
  require(proof.offer(2)==0,"a delayed, still recent ON older than actual attempt is not a new cycle");
  AutostartState.TecelObservation replay=new AutostartState.TecelObservation();
  replay.observe("EnabledNormalStop",E+121500,W+121500,W+121500);
  int ordinary=replay.state(false,false,true,E+121500).action(true);
  require(ordinary==AutostartState.START,"fixture's restamped OFF would previously reach ordinary dispatch");
  if(proof.ordinary(ordinary)==AutostartState.START)attempts++;
  require(attempts==1,"ordinary projection and invocation cannot dispatch an OFF replay after an old attempt");
  TecelRetainedStart restored=new TecelRetainedStart(storedAttempt[0]); // recreated Activity/login
  restored.observe(1,stopped(W+121500),W+121500);
  require(restored.offer(1)==0&&restored.ordinary(ordinary)==AutostartState.NONE,"persisted receipt blocks replay after recreation");
  proof.observe(2,stopped(W+200000),W+200000);
  proof.observe(2,stopped(W+201000),W+201000);
  require(proof.offer(2)==0,"replay/new timestamps and reconnect, with no cycle, do not rearm");
  proof.observe(2,stopped(W+201100).put("rpm",1700),W+201100);
  proof.observe(2,stopped(W+201200),W+201200);
  require(proof.offer(2)==0,"a contradiction does not constitute a real intervening engine cycle");
  proof.observe(2,frame(W+202000,"EnabledStarting",0,"On","Connected"),W+202000);
  proof.observe(2,stopped(W+202100),W+202100);
  require(proof.offer(2)==0,"starting alone does not rearm after a refusal or timeout");
  proof.observe(2,frame(W+202200,"EnabledStarted",850,"Off","Connected").put("hood","Open"),W+202200);
  proof.observe(2,stopped(W+202300),W+202300);
  require(proof.offer(2)==0,"ON with readiness/hood veto is not a genuine qualifying cycle");
  proof.observe(2,frame(W+202400,"EnabledStarted",850,"On","Connected")
      .put("ignition_switch","EngineStarted").put("hood","Closed"),W+202400);
  require(proof.offer(2)==0,"genuine running never offers retry on its own");
  proof.observe(2,stopped(W+203000),W+203000);
  require(proof.offer(2)==W+203000&&proof.ordinary(ordinary)==AutostartState.START&&proof.pendingAttempt()==0,
      "new ordered post-attempt ON and OFF restore the real ordinary request");
  TecelRetainedStart refusedLocally=new TecelRetainedStart();
  refusedLocally.observe(1,stopped(W),W);
  require(!refusedLocally.consume(1,W,attemptWall,at->false)&&refusedLocally.offer(1)==0
      &&refusedLocally.ordinary(ordinary)==AutostartState.START,"definitive local no-send failure does not wedge a fresh request");
  proof.observe(2,new JSONObject().put("autolaunch_ready","Off"),W+204000);
  require(proof.offer(2)==0,"explicit readiness denial wins even when unstamped");
  proof.observe(2,stopped(W+204000).put("rpm",1700),W+204000);
  require(proof.offer(2)==0,"manual running/contradictory rpm cannot infer Start");
  proof.observe(2,stopped(W+205000),W+205000);
  require(proof.offer(2)>0,"a later genuinely coherent snapshot restores eligibility");
  for(String blockedField:new String[]{"autolaunch","rpm","ignition_switch","engine_running","autolaunch_ready","hood","connection_state"}){
   TecelRetainedStart unknown=new TecelRetainedStart();
   unknown.observe(1,stopped(W),W);
   unknown.observe(1,new JSONObject().put(blockedField,JSONObject.NULL),W+1000);
   require(unknown.offer(1)==0,"explicit unknown revokes "+blockedField);
  }
  for(JSONObject blocked:new JSONObject[]{
    stopped(W).put("ignition_switch","EngineOn"), stopped(W).put("hood","Open"),
    stopped(W).put("connection_state","ConnectFailed"), stopped(W).put("connection_state","WaitingForConnect"),
    stopped(W).put("autolaunch","EnabledStarting"), stopped(W).put("autolaunch","Disabled"),
    stopped(W).put("engine_running",true), stopped(W).put("speed",12), stopped(W).put("program_neutral",false),
    stopped(W).put("autolaunch_not_ready_code","NotReady")}){
    TecelRetainedStart bad=new TecelRetainedStart();bad.observe(1,blocked,W);
    require(bad.offer(1)==0,"negative, active or transitional signal must not create authority");
  }
  TecelRetainedStart cold=new TecelRetainedStart();
  cold.observe(1,stopped(W-120001),W);
  cold.observe(1,stopped(W+1),W);
  JSONObject unstamped=stopped(W);unstamped.remove("last_device_exchange_time");
  cold.observe(1,unstamped,W);
  require(cold.offer(1)==0,"old cached, unstamped and future-dated cold frames cannot arm");
  JSONObject partial=stopped(W);
  partial.remove("rpm");partial.remove("ignition_switch");
  cold.observe(1,partial,W);
  cold.observe(1,new JSONObject().put("rpm",0).put("autolaunch_ready","On")
      .put("last_device_exchange_time",Instant.ofEpochMilli(W+1000).toString()),W+1000);
  require(cold.offer(1)==0,"distinct provider exchanges cannot create an initial coherent witness");
  JSONObject one=stopped(W+2000);one.remove("ignition_switch");
  cold.observe(1,one,W+2000);
  require(cold.offer(1)==W+2000,"one valid explicit stopped signal plus same-frame OFF is sufficient");
  cold.observe(1,stopped(W+1000).put("hood","Open"),W+2100);
  require(cold.offer(1)==0,"older contradiction cannot produce an offer and conservatively revokes one");
  JSONObject settingsOnly=new JSONObject().put("autolaunchOnSettings",true).put("autolaunchOffSettings",false)
      .put("autolaunchProlongate",true);
  JSONObject row=new JSONObject().put("device_id",42).put("permissions",new JSONObject().put("Control",true))
      .put("possible_commands",settingsOnly);
  require(!TecelModel.affirmativeStart(settingsOnly)&&TecelModel.serverDecidedStartRow(row,42),
      "selected settings-only shape with literal Control=true uses ordinary server-decision manual Start, not inferred grant");
  require(!TecelModel.serverDecidedStartRow(row,43)&&!TecelModel.serverDecidedStartRow(row,0),
      "other device cannot inherit the row's Control permission");
  require(!TecelModel.serverDecidedStartRow(new JSONObject(row.toString()).put("device_id",42.5),42),
      "never truncate a malformed device ID for the new route");
  for(Object control:new Object[]{JSONObject.NULL,false,"true",1}){
   JSONObject bad=new JSONObject(row.toString()).put("permissions",new JSONObject().put("Control",control));
   require(!TecelModel.serverDecidedStartRow(bad,42),"no explicit Control: no server-decided Start");
  }
  JSONObject missing=new JSONObject(row.toString());missing.remove("permissions");
  require(!TecelModel.serverDecidedStartRow(missing,42),"absent permissions do not authorize a manual offer");
  for(String action:new String[]{"AutolaunchOn","autolaunchOn"})for(Object entry:new Object[]{false,true,JSONObject.NULL,"unknown",new JSONObject(),new JSONObject().put("allowed",false)}){
   JSONObject caps=new JSONObject(settingsOnly.toString()).put(action,entry);
   require(!TecelModel.serverDecidedStartRow(new JSONObject(row.toString()).put("possible_commands",caps),42),
       "an explicit action entry can never fall back to settings-only server decision");
  }
  for(Object caps:new Object[]{new JSONObject(),new JSONObject().put("autolaunchOnSettings",true),
      new JSONObject().put("autolaunchOnSettings","true").put("autolaunchOffSettings",false),new JSONArray().put("AutolaunchOff")}){
   require(!TecelModel.serverDecidedStartRow(new JSONObject(row.toString()).put("possible_commands",caps),42),
       "unknown, missing, mistyped settings or explicit list not containing Start must not enable an offer");
  }
  require(!TecelModel.affirmativeStart(new JSONObject())&&!TecelModel.affirmativeStart(new JSONObject().put("AutolaunchOn",new JSONObject())),
      "legacy opaque capabilities are not affirmative for old evidence");
  require(!TecelModel.affirmativeStart(new JSONArray().put("AutolaunchOff"))
      &&!TecelModel.affirmativeStart(new JSONArray().put("AutolaunchOn").put(new JSONObject())),"exact addressed actions only");
  require(TecelModel.affirmativeStart(new JSONArray().put("AutolaunchOn"))
      &&TecelModel.affirmativeStart(new JSONObject().put("AutolaunchOn",true))
      &&TecelModel.affirmativeStart(new JSONObject().put("AutolaunchOn",new JSONObject().put("allowed",true))),
      "three explicit affirmative provider shapes");
  require(!TecelModel.affirmativeStart(new JSONObject().put("AutolaunchOn",new JSONObject().put("allowed",true).put("enabled",false))),
      "explicit deny beats positive");
  require(!TecelModel.affirmativeStart(new JSONObject().put("AutolaunchOn",true).put("autolaunchOn",false)),
      "contradictory capability alias cannot enable a retained Start");
  require(TecelModel.uniqueWatchedDevice(new JSONArray().put(7).put(42),42)
      &&!TecelModel.uniqueWatchedDevice(new JSONArray().put(42).put("42"),42)
      &&!TecelModel.uniqueWatchedDevice(new JSONArray().put(7),42),"zero or duplicate selected rows cannot authorize a retained Start");
  require(!TecelRetainedStart.privateBinding("p1","42").equals(TecelRetainedStart.privateBinding("p2","42"))
      &&!TecelRetainedStart.privateBinding("p1","42").equals(TecelRetainedStart.privateBinding("p1","43")),
      "receipt belongs to the exact profile/device without exposing it in preferences");
 }
 public static void main(String[] args)throws Exception{run();System.out.println("PASS: direct Tecel retained Start bounded split proof, age, exact native capability, one attempt, reconnect, transition and denials");}
}
