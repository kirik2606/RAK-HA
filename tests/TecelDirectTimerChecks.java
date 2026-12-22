package ru.rak.ha;

/** Only synthetic fixture observations; zero cloud, device or command calls. */
public final class TecelDirectTimerChecks {
 static final long E=1000,W=1_800_000_000_000L;
 static void expect(boolean v,String m){if(!v)throw new AssertionError(m);}
 static void phase(AutostartState.TecelObservation o,String phase,long offset,long sourceOffset){
  o.observe(phase,E+offset,sourceOffset==Long.MIN_VALUE?0:W+sourceOffset,W+offset);
 }
 static void timer(AutostartState.TecelObservation o,Object raw,long offset,long sourceOffset)throws Exception{
  // Reflection lets the same observed behavior fail on the published baseline rather than failing to compile.
  try{o.getClass().getDeclaredMethod("observeTimer",Object.class,long.class,long.class,long.class)
    .invoke(o,raw,E+offset,sourceOffset==Long.MIN_VALUE?0:W+sourceOffset,W+offset);}
  catch(NoSuchMethodException absentOnBaseline){}
 }
 static AutostartState view(AutostartState.TecelObservation o,boolean consent,boolean connected,long offset)throws Exception{
  try{return (AutostartState)o.getClass().getDeclaredMethod("state",Boolean.class,Boolean.class,boolean.class,long.class,boolean.class)
    .invoke(o,true,true,connected,E+offset,consent);}
  catch(NoSuchMethodException absentOnBaseline){return o.state(true,true,connected,E+offset);}
 }
 public static void main(String[] args)throws Exception{
  long unstamped=Long.MIN_VALUE;
  AutostartState.TecelObservation a=new AutostartState.TecelObservation();
  phase(a,"EnabledNormalStop",0,0);
  timer(a,20.0,100,100);
  phase(a,"EnabledStarting",1000,1000);
  expect(view(a,true,true,1000).minutes==null,"pre-session sample cannot be consumed");
  timer(a,19.0,1500,1500);
  expect(view(a,true,true,1500).minutes==null,"transition is not active");
  phase(a,"EnabledStarted",2000,2000);
  expect(view(a,false,true,2000).minutes==null,"unit confirmation must be explicit");
  expect(Integer.valueOf(19).equals(view(a,true,true,2000).minutes),"fresh numeric 19.0 for the same verified active session must render as minutes");
  expect("≈ 19 мин".equals(AutostartState.timer(view(a,true,true,2000).seconds,view(a,true,true,2000).minutes)),"approximate minutes only");
  expect(view(a,true,true,2000).action(true)==AutostartState.STOP,"read-only timer does not change action");
  expect(view(a,true,false,2000).minutes==null,"disconnect clears live display");
  timer(a,8.0,2500,1200);
  expect(Integer.valueOf(19).equals(view(a,true,true,2500).minutes),"old timestamp cannot replace current");
  timer(a,"18",3000,3000);
  expect(view(a,true,true,3000).minutes==null,"strings do not become coerced timer values");
  timer(a,18.5,3500,3500);
  expect(view(a,true,true,3500).minutes==null,"fraction rejected, no rounding into certainty");
  timer(a,17.0,4000,4000);
  expect(Integer.valueOf(17).equals(view(a,true,true,4000).minutes),"next valid update becomes display");
  timer(a,0.0,4500,4500);
  expect(view(a,true,true,4500).minutes==null,"zero clears, never claims OFF");
  timer(a,16,5000,5000);
  expect(Integer.valueOf(16).equals(view(a,true,true,5000).minutes),"positive fresh update");
  timer(a,null,5500,5500);
  expect(view(a,true,true,5500).minutes==null && view(a,true,true,5500).phase==AutostartState.Phase.ON,"null invalidates only timer");
  timer(a,15.0,6000,6000);
  phase(a,"EnabledNormalStop",6500,6500);
  phase(a,"EnabledStarting",7000,7000);
  phase(a,"EnabledStarted",7500,7500);
  expect(view(a,true,true,7500).minutes==null,"previous active session timer cannot cross a stop");
  timer(a,15.0,8000,unstamped);
  expect(view(a,true,true,8000).minutes==null,"unstamped replay from prior session cannot seed new timer");
  timer(a,14.0,8500,8500);
  phase(a,"EnabledStarted",100_000,100_000);
  timer(a,14.0,101_000,unstamped);
  expect(Integer.valueOf(12).equals(view(a,true,true,128_501).minutes),"an identical echo cannot reset a 14 minute estimate");
  expect(view(a,true,true,848_500).minutes==null,"the estimate disappears at the original 14 minute deadline");
  expect(view(a,true,true,128_501).phase==AutostartState.Phase.ON,"phase evidence and countdown age independently");
  AutostartState.TecelObservation b=new AutostartState.TecelObservation();
  phase(b,"EnabledStarted",8500,8500);
  expect(view(b,true,true,8500).minutes==null,"another vehicle or replacement subscription starts empty");
  AutostartState.TecelObservation split=new AutostartState.TecelObservation();
  phase(split,"EnabledStarting",1000,1000);
  timer(split,19.0,1700,unstamped);
  expect(view(split,true,true,1700).minutes==null,"separate correlated reading never paints before ON");
  phase(split,"EnabledStarted",1900,1900);
  expect(Integer.valueOf(19).equals(view(split,true,true,1900).minutes),"a changed unstamped delta near stamped STARTING survives into ON");
  phase(split,"EnabledNormalStop",2100,2100);
  phase(split,"EnabledStarting",2200,2200);
  timer(split,19.0,2300,unstamped);
  phase(split,"EnabledStarted",2400,2400);
  expect(view(split,true,true,2400).minutes==null,"an identical raw echo cannot seed a different session even during STARTING");
  AutostartState.TecelObservation uncertain=new AutostartState.TecelObservation();
  phase(uncertain,"EnabledStarted",1_000,unstamped);
  timer(uncertain,20.0,1_100,unstamped);
  expect(view(uncertain,true,true,1_100).minutes==null,"an unlabelled timer delta cannot establish a cold uncertain session");
  uncertain.observeTimer(19.0,E+60_000,0,W+60_000,false,true);
  expect(uncertain.state(true,true,true,E+60_000).minutes==19,"ordinary subscribed delta can join explicit ON without a device clock");
  AutostartState.TecelObservation cold=new AutostartState.TecelObservation();
  phase(cold,"EnabledStarted",0,unstamped);
  cold.observeTimer(19.0,E,0,W,true); // one authenticated initial frame, not a catalog/cache join
  expect(Integer.valueOf(19).equals(cold.state(true,true,true,E).minutes),"cold active snapshot displays minutes by default");
  cold.observeTimer(18.0,E+60_000,0,W+60_000,false);
  expect(Integer.valueOf(18).equals(cold.state(true,true,true,E+60_000).minutes),"19 → 18 on direct Tecel");
  cold.observeTimer(17.,E+120_000,0,W+120_000,false);
  cold.observeTimer(16.,E+180_000,0,W+180_000,false);
  AutostartState quiet=cold.state(true,true,true,E+180_000);
  expect(Integer.valueOf(16).equals(quiet.minutes),"real decrements continue timer beyond a quiet phase");
  expect(quiet.phase==AutostartState.Phase.UNKNOWN&&quiet.action(true)==AutostartState.NONE,"timer cannot refresh a Start/Stop proof");
  phase(cold,"EnabledNormalStop",181_000,unstamped);
  expect(cold.state(true,true,true,E+181_000).minutes==null,"stop clears immediately");
  AutostartState.TecelObservation reverse=new AutostartState.TecelObservation();
  timer(reverse,19.0,0,0);
  expect(reverse.state(true,true,true,E).minutes==null,"raw timer alone is not a session");
  phase(reverse,"EnabledStarted",500,0);
  expect(Integer.valueOf(19).equals(reverse.state(true,true,true,E+500).minutes),"reversed exact-exchange frames still belong to one run");
  AutostartState.TecelObservation different=new AutostartState.TecelObservation();
  timer(different,19.0,0,0);phase(different,"EnabledStarted",500,500);
  expect(different.state(true,true,true,E+500).minutes==null,"different exchange never adopts older pre-start sample");
  AutostartState.MinuteClock clock=new AutostartState.MinuteClock();
  expect(clock.read("car",19,W,W,E)==19,"initial provider report");
  expect(clock.read("car",19,W,W+60_000,E+60_000)==18,"unchanged HA/Pandora report counts down");
  expect(clock.read("car",19,W,W-60_000,E+120_000)==17,"wall clock rollback cannot increase the timer");
  expect(clock.read("car",19,W+60_000,W+180_000,E+180_000)==16,"unchanged repost must not reset");
  expect(clock.read("car",12,W+190_000,W+190_000,E+190_000)==12,"new provider data corrects estimate");
  expect(clock.read("car",12,W+190_000,W+910_000,E+910_000)==null,"never count through zero");
  clock.clear();
  expect(clock.read("other",1,W,W+60_001,E+1000)==null,"switch cannot resurrect an elapsed reading");
  AutostartState.TecelObservation delayed=new AutostartState.TecelObservation();
  phase(delayed,"EnabledStarted",70_000,0);timer(delayed,1,70_000,0);
  expect(delayed.state(true,true,true,E+70_000).minutes==null,"70s old one-minute sample is at zero");
  AutostartState.TecelObservation delayedReverse=new AutostartState.TecelObservation();
  timer(delayedReverse,1,70_000,0);phase(delayedReverse,"EnabledStarted",70_500,0);
  expect(delayedReverse.state(true,true,true,E+70_500).minutes==null,"delayed reverse fragment cannot resurrect at zero");
  AutostartState.TecelObservation replay=new AutostartState.TecelObservation();
  phase(replay,"EnabledStarted",0,unstamped);
  replay.observeTimer(19.,E+1,0,W+1,true,false,W);
  expect(replay.state(true,true,true,E+1).minutes==null,"manual Watch cannot introduce cached first coframe timer");
  replay.observeTimer(18.,E+2000,W+2000,W+2000,false,false,W);
  expect(replay.state(true,true,true,E+2000).minutes==18,"strictly newer source observation may correct a Watch");
  replay.observeTimer(12.,E+3000,0,W+3000,false,false,W+2900);
  replay.observeTimer(30.,E+3100,W+1500,W+3100,false,false,W+2900);
  expect(replay.state(true,true,true,E+3000).minutes==18,"cached lower/increased/older Watch cannot replace timer");
  AutostartState.TecelObservation buffer=new AutostartState.TecelObservation();
  timer(buffer,19.,0,0);buffer.watchRenewed();phase(buffer,"EnabledStarted",500,0);
  expect(buffer.state(true,true,true,E+500).minutes==null,"pending fragments never cross a rewatch");
  clock.clear();clock.read("car",2,W,W+70_000,E+70_000);
  expect(clock.retained("car",2,W,E+80_000)==1,"already-validated identical source survives wall jumps");
  expect(clock.retained("other",2,W,E+80_000)==null&&clock.retained("car",2,W+1,E+80_000)==null,"no restoration across scope or receipt");
  expect(clock.retained("car",2,W,E+120_000)==null,"same observation expires on monotonic clock");
  replay.observeTimer(20.,E+180_000,0,W+180_000,false,true,-1);
  expect(replay.state(true,true,true,E+180_000).minutes==20,"genuine ordinary increase after extension corrects an active timer");
  replay.observe("EnabledNormalStop",E+181_000,0,W+181_000,-1);
  replay.observe("EnabledStarted",E+182_000,0,W+182_000,W+181_900);
  replay.observeTimer(19.,E+195_000,0,W+195_000,false,true,-1);
  expect(replay.state(true,true,true,E+195_000).minutes==null,"cached Watch ON after known OFF cannot authorize a later unpaired timer");
  System.out.println("TECEL_DIRECT_TIMER_OK");
 }
}
