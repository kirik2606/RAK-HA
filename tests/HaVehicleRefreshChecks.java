package ru.rak.ha;

import java.util.Collections;
import java.util.Map;

public final class HaVehicleRefreshChecks {
 static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
 public static void main(String[] args){
  HaVehicleRefresh.Foreground session=new HaVehicleRefresh.Foreground();
  session.open();long first=session.ticket();
  require(!session.claimCold(first,"profile-A",false,true),"legacy/missing capability does not consume an opening");
  require(!session.claimCold(first,"profile-A",true,false),"foreign or unverified binding cannot consume/schedule a refresh");
  require(session.claimCold(first,"profile-A",true,true),"first authenticated snapshot, including an empty one, admits a read-through");
  session.open();require(session.ticket()==first&&!session.claimCold(first,"profile-A",true,true),"in-place connection or configuration renewal does not repeat cold POST");
  require(session.claimCold(first,"profile-B",true,true)&&!session.claimCold(first,"profile-A",true,true),"different profile has its own one-shot; switching back does not replay");
  session.close();require(!session.claimCold(first,"profile-C",true,true),"a background session cannot POST");
  session.open();require(!session.claimCold(first,"profile-A",true,true)&&session.claimCold(session.ticket(),"profile-A",true,true),"only a genuine foreground generation can reopen");

  require(HaVehicleRefresh.status("accepted")==HaVehicleRefresh.Status.ACCEPTED,"admitted only");
  require(HaVehicleRefresh.status("reused")==HaVehicleRefresh.Status.REUSED,"existing source read");
  require(HaVehicleRefresh.status("deferred")==HaVehicleRefresh.Status.DEFERRED,"provider budget deferral");
  require(HaVehicleRefresh.status("unavailable")==HaVehicleRefresh.Status.UNAVAILABLE&&HaVehicleRefresh.status("other")==null,"strict response enum");
  require(!HaVehicleRefresh.Status.DEFERRED.observes()&&!HaVehicleRefresh.Status.UNAVAILABLE.observes(),"no fast read or interpreted success from lack of scheduled read");

  Map<String,HaVehicleRefresh.Sample> baseline=Collections.singletonMap("rpm",new HaVehicleRefresh.Sample(200,100));
  HaVehicleRefresh.Wait wait=new HaVehicleRefresh.Wait(baseline,220,1_000,false);
  wait.joinManual();require(wait.manual,"manual pull joins the existing cold request, not another POST");
  require(!wait.observe(baseline),"same cached state is not a new reading");
  require(!wait.observe(Collections.singletonMap("rpm",new HaVehicleRefresh.Sample(240,100))),"HA receipt advancing alone cannot refresh fixed vehicle-measured timestamp");
  require(!wait.observe(Collections.singletonMap("speed",new HaVehicleRefresh.Sample(219,0))),"newly projected cached fields are not evidence");
  require(wait.observe(Collections.singletonMap("rpm",new HaVehicleRefresh.Sample(250,110))),"both receipts and provider measurement advanced");
  HaVehicleRefresh.Wait missing=new HaVehicleRefresh.Wait(Collections.emptyMap(),220,1_000,true);
  require(missing.observe(Collections.singletonMap("rpm",new HaVehicleRefresh.Sample(221,0))),"empty first snapshot can later show an actually observed field");
  require(!missing.expired(1_500)&&!missing.expired(6_000)&&!missing.expired(11_000)&&missing.expired(13_000),"two ordinary poll samples only; no extra refresh operation");
  require(!missing.pollLimitReached()&&missing.pollLimitReached(),"stop waiting after two ordinary snapshot attempts");
 }
}
