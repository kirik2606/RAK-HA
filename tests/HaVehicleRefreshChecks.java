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
  require(session.claimCold(first,"A:epoch-1",true,true)&&session.claimCold(first,"B:epoch-2",true,true)&&session.claimCold(first,"A:epoch-3",true,true),"wake-aware A to B to A selection generations each admit once");
  require(!session.claimCold(first,"A:epoch-3",true,true),"same selected generation cannot reopen automatically");
  session.close();require(!session.claimCold(first,"profile-C",true,true),"a background session cannot POST");
  session.open();require(!session.claimCold(first,"profile-A",true,true)&&session.claimCold(session.ticket(),"profile-A",true,true),"only a genuine foreground generation can reopen");

  require(HaVehicleRefresh.status("accepted")==HaVehicleRefresh.Status.ACCEPTED,"admitted only");
  require(HaVehicleRefresh.status("reused")==HaVehicleRefresh.Status.REUSED,"existing source read");
  require(HaVehicleRefresh.status("deferred")==HaVehicleRefresh.Status.DEFERRED,"provider budget deferral");
  require(HaVehicleRefresh.status("unavailable")==HaVehicleRefresh.Status.UNAVAILABLE&&HaVehicleRefresh.status("other")==null,"strict response enum");
  require(!HaVehicleRefresh.Status.DEFERRED.observes()&&!HaVehicleRefresh.Status.UNAVAILABLE.observes(),"no fast read or interpreted success from lack of scheduled read");
  require("Новых данных нет".equals(HaVehicleRefresh.Status.ACCEPTED.missing().message()),"accepted observation wait ends in neutral no-data feedback, not delivery wording");
  require("Новых данных нет".equals(HaVehicleRefresh.Status.REUSED.missing().message()),"existing observation wait has the same neutral no-data feedback");

  HaVehicleRefresh.Outcome deferred=HaVehicleRefresh.status("deferred").missing();
  require(deferred.message()==null&&!deferred.inline(),"an admitted cooldown is not a provider warning, error, or new-data hint");
  require(HaVehicleRefresh.Outcome.UNAVAILABLE.message()!=null&&HaVehicleRefresh.Outcome.NO_READ.message()!=null,"actual unavailable/denied errors are not muted");
  Map<String,HaVehicleRefresh.Sample> baseline=Collections.singletonMap("rpm",new HaVehicleRefresh.Sample(200,100));
  HaVehicleRefresh.Wait wait=new HaVehicleRefresh.Wait(baseline,220,1_000,0);
  wait.joinManual(1);require(wait.manual==1,"manual pull joins the existing cold request, not another POST");
  require(!wait.observe(baseline),"same cached state is not a new reading");
  require(!wait.observe(Collections.singletonMap("rpm",new HaVehicleRefresh.Sample(200,100))),"reprojected fixed source clocks are not evidence");
  require(!wait.observe(Collections.singletonMap("speed",new HaVehicleRefresh.Sample(219,0))),"newly projected cached fields are not evidence");
  require(wait.observe(Collections.singletonMap("rpm",new HaVehicleRefresh.Sample(250,110))),"new source packet is evidence even when the retained measurement predates the gesture");
  require(!wait.observe(Collections.singletonMap("rpm",new HaVehicleRefresh.Sample(219,219))),"a packet newer than baseline but entirely before the gesture does not fulfill the request");
  require(wait.observe(Collections.singletonMap("rpm",new HaVehicleRefresh.Sample(200,225))),"an independently dated new measurement settles ordinary waiting");
  HaVehicleRefresh.Wait missing=new HaVehicleRefresh.Wait(Collections.emptyMap(),220,1_000,1);
  require(missing.observe(Collections.singletonMap("rpm",new HaVehicleRefresh.Sample(221,0))),"empty first snapshot can later show an actually observed field");
  require(!missing.expired(1_500)&&!missing.expired(6_000)&&!missing.expired(11_000)&&missing.expired(13_000),"two ordinary poll samples only; no extra refresh operation");
  require(!missing.pollLimitReached()&&missing.pollLimitReached(),"stop waiting after two ordinary snapshot attempts");

  HaVehicleRefresh.ManualFeedback feedback=new HaVehicleRefresh.ManualFeedback();
  require(feedback.begin("")==0&&feedback.ticket("")==0,"no unbound gesture");
  long start=feedback.begin("A");
  require(!feedback.waiting(start,"B")&&feedback.timeout(start,"A")==null,"absence of admitted provider read cannot turn UI timeout into ordinary no-data");
  feedback.admitted(start,"A",HaVehicleRefresh.Status.DEFERRED);
  require(!feedback.show(start,"A",HaVehicleRefresh.Outcome.DEFERRED,0)&&feedback.timeout(start,"A")==null,"rate limits and errors never use the inline result");
  feedback.admitted(start,"A",HaVehicleRefresh.Status.ACCEPTED);
  require(feedback.timeout(start,"A")==HaVehicleRefresh.Outcome.ACCEPTED_NO_DATA,"admitted long wait can finish quietly");
  require(feedback.show(start,"A",feedback.timeout(start,"A"),1_000),"stable scoped hint");feedback.end();
  require(!feedback.waiting(start,"A")&&feedback.label("A",4_999).equals("Новых данных нет")&&feedback.label("A",5_000).isEmpty(),"no extension or renewal of inline hint");
  require(feedback.label("B",1_000).isEmpty()&&!feedback.observed(start,"B"),"no hint or cross-vehicle clear");
  require(feedback.observed(start,"A")&&feedback.label("A",1_000).isEmpty(),"later genuinely new sample hides the hint");
  long second=feedback.begin("A");feedback.admitted(start,"A",HaVehicleRefresh.Status.ACCEPTED);
  require(second!=start&&feedback.timeout(second,"A")==null&&!feedback.show(start,"A",HaVehicleRefresh.Outcome.ACCEPTED_NO_DATA,2_000),"delayed first callback never completes a second gesture");
  feedback.admitted(second,"A",HaVehicleRefresh.Status.REUSED);
  require(feedback.show(second,"A",feedback.timeout(second,"A"),2_000)&&!feedback.observed(start,"A"),"old late data cannot dismiss newer gesture's result");
  feedback.clear();require(feedback.label("A",2_001).isEmpty()&&!feedback.waiting(second,"A"),"disconnect or background clears everything except generation");
  require(feedback.begin("B")>second,"ticket cannot repeat when profile changes");
  HaVehicleRefresh.Wait joined=new HaVehicleRefresh.Wait(baseline,220,1_000,0);
  require(!joined.pollLimitReached(),"one background poll spent");joined.joinManual(second);
  require(joined.manual==second&&joined.pollLimitReached()&&joined.expired(13_000),"manual joins earlier read without resetting polls/time budget");
  require(HaVehicleRefresh.Outcome.NO_READ.message().contains("Нет разрешения")&&!HaVehicleRefresh.Outcome.UNAVAILABLE.inline(),"failures retain distinct classification");

 }
}
