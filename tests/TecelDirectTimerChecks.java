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
  expect(view(a,true,true,128_501).minutes==null,"an identical unstamped sample must not renew an expiring timer");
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
  System.out.println("TECEL_DIRECT_TIMER_OK");
 }
}
