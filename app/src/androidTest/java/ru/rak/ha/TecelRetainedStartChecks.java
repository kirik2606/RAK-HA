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
 static void run()throws Exception{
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
  require(cold.offer(1)==0,"different packets cannot create an initial coherent witness");
  JSONObject one=stopped(W+2000);one.remove("ignition_switch");
  cold.observe(1,one,W+2000);
  require(cold.offer(1)==W+2000,"one valid explicit stopped signal plus same-frame OFF is sufficient");
  cold.observe(1,stopped(W+1000).put("hood","Open"),W+2100);
  require(cold.offer(1)==0,"older contradiction cannot produce an offer and conservatively revokes one");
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
 public static void main(String[] args)throws Exception{run();System.out.println("PASS: direct Tecel retained Start age, exact native capability, one attempt, reconnect, transition and denials");}
}
