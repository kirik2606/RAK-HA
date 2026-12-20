package ru.rak.ha;

/** Independent, device-bound evidence for the dashboard and existing manual command path. */
final class AutostartState {
 static final int NONE=-1, START=2, STOP=3;
 static final long SAMPLE_MS=120000L, FUTURE_MS=30000L;
 enum Readiness { LEGACY, UNKNOWN, READY, BLOCKED }
 enum Phase { UNKNOWN, OFF, STARTING, ON }
 final Boolean ignition,running,active,neutral;
 final Phase phase;
 final Readiness readiness;
 final boolean connected,sessionReported;
 final Integer seconds,minutes;
 AutostartState(Boolean ignition,Boolean running,Boolean active,Boolean neutral,Phase phase,Readiness readiness,
                 boolean connected,boolean sessionReported,Integer seconds,Integer minutes){
  this.ignition=ignition;this.running=running;this.active=active;this.neutral=neutral;
  this.phase=phase;this.readiness=readiness;this.connected=connected;this.sessionReported=sessionReported;
  this.seconds=seconds;this.minutes=minutes;
 }
 int action(){return action(connected,phase==Phase.STARTING,active,running,
    active==null&&sessionReported&&readiness==Readiness.LEGACY?Readiness.UNKNOWN:readiness);}
 int action(boolean explicitLegacyTecel){
  int current=action();
  if(current==NONE&&explicitLegacyTecel&&active==null&&phase!=Phase.STARTING
    &&Boolean.FALSE.equals(running)&&readiness==Readiness.LEGACY)return START;
  return current;
 }
 static Boolean physical(Boolean explicit,long explicitAt,String rpm,long rpmAt){
  Boolean measured=runningFromRpm(rpm,null);
  if(explicit==null)return measured;
  if(measured==null||explicit.equals(measured))return explicit;
  if(explicitAt<=0||rpmAt<=0||explicitAt==rpmAt)return null;
  return explicitAt>rpmAt?explicit:measured;
 }
 static int action(boolean connected,boolean starting,Boolean active,Boolean running,Readiness readiness){
  if(!connected)return NONE;
  if(Boolean.TRUE.equals(active))return STOP;
  if(starting||!Boolean.FALSE.equals(running))return NONE;
  if((Boolean.FALSE.equals(active)||active==null&&readiness==Readiness.LEGACY)
    &&(readiness==Readiness.READY||readiness==Readiness.LEGACY))return START;
  return NONE;
 }
 static Boolean flag(String v){return "on".equals(v)?Boolean.TRUE:"off".equals(v)?Boolean.FALSE:null;}
 static Boolean runningFromRpm(String v,Boolean explicit){
  if(explicit!=null)return explicit;
  int r=VehicleSafety.rpm(v);return r<0?null:r>0;
 }
 static Phase phase(Boolean active,boolean starting){
  return starting?Phase.STARTING:Boolean.TRUE.equals(active)?Phase.ON:Boolean.FALSE.equals(active)?Phase.OFF:Phase.UNKNOWN;
 }
 static Readiness readiness(String value,boolean supported){
  return "ready".equals(value)?Readiness.READY:"blocked".equals(value)?Readiness.BLOCKED:supported?Readiness.UNKNOWN:Readiness.LEGACY;
 }
 static boolean acceptPostCommandRead(int reads,long wait,long now,long deadline,boolean targetAlreadyObserved){
  return !targetAlreadyObserved&&reads>=0&&reads<3&&wait>=0&&now>=0&&deadline>now&&wait<deadline-now;
 }
 // Reused START is not an extension if the existing session can expire during transport.
 static final int REUSED_START_MARGIN_SECONDS=10,STARLINE_REUSE_MARGIN_SECONDS=20;
 static boolean canExtend(boolean connected,boolean active,Integer seconds,boolean dedicated,Integer minutes,long ageMillis){
  if(!connected||!active)return false;
  if(seconds!=null)return seconds>(dedicated?0:REUSED_START_MARGIN_SECONDS);
  if(dedicated||minutes==null||minutes<=1||ageMillis<0||ageMillis>SAMPLE_MS)return false;
  long lowerBoundMillis=(minutes-1L)*60000L-ageMillis;
  return lowerBoundMillis>REUSED_START_MARGIN_SECONDS*1000L;
 }
 static boolean recent(long measured,long now,long maxAge){
  return measured>0&&now>0&&measured-now<=FUTURE_MS&&now-measured<=maxAge;
 }
 static int exactDeadlineSeconds(long deadline,long now){
  long remaining=deadline-now;
  return deadline>now&&now>0&&remaining>0&&remaining<=86400000L?(int)((remaining+999)/1000):-1;
 }
 static String timer(Integer seconds,Integer minutes){
  if(seconds!=null&&seconds>=0)return String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
  return minutes!=null&&minutes>0?"≈ "+minutes+" мин":"";
 }
 AutostartState withSeconds(Integer projected){
  return new AutostartState(ignition,running,active,neutral,phase,readiness,connected,sessionReported,projected,minutes);
 }
 /** Explicit Tecel phase, scoped by the caller to one authenticated subscription and vehicle. */
 static final class TecelObservation {
  private Phase phase=Phase.UNKNOWN;
  private boolean reported,ordinaryStopFallback;
  private long received,validUntil,exchange;
  private long sessionAt,sessionExchange,timerAt,timerUntil,timerExchange;
  private boolean seenTransition,seenSessionBoundary,startedFromStarting;
  private Integer timerMinutes,lastPositive;
  void observe(Object raw,long elapsed,long deviceExchange,long wall){
   boolean first=!reported;
   reported=true;
   if(elapsed<=0||elapsed<received)return;
   Phase next=tecelPhase(raw);
   // Ordered old packets are not new evidence about the selected car.
   if(deviceExchange>0&&deviceExchange<exchange)return;
   if(deviceExchange>0&&!recent(deviceExchange,wall,SAMPLE_MS)){
    // An ordinary stopped legacy car still uses its independently fresh engine evidence
    // and existing capability check. A cached OFF is never painted as current.
    if(first&&next==Phase.OFF&&wall>deviceExchange)ordinaryStopFallback=true;
    if(next!=Phase.OFF)ordinaryStopFallback=false;
    return;
   }
   // An unstamped replay cannot prolong a live state.
   if(received>0&&next==phase&&deviceExchange<=exchange)return;
   boolean oldActive=active(phase)&&elapsed<validUntil;
   if(next==Phase.OFF||next==Phase.STARTING)seenSessionBoundary=true;
   if(!active(next)||!oldActive||next==Phase.STARTING&&phase!=Phase.STARTING){
    sessionAt=active(next)?elapsed:0;sessionExchange=active(next)?deviceExchange:0;
    timerAt=timerUntil=timerExchange=0;timerMinutes=null;
    seenTransition=next==Phase.STARTING||next==Phase.ON&&phase==Phase.OFF&&elapsed<validUntil;
    startedFromStarting=next==Phase.STARTING;
   }
   phase=next;received=elapsed;ordinaryStopFallback=next==Phase.OFF;
   validUntil=elapsed+SAMPLE_MS-(deviceExchange>0?Math.max(0,wall-deviceExchange):0);
   if(deviceExchange>0)exchange=deviceExchange;
  }
  static Phase tecelPhase(Object raw){
   if("EnabledNormalStop".equals(raw))return Phase.OFF;
   if("EnabledStarting".equals(raw))return Phase.STARTING;
   if("EnabledStarted".equals(raw))return Phase.ON;
   return Phase.UNKNOWN;
  }
  private static boolean active(Phase p){return p==Phase.STARTING||p==Phase.ON;}
  void observeTimer(Object raw,long elapsed,long deviceExchange,long wall){observeTimer(raw,elapsed,deviceExchange,wall,false);}
  void observeTimer(Object raw,long elapsed,long deviceExchange,long wall,boolean phaseInFrame){
   double numeric=raw instanceof Number?((Number)raw).doubleValue():0;
   Integer next=numeric>=1&&numeric<=1440&&numeric==Math.rint(numeric)?(int)numeric:null;
   if(!active(phase)){if(next!=null)lastPositive=next;return;}
   if(sessionAt<=0||elapsed<sessionAt||elapsed>=validUntil||elapsed<timerAt)return;
   if(deviceExchange>0&&(deviceExchange>wall||deviceExchange<sessionExchange||deviceExchange<timerExchange
       ||!recent(deviceExchange,wall,SAMPLE_MS)||sessionExchange<=0&&seenSessionBoundary&&!phaseInFrame&&timerMinutes==null))return;
   boolean changed=next!=null&&!next.equals(lastPositive);
   if(next!=null)lastPositive=next;
   // A changed delta right after a stamped STARTING can precede the ON
   // message. Neither an uncorrelated cold ON nor a previous raw echo suffices.
   boolean linked=changed&&(phaseInFrame&&received==elapsed&&seenTransition
       ||startedFromStarting&&sessionExchange>0&&elapsed-sessionAt<=15_000&&timerAt==0);
   if(next==null){timerMinutes=null;timerAt=elapsed;timerUntil=0;timerExchange=Math.max(timerExchange,deviceExchange);return;}
   if(deviceExchange<=0&&!linked&&(timerMinutes==null||next>=timerMinutes||elapsed>=timerUntil))return;
   if(next.equals(timerMinutes)&&deviceExchange<=timerExchange)return;
   if(deviceExchange==timerExchange&&deviceExchange>0&&timerAt>0&&(timerMinutes==null||next>timerMinutes))return;
   timerAt=elapsed;timerMinutes=next;timerExchange=Math.max(timerExchange,deviceExchange);
   long age=deviceExchange>0?wall-deviceExchange:0;
   long until=elapsed+Math.min(SAMPLE_MS,next*60_000L)-age;
   // An unlabeled delta may lower an existing still-current display, not keep it alive.
   timerUntil=deviceExchange<=0&&!linked?Math.min(timerUntil,until):until;
  }
  AutostartState state(Boolean ignition,Boolean running,boolean connected,long elapsed){
   return state(ignition,running,connected,elapsed,false);
  }
  AutostartState state(Boolean ignition,Boolean running,boolean connected,long elapsed,boolean unitsConfirmed){
   Phase live=connected&&received>0&&elapsed>=received&&elapsed<validUntil?phase:Phase.UNKNOWN;
   Boolean active=live==Phase.ON?Boolean.TRUE:live==Phase.OFF?Boolean.FALSE:null;
   Readiness readiness=!connected||reported&&live==Phase.UNKNOWN&&!ordinaryStopFallback?Readiness.UNKNOWN:Readiness.LEGACY;
   Integer minutes=unitsConfirmed&&live==Phase.ON&&timerAt>=sessionAt&&elapsed>=timerAt&&elapsed<timerUntil?timerMinutes:null;
   return new AutostartState(ignition,running,active,null,live,readiness,connected,reported,null,minutes);
  }
  boolean confirms(Phase target,long attempted,long elapsed){
   return received>attempted&&elapsed>=received&&elapsed<validUntil&&phase==target;
  }
 }
 /** A received HA sample can corroborate once; a clock change or reread alone cannot restart it. */
 static final class DisplayClock {
  String sample="";
  long deadline;
  Integer seconds(String identity,Integer value,long elapsed){
   if(identity.isEmpty()||value==null||value<=0||elapsed<0)return null;
   if(!identity.equals(sample)){sample=identity;deadline=elapsed+value*1000L;}
   int result=exactDeadlineSeconds(deadline,elapsed);
   return result>=0?result:null;
  }
  void clear(){sample="";deadline=0;}
 }
 /** Only valid, device-bound, active samples reach this 10-minute-call-rate-independent reducer. */
 static final class Counter {
  private long stateAt,observed;
  private int value=-1;
  private boolean stopped;
  synchronized boolean record(int remaining,boolean active,long providerState,long receivedWall,long receivedElapsed){
   if(providerState<=0||receivedWall<=0||receivedElapsed<=0||providerState-receivedWall>FUTURE_MS||providerState<stateAt||receivedElapsed<observed)return false;
   if(!active){stateAt=providerState;observed=receivedElapsed;value=-1;stopped=true;return false;}
   if(remaining<=0||remaining>86400)return false;
   if(stopped&&providerState<=stateAt)return false;
   if(value<0||providerState>stateAt){
    if(!recent(providerState,receivedWall,SAMPLE_MS))return false;
   }else{
    long elapsed=receivedElapsed-observed;
    if(elapsed<=0||elapsed>SAMPLE_MS||remaining>=value||value-remaining>elapsed/1000+30)return false;
    int predicted=seconds(receivedElapsed);
    if(predicted<0||remaining>predicted+10)return false;
   }
   stateAt=providerState;observed=receivedElapsed;value=remaining;stopped=false;return true;
  }
  synchronized long observed(){return value<0?0:observed;}
  synchronized long deadline(){return value<0?0:observed+value*1000L;}
  synchronized int seconds(long elapsed){
   if(value<0||elapsed<observed||elapsed-observed>SAMPLE_MS)return -1;
   long remaining=value-(elapsed-observed)/1000;
   return remaining<=0?-1:(int)remaining;
  }
 }
}
