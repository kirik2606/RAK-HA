package ru.rak.ha;

import org.json.JSONObject;

/** Restrictive, device-bound human Start interlocks. Absence of telemetry is not a grant or a denial. */
final class TecelManualStart {
 private static final String[] RAW={"autolaunch","engine_running","rpm","ignition_switch","autolaunch_ready",
     "hood","speed","program_neutral","autolaunch_not_ready_code"};
 // HA rows are not all interchangeable: the remote session, physical engine, RPM, etc. have distinct origins.
 private static final String[] HA={"remote_start_phase","engine_running","rpm","ignition","remote_start_readiness",
     "hood","speed","program_neutral","remote_start_reason","remote_start_session","remote_start"};
 private final long[] seen=new long[HA.length];
 private int blocks,generation=-1;
 private boolean corrupt;
 private Object choice=new Object();
 private long cycleAttempt,cycle,physicalCycle,completedPhase;
 TecelManualStart(String saved){
  if(saved==null||saved.isEmpty())return;
  try{
   String[] fields=saved.split(",",-1);
   if(fields.length!=seen.length+1&&fields.length!=seen.length+5)throw new IllegalArgumentException();
   blocks=Integer.parseInt(fields[0]);if(blocks<0||blocks>=(1<<seen.length))throw new IllegalArgumentException();
   for(int i=0;i<seen.length;i++){seen[i]=Long.parseLong(fields[i+1]);if(seen[i]<0)throw new IllegalArgumentException();}
   if(fields.length==seen.length+5){
    cycleAttempt=Long.parseLong(fields[seen.length+1]);cycle=Long.parseLong(fields[seen.length+2]);
    physicalCycle=Long.parseLong(fields[seen.length+3]);completedPhase=Long.parseLong(fields[seen.length+4]);
    if(cycleAttempt<0||cycle<0||physicalCycle<0||completedPhase<0
      ||cycle>0&&(cycleAttempt<=0||cycle<=cycleAttempt)
      ||physicalCycle>0&&(cycleAttempt<=0||physicalCycle<=cycleAttempt)
      ||completedPhase>0&&(cycle<=0||completedPhase<=cycle))throw new IllegalArgumentException();
   }
  }catch(RuntimeException invalid){corrupt=true;}
 }
 String saved(){StringBuilder s=new StringBuilder().append(blocks);for(long at:seen)s.append(',').append(at);s.append(',').append(cycleAttempt).append(',').append(cycle).append(',').append(physicalCycle).append(',').append(completedPhase);return corrupt?"invalid":s.toString();}
 boolean blocked(){return corrupt||blocks!=0;}
 void session(int next){if(next==generation)return;generation=next;newWatch();}
 void newWatch(){choice=new Object();}
 Object choice(int session,boolean authorized,boolean pending){session(session);return authorized&&!pending&&!blocked()?choice:null;}
 private void clearCycle(){cycleAttempt=cycle=physicalCycle=completedPhase=0;}
 void consumed(){choice=new Object();clearCycle();}
 /** Delta feeds can revoke, but only a new authenticated catalog can grant a command. */
 static final class StreamRights {
  private final java.util.HashSet<Long> revoked=new java.util.HashSet<>();
  void freshDiscovery(){revoked.clear();}
  boolean denied(long id){return revoked.contains(id);}
  boolean observe(long id,JSONObject record){
   if(id<=0||record==null)return false;
   boolean deny=false;
   if(record.has("permissions")){
    JSONObject rights=record.optJSONObject("permissions");
    deny=rights==null||rights.has("Control")&&!Boolean.TRUE.equals(rights.opt("Control"));
   }
   if(record.has("possible_commands")){
    Object caps=record.opt("possible_commands");
    if(caps instanceof JSONObject){
     JSONObject map=(JSONObject)caps;
     if(map.has("AutolaunchOn")||map.has("autolaunchOn"))deny|=!exactStartAction(caps);
    }else deny|=!exactStartAction(caps); // explicit exclusion, malformed or revoked list
   }
   return deny&&revoked.add(id);
  }
 }
 static boolean exactStartAction(Object caps){
  if(caps instanceof org.json.JSONArray)return TecelModel.affirmativeStart(caps);
  if(!(caps instanceof JSONObject))return false;
  JSONObject map=(JSONObject)caps;boolean found=false;
  for(String name:new String[]{"AutolaunchOn","autolaunchOn"}){
   if(!map.has(name))continue;Object entry=map.opt(name);
   if(Boolean.TRUE.equals(entry)){found=true;continue;}
   if(!(entry instanceof JSONObject))return false;JSONObject row=(JSONObject)entry;boolean known=false;
   for(String flag:new String[]{"enabled","allowed","available","supported"}){
    if(!row.has(flag))continue;if(!Boolean.TRUE.equals(row.opt(flag)))return false;known=true;
   }
   if(!known)return false;found=true;
  }
  return found;
 }
 static boolean authoritativeRow(JSONObject row,long id){
  if(row==null||id<=0)return false;Object device=row.opt("device_id");JSONObject rights=row.optJSONObject("permissions");
  return (device instanceof Integer||device instanceof Long)&&((Number)device).longValue()==id
      &&rights!=null&&Boolean.TRUE.equals(rights.opt("Control"))
      &&(exactStartAction(row.opt("possible_commands"))||TecelModel.serverDecidedStartRow(row,id));
 }
 private static int flag(Object v,Object deny,Object clear){return deny.equals(v)?1:clear.equals(v)?0:-1;}
 private static int number(Object v){return v instanceof Number||v instanceof String&&((String)v).matches("[0-9]{1,8}(\\.[0-9]{1,6})?")?VehicleSafety.rpm(String.valueOf(v)):-1;}
 private static int reason(Object v){
  // Settings/diagnostic strings are not action permissions. Recognize only the verified enum.
  return "NotReady".equals(v)?1:"".equals(v)?0:-1;
 }
 private static int rawFact(int i,Object v){
  switch(i){
   case 0:return "EnabledStarted".equals(v)||"EnabledStarting".equals(v)?1:"EnabledNormalStop".equals(v)?0:-1;
   case 1:return flag(v,Boolean.TRUE,Boolean.FALSE);
   case 2:case 6:return number(v);
   case 3:return "EngineStarted".equals(v)?1:"EngineOffNoKey".equals(v)||"EngineOff".equals(v)?0:-1;
   case 7:return flag(v,Boolean.FALSE,Boolean.TRUE);
   case 4:return Boolean.FALSE.equals(v)||"Off".equals(v)?1:Boolean.TRUE.equals(v)||"On".equals(v)?0:-1;
   case 5:return "Open".equals(v)?1:"Closed".equals(v)||"Close".equals(v)?0:-1;
   case 8:return reason(v);
   default:return -1;
  }
 }
 private void observeFact(int i,int fact,long at,boolean changedStream,boolean invalidStamp,long wall){
  if(fact<0)return;
  boolean old=(blocks&(1<<i))!=0;
  if(invalidStamp||at>0&&at<seen[i])return;
  if(at>0&&at==seen[i]&&old&&fact==0)return; // same timestamp may not overturn an explicit denial
  if(at==0&&fact==0&&old&&!changedStream)return;
  if(at>0)seen[i]=at;else if(fact==1||old)seen[i]=Math.max(seen[i],wall);
  if(fact==1)blocks|=1<<i;else blocks&=~(1<<i);
  if(old!=(fact==1))choice=new Object();
 }
 void direct(int session,JSONObject frame,long wall,boolean ordinaryStream){
  session(session);
  boolean has=frame.has("last_device_exchange_time");
  long at=VehicleSafety.observedMillis(TecelModel.value(frame,"last_device_exchange_time"));boolean invalid=has&&(at<=0||at>wall);
  for(int i=0;i<RAW.length;i++)if(frame.has(RAW[i]))observeFact(i,rawFact(i,TecelModel.raw(frame,RAW[i])),at,ordinaryStream,invalid,wall);
 }
 void gateway(int session,JSONObject fields,long wall){
  session(session);if(fields==null)return;
  for(int i=0;i<HA.length;i++){
   JSONObject row=fields.optJSONObject(HA[i]);if(row==null)continue;Object q=row.opt("quality");
   if(!"valid".equals(q)&&!"unverified".equals(q)&&!("stale".equals(q)&&Boolean.TRUE.equals(row.opt("last_known"))))continue;
   Object value=row.opt("value");int fact;
   switch(i){
    case 0:fact="starting".equals(value)||"on".equals(value)?1:"off".equals(value)?0:-1;break;
    case 2:case 6:fact=number(value);break;
    case 3:fact=-1;break; // HA ignition alone never establishes physical engine operation.
    case 4:fact=flag(value,"blocked","ready");break;
    case 7:fact=flag(value,Boolean.FALSE,Boolean.TRUE);break;
    case 8:fact=reason(value);break;
    default:fact=flag(value,Boolean.TRUE,Boolean.FALSE);
   }
   String stamp=row.optString("vehicle_measured_at","");if(stamp.isEmpty()||"null".equals(stamp))stamp=row.optString("ha_observed_at","");
   long at=VehicleSafety.observedMillis(stamp);observeFact(i,fact,at,false,at<=0||at>wall,wall);
  }
 }
 /** A timeout/ACK cannot lift a receipt. A stamped actual post-attempt ON and later stopped observation can. */
 boolean newCycle(JSONObject frame,long wall,long spent){return newCycle(frame,wall,spent,true);}
 boolean newCycle(JSONObject frame,long wall,long spent,boolean ordinaryStream){
  if(spent<=0){clearCycle();return false;}
  if(spent!=cycleAttempt){clearCycle();cycleAttempt=spent;} // Do not transfer a prior attempt's proof.
  if(corrupt)return false;
  long at=VehicleSafety.observedMillis(TecelModel.value(frame,"last_device_exchange_time"));
  if(at<=spent||at>wall||!AutostartState.recent(at,wall,AutostartState.SAMPLE_MS))return false;
  Object phase=TecelModel.raw(frame,"autolaunch");int rpm=number(TecelModel.raw(frame,"rpm"));
  Object physical=TecelModel.raw(frame,"engine_running");int ign=rawFact(3,TecelModel.raw(frame,"ignition_switch"));
  boolean stopped=rpm==0||Boolean.FALSE.equals(physical)||ign==0;
  boolean running=rpm>0||Boolean.TRUE.equals(physical)||ign==1;
  if(running&&stopped)return false;
  // A cache/Watch snapshot never seeds evidence of running. It may settle only a
  // previously observed, bound running cycle with a strictly newer, explicit
  // inactive phase AND physical stop. No stale ACK or synthetic retry grant.
  if(!ordinaryStream&&(!"EnabledNormalStop".equals(phase)||!stopped||running))return false;
  if(ordinaryStream&&"EnabledStarted".equals(phase)&&!stopped&&at>cycle){cycle=at;completedPhase=0;}
  if(ordinaryStream&&running&&at>physicalCycle)physicalCycle=at;
  if("EnabledNormalStop".equals(phase)&&!running&&at>cycle&&cycle>spent)completedPhase=at;
  boolean remoteComplete=completedPhase>cycle&&cycle>spent&&(completedPhase==at||at>completedPhase&&stopped);
  boolean physicalComplete="EnabledNormalStop".equals(phase)&&stopped&&physicalCycle>spent&&at>physicalCycle;
  if(!blocked()&&(remoteComplete||physicalComplete)){clearCycle();return true;}
  return false;
 }
}
