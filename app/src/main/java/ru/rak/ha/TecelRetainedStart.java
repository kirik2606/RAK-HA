package ru.rak.ha;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.function.LongPredicate;
import org.json.JSONObject;

/** One manual Start offer from one coherent same-vehicle sample; not display telemetry or proof of execution. */
final class TecelRetainedStart {
 private static final String[] FIELDS={"autolaunch","ignition_switch","engine_running","rpm","autolaunch_ready",
   "hood","connection_state","speed","program_neutral","autolaunch_not_ready_code"};
 private final HashSet<String> vetoes=new HashSet<>();
 private int generation=-1;
 private long watermark,proof,attempted,cycleAt;

 TecelRetainedStart(){this(0);}
 TecelRetainedStart(long savedAttempt){attempted=Math.max(0,savedAttempt);}
 static String privateBinding(String profile,String device){
  try{
   byte[] digest=MessageDigest.getInstance("SHA-256").digest(("tecel-retained-start\n"+profile+"\n"+device).getBytes(StandardCharsets.UTF_8));
   StringBuilder id=new StringBuilder(64);
   for(byte b:digest){id.append(Character.forDigit((b&255)>>>4,16));id.append(Character.forDigit(b&15,16));}
   return id.toString();
  }catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
 }
 void observe(int session,JSONObject frame,long wall){
  if(generation!=session){generation=session;proof=0;cycleAt=0;vetoes.clear();}
  boolean relevant=false;
  for(String field:FIELDS)relevant|=frame.has(field);
  if(!relevant)return;
  long at=VehicleSafety.observedMillis(TecelModel.value(frame,"last_device_exchange_time"));
  boolean ordered=at>watermark&&at<=wall&&AutostartState.recent(at,wall,AutostartState.SAMPLE_MS);
  if(ordered)watermark=at;
  AutostartState.Phase phase=AutostartState.TecelObservation.tecelPhase(TecelModel.raw(frame,"autolaunch"));
  String ignition=VehicleSafety.tecelEngine(TecelModel.value(frame,"ignition_switch"));
  int rpm=VehicleSafety.rpm(TecelModel.value(frame,"rpm"));
  Object explicit=TecelModel.raw(frame,"engine_running"),readiness=TecelModel.raw(frame,"autolaunch_ready");
  boolean permittedReading=Boolean.TRUE.equals(readiness)||"On".equals(readiness);
  String hood=TecelModel.value(frame,"hood"),link=TecelModel.value(frame,"connection_state");
  update(frame,"autolaunch",phase!=AutostartState.Phase.OFF,ordered);
  update(frame,"ignition_switch",!"off".equals(ignition),ordered);
  update(frame,"engine_running",!Boolean.FALSE.equals(explicit),ordered);
  update(frame,"rpm",rpm!=0,ordered);
  update(frame,"autolaunch_ready",!permittedReading,ordered);
  update(frame,"hood",!"Closed".equals(hood)&&!"Close".equals(hood),ordered);
  // A normal closed car session is not a failed link; the live cloud gate is separate.
  update(frame,"connection_state",!"Connected".equals(link)&&!"Disconnected".equals(link),ordered);
  int speed=VehicleSafety.rpm(TecelModel.value(frame,"speed"));
  if(speed>=0)update(frame,"speed",speed>0,ordered);
  Object neutral=TecelModel.raw(frame,"program_neutral");
  if(neutral instanceof Boolean)update(frame,"program_neutral",Boolean.FALSE.equals(neutral),ordered);
  Object reason=TecelModel.raw(frame,"autolaunch_not_ready_code");
  update(frame,"autolaunch_not_ready_code",reason!=null&&(!(reason instanceof String)||!((String)reason).trim().isEmpty()),ordered);

  boolean stopped=rpm==0||"off".equals(ignition)||Boolean.FALSE.equals(explicit);
  boolean running=rpm>0||"on".equals(ignition)||Boolean.TRUE.equals(explicit);
  boolean unresolved=frame.has("autolaunch")&&phase==AutostartState.Phase.UNKNOWN
      ||frame.has("engine_running")&&!(explicit instanceof Boolean)||frame.has("rpm")&&rpm<0
      ||frame.has("ignition_switch")&&"unknown".equals(ignition);
  boolean unsafe=false;
  for(String field:vetoes)if(!"autolaunch".equals(field)&&!"ignition_switch".equals(field)
      &&!"engine_running".equals(field)&&!"rpm".equals(field))unsafe=true;
  if(ordered&&attempted>0&&at>attempted&&!stopped&&!unresolved&&!unsafe
      &&(phase==AutostartState.Phase.ON||running))cycleAt=at;

  if(ordered&&phase==AutostartState.Phase.OFF&&stopped&&permittedReading&&vetoes.isEmpty()
      &&(attempted==0||cycleAt>attempted&&at>cycleAt)){
   proof=at;attempted=cycleAt=0;
  }
 }

 private void update(JSONObject frame,String field,boolean denied,boolean ordered){
  if(!frame.has(field))return;
  // Even an ambiguous or out-of-order negative cannot turn into affirmative evidence.
  if(denied){vetoes.add(field);proof=0;}
  else if(ordered)vetoes.remove(field);
 }

 long offer(int session){return generation==session&&attempted==0&&vetoes.isEmpty()?proof:0;}
 long pendingAttempt(){return attempted;}
 void syncAttempt(long recorded){
  // Another Activity may have spent this proof after the local view was built.
  if(recorded>attempted){attempted=recorded;proof=cycleAt=0;}
 }
 int ordinary(int action){return attempted>0&&action==AutostartState.START?AutostartState.NONE:action;}
 boolean consume(int session,long offered,long wall,LongPredicate store){
  if(offered<=0||wall<offered||offer(session)!=offered)return false;
  proof=0;
  if(!store.test(wall))return false; // no network attempt, the ordinary path is not locked
  attempted=wall;cycleAt=0;return true;
 }

 static int select(int live,long offered){
  return live==AutostartState.NONE&&offered>0?AutostartState.START:live;
 }
}
