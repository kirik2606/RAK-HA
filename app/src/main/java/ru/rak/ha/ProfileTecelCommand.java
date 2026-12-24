package ru.rak.ha;

import android.content.Context;
import android.os.SystemClock;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;

/** Explicit Tecel profile command, using the existing single-session and fresh-event rules. */
final class ProfileTecelCommand implements TecelClient.Listener {
 static final class Outcome {final String message;final boolean confirmed;Outcome(String message,boolean confirmed){this.message=message;this.confirmed=confirmed;}}
 final String postSelection;final Context c;final ProfileWidgetRead.Route route;final int index;final long expectedStart;final BooleanSupplier valid;
 final JSONObject raw=new JSONObject();final Map<String,Long> observed=new HashMap<>();
 final CountDownLatch done=new CountDownLatch(1);
 final AtomicReference<Outcome> outcome=new AtomicReference<>();
 final AtomicBoolean attempted=new AtomicBoolean(),cancelled=new AtomicBoolean();
 TecelClient client;String baseline="";int request=-1;long deadline;
 ProfileTecelCommand(Context c,ProfileWidgetRead.Route route,int index,BooleanSupplier valid){this(c,route,index,-1,valid);}
 ProfileTecelCommand(Context c,ProfileWidgetRead.Route route,int index,long prior,BooleanSupplier valid){expectedStart=prior;this.postSelection=VehicleProfiles.token(c);this.c=c;this.route=route;this.index=index;this.valid=valid;}
 static Outcome run(Context c,ProfileWidgetRead.Route route,int index,long expectedStart,BooleanSupplier valid)throws Exception{
  if(TecelClient.inUse()||ExternalCloudSession.active.get()>0)return new Outcome("Источник занят · повторите позже",false);
  JSONObject credentials=new JSONObject(route.credentials(c));String login=credentials.optString("login",""),password=credentials.optString("password","");credentials.remove("login");credentials.remove("password");
  if(login.isEmpty()||password.isEmpty())return new Outcome("Проверьте подключение Tecel",false);
  ProfileTecelCommand task=new ProfileTecelCommand(c,route,index,expectedStart,valid);
  WidgetCommand.ui.post(()->task.start(login,password));
  try{task.done.await(36,TimeUnit.SECONDS);Outcome o=task.outcome.get();return o!=null?o:new Outcome(task.attempted.get()?"Результат неизвестен · не повторяйте команду":"Команда отменена до отправки",false);}
  finally{task.cancelled.set(true);WidgetCommand.ui.post(task::close);}
 }
 boolean authorized(){return !cancelled.get()&&outcome.get()==null&&!attempted.get()&&valid.getAsBoolean()&&route.current(c)&&ExternalCloudSession.active.get()==0;}
 void start(String login,String password){
  if(!authorized()){finish("Команда отменена до отправки",false);return;}
  if(TecelClient.inUse()){finish("Tecel занят · повторите позже",false);return;}
  client=new TecelClient(c,new TecelClient.AuthCache(),this,route.device,login,password,true,()->!cancelled.get()&&outcome.get()==null&&valid.getAsBoolean()&&route.current(c)&&ExternalCloudSession.active.get()==0);
  WidgetCommand.ui.postDelayed(beforeTimeout,15000);
  client.start();
 }
 final Runnable beforeTimeout=()->{if(!attempted.get())finish("Tecel не подтвердил подписку",false);};
 final Runnable afterTimeout=()->finish("Результат неизвестен · не повторяйте команду",false);
 final Runnable poll=new Runnable(){@Override public void run(){
  if(cancelled.get()||outcome.get()!=null)return;
  if(client==null||!route.current(c)||SystemClock.elapsedRealtime()>=deadline){finish("Результат неизвестен · не повторяйте команду",false);return;}
  try{client.refresh();WidgetCommand.ui.postDelayed(this,3000);}catch(Exception e){finish("Результат неизвестен · не повторяйте команду",false);}
 }};
 @Override public void devices(JSONArray list){
  if(!route.current(c))return;TecelStartAttempts.catalog(c,route.id,route.device,list);
  for(int i=0;i<list.length();i++){JSONObject d=list.optJSONObject(i);if(d!=null&&route.device.equals(String.valueOf(d.optLong("device_id",-1))))return;}
  accessRevoked();finish("Автомобиль не найден в Tecel",false);
 }
 String value(String key){
  if(!VehicleSafety.fresh(observed.getOrDefault(key,0L),SystemClock.elapsedRealtime()))return "unknown";
  for(String[] m:TecelModel.BINARY)if(key.equals(m[0])){Object v=TecelModel.raw(raw,m[1]);return TecelModel.binary(key,v instanceof String?(String)v:"");}
  for(String[] m:TecelModel.SENSORS)if(key.equals(m[0]))return TecelModel.sensorValue(raw,key,m[1]);
  return "";
 }
 void publish(){
  if(!route.current(c))return;long elapsed=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis();
  ProfileWidgetRead.DataSnapshot s=new ProfileWidgetRead.DataSnapshot();
  for(String key:VehicleWidgets.KEYS)s.values.put(key,value(key));
  for(String[] m:TecelModel.SENSORS)s.units.put(m[0],m[2]);
  s.guardAt=VehicleSafety.wallTime(observed.getOrDefault("guard",0L),elapsed,wall);s.rpmAt=VehicleSafety.wallTime(observed.getOrDefault("rpm",0L),elapsed,wall);s.connectionAt=VehicleSafety.wallTime(observed.getOrDefault("connection",0L),elapsed,wall);
  String engineEvidence=VehicleSafety.engineField(observed.getOrDefault("rpm",0L),observed.getOrDefault("engine_running",0L),value("engine_running"));s.engine=VehicleSafety.engineState(VehicleSafety.commandValue(engineEvidence,value(engineEvidence)));
  s.sessionIndependent=true;s.stale=false;ProfileWidgetRead.publish(c,route,s);VehicleWidgets.refresh(c);
 }
 @Override public void event(String id,JSONObject patch){
  if(cancelled.get()||outcome.get()!=null||!route.device.equals(id))return;
  if(!route.current(c)){finish(attempted.get()?"Результат неизвестен · не повторяйте команду":"Источник изменился",false);return;}
  try{
   long elapsed=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis();
   long source=VehicleSafety.observedMillis(TecelModel.value(patch,"last_device_exchange_time"));
   long now=TecelModel.elapsedObservation(source,wall,elapsed);
   TecelStartAttempts.observe(c,route.id,route.device,patch,client.ordinaryManualStream(route.device,elapsed));TecelModel.merge(raw,patch);
   for(String key:new String[]{"guard","rpm","connection"})VehicleSafety.observe(observed,key,patch.has(VehicleSafety.field(key)),now);
   for(String[] m:TecelModel.SENSORS)if(TecelModel.touched(patch,m[1]))observed.put(m[0],now);
   for(String[] m:TecelModel.BINARY)if(TecelModel.touched(patch,m[1]))observed.put(m[0],now);
   publish();
   if(attempted.get()){checkObservation();return;}
   trySend();
  }catch(Exception e){finish(attempted.get()?"Результат неизвестен · не повторяйте команду":"Команда не отправлена · проверьте подключение",false);}
 }
 boolean acknowledged;long sentAt;
 @Override public void subscriptionConfirmed(){trySend();}
 public boolean postReadCurrent(String id){return !cancelled.get()&&outcome.get()==null&&route.device.equals(id)&&route.current(c)&&valid.getAsBoolean()&&VehicleProfiles.token(c).equals(postSelection);}
 void checkObservation(){
  if(acknowledged&&attempted.get()&&client!=null&&client.postConfirmed(request))finish("Состояние получено · по данным Tecel",true);
 }
 void trySend(){
  if(cancelled.get()||outcome.get()!=null||attempted.get()||client==null||!client.watchConfirmed)return;
  if(!authorized()){finish("Команда отменена до отправки",false);return;}
  String key=WidgetCommand.KEYS[index];String evidence=index<2?"guard":VehicleSafety.engineField(observed.getOrDefault("rpm",0L),observed.getOrDefault("engine_running",0L),value("engine_running"));if(index!=AutostartState.START&&WidgetCommand.target(index,VehicleSafety.commandValue(evidence,value(evidence)))){finish("По показаниям Tecel уже в нужном состоянии",true);return;}
  long now=SystemClock.elapsedRealtime(),at=observed.getOrDefault("engine_running",0L),rpmAt=observed.getOrDefault("rpm",0L);
  Boolean running=AutostartState.physical(LinkStatus.observationRecent(at,now)?AutostartState.flag(value("engine_running")):null,at,
    LinkStatus.observationRecent(rpmAt,now)?value("rpm"):"",rpmAt);
  if(index>=2&&(index!=AutostartState.START||Boolean.TRUE.equals(running))){finish("Нет подтверждённого состояния автозапуска",false);return;}
  if(!client.confirmedCommandAvailable(route.device,key)||index==AutostartState.START&&(!Boolean.FALSE.equals(running)||expectedStart!=0)&&!client.boundHumanStartSupported(route.device)){finish("Tecel не разрешает команду",false);return;}
  synchronized(WidgetCommand.lock){
   if(!authorized()){finish("Команда отменена до отправки",false);return;}
   if(index==AutostartState.START&&!TecelStartAttempts.reserve(c,route.id,route.device,expectedStart)){
    finish("Нет подтверждённого состояния автозапуска",false);return;
   }
   sentAt=SystemClock.elapsedRealtime();deadline=sentAt+20000;attempted.set(true);
   WidgetCommand.ui.removeCallbacks(beforeTimeout);WidgetCommand.ui.postDelayed(afterTimeout,20000);
   try{request=client.command(route.device,key);}catch(Exception e){finish("Результат неизвестен · не повторяйте команду",false);}
  }
 }
 @Override public void completion(int id,boolean ok){if(attempted.get()&&id==request){if(ok){acknowledged=true;checkObservation();}else finish("Результат неизвестен · не повторяйте команду",false);}}
 @Override public void manualStartRevoked(String id){if(route.current(c)&&route.device.equals(id))TecelStartAttempts.revoked(c,route.id,id);}
 @Override public void accessRevoked(){ProfileWidgetRead.invalidateTelemetry(c,route);}
 @Override public void failure(String reason,boolean credentials){finish(attempted.get()?"Результат неизвестен · не повторяйте команду":reason,false);}
 void finish(String message,boolean confirmed){if(outcome.compareAndSet(null,new Outcome(message,confirmed))){close();done.countDown();}}
 void close(){WidgetCommand.ui.removeCallbacks(beforeTimeout);WidgetCommand.ui.removeCallbacks(afterTimeout);WidgetCommand.ui.removeCallbacks(poll);if(client!=null){client.close();client=null;}}
}
