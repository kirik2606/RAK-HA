package ru.rak.ha;
import android.widget.Button;
import android.widget.TextView;
import org.json.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
/** Read-only verification of the selected saved profile. No command or active projection change. */
final class ProfileConnectionCheck {
 static final VehicleReadScope reads=new VehicleReadScope();
 static final AtomicBoolean busy=reads.running;
 static void start(MainActivity a,String id,Button button,TextView status,android.widget.ProgressBar progress){
  if(!ArchivedVehicleSettings.valid(a,id)||!OnlineSettings.canSwitch(a))return;
  ProfileWidgetRead.Route route=ProfileWidgetRead.Route.capture(a.prefs,id);
  if(route==null){status.setText("Сначала настройте подключение");return;}
  final VehicleReadScope.Read read; final String owner=VehicleProfiles.token(a.prefs);
  synchronized(WidgetCommand.lock){
   if(!route.current(a)||WidgetCommand.busy(a)||WidgetCommand.appCommand.get()||WidgetRead.running.get()||ProfileWidgetRead.activeReads.get()>0||(read=reads.begin(owner))==null){status.setText("Источник занят · повторите позже");return;}
   ProfileWidgetRead.activeReads.incrementAndGet();
  }
  button.setEnabled(false);button.setText("Проверяем…");ConnectionProgress.set(progress,true);status.setText("Проверяем подключение…");
  new Thread(()->{
   String message;
   try{
    if("ha".equals(route.source)){
     RakApiIdentity.Profile p=RakApiIdentity.Profile.parse(new JSONObject(route.credentials(a)));
     if(!route.device.equals(RakApiVehicle.device(p)))throw new IllegalStateException();
     try(RakApiSession session=RakApiSession.connect(a,p,read)){
      JSONObject caps=session.capabilities();if(!RakApiVehicle.available(caps,"vehicle_data_available"))throw new IllegalStateException();
      ProfileWidgetRead.DataSnapshot s=ProfileWidgetRead.haSnapshot(RakApiVehicle.fields(session.state()),caps);
      message=s.stale?"Подключение работает · автомобиль не на связи":"Подключение работает · данные получены";
     }
    }else if("tecel".equals(route.source)){message=tecel(a,route,read);}
    else{
     if(ExternalCloudSession.active.get()>0||TecelClient.inUse())throw new ProfileWidgetRead.Busy();
     try(DirectCloudApi api=new DirectCloudApi(route.source,new JSONObject(route.credentials(a)))){
      if(!read.attach(api::close))throw new IllegalStateException();
      DirectCloudModel.Vehicle vehicle=null;for(DirectCloudModel.Vehicle v:api.read(route.device,false))if(route.device.equals(v.id)){vehicle=v;break;}
      if(vehicle==null)throw new IllegalStateException();
      message=ProfileWidgetRead.directSnapshot(vehicle,route.source).stale?"Подключение работает · нет актуальных данных автомобиля":"Подключение работает · данные получены";
     }
    }
   }catch(ProfileWidgetRead.Busy e){message="Источник занят · повторите позже";}
   catch(Exception e){message="Не удалось проверить подключение · проверьте настройки и сеть";}
   finally{ProfileWidgetRead.activeReads.decrementAndGet();read.end();}
   String result=message;a.runOnUiThread(()->{if(VehicleProfiles.current(a.prefs,owner)&&route.current(a)&&"archived_online_settings".equals(a.page)&&id.equals(a.editedProfile)&&status.isAttachedToWindow()){status.setText(result);ConnectionProgress.set(progress,false);button.setText("Проверить подключение");button.setEnabled(true);}});
  },"profile-connection-check").start();
 }
 static String tecel(MainActivity a,ProfileWidgetRead.Route route,VehicleReadScope.Read read)throws Exception{
  if(TecelClient.inUse()||ExternalCloudSession.active.get()>0)throw new ProfileWidgetRead.Busy();
  JSONObject credentials=new JSONObject(route.credentials(a));String user=credentials.optString("login",""),password=credentials.optString("password","");credentials.remove("login");credentials.remove("password");
  CountDownLatch done=new CountDownLatch(1);AtomicReference<TecelClient> client=new AtomicReference<>();AtomicReference<String> result=new AtomicReference<>();AtomicBoolean cancelled=new AtomicBoolean();
  if(!read.attach(()->{cancelled.set(true);TecelClient t=client.getAndSet(null);if(t!=null)t.close();done.countDown();}))throw new IllegalStateException();
  ProfileWidgetRead.ui.post(()->{
   if(cancelled.get()||!route.current(a)||TecelClient.inUse()){done.countDown();return;}
   TecelClient t=new TecelClient(a,new TecelClient.AuthCache(),new TecelClient.Listener(){
    @Override public void devices(JSONArray list){boolean found=false;for(int i=0;i<list.length();i++){JSONObject d=list.optJSONObject(i);if(d!=null&&route.device.equals(String.valueOf(d.optLong("device_id",-1))))found=true;}if(!found)done.countDown();else result.set("Авторизация и автомобиль подтверждены · телеметрия не получена");}
    @Override public void event(String id,JSONObject patch){if(route.device.equals(id)&&route.current(a)&&!cancelled.get()){result.set("Подключение работает · данные получены");done.countDown();}}
    @Override public void completion(int id,boolean ok){}
    @Override public void failure(String reason,boolean credentials){done.countDown();}
   },route.device,user,password,true);client.set(t);t.start();
  });
  try{done.await(9,TimeUnit.SECONDS);String s=result.get();if(s==null)throw new IllegalStateException();return s;}
  finally{cancelled.set(true);ProfileWidgetRead.ui.post(()->{TecelClient t=client.getAndSet(null);if(t!=null)t.close();});}
 }
}
