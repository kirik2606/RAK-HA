package ru.rak.ha;
import android.content.*;
import org.json.*;
import java.util.*;
import java.util.function.*;
/** No sockets or real credentials. Real command/ACK/event/clock/retirement entry points. */
final class TecelPostCommandProbe {
 static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
 static final class Listener implements TecelClient.Listener {
  String current="42";JSONObject last=new JSONObject();int ack;
  public void devices(JSONArray d){}public void failure(String s,boolean b){}
  public void event(String d,JSONObject p){if(current.equals(d))try{TecelModel.merge(last,p);}catch(Exception e){throw new AssertionError(e);}}
  public void completion(int id,boolean ok){if(ok)ack++;}
  public boolean postReadCurrent(String d){return d.equals(current);}
 }
 static final class Wire extends TecelClient {
  long now=100000,wall=1700000000000L;Runnable scheduled;long at;
  final List<String> sent=new ArrayList<>();Consumer<JSONObject> reply;
  Wire(Context c,TecelClient.Listener l,String d,boolean pinned)throws Exception{
   super(c,new AuthCache(),l,d,pinned?"fixture":null,pinned?"fixture":null,true,pinned?()->true:null);
   listed=handshake=watchConfirmed=true;watched=new JSONArray().put(Long.parseLong(d));
   manualCapabilities.put(Long.parseLong(d),new JSONArray().put("GuardOn").put("GuardOff"));
  }
  long postNow(){return now;}long postWall(){return wall+now-100000;}
  boolean hubConnected(){return !closed;}
  void postLater(Runnable r,long wait){scheduled=r;at=now+wait;}
  void invokeAsync(String cmd,JSONObject p,Consumer<JSONObject> ok,Consumer<Throwable> fail){
   sent.add(cmd+":"+p.optLong("device_id"));reply=ok;
  }
  boolean invokeCache(String d,long id,long at,Post p){sent.add("read:"+id);return true;}
  void tick(long n){now=n;Runnable r=scheduled;if(r!=null&&at<=now){scheduled=null;r.run();}}
  void ack(boolean ok)throws Exception{reply.accept(new JSONObject().put("success",ok));}
  void field(String d,String key,String value,int source)throws Exception{
   JSONObject p=new JSONObject().put(key,value);
   if(source!=Integer.MIN_VALUE)p.put("last_device_exchange_time",java.time.Instant.ofEpochMilli(wall+source*1000L).toString());
   eventObject(new JSONObject().put("device_id",Long.parseLong(d)).put("device_state",p));}
 }
 static void run(Context c)throws Exception{
  android.content.SharedPreferences prefs=SecureStorage.prefs(c);
  prefs.edit().putString("online_source","tecel").putString("cloud_device","42").putString("tecel_cipher","fixture").putString("tecel_iv","fixture").putInt("legal_revision",LegalScreen.REVISION).commit();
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
 }
}
