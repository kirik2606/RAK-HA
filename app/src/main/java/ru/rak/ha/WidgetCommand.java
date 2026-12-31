package ru.rak.ha;
import android.app.*;
import android.content.*;
import android.os.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Single-use in-memory authorization; never persists a command for later execution. */
public final class WidgetCommand extends BroadcastReceiver {
 static final String[] KEYS={"guard_off","guard_on","autolaunch_on","autolaunch_off"};
 static final AtomicBoolean sending=new AtomicBoolean();static final AtomicBoolean appCommand=new AtomicBoolean();static final Object lock=new Object();static long generation;static Runnable onSettled;
 static final Handler ui=new Handler(Looper.getMainLooper());
 static final Map<String,Grant> grants=new HashMap<>();
 static final class Grant{final String action,device,verifier;final long expires,expectedStart;final java.util.function.BooleanSupplier foreground;Grant(String a,String d,String v,java.util.function.BooleanSupplier f){this(a,d,v,-1,f);}
  Grant(String a,String d,String v,long expected,java.util.function.BooleanSupplier f){expectedStart=expected;action=a;device=d;verifier=v;foreground=f;expires=SystemClock.elapsedRealtime()+15000;}}
 static void dispatch(Context c,String action,String device,String verifier,long expectedStart,java.util.function.BooleanSupplier foreground,Runnable done){execute(c.getApplicationContext(),new Grant(action,device,verifier,expectedStart,foreground),done);}
 static synchronized Grant consume(String nonce){return grants.remove(nonce);}
 static int index(String action){return Arrays.asList(VehicleWidgets.ACTIONS).indexOf(action);}
 static boolean target(int i,String v){if(i==0)return "off".equals(v);if(i==1)return "on".equals(v);try{double rpm=Double.parseDouble(v);return !Double.isNaN(rpm)&&!Double.isInfinite(rpm)&&rpm>=0&&(i==2?rpm>0:rpm==0);}catch(Exception e){return false;}}
 static boolean known(int i,String v){if(i<2)return "on".equals(v)||"off".equals(v);try{double rpm=Double.parseDouble(v);return !Double.isNaN(rpm)&&!Double.isInfinite(rpm)&&rpm>=0;}catch(Exception e){return false;}}
 static final String HA_PENDING_ELAPSED="command_ha_elapsed_deadline";
 static boolean pending(SharedPreferences p){
  if(p.contains(HA_PENDING_ELAPSED))return HaWidgetPollWindow.pendingReservation(p.getLong(HA_PENDING_ELAPSED,0),SystemClock.elapsedRealtime());
  return p.getLong("command_until",0)>System.currentTimeMillis();
 }
 static boolean busy(Context c){SharedPreferences p=c.getSharedPreferences(VehicleWidgets.CACHE,0);return ProfileWidgetCommand.busy(c)||pending(p)||sending.get()&&!p.getBoolean("dispatch_finished",false);}
 static void clearPending(Context c,long deadline){synchronized(lock){SharedPreferences p=c.getSharedPreferences(VehicleWidgets.CACHE,0);if(p.getLong("command_until",0)==deadline)p.edit().remove("command_until").remove(HA_PENDING_ELAPSED).remove("command_action").remove("command_device").remove("command_baseline").remove("command_started").remove("command_sent").apply();}}
 private static final java.util.concurrent.ScheduledExecutorService HA_DEADLINES=java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"rak-ha-widget-deadline");t.setDaemon(true);return t;});
 // Both HA widget routes create and exclusively own this session. Cancellation at the
 // deadline interrupts a slow ACK/status/state network call, never another dashboard session.
 static final class HaAttempt implements AutoCloseable{
  final long reservedWall=System.currentTimeMillis(),reservedElapsed=SystemClock.elapsedRealtime();
  final long wallDeadline=reservedWall+HaWidgetPollWindow.RESERVATION_MS,reservationDeadline=reservedElapsed+HaWidgetPollWindow.RESERVATION_MS;
  final RakApiSession session;long wall,deadline;
  java.util.concurrent.ScheduledFuture<?> cancellation;
  HaAttempt(RakApiSession session){this.session=session;}
  void start(){
   if(cancellation!=null)throw new IllegalStateException("Command window already started");
   wall=System.currentTimeMillis();deadline=SystemClock.elapsedRealtime()+HaWidgetPollWindow.WINDOW_MS;
   cancellation=HA_DEADLINES.schedule(session::close,HaWidgetPollWindow.WINDOW_MS,java.util.concurrent.TimeUnit.MILLISECONDS);
  }
  boolean open(){return cancellation!=null&&SystemClock.elapsedRealtime()<deadline;}
  @Override public void close(){if(cancellation!=null&&open())cancellation.cancel(false);}
 }
 static void result(Context c,String action,String message,boolean success){String profile=VehicleProfiles.token(c);ui.post(()->{if(!VehicleProfiles.current(SecureStorage.prefs(c),profile))return;SharedPreferences p=c.getSharedPreferences(VehicleWidgets.CACHE,0);long expiry=System.currentTimeMillis()+(success?3000:5000);p.edit().putString("command_result",message).putString("result_action",action).putBoolean("result_success",success).putLong("result_until",expiry).apply();VehicleWidgets.refresh(c);ui.postDelayed(()->{if(p.getLong("result_until",0)==expiry){p.edit().remove("command_result").remove("result_action").remove("result_success").remove("result_until").apply();VehicleWidgets.refresh(c);}},success?3000:5000);});}
 @Override public void onReceive(Context context,Intent intent){/* legacy receiver intentionally cannot send commands */}
 // Read-only observation in the original authenticated session. Never prepares or resends a command.
 static boolean observeHa(RakApiSession session,String key,String field,org.json.JSONObject baseline,org.json.JSONObject caps,long attemptedWall,long deadline,java.util.function.BooleanSupplier valid,java.util.function.Consumer<org.json.JSONObject> publish)throws Exception{
  String before=RakApiVehicle.baseline(field,baseline);
  return HaWidgetPollWindow.observe(deadline,SystemClock::elapsedRealtime,valid,Thread::sleep,()->{
   org.json.JSONObject fields=RakApiVehicle.fields(session.state());
   if(SystemClock.elapsedRealtime()>=deadline||!valid.getAsBoolean())return false;
   publish.accept(fields);String observation="guard".equals(field)?field:RakApiVehicle.engineField(caps,fields);org.json.JSONObject observed=fields.optJSONObject(observation);
   return RakApiVehicle.phaseMatchesCommand(fields,key,System.currentTimeMillis())
       &&RakApiVehicle.directEvidence(observed)&&RakCommandObservation.confirmed(key,before,RakApiVehicle.observed(observed),RakApiVehicle.proofMeasured(observed),RakApiVehicle.sourcePacket(observed),attemptedWall,observation,RakApiVehicle.value(observation,observed));
  });
 }
 static void execute(Context c,Grant grant,Runnable done){SharedPreferences settings=c.getSharedPreferences("settings",0),cache=c.getSharedPreferences(VehicleWidgets.CACHE,0);
  if(VehicleProfiles.drafting(settings)||DemoSession.enabled(c)||!LegalScreen.accepted(settings)||grant==null||SystemClock.elapsedRealtime()>grant.expires||index(grant.action)<0||!grant.verifier.equals(settings.getString("app_pin_mac",""))||!grant.device.equals(settings.getString("cloud_device",""))||((KeyguardManager)c.getSystemService(Context.KEYGUARD_SERVICE)).isDeviceLocked()||appCommand.get()||busy(c)){ui.post(done);return;}
  final String profile=VehicleProfiles.token(settings);final long ticket;synchronized(lock){if(!VehicleProfiles.current(settings,profile)||!grant.foreground.getAsBoolean()||busy(c)||appCommand.get()||ProfileWidgetRead.activeReads.get()>0||OnlineSettings.direct(settings)&&WidgetRead.running.get()){ui.post(done);return;}ticket=++generation;onSettled=done;sending.set(true);cache.edit().remove(HA_PENDING_ELAPSED).putBoolean("dispatch_finished",false).apply();}
  cache.edit().remove("command_result").remove("result_action").remove("result_until").apply();VehicleWidgets.refresh(c);
  if(OnlineSettings.external(settings)){WidgetExternal.command(c,grant,ticket,done);return;}
  if(OnlineSettings.direct(settings)){WidgetTecel.command(c,grant,ticket,done);return;}
  cache.edit().putString("command_action",grant.action).apply();VehicleWidgets.refresh(c);
  new Thread(()->{
   boolean executing=false,confirmed=false;long pendingDeadline=0;String message="Команда отменена до отправки";
   try{
    WidgetTransport transport=new WidgetTransport(c,grant.device);
    java.util.function.BooleanSupplier valid=()->grant.foreground.getAsBoolean()&&transport.current()&&LegalScreen.accepted(settings)
      &&grant.verifier.equals(settings.getString("app_pin_mac",""))&&SystemClock.elapsedRealtime()<grant.expires
      &&!SecureStorage.deviceLocked(c);
    try(RakApiSession session=transport.access.connect()){
     if(!valid.getAsBoolean())return;
     int i=index(grant.action);String key=KEYS[i],action=RakApiVehicle.action(key);
     org.json.JSONObject caps=session.capabilities();
     if(!RakApiVehicle.permittedCommand(caps,action)||!RakApiVehicle.available(caps,"vehicle_data_available")){
      message="Команда недоступна";return;
     }
     WidgetTransport.Snapshot before=new WidgetTransport.Snapshot(RakApiVehicle.fields(session.state()),caps);
     ProfileWidgetRead.Route presenceRoute=WidgetPresence.active(c,grant.device);
     WidgetPresence.record(c,presenceRoute,HaVehicleLinkSnapshot.read(before.capabilities,before.fields,System.currentTimeMillis()));
     transport.publish(before);
     if(WidgetPresence.blocks(c,presenceRoute,i)){message="Автомобиль не в сети";return;}
     if(i>=2&&RakApiVehicle.autostartAction(before.fields,caps,System.currentTimeMillis())!=i){message="Нет подтверждённого состояния автозапуска";return;}
     String field=i<2?"guard":RakApiVehicle.engineField(caps,before.fields);String value=RakApiVehicle.commandValue(field,before.fields.optJSONObject(field));
     boolean explicit=RakApiVehicle.explicitManualAction(caps,action);
     boolean manualStart=i==AutostartState.START&&RakApiVehicle.nonTecelManualStart(before.fields,caps,System.currentTimeMillis());
     if(!explicit&&!manualStart&&(!"on".equals(RakApiVehicle.value("connection",before.fields.optJSONObject("connection")))||!known(i,value))){
      message="Нет подтверждённого состояния HA";return;
     }
     if(!manualStart&&target(i,value)){message="По данным HA уже в нужном состоянии";confirmed=true;return;}
     if(!Boolean.TRUE.equals(session.commandCheck(action).opt("available"))){message="Сервер не разрешает команду";return;}
     if(!valid.getAsBoolean())return;
     RakApiSession.Offer offer=session.prepareConfirmedCommand(action,true);
     if(!valid.getAsBoolean())return;
     try(HaAttempt attempt=new HaAttempt(session)){
      pendingDeadline=attempt.wallDeadline;
      // Persist only the pending observation marker before the single send, never a replayable command.
      if(!cache.edit().putLong("command_until",attempt.wallDeadline).putLong(HA_PENDING_ELAPSED,attempt.reservationDeadline)
        .putLong("command_started",attempt.reservedWall).putString("command_device",grant.device).putBoolean("command_sent",true).commit())return;
      if(!valid.getAsBoolean())return;
      if(WidgetPresence.blocks(c,presenceRoute,i)){message="Автомобиль не в сети";return;}
      executing=true;attempt.start();
      org.json.JSONObject response=session.executeConfirmedCommand(offer,true);
      String status=response.optString("status");
      if("unknown".equals(status)&&response.has("attempt_id")&&attempt.open()&&valid.getAsBoolean()){
       try{status=session.commandStatus(action,response.getString("attempt_id")).optString("status");}catch(Exception ignored){}
      }
      if("blocked".equals(status)){message="Команда отклонена";return;}
      message="Выполнение не подтверждено";
      final org.json.JSONObject[] latest={null};
      java.util.function.BooleanSupplier observationCurrent=()->grant.foreground.getAsBoolean()&&transport.current()&&!SecureStorage.deviceLocked(c)&&LegalScreen.accepted(settings)&&grant.verifier.equals(settings.getString("app_pin_mac",""));
      confirmed=observeHa(session,key,field,before.fields,caps,attempt.wall,attempt.deadline,observationCurrent,
        fields->{latest[0]=fields;transport.publish(new WidgetTransport.Snapshot(fields,caps));});
      if(confirmed)message=RakCommandObservation.label(key,field)+" · по данным HA";
      else{String readout=RakApiVehicle.observedEngineMessage(key,latest[0],attempt.wall,observationCurrent.getAsBoolean(),System.currentTimeMillis());if(!readout.isEmpty())message=readout;}
     }
    }
   }catch(Exception e){message=executing?"Результат неизвестен · не повторяйте команду":"Команда не отправлена · проверьте подключение";}
   finally{
    synchronized(lock){if(ticket==generation){if(pendingDeadline>0)clearPending(c,pendingDeadline);sending.set(false);onSettled=null;cache.edit().remove("command_action").putBoolean("dispatch_finished",true).apply();}}
    String resultMessage=message;boolean success=confirmed;ui.post(()->{if(VehicleProfiles.current(settings,profile))result(c,grant.action,resultMessage,success);});
    ui.post(()->{try{VehicleWidgets.refresh(c);}finally{done.run();}});
   }
  },"widget-command").start();
 }
}
