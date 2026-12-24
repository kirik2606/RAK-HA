package ru.rak.ha;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;

/** Short-lived selected-vehicle Tecel widget session; callbacks and sends run on the main looper. */
final class WidgetTecel implements TecelClient.Listener {
 interface ReadResult { void complete(boolean ok); }
 final Context c;
 final SharedPreferences settings,cache;final String vehicleProfile,vehicleProfileId;
 final String device,cipher,iv;
 final WidgetCommand.Grant grant;
 final long ticket;
 final Runnable done;
 final ReadResult readResult;
 final Handler ui=new Handler(Looper.getMainLooper());
 final JSONObject raw=new JSONObject();final Map<String,Long> fieldTimes=new HashMap<>(),displaySource=new HashMap<>();
 TecelClient client;
 boolean finished,attempted,received;
 int request=-1;
 long deadline,elapsedDeadline;
 String baseline="";
 final Runnable timeout=()->finish(null,false);
 final Runnable poll=new Runnable(){@Override public void run(){
  if(finished||!attempted||client==null)return;
  if(!current()){uncertain();return;}
  if(SystemClock.elapsedRealtime()>=elapsedDeadline){finish(null,false);return;}
  try{client.refresh();}catch(Exception e){uncertain();return;}
  ui.postDelayed(this,3000);
 }};
 private WidgetTecel(Context c,WidgetCommand.Grant grant,long ticket,Runnable done,ReadResult readResult){
  this.c=c.getApplicationContext();this.grant=grant;this.ticket=ticket;this.done=done;this.readResult=readResult;
  settings=this.c.getSharedPreferences("settings",0);vehicleProfile=VehicleProfiles.token(settings);vehicleProfileId=VehicleProfiles.active(settings);cache=this.c.getSharedPreferences(VehicleWidgets.CACHE,0);
  device=grant==null?settings.getString("cloud_device",""):grant.device;
  cipher=settings.getString("tecel_cipher","");iv=settings.getString("tecel_iv","");
 }
 static void command(Context c,WidgetCommand.Grant grant,long ticket,Runnable done){new WidgetTecel(c,grant,ticket,done,null).start();}
 static void read(Context c,VehicleReadScope.Read read,ReadResult callback){WidgetTecel w=new WidgetTecel(c,null,0,null,callback);if(read.attach(()->w.finish(null,false)))w.start();}
 boolean current(){
  return VehicleProfiles.current(settings,vehicleProfile)&&!DemoSession.enabled(c)&&LegalScreen.accepted(c)&&!VehicleProfiles.drafting(settings)&&"tecel".equals(OnlineSettings.source(settings))&&!device.isEmpty()&&device.equals(settings.getString("cloud_device",""))
    &&!cipher.isEmpty()&&cipher.equals(settings.getString("tecel_cipher",""))&&iv.equals(settings.getString("tecel_iv",""));
 }
 boolean authorized(){
  return current()&&grant!=null&&ticket==WidgetCommand.generation&&grant.foreground.getAsBoolean()&&grant.verifier.equals(settings.getString("app_pin_mac",""))
    &&!((KeyguardManager)c.getSystemService(Context.KEYGUARD_SERVICE)).isDeviceLocked()
    &&!WidgetCommand.appCommand.get()&&SystemClock.elapsedRealtime()<grant.expires;
 }
 void start(){
  if(!current()||grant!=null&&!authorized()){finish("Подключение Tecel не настроено или команда отменена",false);return;}
  if(TecelClient.inUse()){finish("Tecel уже подключён · повторите позже",false);return;}
  try{
   if(!OnlineSettings.saved(settings)){finish("Настройте подключение Tecel",false);return;}
   client=new TecelClient(c,TecelClient.SHARED_AUTH,this,device);
   long wait=grant==null?8000:Math.min(15000,grant.expires-SystemClock.elapsedRealtime());
   if(wait<=0){finish("Команда отменена до отправки",false);return;}
   ui.postDelayed(timeout,wait);
   client.start();
  }catch(Exception e){finish("Не удалось подключиться к Tecel",false);}
 }
 @Override public void devices(JSONArray list){
  if(finished)return;
  if(!current()){finish("Источник изменился",false);return;}
  TecelStartAttempts.catalog(c,vehicleProfileId,device,list);
  for(int i=0;i<list.length();i++){JSONObject d=list.optJSONObject(i);if(d!=null&&device.equals(String.valueOf(d.optLong("device_id",-1))))return;}
  accessRevoked();finish("Автомобиль не найден в Tecel",false);
 }
 long fieldAt(String key){Long at=fieldTimes.get(key);return at==null?0:at;}
 boolean fresh(String key){long at=fieldAt(key);return VehicleSafety.fresh(at,SystemClock.elapsedRealtime());}
 long[] criticalTimes(){long now=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis();return new long[]{fresh("guard")?VehicleSafety.wallTime(fieldAt("guard"),now,wall):0,fresh("rpm")?VehicleSafety.wallTime(fieldAt("rpm"),now,wall):0,fresh("connection")?VehicleSafety.wallTime(fieldAt("connection"),now,wall):0};}
 String value(String key){
  if(!fresh(key))return "unknown";
  for(String[] m:TecelModel.BINARY)if(key.equals(m[0])){
   Object v=TecelModel.raw(raw,m[1]);
   return TecelModel.binary(key,v instanceof String?(String)v:"");
  }
  for(String[] m:TecelModel.SENSORS)if(key.equals(m[0]))return TecelModel.sensorValue(raw,key,m[1]);
  return "";
 }
 void publish(){
  if(!current()||finished)return;
  String[] values=new String[VehicleWidgets.KEYS.length];Map<String,String> ids=new HashMap<>();
  for(int i=0;i<values.length;i++)values[i]=value(VehicleWidgets.KEYS[i]);
  SharedPreferences.Editor units=cache.edit();
  for(String[] m:TecelModel.SENSORS)if("battery_voltage".equals(m[0])||"rpm".equals(m[0])||"speed".equals(m[0])||"temperature".equals(m[0]))units.putString("unit_"+m[0],m[2]);
  units.putBoolean("tecel_session_independent",true).apply();
  String evidence=VehicleSafety.engineField(fieldAt("rpm"),fieldAt("engine_running"),value("engine_running"));
  String physical=VehicleSafety.engineState(VehicleSafety.commandValue(evidence,value(evidence)));
  long wall=System.currentTimeMillis();
  c.getSharedPreferences(VehicleWidgets.CACHE,0).edit().putInt("autostart_action","off".equals(physical)&&LinkStatus.observationRecent(fieldAt(evidence),SystemClock.elapsedRealtime())?AutostartState.START:AutostartState.NONE).putLong("autostart_checked",wall).apply();
  WidgetViewStore.write(c,WidgetViewStore.active(c,device),WidgetViewStore.values(values),displaySource,wall);
  VehicleWidgets.publish(c,device,values,false,wall,ids,criticalTimes(),physical);
 }
 @Override public void event(String id,JSONObject patch){
  if(finished||!device.equals(id))return;
  if(!current()){if(attempted)uncertain();else finish("Источник изменился",false);return;}
  try{String previous=TecelModel.value(raw,"connection_state");TecelStartAttempts.observe(c,vehicleProfileId,device,patch,client.ordinaryManualStream(device,SystemClock.elapsedRealtime()));TecelModel.merge(raw,patch);long elapsed=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis();
   long source=VehicleSafety.observedMillis(TecelModel.value(patch,"last_device_exchange_time"));
   long now=TecelModel.elapsedObservation(source,wall,elapsed);
   for(String[] m:TecelModel.SENSORS)if(TecelModel.touched(patch,m[1]))displaySource.put(m[0],source);
   for(String[] m:TecelModel.BINARY)if(TecelModel.touched(patch,m[1]))displaySource.put(m[0],source);
   if(patch.has("connection_state")&&!previous.equals(TecelModel.value(raw,"connection_state")))fieldTimes.put("@connection",now);
   for(String key:new String[]{"guard","rpm","connection"})VehicleSafety.observe(fieldTimes,key,patch.has(VehicleSafety.field(key)),now);
   for(String[] m:TecelModel.SENSORS)if(TecelModel.touched(patch,m[1]))fieldTimes.put(m[0],now);
   for(String[] m:TecelModel.BINARY)if(TecelModel.touched(patch,m[1]))fieldTimes.put(m[0],now);
  }catch(Exception e){if(attempted)uncertain();else finish("Некорректные данные Tecel",false);return;}
  received=true;publish();
  String connection=value("connection");
  if(grant==null){
   String evidence=VehicleSafety.engineField(fieldAt("rpm"),fieldAt("engine_running"),value("engine_running"));
   if("off".equals(connection)||"on".equals(connection)&&WidgetCommand.known(0,value("guard"))&&WidgetCommand.known(2,VehicleSafety.commandValue(evidence,value(evidence))))finish(null,true);
   return;
  }
  if(attempted){checkObservation();return;}
  trySend();
 }
 @Override public void subscriptionConfirmed(){if(grant!=null)trySend();}
 boolean acknowledged;long sentAt;
 public boolean postReadCurrent(String id){return !finished&&attempted&&device.equals(id)&&current()&&ticket==WidgetCommand.generation;}
 void checkObservation(){
  if(acknowledged&&!finished&&attempted&&client!=null&&client.postConfirmed(request))finish("Состояние получено · по данным Tecel",true);
 }
 void trySend(){
  if(finished||attempted||grant==null||client==null||!client.watchConfirmed)return;
  if(!authorized()){finish("Команда отменена до отправки",false);return;}
  int i=WidgetCommand.index(grant.action);if(i<0){finish("Команда недоступна",false);return;}
  String key=WidgetCommand.KEYS[i];String evidence=i<2?"guard":VehicleSafety.engineField(fieldAt("rpm"),fieldAt("engine_running"),value("engine_running"));if(i!=AutostartState.START&&WidgetCommand.target(i,VehicleSafety.commandValue(evidence,value(evidence)))){finish("По показаниям Tecel уже в нужном состоянии",true);return;}
  long now=SystemClock.elapsedRealtime(),at=fieldAt("engine_running"),rpmAt=fieldAt("rpm");
  Boolean running=AutostartState.physical(LinkStatus.observationRecent(at,now)?AutostartState.flag(value("engine_running")):null,at,
    LinkStatus.observationRecent(rpmAt,now)?value("rpm"):"",rpmAt);
  if(i>=2&&(i!=AutostartState.START||Boolean.TRUE.equals(running))){finish("Нет подтверждённого состояния автозапуска",false);return;}
  if(!client.confirmedCommandAvailable(device,key)||i==AutostartState.START&&(!Boolean.FALSE.equals(running)||grant.expectedStart!=0)&&!client.boundHumanStartSupported(device)){finish("Tecel не разрешает команду",false);return;}
  synchronized(WidgetCommand.lock){
   if(ticket!=WidgetCommand.generation||!authorized()){finish("Команда отменена до отправки",false);return;}
   if(i==AutostartState.START&&!TecelStartAttempts.reserve(c,vehicleProfileId,device,grant.expectedStart)){
    finish("Нет подтверждённого состояния автозапуска",false);return;
   }
   sentAt=SystemClock.elapsedRealtime();long started=System.currentTimeMillis();deadline=started+20000;elapsedDeadline=sentAt+20000;
   cache.edit().putLong("command_until",deadline).putLong("command_started",started).putString("command_action",grant.action)
    .putString("command_device",device).putString("command_baseline",value(i<2?"guard":"rpm")).putBoolean("command_sent",true).apply();
   attempted=true;
  }
  ui.removeCallbacks(timeout);ui.postDelayed(timeout,20000);
  VehicleWidgets.refresh(c);
  try{request=client.command(device,key);}catch(Exception e){uncertain();}
 }
 @Override public void completion(int id,boolean ok){if(!finished&&attempted&&id==request){if(ok){acknowledged=true;checkObservation();}else finish("Результат неизвестен · не повторяйте команду",false);}}
 @Override public void manualStartRevoked(String id){if(current()&&device.equals(id))TecelStartAttempts.revoked(c,vehicleProfileId,device);}
 @Override public void accessRevoked(){if(finished||!current())return;received=false;ProfileWidgetRead.invalidateTelemetry(c,WidgetViewStore.active(c,device));}
 @Override public void failure(String reason,boolean credentials){if(finished)return;if(attempted)uncertain();else finish(reason,false);}
 void uncertain(){
  ui.removeCallbacks(poll);
  if(client!=null){client.close();client=null;}
  // Keep the original pending window; never report an unconfirmed delivery as a failure.
 }
 void finish(String message,boolean success){
  if(finished)return;finished=true;ui.removeCallbacks(timeout);ui.removeCallbacks(poll);
  if(client!=null){client.close();client=null;}
  if(grant==null){readResult.complete(success||received&&current()&&"on".equals(value("connection")));return;}
  synchronized(WidgetCommand.lock){
   if(ticket==WidgetCommand.generation){
    if(deadline>0)WidgetCommand.clearPending(c,deadline);
    WidgetCommand.sending.set(false);WidgetCommand.onSettled=null;
   }
  }
  if(message!=null)WidgetCommand.result(c,grant.action,message,success);
  else WidgetCommand.result(c,grant.action,attempted?"Результат неизвестен · не повторяйте команду":"Tecel не подтвердил подписку",false);
  VehicleWidgets.refresh(c);done.run();
 }
}
