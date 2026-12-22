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
 static final class Grant{final String action,device,verifier;final long expires;final java.util.function.BooleanSupplier foreground;Grant(String a,String d,String v,java.util.function.BooleanSupplier f){action=a;device=d;verifier=v;foreground=f;expires=SystemClock.elapsedRealtime()+15000;}}
 static void dispatch(Context c,String action,String device,String verifier,java.util.function.BooleanSupplier foreground,Runnable done){execute(c.getApplicationContext(),new Grant(action,device,verifier,foreground),done);}
 static synchronized Grant consume(String nonce){return grants.remove(nonce);}
 static int index(String action){return Arrays.asList(VehicleWidgets.ACTIONS).indexOf(action);}
 static boolean target(int i,String v){if(i==0)return "off".equals(v);if(i==1)return "on".equals(v);try{double rpm=Double.parseDouble(v);return !Double.isNaN(rpm)&&!Double.isInfinite(rpm)&&rpm>=0&&(i==2?rpm>0:rpm==0);}catch(Exception e){return false;}}
 static boolean known(int i,String v){if(i<2)return "on".equals(v)||"off".equals(v);try{double rpm=Double.parseDouble(v);return !Double.isNaN(rpm)&&!Double.isInfinite(rpm)&&rpm>=0;}catch(Exception e){return false;}}
 static boolean busy(Context c){SharedPreferences p=c.getSharedPreferences(VehicleWidgets.CACHE,0);return ProfileWidgetCommand.busy(c)||p.getLong("command_until",0)>System.currentTimeMillis()||sending.get()&&!p.getBoolean("dispatch_finished",false);}
 static void clearPending(Context c,long deadline){synchronized(lock){SharedPreferences p=c.getSharedPreferences(VehicleWidgets.CACHE,0);if(p.getLong("command_until",0)==deadline)p.edit().remove("command_until").remove("command_action").remove("command_device").remove("command_baseline").remove("command_started").remove("command_sent").apply();}}
 static void result(Context c,String action,String message,boolean success){String profile=VehicleProfiles.token(c);ui.post(()->{if(!VehicleProfiles.current(SecureStorage.prefs(c),profile))return;SharedPreferences p=c.getSharedPreferences(VehicleWidgets.CACHE,0);long expiry=System.currentTimeMillis()+(success?3000:5000);p.edit().putString("command_result",message).putString("result_action",action).putBoolean("result_success",success).putLong("result_until",expiry).apply();VehicleWidgets.refresh(c);ui.postDelayed(()->{if(p.getLong("result_until",0)==expiry){p.edit().remove("command_result").remove("result_action").remove("result_success").remove("result_until").apply();VehicleWidgets.refresh(c);}},success?3000:5000);});}
 @Override public void onReceive(Context context,Intent intent){/* legacy receiver intentionally cannot send commands */}
 // Read-only observation in the original authenticated session. Never prepares or resends a command.
 static boolean observeHa(RakApiSession session,String key,String field,org.json.JSONObject baseline,org.json.JSONObject caps,long attemptedWall,java.util.function.BooleanSupplier valid,java.util.function.Consumer<org.json.JSONObject> publish)throws Exception{
  String before=RakApiVehicle.baseline(field,baseline);long end=SystemClock.elapsedRealtime()+15000;
  for(int n=0;n<6&&SystemClock.elapsedRealtime()<end&&valid.getAsBoolean();n++){
   if(n>0)Thread.sleep(2000);
   if(SystemClock.elapsedRealtime()>=end||!valid.getAsBoolean())return false;
   org.json.JSONObject fields=RakApiVehicle.fields(session.state());if(!valid.getAsBoolean())return false;
   publish.accept(fields);String observation="guard".equals(field)?field:RakApiVehicle.engineField(caps,fields);org.json.JSONObject observed=fields.optJSONObject(observation);
   if(SystemClock.elapsedRealtime()<end&&RakApiVehicle.phaseMatchesCommand(fields,key,System.currentTimeMillis())
       &&RakCommandObservation.confirmed(key,before,RakApiVehicle.observed(observed),RakApiVehicle.measured(observed),attemptedWall,observation,RakApiVehicle.value(observation,observed)))return true;
  }
  return false;
 }
 static void execute(Context c,Grant grant,Runnable done){SharedPreferences settings=c.getSharedPreferences("settings",0),cache=c.getSharedPreferences(VehicleWidgets.CACHE,0);
  if(VehicleProfiles.drafting(settings)||DemoSession.enabled(c)||!LegalScreen.accepted(settings)||grant==null||SystemClock.elapsedRealtime()>grant.expires||index(grant.action)<0||!grant.verifier.equals(settings.getString("app_pin_mac",""))||!grant.device.equals(settings.getString("cloud_device",""))||((KeyguardManager)c.getSystemService(Context.KEYGUARD_SERVICE)).isDeviceLocked()||appCommand.get()||busy(c)){ui.post(done);return;}
  final String profile=VehicleProfiles.token(settings);final long ticket;synchronized(lock){if(!VehicleProfiles.current(settings,profile)||!grant.foreground.getAsBoolean()||busy(c)||appCommand.get()||ProfileWidgetRead.activeReads.get()>0||OnlineSettings.direct(settings)&&WidgetRead.running.get()){ui.post(done);return;}ticket=++generation;onSettled=done;sending.set(true);cache.edit().putBoolean("dispatch_finished",false).apply();}
  cache.edit().remove("command_result").remove("result_action").remove("result_until").apply();VehicleWidgets.refresh(c);
  if(OnlineSettings.external(settings)){WidgetExternal.command(c,grant,ticket,done);return;}
  if(OnlineSettings.direct(settings)){WidgetTecel.command(c,grant,ticket,done);return;}
  cache.edit().putString("command_action",grant.action).apply();VehicleWidgets.refresh(c);
  new Thread(()->{
   boolean executing=false,confirmed=false;String message="Команда отменена до отправки";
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
     transport.publish(before);
     if(i>=2&&RakApiVehicle.autostartAction(before.fields,caps,System.currentTimeMillis())!=i){message="Нет подтверждённого состояния автозапуска";return;}
     String field=i<2?"guard":RakApiVehicle.engineField(caps,before.fields);String value=RakApiVehicle.commandValue(field,before.fields.optJSONObject(field));
     boolean explicit=RakApiVehicle.explicitManualAction(caps,action);
     if(!explicit&&(!"on".equals(RakApiVehicle.value("connection",before.fields.optJSONObject("connection")))||!known(i,value))){
      message="Нет подтверждённого состояния HA";return;
     }
     if(target(i,value)){message="По данным HA уже в нужном состоянии";confirmed=true;return;}
     if(!Boolean.TRUE.equals(session.commandCheck(action).opt("available"))){message="Сервер не разрешает команду";return;}
     if(!valid.getAsBoolean())return;
     RakApiSession.Offer offer=session.prepareConfirmedCommand(action,true);
     if(!valid.getAsBoolean())return;
     executing=true;
     long attemptedWall=System.currentTimeMillis();
     org.json.JSONObject response=session.executeConfirmedCommand(offer,true);
      String status=response.optString("status");
      if("unknown".equals(status)&&response.has("attempt_id")&&valid.getAsBoolean()){
       try{status=session.commandStatus(action,response.getString("attempt_id")).optString("status");}catch(Exception ignored){}
      }
      if("blocked".equals(status)){message="Команда отклонена";return;}
      message="Выполнение не подтверждено";
      confirmed=observeHa(session,key,field,before.fields,caps,attemptedWall,
        ()->grant.foreground.getAsBoolean()&&transport.current()&&!SecureStorage.deviceLocked(c)&&LegalScreen.accepted(settings)&&grant.verifier.equals(settings.getString("app_pin_mac","")),
        fields->transport.publish(new WidgetTransport.Snapshot(fields,caps)));
      if(confirmed)message=RakCommandObservation.label(key,field)+" · по данным HA";
    }
   }catch(Exception e){message=executing?"Результат неизвестен · не повторяйте команду":"Команда не отправлена · проверьте подключение";}
   finally{
    synchronized(lock){if(ticket==generation){sending.set(false);onSettled=null;cache.edit().remove("command_action").putBoolean("dispatch_finished",true).apply();}}
    String resultMessage=message;boolean success=confirmed;ui.post(()->{if(VehicleProfiles.current(settings,profile))result(c,grant.action,resultMessage,success);});
    ui.post(()->{try{VehicleWidgets.refresh(c);}finally{done.run();}});
   }
  },"widget-command").start();
 }
}
