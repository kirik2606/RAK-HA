package ru.rak.ha;
public final class AutostartChecks {
 static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
 public static void main(String[] args){
  check(AutostartLayout.mode(360,1f,true)==AutostartLayout.Mode.ROW,"ordinary phone uses one compact status row");
  check(AutostartLayout.mode(285,1.5f,true)==AutostartLayout.Mode.SHELF&&AutostartLayout.mode(370,1.5f,true)==AutostartLayout.Mode.SHELF,"large-text details cannot push down primary controls");
  check(AutostartLayout.mode(620,1.1f,false)==AutostartLayout.Mode.SIDE,"expanded layout remains beside the car");
  check(AutostartLayout.mode(524,1f,true)==AutostartLayout.Mode.ROW,"portrait presentation below the threshold is unchanged");
  check(AutostartLayout.mode(525,1f,true)==AutostartLayout.Mode.STACK&&AutostartLayout.mode(584,1.1f,true)==AutostartLayout.Mode.STACK,
     "wide portrait keeps the drawing central with full statuses below");
  check(AutostartLayout.mode(584,1.3f,true)==AutostartLayout.Mode.SHELF&&AutostartLayout.mode(584,1.5f,true)==AutostartLayout.Mode.SHELF,
     "large font keeps the wide portrait car centered without pushing controls below the readout");
  check(AutostartLayout.height(AutostartLayout.Mode.STACK,600,700)==224
  &&AutostartLayout.height(AutostartLayout.Mode.STACK,600,250)<=140,"reserve room for the expanded readout and short windows");
  check(AutostartLayout.height(AutostartLayout.Mode.ROW,375,635)<AutostartLayout.height(AutostartLayout.Mode.SHELF,375,635),"ordinary phone retains space for the two controls");
  check(AutostartState.action(true,false,null,null,AutostartState.Readiness.LEGACY)==AutostartState.NONE,"unknown session may not issue Stop");
  check(AutostartState.action(true,false,true,true,AutostartState.Readiness.BLOCKED)==AutostartState.STOP,"readiness is irrelevant to confirmed Stop");
  check(AutostartState.action(true,false,false,true,AutostartState.Readiness.READY)==AutostartState.NONE,"running manual engine is not an autostart session");
  check(AutostartState.action(true,false,false,false,AutostartState.Readiness.BLOCKED)==AutostartState.NONE,"ready-start block");
  check(AutostartState.action(true,false,false,false,AutostartState.Readiness.UNKNOWN)==AutostartState.NONE,"stale explicitly supported readiness cannot fall back");
  check(AutostartState.action(true,false,false,false,AutostartState.Readiness.LEGACY)==AutostartState.START,"manual legacy path retains an eligible explicit button");
  check(AutostartState.action(true,true,false,false,AutostartState.Readiness.READY)==AutostartState.NONE,"transition may not result in parallel Start");
  check(AutostartState.action(false,false,true,true,AutostartState.Readiness.READY)==AutostartState.NONE,"stale active is not dispatch authority");
  check(AutostartState.physical(false,1000,"850",1000)==null,"contradictory same-time physical evidence is unknown");
  check(Boolean.TRUE.equals(AutostartState.physical(false,1000,"850",1010)),"newer measured RPM prevents re-start");
  check(Boolean.FALSE.equals(AutostartState.physical(false,1010,"850",1000)),"newer explicit stop overrides old RPM");
  check(AutostartState.physical(false,0,"850",1000)==null,"unorderable conflicting physical evidence is not permission");

  long tecelWall=1000000,tecelElapsed=1000;
  AutostartState.TecelObservation tecel=new AutostartState.TecelObservation();
  check(tecel.state(false,false,true,tecelElapsed).action(true)==AutostartState.START,"legacy Tecel without a session field retains old Start");
  tecel.observe("EnabledNormalStop",tecelElapsed,tecelWall,tecelWall);
  check(tecel.state(false,false,true,tecelElapsed).phase==AutostartState.Phase.OFF&&tecel.state(false,false,true,tecelElapsed).action(true)==AutostartState.START,"observed Tecel normal stop permits Start only with stopped engine");
  check(tecel.state(true,true,true,tecelElapsed).action(true)==AutostartState.NONE,"ordinary engine running must not be stopped remotely");
  tecel.observe("EnabledStarting",tecelElapsed+1000,0,tecelWall+1000);
  AutostartState starting=tecel.state(true,false,true,tecelElapsed+1000);
  check(starting.phase==AutostartState.Phase.STARTING&&starting.active==null&&starting.action(true)==AutostartState.NONE,"Tecel Starting blocks repeat Start even with stopped engine");
  check(!tecel.confirms(AutostartState.Phase.ON,tecelElapsed,tecelElapsed+1000),"Starting is not post-command completion");
  tecel.observe("EnabledStarted",tecelElapsed+2000,tecelWall+2000,tecelWall+2000);
  AutostartState active=tecel.state(null,null,true,tecelElapsed+2000);
  check(active.phase==AutostartState.Phase.ON&&Boolean.TRUE.equals(active.active)&&active.action(true)==AutostartState.STOP,"explicit Tecel Started enables only Stop even when physical engine telemetry is absent");
  check(active.seconds==null&&active.minutes==null,"Tecel never estimates absent timer");
  check(tecel.confirms(AutostartState.Phase.ON,tecelElapsed,tecelElapsed+2000)&&!tecel.confirms(AutostartState.Phase.ON,tecelElapsed+2000,tecelElapsed+2000),"only post-command observed phase can corroborate");
  check(tecel.state(null,null,false,tecelElapsed+2000).phase==AutostartState.Phase.UNKNOWN,"disconnected scope does not display live Tecel mode");
  tecel.observe("EnabledNormalStop",tecelElapsed+3000,tecelWall+1000,tecelWall+3000);
  check(tecel.state(null,null,true,tecelElapsed+3000).phase==AutostartState.Phase.ON,"out-of-order exchange cannot mark session off");
  tecel.observe("EnabledStarted",tecelElapsed+90000,0,tecelWall+90000);
  AutostartState expired=tecel.state(false,false,true,tecelElapsed+122000);
  check(expired.phase==AutostartState.Phase.UNKNOWN&&expired.action(true)==AutostartState.NONE,"unstamped replay cannot renew or reenable a formerly supported session");
  tecel.observe("EnabledStarted",tecelElapsed+123000,tecelWall+123000,tecelWall+123000);
  check(tecel.state(null,null,true,tecelElapsed+123000).phase==AutostartState.Phase.ON,"same phase with a new scoped exchange can refresh observation");
  tecel.observe("EnabledStartedOther",tecelElapsed+124000,0,tecelWall+124000);
  check(tecel.state(false,false,true,tecelElapsed+124000).phase==AutostartState.Phase.UNKNOWN&&tecel.state(false,false,true,tecelElapsed+124000).action(true)==AutostartState.NONE,"unverified lookalike is unknown, not ON");
  tecel.observe(null,tecelElapsed+125000,0,tecelWall+125000);
  check(tecel.state(false,false,true,tecelElapsed+125000).action(true)==AutostartState.NONE,"explicit missing value does not create old Start authority");
  tecel.observe("EnabledNormalStop",tecelElapsed+126000,0,tecelWall+126000);
  check(tecel.confirms(AutostartState.Phase.OFF,tecelElapsed+124000,tecelElapsed+126000),"Tecel reports normal stop after the prior attempt");
  AutostartState.TecelObservation sleeping=new AutostartState.TecelObservation();
  sleeping.observe("EnabledNormalStop",tecelElapsed,tecelWall-130000,tecelWall);
  AutostartState cachedOff=sleeping.state(false,false,true,tecelElapsed);
  check(cachedOff.phase==AutostartState.Phase.UNKNOWN&&cachedOff.active==null&&cachedOff.action(true)==AutostartState.START,"cached ordinary stop uses prior explicit Start route with independent stopped engine, not a live OFF");
  check(sleeping.state(true,true,true,tecelElapsed).action(true)==AutostartState.NONE&&sleeping.state(null,null,true,tecelElapsed).action(true)==AutostartState.NONE&&sleeping.state(false,false,false,tecelElapsed).action(true)==AutostartState.NONE,"ordinary stop fallback never substitutes for live transport or independent stopped-engine evidence");
  AutostartState.TecelObservation oldOff=new AutostartState.TecelObservation();
  oldOff.observe("EnabledNormalStop",tecelElapsed,tecelWall,tecelWall);
  check(oldOff.state(false,false,true,tecelElapsed+120000).phase==AutostartState.Phase.UNKNOWN&&oldOff.state(false,false,true,tecelElapsed+120000).action(true)==AutostartState.START,"expired last ordinary stop preserves explicit Start, not live phase");
  for(String raw:new String[]{"EnabledStarted","EnabledStarting","EnabledStartedFuture",null}){
   AutostartState.TecelObservation staleOther=new AutostartState.TecelObservation();
   staleOther.observe(raw,tecelElapsed,tecelWall-130000,tecelWall);
  check(staleOther.state(false,false,true,tecelElapsed).action(true)==AutostartState.NONE,"stale active, starting, or unknown must not fall through to Start");
  }
  AutostartState.TecelObservation futureOff=new AutostartState.TecelObservation();
  futureOff.observe("EnabledNormalStop",tecelElapsed,tecelWall+31000,tecelWall);
  check(futureOff.state(false,false,true,tecelElapsed).action(true)==AutostartState.NONE,"future-dated OFF cannot create old Start authority");
  AutostartState.TecelObservation aged=new AutostartState.TecelObservation();
  aged.observe("EnabledStarted",tecelElapsed,tecelWall-119000,tecelWall);
  check(aged.state(false,false,true,tecelElapsed+999).action(true)==AutostartState.STOP&&aged.state(false,false,true,tecelElapsed+1000).action(true)==AutostartState.NONE,"received snapshot cannot start a second freshness window after an old device exchange");
  aged.observe("EnabledNormalStop",tecelElapsed+1001,tecelWall-120000,tecelWall+1001);
  check(aged.state(false,false,true,tecelElapsed+1001).action(true)==AutostartState.NONE,"older cached OFF cannot re-enable Start after active evidence");
  long started=1797675689000L;
  AutostartState.Counter t=new AutostartState.Counter();
  check(t.record(520,true,started,started,1000),"initial fresh session");
  check(!t.record(520,true,started,started+7000,8000),"identical sample must not renew an anchor");
  check(t.seconds(8000)==513,"monotonic countdown unaffected by unchanged data");
  check(t.record(496,true,started,started+24000,25000),"decreasing timer accepted even when state.ts is identical");
  check(!t.record(520,true,started,started+26000,27000),"cached higher old sample must not add time");
  check(t.seconds(27000)==494,"cache did not alter anchor");
  check(!t.record(300,true,started-1000,started+30000,31000),"out of order state rejected");
  check(t.seconds(145001)==-1,"expired sample never keeps a live countdown");
  check(!t.record(200,false,started,started+145000,146000)&&t.seconds(146000)==-1,"off clears timer, not a 0 minute indicator");
  check(!t.record(200,true,started,started+146000,147000),"stale replay can't reopen a stopped session on equal stamp");
  check(t.record(200,true,started+146000,started+146000,147000),"genuinely later verified session may establish a new anchor");
  check(AutostartState.exactDeadlineSeconds(started+45000,started)==45,"only explicit absolute deadline yields exact relative seconds");
  check(AutostartState.exactDeadlineSeconds(started,started)==-1,"past deadline is unknown/expired, no assertion of physical stop");
  check(!AutostartState.canExtend(true,true,null,false,null,0),"supported and active does not allow Extend when timer is absent");
  check(!AutostartState.canExtend(true,false,80,false,null,0),"stopped or unknown session cannot be extended");
  check(!AutostartState.canExtend(true,true,0,true,null,0),"expired dedicated deadline is not positive");
  check(AutostartState.canExtend(true,true,1,true,null,0),"positive dedicated deadline permits vendor-qualified extension");
  check(!AutostartState.canExtend(true,true,10,false,null,0)&&AutostartState.canExtend(true,true,11,false,null,0),"reused Start must have deadline margin");
  check(!AutostartState.canExtend(true,true,null,false,1,0),"one rounded minute supplies no safe lower bound");
  check(!AutostartState.canExtend(true,true,null,false,2,50000)&&AutostartState.canExtend(true,true,null,false,2,49000),"coarse conservative duration accounts for observation age");
  AutostartState.DisplayClock ha=new AutostartState.DisplayClock();
  check(ha.seconds("same",30,1000)==30&&ha.seconds("same",50,6000)==25,"wall clock changes do not rewind a HA countdown");
  check(AutostartState.acceptPostCommandRead(2,1000,9000,20000,false),"ACK without observed session retains the capped post-command read");
  check(!AutostartState.acceptPostCommandRead(2,1000,9000,20000,true),"observed target can stop bounded burst");
  check(!AutostartState.acceptPostCommandRead(3,1000,9000,20000,false),"maximum of three reads");
  check(!AutostartState.acceptPostCommandRead(1,10000,10000,20000,false),"cooldown never overrun");
 }
}
