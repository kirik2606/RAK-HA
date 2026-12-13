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
 final Context c;final ProfileWidgetRead.Route route;final int index;final BooleanSupplier valid;
 final JSONObject raw=new JSONObject();final Map<String,Long> observed=new HashMap<>();
 final CountDownLatch done=new CountDownLatch(1);
 final AtomicReference<Outcome> outcome=new AtomicReference<>();
 final AtomicBoolean attempted=new AtomicBoolean(),cancelled=new AtomicBoolean();
 TecelClient client;String baseline="";int request=-1;long deadline;
 ProfileTecelCommand(Context c,ProfileWidgetRead.Route route,int index,BooleanSupplier valid){this.c=c;this.route=route;this.index=index;this.valid=valid;}
 static Outcome run(Context c,ProfileWidgetRead.Route route,int index,BooleanSupplier valid)throws Exception{
  if(TecelClient.inUse()||ExternalCloudSession.active.get()>0)return new Outcome("Источник занят · повторите позже",false);
  JSONObject credentials=new JSONObject(route.credentials(c));String login=credentials.optString("login",""),password=credentials.optString("password","");credentials.remove("login");credentials.remove("password");
  if(login.isEmpty()||password.isEmpty())return new Outcome("Проверьте подключение Tecel",false);
  ProfileTecelCommand task=new ProfileTecelCommand(c,route,index,valid);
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
 final Runnable beforeTimeout=()->{if(!attempted.get())finish("Нет свежего состояния Tecel",false);};
 final Runnable afterTimeout=()->finish("Результат неизвестен · не повторяйте команду",false);
 final Runnable poll=new Runnable(){@Override public void run(){
  if(cancelled.get()||outcome.get()!=null)return;
  if(client==null||!route.current(c)||SystemClock.elapsedRealtime()>=deadline){finish("Результат неизвестен · не повторяйте команду",false);return;}
  try{client.refresh();WidgetCommand.ui.postDelayed(this,3000);}catch(Exception e){finish("Результат неизвестен · не повторяйте команду",false);}
 }};
 @Override public void devices(JSONArray list){
  for(int i=0;i<list.length();i++){JSONObject d=list.optJSONObject(i);if(d!=null&&route.device.equals(String.valueOf(d.optLong("device_id",-1))))return;}
  finish("Автомобиль не найден в Tecel",false);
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
  s.stale=!"on".equals(value("connection"));ProfileWidgetRead.publish(c,route,s);VehicleWidgets.refresh(c);
 }
 @Override public void event(String id,JSONObject patch){
  if(cancelled.get()||outcome.get()!=null||!route.device.equals(id))return;
  if(!route.current(c)){finish(attempted.get()?"Результат неизвестен · не повторяйте команду":"Источник изменился",false);return;}
  try{
   TecelModel.merge(raw,patch);long now=SystemClock.elapsedRealtime();
   for(String key:new String[]{"guard","rpm","connection"})VehicleSafety.observe(observed,key,patch.has(VehicleSafety.field(key)),now);
   for(String[] m:TecelModel.SENSORS)if(TecelModel.touched(patch,m[1]))observed.put(m[0],now);
   for(String[] m:TecelModel.BINARY)if(TecelModel.touched(patch,m[1]))observed.put(m[0],now);
   publish();
   String sensor=index<2?"guard":"rpm",state=value(sensor),connection=value("connection");
   if(attempted.get()){
    if(SystemClock.elapsedRealtime()>=deadline){finish("Результат неизвестен · не повторяйте команду",false);return;}
    if(patch.has(sensor)&&"on".equals(connection)&&WidgetCommand.known(index,state)&&WidgetCommand.target(index,state)&&WidgetCommand.known(index,baseline)&&!WidgetCommand.target(index,baseline))finish("Выполнено",true);
    return;
   }
   if("off".equals(connection)){finish("Автомобиль не на связи",false);return;}
   if(!"on".equals(connection)||!WidgetCommand.known(index,state))return;
   if(!authorized()){finish("Команда отменена до отправки",false);return;}
   if(WidgetCommand.target(index,state)){finish("Уже в нужном состоянии",true);return;}
   synchronized(WidgetCommand.lock){
    if(!authorized()){finish("Команда отменена до отправки",false);return;}
    baseline=state;deadline=SystemClock.elapsedRealtime()+20000;attempted.set(true);
    WidgetCommand.ui.removeCallbacks(beforeTimeout);WidgetCommand.ui.postDelayed(afterTimeout,20000);
    // Single invocation, while the route and foreground grant are still valid.
    request=client.command(route.device,WidgetCommand.KEYS[index]);
   }
   WidgetCommand.ui.postDelayed(poll,3000);
  }catch(Exception e){finish(attempted.get()?"Результат неизвестен · не повторяйте команду":"Команда не отправлена · проверьте подключение",false);}
 }
 @Override public void completion(int id,boolean ok){if(attempted.get()&&id==request&&!ok)finish("Tecel отклонил команду",false);}
 @Override public void failure(String reason,boolean credentials){finish(attempted.get()?"Результат неизвестен · не повторяйте команду":reason,false);}
 void finish(String message,boolean confirmed){if(outcome.compareAndSet(null,new Outcome(message,confirmed))){close();done.countDown();}}
 void close(){WidgetCommand.ui.removeCallbacks(beforeTimeout);WidgetCommand.ui.removeCallbacks(afterTimeout);WidgetCommand.ui.removeCallbacks(poll);if(client!=null){client.close();client=null;}}
}
