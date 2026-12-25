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
 // This display proof is intentionally separate from action()/Stop and command confirmation.
 boolean activeMinuteTimer(){return connected&&minutes!=null&&minutes>0&&(phase==Phase.ON||phase==Phase.UNKNOWN);}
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
 // If Android cannot expose its boot counter, never reuse elapsed time from another process.
 static final int DISPLAY_PROCESS_EPOCH=-2-new java.util.Random().nextInt(Integer.MAX_VALUE-2);
 static long displayDeadline(long until,long wall,long elapsed,long previousUntil,long previousAnchor,int boot,int previousBoot){
  long remaining=until-wall;
  if(until<=0||wall<=0||elapsed<0||remaining<=0||remaining>86_400_000L)return 0;
  long candidate=elapsed+remaining;
  if(until!=previousUntil)return candidate;
  // Missing boot count is usable within a running process but never re-anchor an expired sample.
  if(boot!=previousBoot||previousAnchor<=0)return 0;
  return Math.min(previousAnchor,candidate);
 }
 static int exactDeadlineSeconds(long deadline,long now){
  long remaining=deadline-now;
  return deadline>now&&now>0&&remaining>0&&remaining<=86400000L?(int)((remaining+999)/1000):-1;
 }
 static String timer(Integer seconds,Integer minutes){
  if(seconds!=null&&seconds>=0)return String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
  return minutes!=null&&minutes>0?"≈ "+minutes+" мин":"";
 }
 AutostartState withMinutes(Integer projected){
  return new AutostartState(ignition,running,active,neutral,phase,readiness,connected,sessionReported,seconds,projected);
 }
 static Integer remainingMinutes(Integer raw,long age){
  return raw==null||raw<1||raw>1440||age<0||age>=raw*60_000L?null:(int)(raw-age/60_000);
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
  private boolean seenTransition,seenSessionBoundary,startedFromStarting,timerPhaseVeto;
  private Integer timerMinutes,lastPositive,pending;
  private long pendingExchange,pendingAt;
  void watchRenewed(){pending=null;pendingAt=pendingExchange=0;}
  void observe(Object raw,long elapsed,long deviceExchange,long wall){observe(raw,elapsed,deviceExchange,wall,-1);}
  void observe(Object raw,long elapsed,long deviceExchange,long wall,long replayFloor){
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
   boolean admissible=replayFloor<0||deviceExchange>replayFloor&&deviceExchange<=wall;
   if(!admissible&&active(next)&&phase==Phase.OFF)timerPhaseVeto=true;
   else if(admissible)timerPhaseVeto=false;
   // An unstamped replay cannot prolong a live state.
   if(received>0&&next==phase&&deviceExchange<=exchange)return;
   boolean oldActive=active(phase)&&(elapsed<validUntil||phase==Phase.ON&&timerMinutes!=null&&elapsed<timerUntil);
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
   if(pending!=null&&active(next)&&deviceExchange>0&&deviceExchange==pendingExchange){
    timerMinutes=pending;timerAt=elapsed;timerUntil=pendingAt+pending*60_000L;timerExchange=deviceExchange;
   }
   pending=null;pendingAt=pendingExchange=0;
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
   observeTimer(raw,elapsed,deviceExchange,wall,phaseInFrame,false);
  }
  void observeTimer(Object raw,long elapsed,long deviceExchange,long wall,boolean phaseInFrame,boolean ordinaryStream){
   observeTimer(raw,elapsed,deviceExchange,wall,phaseInFrame,ordinaryStream,-1);
  }
  void observeTimer(Object raw,long elapsed,long deviceExchange,long wall,boolean phaseInFrame,boolean ordinaryStream,long replayFloor){
   if(timerPhaseVeto||replayFloor>=0&&(deviceExchange<=replayFloor||deviceExchange>wall||!recent(deviceExchange,wall,SAMPLE_MS)
       ||replayFloor>0&&deviceExchange<=timerExchange))return;
   long age=deviceExchange>0?Math.max(0,wall-deviceExchange):0;
   double numeric=raw instanceof Number?((Number)raw).doubleValue():0;
   Integer next=numeric>=1&&numeric<=1440&&numeric==Math.rint(numeric)?(int)numeric:null;
   if(!active(phase)){
    if(next!=null)lastPositive=next;
    pending=null;
    if(next!=null&&!phaseInFrame&&deviceExchange>0&&deviceExchange<=wall&&recent(deviceExchange,wall,SAMPLE_MS)
        &&(!reported||exchange>0&&deviceExchange>exchange)){pending=next;pendingAt=elapsed-age;pendingExchange=deviceExchange;}
    return;
   }
   boolean continuing=phase==Phase.ON&&timerMinutes!=null&&next!=null&&(next<timerMinutes||ordinaryStream||deviceExchange>timerExchange)
       &&elapsed>=timerAt&&elapsed<timerUntil;
   if(sessionAt<=0||elapsed<sessionAt||elapsed>=validUntil&&!continuing&&next!=null||elapsed<timerAt)return;
   if(deviceExchange>0&&(deviceExchange>wall||deviceExchange<sessionExchange||deviceExchange<timerExchange
       ||!recent(deviceExchange,wall,SAMPLE_MS)||sessionExchange<=0&&seenSessionBoundary&&!phaseInFrame&&timerMinutes==null))return;
   boolean changed=next!=null&&!next.equals(lastPositive);
   if(next!=null)lastPositive=next;
   // A changed delta right after a stamped STARTING can precede the ON
   // message. Neither an uncorrelated cold ON nor a previous raw echo suffices.
   boolean linked=changed&&(phaseInFrame&&received==elapsed&&(seenTransition||!seenSessionBoundary&&phase==Phase.ON)
       ||startedFromStarting&&sessionExchange>0&&elapsed-sessionAt<=15_000&&timerAt==0
       ||ordinaryStream&&phase==Phase.ON&&elapsed<validUntil&&timerMinutes==null);
   if(next==null){timerMinutes=null;timerAt=elapsed;timerUntil=0;timerExchange=Math.max(timerExchange,deviceExchange);return;}
   if(deviceExchange<=0&&!linked&&(timerMinutes==null||next>=timerMinutes&&!ordinaryStream||elapsed>=timerUntil))return;
   if(next.equals(timerMinutes))return;
   if(deviceExchange==timerExchange&&deviceExchange>0&&timerAt>0&&(timerMinutes==null||next>timerMinutes))return;
   timerAt=elapsed;timerMinutes=next;timerExchange=Math.max(timerExchange,deviceExchange);
   long until=elapsed+next*60_000L-age;
   // A changing, correlated counter can continue this timer, never the independent phase proof.
   timerUntil=deviceExchange<=0&&!linked&&!continuing?Math.min(timerUntil,until):until;
  }
  AutostartState state(Boolean ignition,Boolean running,boolean connected,long elapsed){
   return state(ignition,running,connected,elapsed,true);
  }
  AutostartState state(Boolean ignition,Boolean running,boolean connected,long elapsed,boolean unitsConfirmed){
   Phase live=connected&&received>0&&elapsed>=received&&elapsed<validUntil?phase:Phase.UNKNOWN;
   Boolean active=live==Phase.ON?Boolean.TRUE:live==Phase.OFF?Boolean.FALSE:null;
   Readiness readiness=!connected||reported&&live==Phase.UNKNOWN&&!ordinaryStopFallback?Readiness.UNKNOWN:Readiness.LEGACY;
   Integer minutes=unitsConfirmed&&connected&&timerMinutes!=null&&phase==Phase.ON&&timerAt>=sessionAt&&elapsed>=timerAt&&elapsed<timerUntil?(int)((timerUntil-elapsed+59_999)/60_000):null;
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
 /** Observe wall-clock age once; render using elapsed time. Never re-anchor on a duplicate poll. */
 static final class MinuteClock {
  String scope="";long stamp,deadline,lastElapsed;int initial;
  Integer read(String key,int raw,long at,long wall,long elapsed){
   if(key==null||key.isEmpty()||raw<1||raw>1440||at<=0||elapsed<0){clear();return null;}
   if(!scope.equals(key)){clear();scope=key;}
   if(stamp>0&&(at<stamp||elapsed<lastElapsed))return null;
   if(at!=stamp){
    if(wall<at||remainingMinutes(raw,wall-at)==null)return null;
    // A provider repeating an identical observation in a new envelope must not restart it.
    if(stamp==0||raw!=initial){initial=raw;deadline=elapsed+raw*60_000L-(wall-at);}
    stamp=at;
   }else if(raw!=initial)return null;
   lastElapsed=elapsed;
   long left=deadline-elapsed;
   return left>0?(int)((left+59_999)/60_000):null;
  }
  Integer retained(String key,int raw,long at,long elapsed){
   if(!scope.equals(key)||stamp<=0||at!=stamp||raw!=initial||elapsed<lastElapsed)return null;
   long left=deadline-elapsed;lastElapsed=elapsed;
   return left>0?(int)((left+59_999)/60_000):null;
  }
  void clear(){scope="";stamp=deadline=lastElapsed=0;initial=0;}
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
