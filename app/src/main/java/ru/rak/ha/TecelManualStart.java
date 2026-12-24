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
 private Object choice=new Object();
 // A contradictory, explicitly reported readiness denial cannot revive the
 // same native offer merely because a later packet omits that field.
 private String contradictoryNativeOffer="";
 private long cycleAttempt,cycle,physicalCycle,completedPhase,haIgnitionAt,directRpmOffAt,directIgnitionOffAt;
 private boolean haIgnitionOff;
 TecelManualStart(String saved){
  if(saved==null||saved.isEmpty())return;
  try{
   String[] fields=saved.split(",",-1);
   if(fields.length!=seen.length+1&&fields.length!=seen.length+5&&fields.length!=seen.length+7&&fields.length!=seen.length+9)throw new IllegalArgumentException();
   blocks=Integer.parseInt(fields[0]);if(blocks<0||blocks>=(1<<seen.length))throw new IllegalArgumentException();
   for(int i=0;i<seen.length;i++){seen[i]=Long.parseLong(fields[i+1]);if(seen[i]<0)throw new IllegalArgumentException();}
   if(fields.length>=seen.length+5){
    cycleAttempt=Long.parseLong(fields[seen.length+1]);cycle=Long.parseLong(fields[seen.length+2]);
    physicalCycle=Long.parseLong(fields[seen.length+3]);completedPhase=Long.parseLong(fields[seen.length+4]);
    if(cycleAttempt<0||cycle<0||physicalCycle<0||completedPhase<0
      ||cycle>0&&(cycleAttempt<=0||cycle<=cycleAttempt)
      ||physicalCycle>0&&(cycleAttempt<=0||physicalCycle<=cycleAttempt)
      ||completedPhase>0&&(cycle<=0||completedPhase<=cycle))throw new IllegalArgumentException();
    if(fields.length>=seen.length+7){
     haIgnitionAt=Long.parseLong(fields[seen.length+5]);int off=Integer.parseInt(fields[seen.length+6]);
     if(haIgnitionAt<0||off<0||off>1||off==1&&haIgnitionAt==0)throw new IllegalArgumentException();
     haIgnitionOff=off==1;
     if(fields.length==seen.length+9){
      directRpmOffAt=Long.parseLong(fields[seen.length+7]);directIgnitionOffAt=Long.parseLong(fields[seen.length+8]);
      if(directRpmOffAt<0||directIgnitionOffAt<0)throw new IllegalArgumentException();
     }
    }
   }
  }catch(RuntimeException invalid){
   // An unreadable local record is not an explicit provider denial. Keep no
   // partial proof or veto from it; the authenticated catalog and new facts
   // still gate the user's explicit intent.
   blocks=0;java.util.Arrays.fill(seen,0);clearCycle();
   haIgnitionAt=directRpmOffAt=directIgnitionOffAt=0;haIgnitionOff=false;
  }
 }
 String saved(){StringBuilder s=new StringBuilder().append(blocks);for(long at:seen)s.append(',').append(at);s.append(',').append(cycleAttempt).append(',').append(cycle).append(',').append(physicalCycle).append(',').append(completedPhase).append(',').append(haIgnitionAt).append(',').append(haIgnitionOff?1:0).append(',').append(directRpmOffAt).append(',').append(directIgnitionOffAt);return s.toString();}
 boolean blocked(){return blocks!=0;}
 // A live authenticated native HA offer already evaluates provider readiness
 // (including raw fields the phone cannot receive), but not a reason to ignore
 // a contradictory physical state that the phone has actually observed.
 boolean physicalBlocked(){return (blocks&~((1<<4)|(1<<7)|(1<<8)))!=0;}
 String blockReason(){
  String[] reasons={"Автозапуск уже выполняется", "Двигатель работает", "Двигатель работает",
   "Двигатель работает", "Сигнализация сообщила о неготовности", "Открыт капот",
   "Автомобиль движется", "Программная нейтраль не подготовлена", "Сигнализация сообщила о неготовности",
   "Автозапуск уже выполняется", "Автозапуск уже выполняется"};
  for(int i=0;i<reasons.length;i++)if((blocks&(1<<i))!=0)return reasons[i];
  return "";
 }
 private boolean clearFact(int i){return (blocks&(1<<i))==0&&seen[i]>0;}
 private void reconcilePhysicalOff(long rpmOff,long ignitionOff,long wall){
  if((blocks&(1<<1))!=0&&clearFact(2)&&ignitionOff>seen[1]&&rpmOff>seen[1])
   observeFact(1,0,Math.min(ignitionOff,rpmOff),false,false,wall);
 }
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
  // New affirmative provider readiness supersedes an older diagnostic reason for
  // not being ready. Omitted reason is not independently refreshed. An explicit
  // same-packet reason/neutral denial and unrelated safety facts still win.
  if(!invalid&&at>0&&clearFact(4)&&seen[4]==at&&frame.has("autolaunch_ready")&&rawFact(4,TecelModel.raw(frame,"autolaunch_ready"))==0){
   if(!frame.has("autolaunch_not_ready_code")&&at>seen[8])observeFact(8,0,at,false,false,wall);
   if(!frame.has("program_neutral")&&at>seen[7])observeFact(7,0,at,false,false,wall);
  }
  // Old physical-running alias is not an everlasting independent veto once
  // both actual ignition-off and RPM=0 are strictly newer, even in split packets.
  if(!invalid){
   if(frame.has("rpm")&&rawFact(2,TecelModel.raw(frame,"rpm"))>=0){
    if((blocks&(1<<2))!=0)directRpmOffAt=0;
    else if(at>0&&seen[2]==at&&rawFact(2,TecelModel.raw(frame,"rpm"))==0)directRpmOffAt=at;
   }
   if(frame.has("ignition_switch")&&rawFact(3,TecelModel.raw(frame,"ignition_switch"))>=0){
    if((blocks&(1<<3))!=0)directIgnitionOffAt=0;
    else if(at>0&&seen[3]==at&&rawFact(3,TecelModel.raw(frame,"ignition_switch"))==0)directIgnitionOffAt=at;
   }
  }
  if(clearFact(3))reconcilePhysicalOff(directRpmOffAt,directIgnitionOffAt,wall);
 }
 private static long gatewayStamp(JSONObject row){
  for(String key:new String[]{"vehicle_measured_at","source_packet_at","ha_observed_at"}){
   Object value=row.opt(key);if(value==null||value==JSONObject.NULL)continue;
   if(!(value instanceof String)||((String)value).isEmpty())return 0;
   return VehicleSafety.observedMillis((String)value);
  }
  return 0;
 }
 private static int gatewayReason(Object v){
  return "program_neutral_required".equals(v)||"provider_disabled".equals(v)||"engine_start_not_configured".equals(v)?1:reason(v);
 }
 private static boolean gatewayRowUsable(JSONObject row){
  if(row==null)return false;Object q=row.opt("quality");
  return "valid".equals(q)||"unverified".equals(q)||"stale".equals(q)&&Boolean.TRUE.equals(row.opt("last_known"));
 }
 /** The native authenticated generation owns provider readiness, but cannot
  * override a physical veto or a conflicting explicit denial in its own packet. */
 boolean nativeOfferAllowed(String offered,JSONObject fields,long wall){
  if(offered==null||offered.isEmpty())return false;
  if(!blocked()){contradictoryNativeOffer="";return true;}
  if(fields!=null)for(int i:new int[]{4,7,8}){
   if((blocks&(1<<i))==0)continue;
   JSONObject row=fields.optJSONObject(HA[i]);if(!gatewayRowUsable(row))continue;
   long at=gatewayStamp(row);if(at<=0||at>wall||at!=seen[i])continue;
   Object value=row.opt("value");
   int fact=i==4?flag(value,"blocked","ready"):i==7?flag(value,Boolean.FALSE,Boolean.TRUE):gatewayReason(value);
   if(fact==1){contradictoryNativeOffer=offered;return false;}
  }
  return !physicalBlocked()&&!offered.equals(contradictoryNativeOffer);
 }
 void gateway(int session,JSONObject fields,long wall){
  session(session);if(fields==null)return;
  for(int i=0;i<HA.length;i++){
   JSONObject row=fields.optJSONObject(HA[i]);if(!gatewayRowUsable(row))continue;
   Object value=row.opt("value");int fact;
   switch(i){
    case 0:fact="starting".equals(value)||"on".equals(value)?1:"off".equals(value)?0:-1;break;
    case 2:case 6:fact=number(value);break;
    case 3:fact=-1;break; // HA ignition alone never establishes physical engine operation.
    case 4:fact=flag(value,"blocked","ready");break;
    case 7:fact=flag(value,Boolean.FALSE,Boolean.TRUE);break;
    case 8:fact=gatewayReason(value);break;
    default:fact=flag(value,Boolean.TRUE,Boolean.FALSE);
   }
   long at=gatewayStamp(row);
   // Ignition alone is not proof of running or stopped on HA. Preserve it as
   // independent corroboration, without turning ignition-on into an engine veto.
   if(i==3&&value instanceof Boolean&&at>0&&at<=wall
      &&(at>haIgnitionAt||at==haIgnitionAt&&Boolean.TRUE.equals(value))){
    haIgnitionAt=at;haIgnitionOff=Boolean.FALSE.equals(value);
   }
   observeFact(i,fact,at,false,at<=0||at>wall,wall);
  }
  if(clearFact(4)){
   if(seen[4]>seen[8])observeFact(8,0,seen[4],false,false,wall);
   if(seen[4]>seen[7])observeFact(7,0,seen[4],false,false,wall);
  }
  if(haIgnitionOff)reconcilePhysicalOff(seen[2],haIgnitionAt,wall);
 }
 /** A timeout/ACK cannot lift a receipt. A stamped actual post-attempt ON and later stopped observation can. */
 boolean newCycle(JSONObject frame,long wall,long spent){return newCycle(frame,wall,spent,true);}
 boolean newCycle(JSONObject frame,long wall,long spent,boolean ordinaryStream){
  if(spent<=0){clearCycle();return false;}
  if(spent!=cycleAttempt){clearCycle();cycleAttempt=spent;} // Do not transfer a prior attempt's proof.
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
