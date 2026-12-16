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
 static void execute(Context c,Grant grant,Runnable done){SharedPreferences settings=c.getSharedPreferences("settings",0),cache=c.getSharedPreferences(VehicleWidgets.CACHE,0);
  if(VehicleProfiles.drafting(settings)||DemoSession.enabled(c)||!LegalScreen.accepted(settings)||grant==null||SystemClock.elapsedRealtime()>grant.expires||index(grant.action)<0||!grant.verifier.equals(settings.getString("app_pin_mac",""))||!grant.device.equals(settings.getString("cloud_device",""))||((KeyguardManager)c.getSystemService(Context.KEYGUARD_SERVICE)).isDeviceLocked()||appCommand.get()||busy(c)){ui.post(done);return;}
  final String profile=VehicleProfiles.token(settings);final long ticket;synchronized(lock){if(!VehicleProfiles.current(settings,profile)||!grant.foreground.getAsBoolean()||busy(c)||appCommand.get()||ProfileWidgetRead.activeReads.get()>0||OnlineSettings.direct(settings)&&WidgetRead.running.get()){ui.post(done);return;}ticket=++generation;onSettled=done;sending.set(true);cache.edit().putBoolean("dispatch_finished",false).apply();}
  cache.edit().remove("command_result").remove("result_action").remove("result_until").apply();VehicleWidgets.refresh(c);
  if(OnlineSettings.external(settings)){WidgetExternal.command(c,grant,ticket,done);return;}
  if(OnlineSettings.direct(settings)){WidgetTecel.command(c,grant,ticket,done);return;}
  new Thread(()->{
   boolean executing=false;String message="Команда отменена до отправки";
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
     String value=RakApiVehicle.value(i<2?"guard":"rpm",before.fields.optJSONObject(i<2?"guard":"rpm"));
     boolean explicit=RakApiVehicle.explicitManualAction(caps,action);
     if(!explicit&&(!"on".equals(RakApiVehicle.value("connection",before.fields.optJSONObject("connection")))||!known(i,value))){
      message="Нет подтверждённого состояния HA";return;
     }
     if(!explicit&&target(i,value)){message="По данным HA уже в нужном состоянии";return;}
     if(!Boolean.TRUE.equals(session.commandCheck(action).opt("available"))){message="Сервер не разрешает команду";return;}
     if(!valid.getAsBoolean())return;
     RakApiSession.Offer offer=session.prepareConfirmedCommand(action,true);
     if(!valid.getAsBoolean())return;
     executing=true;
     org.json.JSONObject response=session.executeConfirmedCommand(offer,true);
     message=RakApiVehicle.result(response);
     if("unknown".equals(response.optString("status"))&&response.has("attempt_id")&&valid.getAsBoolean()){
      try{message=RakApiVehicle.result(session.commandStatus(action,response.getString("attempt_id")));}catch(Exception ignored){}
     }
     if(valid.getAsBoolean())try{transport.publish(new WidgetTransport.Snapshot(RakApiVehicle.fields(session.state()),caps));}catch(Exception ignored){}
    }
   }catch(Exception e){message=executing?"Результат неизвестен · не повторяйте команду":"Команда не отправлена · проверьте подключение";}
   finally{
    synchronized(lock){if(ticket==generation){sending.set(false);onSettled=null;cache.edit().putBoolean("dispatch_finished",true).apply();}}
    String resultMessage=message;ui.post(()->{if(VehicleProfiles.current(settings,profile))result(c,grant.action,resultMessage,false);});
    ui.post(()->{try{VehicleWidgets.refresh(c);}finally{done.run();}});
   }
  },"widget-command").start();
 }
}
