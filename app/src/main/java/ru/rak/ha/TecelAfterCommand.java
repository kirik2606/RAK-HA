package ru.rak.ha;
/** Per-command read budget, based on monotonic dispatch time, not ACK/response time. */
final class TecelAfterCommand {
 final long started;
 int count;
 long last=-1;
 TecelAfterCommand(long started){this.started=started;}
 long due(long now,long cooldown){
  if(count>=2)return -1;
  long at=Math.max(Math.max(now,cooldown),Math.max(started+(count==0?5000:15000),last<0?started:last+10000));
  return at<started+20000?at:-1;
 }
 void readAt(long now){count++;last=now;}
 static boolean target(String key,String old,String value,String previousPhase,String incomingPhase){
  if("guard_on".equals(key))return "SafeGuardOn".equals(value);
  if("guard_off".equals(key))return "SafeGuardOff".equals(value);
  if("autolaunch_on".equals(key))return "EnabledStarted".equals(value);
  if("autolaunch_off".equals(key))return "EnabledNormalStop".equals(value);
  if("autolaunch_extend".equals(key)){
   if(!"EnabledStarted".equals(incomingPhase.isEmpty()?previousPhase:incomingPhase))return false;
   try{double before=Double.parseDouble(old),after=Double.parseDouble(value);return Double.isFinite(after)&&Double.isFinite(before)&&before>=0&&after>before;}catch(RuntimeException absent){return false;}
  }
  return false;
 }
 static boolean transition(String key,String old,String value){
  switch(key){case "guard_on":return "SafeGuardOff".equals(old);
   case "guard_off":return "SafeGuardOn".equals(old);
   case "autolaunch_on":return "EnabledNormalStop".equals(old);
   case "autolaunch_off":return "EnabledStarted".equals(old);
   case "autolaunch_extend":return true;default:return false;}
 }
}
