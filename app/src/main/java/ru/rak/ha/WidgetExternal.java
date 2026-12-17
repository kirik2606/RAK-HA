package ru.rak.ha;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import org.json.JSONObject;
import java.util.*;
import java.util.function.Consumer;

/** Widget uses a fresh snapshot and a single foreground-authorized dispatch, never a cached command. */
final class WidgetExternal {
 final Context c;final SharedPreferences prefs;final String profile,provider,device,cipher,iv;
 WidgetExternal(Context context){c=context.getApplicationContext();prefs=SecureStorage.prefs(c);profile=VehicleProfiles.token(prefs);provider=OnlineSettings.source(prefs);device=prefs.getString("cloud_device","");cipher=prefs.getString("external_cipher","");iv=prefs.getString("external_iv","");}
 boolean current(){return LegalScreen.accepted(prefs)&&!DemoSession.enabled(c)&&VehicleProfiles.current(prefs,profile)&&OnlineSettings.external(provider)&&provider.equals(OnlineSettings.source(prefs))&&!device.isEmpty()&&device.equals(prefs.getString("cloud_device",""))&&device.equals(prefs.getString("external_device",""))&&!cipher.isEmpty()&&cipher.equals(prefs.getString("external_cipher",""))&&iv.equals(prefs.getString("external_iv",""));}
 DirectCloudApi open()throws Exception{if(!current()||ExternalCloudSession.active.get()>0)throw new IllegalStateException();return new DirectCloudApi(provider,new JSONObject(SecureStorage.readText(c,SecureStorage.Kind.EXTERNAL,cipher,iv)));}
 DirectCloudModel.Vehicle selected(DirectCloudApi api)throws Exception{for(DirectCloudModel.Vehicle v:api.read())if(device.equals(v.id))return v;throw new IllegalStateException();}
 static String value(DirectCloudModel.Vehicle v,String key){for(String[] m:TecelModel.BINARY)if(key.equals(m[0]))return TecelModel.binary(key,TecelModel.value(v.state,m[1]));for(String[] m:TecelModel.SENSORS)if(key.equals(m[0]))return TecelModel.sensorValue(v.state,key,m[1]);return "unknown";}
 static String engine(DirectCloudModel.Vehicle v){Object e=v.state.opt("engine_running");if(e instanceof Boolean)return Boolean.TRUE.equals(e)?"on":"off";int rpm=VehicleSafety.rpm(value(v,"rpm"));return rpm<0?"unknown":rpm==0?"off":"on";}
 static String remote(DirectCloudModel.Vehicle v){Object e=v.state.opt("remote_start");return e instanceof Boolean?(Boolean.TRUE.equals(e)?"on":"off"):"unknown";}
 static String observation(DirectCloudModel.Vehicle v,int i){return i<2?value(v,"guard"):v.starControls.isEmpty()&&!v.state.has("remote_start")?engine(v):remote(v);}
 static boolean fresh(DirectCloudModel.Vehicle v,String provider){return DirectCloudModel.commandFresh(v,provider,System.currentTimeMillis());}
 static boolean target(int i,String v){return (i==1||i==2?"on":"off").equals(v);}
 static boolean known(String v){return "on".equals(v)||"off".equals(v);}
 static void publish(Context c,DirectCloudModel.Vehicle v,long received){
  SharedPreferences prefs=SecureStorage.prefs(c);if(!OnlineSettings.external(prefs)||!v.id.equals(prefs.getString("cloud_device","")))return;
  String[] values=new String[VehicleWidgets.KEYS.length];for(int i=0;i<values.length;i++)values[i]=value(v,VehicleWidgets.KEYS[i]);SharedPreferences.Editor ed=c.getSharedPreferences(VehicleWidgets.CACHE,0).edit();
  for(String key:WidgetCommand.KEYS)ed.putString("cmd_"+key,v.commands.contains(key)?key:"");
  for(String[] m:TecelModel.SENSORS)ed.putString("unit_"+m[0],m[2]);
  ed.putString("engine_running",engine(v)).putString("remote_start",remote(v)).putLong("starline_activity",v.activity);ed.apply();
  VehicleWidgets.publish(c,v.id,values,!"on".equals(value(v,"connection"))||!fresh(v,OnlineSettings.source(prefs)),received,Collections.emptyMap(),new long[]{known(value(v,"guard"))&&fresh(v,OnlineSettings.source(prefs))?DirectCloudModel.measuredAt(v,OnlineSettings.source(prefs),"guard",received):0,known(engine(v))&&fresh(v,OnlineSettings.source(prefs))?DirectCloudModel.measuredAt(v,OnlineSettings.source(prefs),"rpm",received):0,known(value(v,"connection"))?received:0});
 }
 static void read(Context c,Consumer<Boolean> callback){
  WidgetExternal w=new WidgetExternal(c);new Thread(()->{
   boolean ok=false;try(DirectCloudApi api=w.open()){DirectCloudModel.Vehicle v=w.selected(api);if(w.current()){ok=true;WidgetCommand.ui.post(()->{if(w.current())publish(w.c,v,System.currentTimeMillis());});}}catch(Exception ignored){}
   boolean result=ok;WidgetCommand.ui.post(()->callback.accept(result&&w.current()));
  },"external-widget-read").start();
 }
 static void command(Context c,WidgetCommand.Grant grant,long ticket,Runnable done){
  WidgetExternal w=new WidgetExternal(c);new Thread(()->{
   String message="Команда отменена до отправки";boolean sent=false,success=false;long deadline=0;int i=WidgetCommand.index(grant.action);
   try(DirectCloudApi api=w.open()){
    DirectCloudModel.Vehicle before=w.selected(api);String initial=observation(before,i),key=WidgetCommand.KEYS[i];
    if(!w.authorized(grant,ticket))return;
    if(!fresh(before,w.provider)||!"on".equals(value(before,"connection"))||!known(initial)||!before.commands.contains(key)){message="Нет подтверждённого состояния или команда недоступна";return;}
    if(target(i,initial)){message="По данным облака уже в нужном состоянии";return;}
    synchronized(WidgetCommand.lock){if(!w.authorized(grant,ticket))return;deadline=System.currentTimeMillis()+20000;w.c.getSharedPreferences(VehicleWidgets.CACHE,0).edit().putLong("command_until",deadline).putString("command_action",grant.action).putString("command_device",w.device).putBoolean("command_sent",true).apply();sent=true;}
    message="Результат неизвестен · не повторяйте команду";long limit=SystemClock.elapsedRealtime()+20000;
    try{if(api.send(w.device,key)&&"starline".equals(w.provider)){message="StarLine подтвердил выполнение команды";success=true;return;}}catch(Exception ignored){/* no replay */}
    while(w.current()&&SystemClock.elapsedRealtime()+5000<limit&&DirectCloudApi.cooldown(w.provider)==0){
     Thread.sleep(5000);if(!w.current()||SystemClock.elapsedRealtime()>=limit)break;
     DirectCloudModel.Vehicle after=w.selected(api);WidgetCommand.ui.post(()->{if(w.current())publish(w.c,after,System.currentTimeMillis());});
     if(SystemClock.elapsedRealtime()<limit&&fresh(after,w.provider)&&(!"pandora".equals(w.provider)||after.state.optLong("provider_state_at")>before.state.optLong("provider_state_at"))&&"on".equals(value(after,"connection"))&&target(i,observation(after,i))){message="starline".equals(w.provider)&&i>=2?"Состояние автозапуска изменилось · по данным облака":"Состояние изменилось · по данным облака";success=true;break;}
    }
   }catch(Exception e){if(!sent)message="Команда не отправлена · проверьте подключение";}
   finally{long pending=deadline;String outcome=message;boolean confirmed=success;WidgetCommand.ui.post(()->{
    synchronized(WidgetCommand.lock){if(ticket==WidgetCommand.generation){if(pending>0)WidgetCommand.clearPending(w.c,pending);WidgetCommand.sending.set(false);WidgetCommand.onSettled=null;w.c.getSharedPreferences(VehicleWidgets.CACHE,0).edit().putBoolean("dispatch_finished",true).apply();}}
    if(w.current())WidgetCommand.result(w.c,grant.action,outcome,confirmed);VehicleWidgets.refresh(w.c);done.run();
   });}
  },"external-widget-command").start();
 }
 boolean authorized(WidgetCommand.Grant grant,long ticket){return current()&&ticket==WidgetCommand.generation&&grant.foreground.getAsBoolean()&&grant.device.equals(device)&&grant.verifier.equals(prefs.getString("app_pin_mac",""))&&SystemClock.elapsedRealtime()<grant.expires&&!SecureStorage.deviceLocked(c)&&!WidgetCommand.appCommand.get()&&ExternalCloudSession.active.get()==0;}
}
