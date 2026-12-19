package ru.rak.ha;
public final class AutostartChecks {
 static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
 public static void main(String[] args){
  check(AutostartLayout.mode(360,1f)==AutostartLayout.Mode.ROW,"ordinary phone uses one compact status row");
  check(AutostartLayout.mode(285,1.5f)==AutostartLayout.Mode.SHELF&&AutostartLayout.mode(370,1.5f)==AutostartLayout.Mode.SHELF,"large-text details cannot push down primary controls");
  check(AutostartLayout.mode(620,1.1f)==AutostartLayout.Mode.SIDE,"expanded layout remains beside the car");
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
