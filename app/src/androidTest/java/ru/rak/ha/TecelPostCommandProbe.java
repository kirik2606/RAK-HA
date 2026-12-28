package ru.rak.ha;
import android.content.*;
import org.json.*;
import java.util.*;
import java.util.function.*;
/** No sockets or real credentials. Real command/ACK/event/clock/retirement entry points. */
final class TecelPostCommandProbe {
 static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
 static final class Listener implements TecelClient.Listener {
  String current="42";JSONObject last=new JSONObject();int ack;Wire watching;boolean eligible=true;
  public void subscriptionConfirmed(){if(watching!=null)watching.initialSnapshot(current,()->eligible);}
  public void devices(JSONArray d){}public void failure(String s,boolean b){}
  public void event(String d,JSONObject p){if(current.equals(d))try{TecelModel.merge(last,p);}catch(Exception e){throw new AssertionError(e);}}
  public void completion(int id,boolean ok){if(ok)ack++;}
  public boolean postReadCurrent(String d){return d.equals(current);}
 }
 static final class Wire extends TecelClient {
  long now=100000,wall=1700000000000L;Runnable scheduled;long at,initialAt;
  final List<String> sent=new ArrayList<>();final List<Long> readAt=new ArrayList<>();Consumer<JSONObject> reply;
  Wire(Context c,TecelClient.Listener l,String d,boolean pinned)throws Exception{
   super(c,new AuthCache(),l,d,pinned?"fixture":null,pinned?"fixture":null,true,pinned?()->true:null);
   listed=handshake=watchConfirmed=true;watched=new JSONArray().put(Long.parseLong(d));
   manualCapabilities.put(Long.parseLong(d),new JSONArray().put("GuardOn").put("GuardOff"));
  }
  long postNow(){return now;}long postWall(){return wall+now-100000;}
  boolean hubConnected(){return !closed;}
  void scheduleInitial(Runnable r){initialAt=now+LinkStatus.InitialObservation.PUSH_GRACE_MS;}
  void postLater(Runnable r,long wait){scheduled=r;at=now+wait;}
  void invokeAsync(String cmd,JSONObject p,Consumer<JSONObject> ok,Consumer<Throwable> fail){
   JSONArray ids=p.optJSONArray("device_ids");
   sent.add(cmd+":"+(ids!=null?ids.optLong(0):p.optLong("device_id")));reply=ok;
  }
  boolean invokeCache(String d,long id,long at,Post p){sent.add("read:"+id);readAt.add(now);return true;}
  void subscribe(TecelPostCommandProbe.Listener l)throws Exception{l.watching=this;watchConfirmed=false;refresh();}
  void tick(long n){now=n;if(initialRecovery!=null&&now>=initialAt)initialRecovery.run();Runnable r=scheduled;if(r!=null&&at<=now){scheduled=null;r.run();}}
  void ack(boolean ok)throws Exception{reply.accept(new JSONObject().put("success",ok));}
  void field(String d,String key,String value,int source)throws Exception{
   JSONObject p=new JSONObject().put(key,value);
   if(source!=Integer.MIN_VALUE)p.put("last_device_exchange_time",java.time.Instant.ofEpochMilli(wall+source*1000L).toString());
   eventObject(new JSONObject().put("device_id",Long.parseLong(d)).put("device_state",p));}
 }
 static void cold(Context c)throws Exception{
  // Real Watch ACK, scoped EventObject handling and scheduler; no sockets.
  Listener l=new Listener();Wire a=new Wire(c,l,"42",false);a.subscribe(l);
  a.field("43","guard","SafeGuardOff",0);a.field("42","connection_state","Connected",0);a.field("42","rpm","unknown",0);
  a.ack(true);a.tick(104999);check(a.sent.equals(Arrays.asList("WatchDevice:42")),"ACK/connected are not telemetry; allow push grace");
  a.tick(105000);a.tick(119999);check(a.sent.equals(Arrays.asList("WatchDevice:42","read:42")),"one fallback, none for foreign vehicle");a.close();
  // Even before ACK, an undated replay from Watch must not overwrite already dated data.
  l=new Listener();a=new Wire(c,l,"42",false);a.subscribe(l);l.eligible=false;
  a.field("42","accum_voltage","13.9",0);a.tick(111000);
  a.field("42","accum_voltage","10.0",Integer.MIN_VALUE);
  check("13.9".equals(l.last.optString("accum_voltage")),"pre-ACK late undated replay cannot overwrite dated value");
  a.ack(true);a.tick(115000);a.field("42","accum_voltage","10.1",Integer.MIN_VALUE);
  check("13.9".equals(l.last.optString("accum_voltage"))&&a.readAt.isEmpty(),"late ACK correctly resets replay protection, no fallback on busy");
  a.close();
  // Valid guard and engine may arrive in different frames, on either side of the ACK.
  for(int ordering=0;ordering<3;ordering++){
   l=new Listener();a=new Wire(c,l,"42",false);a.subscribe(l);
   if(ordering<2)a.field("42","guard","SafeGuardOff",0);
   if(ordering==0)a.field("42","ignition_switch","EngineOffNoKey",0);
   a.ack(true);if(ordering==2)a.field("42","guard","SafeGuardOn",0);
   if(ordering>0)a.field("42","ignition_switch","EngineStarted",0);
   a.tick(105000);a.tick(120000);
   check(a.sent.equals(Arrays.asList("WatchDevice:42")),"no duplicate for valid current dashboard fields, order "+ordering);a.close();
  }
  l=new Listener();a=new Wire(c,l,"42",false);a.subscribe(l);a.field("42","accum_voltage","13.9",0);a.ack(true);
  check("13.9".equals(l.last.optString("accum_voltage"))&&a.readAt.isEmpty(),"partial push shown immediately");
  a.field("42","guard","SafeGuardOff",0);a.field("42","ignition_switch","unknown",0);a.field("43","ignition_switch","EngineStarted",0);
  a.tick(105000);a.tick(108000);check(a.readAt.equals(Arrays.asList(105000L)),"partial/foreign/invalid engine does not suppress recovery");
  a.field("42","accum_voltage","11.0",Integer.MIN_VALUE);a.field("42","accum_voltage","10.9",-1);
  check("13.9".equals(l.last.optString("accum_voltage")),"older/undated cache must not overwrite voltage");a.close();
  l=new Listener();a=new Wire(c,l,"42",false);a.subscribe(l);a.ack(true);a.tick(101000);
  check(a.refreshSnapshot("42"),"explicit swipe");a.tick(119000);
  check(a.readAt.equals(Arrays.asList(101000L)),"even a late scheduler does not duplicate manual cache read");a.close();
  for(int reason=0;reason<5;reason++){
   l=new Listener();a=new Wire(c,l,"42",false);a.subscribe(l);l.eligible=reason!=0;a.ack(reason!=1);
   if(reason==2)l.current="43";if(reason==3)a.close();if(reason==4)l.eligible=false;
   a.tick(105000);check(a.sent.size()==1,"no delayed read if rejected, busy, retired or closed "+reason);a.close();
  }
  l=new Listener();a=new Wire(c,l,"43",false);l.current="43";a.subscribe(l);a.ack(true);a.tick(105000);
  check(a.sent.equals(Arrays.asList("WatchDevice:43","read:43")),"new selected car has independent recovery");a.close();
  l=new Listener();a=new Wire(c,l,"42",false);a.subscribe(l);a.ack(true);a.tick(101000);a.command("42","guard_on");a.ack(true);
  a.tick(105000);a.tick(106000);a.tick(116000);a.tick(126000);
  check(a.sent.equals(Arrays.asList("WatchDevice:42","GuardOn:42","read:42","read:42"))&&a.readAt.equals(Arrays.asList(106000L,116000L)),"command cancels initial fallback, retains its +5/+15 reads only");a.close();
 }
 static void run(Context c)throws Exception{
  android.content.SharedPreferences prefs=SecureStorage.prefs(c);
  prefs.edit().putString("online_source","tecel").putString("cloud_device","42").putString("tecel_cipher","fixture").putString("tecel_iv","fixture").putInt("legal_revision",LegalScreen.REVISION).commit();
  cold(c);
  Listener l=new Listener();Wire w=new Wire(c,l,"42",false);
  w.field("42","guard","SafeGuardOff",-1);int request=w.command("42","guard_on");w.ack(true);
  w.tick(104999);check(w.sent.size()==1,"too early");w.tick(105000);w.tick(107000);w.field("42","guard","SafeGuardOn",7);
  check(w.postConfirmed(request),"new target push");w.tick(108000);w.field("42","guard","SafeGuardOff",2);w.field("42","guard","SafeGuardOff",Integer.MIN_VALUE);
  w.tick(115000);check("SafeGuardOn".equals(l.last.optString("guard"))&&w.sent.equals(Arrays.asList("GuardOn:42","read:42")),"stale reply/extra read");w.close();
  l=new Listener();w=new Wire(c,l,"42",false);w.field("42","guard","SafeGuardOff",-1);request=w.command("42","guard_on");w.ack(true);w.tick(105000);
  w.field("42","guard","SafeGuardOn",-1);w.tick(107000);w.field("42","speed","12",7);w.field("43","guard","SafeGuardOn",7);
  w.eventObject(new JSONObject().put("device_id",42).put("command_completion",new JSONObject().put("command","GuardOn").put("result","completed")));
  w.tick(115000);w.tick(125000);check(!w.postConfirmed(request)&&w.sent.equals(Arrays.asList("GuardOn:42","read:42","read:42")),"partial/notice/stale");w.close();
  l=new Listener();w=new Wire(c,l,"42",false);request=w.command("42","guard_on");w.tick(108000);check(w.sent.size()==1,"no pre-ACK");w.ack(true);w.tick(108000);w.tick(115000);w.tick(118000);
  check(w.sent.equals(Arrays.asList("GuardOn:42","read:42","read:42")),"delayed ACK");w.close();
  l=new Listener();w=new Wire(c,l,"42",false);w.command("42","guard_on");w.ack(true);Runnable abandoned=w.nextRead;w.close();w.now=105000;abandoned.run();check(w.sent.size()==1,"A-B-A old instance");
  l=new Listener();w=new Wire(c,l,"42",false);w.command("42","guard_on");w.ack(false);w.tick(119000);check(w.sent.size()==1,"read after refusal");w.close();
  // Pinned widget: actual route+settings grant, trySend, ACK callback, cache request, exact proof and closure.
  ProfileWidgetRead.Route route=ProfileWidgetRead.Route.capture(prefs,VehicleProfiles.active(prefs));check(route!=null,"synthetic profile route");
  ProfileTecelCommand pinned=new ProfileTecelCommand(c,route,1,()->true);
  Wire pin=new Wire(c,pinned,"42",true);pinned.client=pin;pinned.trySend();check(pinned.attempted.get()&&pin.sent.equals(Arrays.asList("GuardOn:42")),"pinned dispatch");
  pin.ack(true);pin.tick(105000);pin.tick(107000);pin.field("42","guard","SafeGuardOn",7);pin.tick(115000);
  check(pinned.outcome.get()!=null&&pinned.outcome.get().confirmed&&pin.sent.equals(Arrays.asList("GuardOn:42","read:42")),"pinned confirmation");
  // Active widget: real button path and owner ticket, using the same read scheduler.
  WidgetCommand.Grant grant=new WidgetCommand.Grant("close","42",prefs.getString("app_pin_mac",""),()->true);
  java.lang.reflect.Constructor<WidgetTecel> ctor=WidgetTecel.class.getDeclaredConstructor(Context.class,WidgetCommand.Grant.class,long.class,Runnable.class,WidgetTecel.ReadResult.class);
  ctor.setAccessible(true);WidgetTecel active=ctor.newInstance(c,grant,WidgetCommand.generation,(Runnable)()->{},null);
  Wire aw=new Wire(c,active,"42",false);active.client=aw;active.trySend();check(active.attempted,"active widget dispatch");aw.ack(true);aw.tick(105000);aw.tick(107000);aw.field("42","guard","SafeGuardOn",7);aw.tick(115000);
  check(active.finished&&aw.sent.equals(Arrays.asList("GuardOn:42","read:42")),"active widget confirmation");
  // The actual two foreground widget dispatchers, with a retained pre-upgrade
  // receipt, exact rights and no telemetry. Real callbacks, synthetic hub.
  long old=System.currentTimeMillis()-60000;
  SharedPreferences ledger=TecelStartAttempts.prefs(c);String receipt=TecelRetainedStart.privateBinding(route.id,"42");
  check(ledger.edit().putLong(receipt,old).commit(),"fixture receipt");
  try{
   ProfileTecelCommand retry=new ProfileTecelCommand(c,route,2,old,()->true);
   Wire rw=new Wire(c,retry,"42",true);rw.manualCapabilities.put(42L,new JSONArray().put("AutolaunchOn"));rw.explicitHumanStartDevices.add(42L);retry.client=rw;
   retry.trySend();retry.trySend();
   check(retry.attempted.get()&&rw.sent.equals(Arrays.asList("AutolaunchOn:42")),"profile unknown-state confirmed Start once");
   retry.close();
   long rotated=ledger.getLong(receipt,0);check(rotated>old,"durable new generation");
   WidgetCommand.Grant startGrant=new WidgetCommand.Grant("start","42",prefs.getString("app_pin_mac",""),old,()->true);
   WidgetTecel stale=ctor.newInstance(c,startGrant,WidgetCommand.generation,(Runnable)()->{},null);
   Wire sw=new Wire(c,stale,"42",false);sw.manualCapabilities.put(42L,new JSONArray().put("AutolaunchOn"));sw.explicitHumanStartDevices.add(42L);stale.client=sw;
   stale.trySend();check(sw.sent.isEmpty()&&ledger.getLong(receipt,0)==rotated,"old active-widget dialog cannot spend another attempt");sw.close();
  }finally{ledger.edit().remove(receipt).remove("manual:"+receipt).commit();}
  // Pinned widget must not turn a dated, old cache sample into a new physical
  // veto by assigning the local receive time. Shared newer OFF is authoritative.
  String interlock=TecelStartAttempts.safety(route.id,"42");String saved=ledger.getString(interlock,null);
  try{
   long wall=System.currentTimeMillis();
   TecelStartAttempts.observe(c,route.id,"42",new JSONObject().put("ignition_switch","EngineOffNoKey").put("rpm",0)
     .put("last_device_exchange_time",java.time.Instant.ofEpochMilli(wall-1000).toString()),true);
   ProfileTecelCommand clocked=new ProfileTecelCommand(c,route,2,0,()->true);
   Wire cw=new Wire(c,clocked,"42",true);cw.manualCapabilities.put(42L,new JSONArray().put("AutolaunchOn"));cw.explicitHumanStartDevices.add(42L);clocked.client=cw;
   // Deliver the literal provider callback (Wire's fixed clock is unrelated to Android uptime).
   clocked.event("42",new JSONObject().put("ignition_switch","EngineStarted").put("rpm",800)
     .put("last_device_exchange_time",java.time.Instant.ofEpochMilli(wall-600000).toString()));
   check(clocked.attempted.get()&&cw.sent.equals(Arrays.asList("AutolaunchOn:42")),"old cache is not a newly measured running engine on pinned widget");
   clocked.close();
  }finally{
   SharedPreferences.Editor cleanup=ledger.edit().remove(receipt).remove("manual:"+receipt);
   if(saved==null)cleanup.remove(interlock);else cleanup.putString(interlock,saved);
   cleanup.commit();
  }
 }
}
