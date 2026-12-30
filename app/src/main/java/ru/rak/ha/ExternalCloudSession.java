package ru.rak.ha;
import android.os.SystemClock;
import org.json.JSONObject;
import java.util.concurrent.atomic.AtomicInteger;

/** One foreground session tied to profile, provider, vehicle and cloud generation. */
final class ExternalCloudSession implements AutoCloseable {
 static final AtomicInteger active=new AtomicInteger();
 final CloudScreen c;final DirectCloudApi api;final String profile,provider,device,cipher,iv;final int generation;
 volatile boolean closed,busy;PandoraLiveSocket stream;boolean streamReady;DirectCloudModel.Vehicle latest;long lastRead;boolean readStarted,readInFlight,coldRecoveryUsed;final PandoraWakePolicy wake=new PandoraWakePolicy();volatile int initialPandoraReads;volatile long wakeObservationAfter;volatile long lastAlive;volatile boolean aliveRequested=true,reopenStream=true;long commandReadUntil;int commandReads;boolean commandReadRequired;final Runnable commandPoll=this::commandRead;final Runnable poll=this::refresh;
 ExternalCloudSession(CloudScreen c)throws Exception{this.c=c;profile=VehicleProfiles.token(c.p);provider=OnlineSettings.source(c.p);device=c.selected;generation=c.gen;cipher=c.p.getString("external_cipher","");iv=c.p.getString("external_iv","");api=new DirectCloudApi(provider,new JSONObject(SecureStorage.readText(c.a,SecureStorage.Kind.EXTERNAL,cipher,iv)));active.incrementAndGet();}
 boolean current(){return !closed&&c.active&&c.gen==generation&&VehicleProfiles.current(c.p,profile)&&provider.equals(OnlineSettings.source(c.p))&&device.equals(c.selected)&&device.equals(c.p.getString("cloud_device",""))&&device.equals(c.p.getString("external_device",""))&&!device.isEmpty()&&cipher.equals(c.p.getString("external_cipher",""))&&iv.equals(c.p.getString("external_iv",""));}
 void schedule(long delay){c.ui.removeCallbacks(poll);if(current())c.ui.postDelayed(poll,Math.max(delay,DirectCloudApi.cooldown(provider)));}
 void startCommandReads(){commandReadUntil=SystemClock.elapsedRealtime()+20000;commandReads=0;commandReadRequired=true;if(!nextCommandRead(1000))next(false);}
 boolean nextCommandRead(long delay){
  c.ui.removeCallbacks(commandPoll);
  long wait=Math.max(delay,DirectCloudApi.cooldown(provider));
  if(!current()||c.blocked||!AutostartState.acceptPostCommandRead(commandReads,wait,SystemClock.elapsedRealtime(),commandReadUntil,!commandReadRequired&&c.pendingAction==null))return false;
  c.ui.removeCallbacks(poll);c.ui.postDelayed(commandPoll,wait);return true;
 }
 void commandRead(){
  if(!current()||c.blocked)return;
  if(!c.a.resumed||c.a.gate==null||c.a.gate.locked||SystemClock.elapsedRealtime()>=commandReadUntil){commandReadUntil=0;next(false);return;}
  if(!commandReadRequired&&c.pendingAction==null){next(false);return;}
  if(busy){if(!nextCommandRead(1000))next(false);return;}
  if(DirectCloudApi.cooldown(provider)>0){if(!nextCommandRead(1000))next(false);return;}
  commandReadRequired=false;commandReads++;read(true);
 }
 void refresh(){
  if(!current()||c.blocked)return;
  if(busy){if(readInFlight)c.startManualFeedback();else c.deferExternalManual(0,false);return;}
  long cooldown=DirectCloudApi.cooldown(provider);
  long wait=ReadRecovery.minimumWait(provider,readStarted,lastRead,SystemClock.elapsedRealtime(),cooldown);
  if(wait>0){c.deferExternalManual(wait,cooldown>0);schedule(wait);return;}
  read(false);
 }
 void deny(String reason){if(!current())return;latest=null;streamReady=false;close();c.externalAccessDenied(reason);}
 void manualRefresh(){if(!current()||c.blocked){c.finishManual(false,c.message);return;}wake.request();initialPandoraReads=0;if("pandora".equals(provider)){aliveRequested=true;reopenStream=true;}refresh();}
 void ensureStream(){
  if(!current()||!"pandora".equals(provider)||stream!=null||c.blocked)return;
  try{
   stream=new PandoraLiveSocket(api,c.ui,device,()->current()&&!c.blocked,
    v->{if(!current())return;boolean becameOnline=latest!=null&&"Disconnected".equals(latest.state.optString("connection_state"))&&"Connected".equals(v.state.optString("connection_state"));streamReady=true;latest=v;c.externalSnapshot(v);if(becameOnline){reopenStream=true;schedule(1000);}else if(SystemClock.elapsedRealtime()-lastAlive>=60000&&!busy&&c.pendingAction==null)schedule(1000);},
    ()->{streamReady=false;api.pandoraStreamLost(device);if(current())schedule(1000);},
    ()->{if(!current())return;deny("Требуется повторная авторизация");},
    this::pandoraNeutralReport);
   stream.start();
  }catch(Exception ignored){stream=null;}
 }
 void pandoraNeutralReport(long received){
  CloudScreen.PendingAction pending=c.pendingAction;
  if(current()&&!c.blocked&&pending!=null&&PandoraNeutralNotice.withinStart(pending.key,pending.device,device,pending.session,generation,pending.pandoraDispatch,received,SystemClock.elapsedRealtime(),pending.deadline))
   pending.pandoraNeutralReported=true;
 }
 long reservePandoraWake(){
  // Persist the cooldown across app restarts/updates; no token or vehicle command is stored.
  android.content.SharedPreferences prefs=c.a.getSharedPreferences("pandora_wakeup",android.content.Context.MODE_PRIVATE);
  String key=profile+":"+device;long now=System.currentTimeMillis();
  synchronized(ExternalCloudSession.class){
   long last=prefs.getLong(key,0);
   if(last>0&&now>=last&&now-last<300000L)return -1;
   return prefs.edit().putLong(key,now).commit()?now:0;
  }
 }
 void finishPandoraWake(long reservation,boolean retain){
  android.content.SharedPreferences prefs=c.a.getSharedPreferences("pandora_wakeup",android.content.Context.MODE_PRIVATE);
  String key=profile+":"+device;
  synchronized(ExternalCloudSession.class){
   if(prefs.getLong(key,0)==reservation){if(retain)prefs.edit().putLong(key,System.currentTimeMillis()).commit();else prefs.edit().remove(key).commit();}
  }
 }
 boolean wakeAllowed(){return current()&&!c.blocked&&c.a.resumed&&c.a.gate!=null&&!c.a.gate.locked&&LegalScreen.accepted(c.p)&&!SecureStorage.deviceLocked(c.a)&&c.pendingAction==null&&!WidgetCommand.busy(c.a)&&!WidgetCommand.appCommand.get()&&DirectCloudApi.cooldown(provider)==0;}
 void tryPandoraWake()throws Exception{
  int generation=wake.pending();if(generation==0)return;
  // Give the original client's Alive + v5 stream a chance before legacy wakeup.
  if(lastAlive==0||SystemClock.elapsedRealtime()-lastAlive<20000)return;
  DirectCloudModel.Vehicle known=api.vehicles.get(device);if(known==null)return;
  String status=known.state.optString("connection_state");
  if("Connected".equals(status)){wake.complete(generation);return;}
  if(!"Disconnected".equals(status)||!wakeAllowed())return;
  long reservation=reservePandoraWake();if(reservation<0){wake.complete(generation);return;}if(reservation==0)return;
  boolean retain=false;long attemptedAt=0;
  try{
   if(!wakeAllowed())return;
   // An interrupted POST may already have caused a paid wakeup. Keep its cooldown unless known not sent/rejected.
   retain=true;attemptedAt=System.currentTimeMillis();
   PandoraWakePolicy.Outcome outcome=api.wakePandora(device);
   retain=PandoraWakePolicy.retainCooldown(outcome);
   if(PandoraWakePolicy.completes(outcome))wake.complete(generation);
  }catch(DirectCloudApi.Failure e){
   if(e.auth||e.limited){retain=false;if(e.auth)throw e;}
   else wake.complete(generation);
  }catch(Exception e){wake.complete(generation);}
  finally{finishPandoraWake(reservation,retain);if(retain){wakeObservationAfter=attemptedAt;initialPandoraReads=0;}}
 }
 void read(boolean confirming){if(!current()||busy)return;busy=true;readInFlight=true;c.startManualFeedback();readStarted=true;lastRead=SystemClock.elapsedRealtime();new Thread(()->{
  try{
   if("pandora".equals(provider)&&!confirming&&(aliveRequested||SystemClock.elapsedRealtime()-lastAlive>=60000)){
    long now=SystemClock.elapsedRealtime();
    if(lastAlive==0||now-lastAlive>=10000){
     lastAlive=now;aliveRequested=false;
     try{api.pandoraAlive();android.util.Log.d("RAK-Pandora","Alive accepted");}
     catch(DirectCloudApi.Failure e){android.util.Log.d("RAK-Pandora",e.auth?"Alive auth rejected":e.limited?"Alive rate limited":"Alive failed");if(e.auth||e.limited)throw e;}
     catch(Exception e){android.util.Log.d("RAK-Pandora","Alive response unavailable");}
    }
   }
   DirectCloudModel.Vehicle found=null;
   CloudScreen.PendingAction pending=c.pendingAction;
   boolean starlineDetail="starline".equals(provider)&&latest!=null&&(confirming&&pending!=null&&pending.key.startsWith("autolaunch_")
     ||!confirming&&Boolean.TRUE.equals(latest.state.opt("remote_start"))&&latest.state.optLong("starline_state_at",0)==0);
   if(starlineDetail){
    try{found=api.readStarlineSelected(device);}
    catch(DirectCloudApi.Failure e){if(e.auth||e.limited)throw e;c.ui.post(()->{busy=false;readInFlight=false;if(current()){c.finishManual(false,"Нет нового снимка StarLine");next(confirming);}});return;}
   }
   if(found==null)for(DirectCloudModel.Vehicle v:api.read(device,!confirming))if(device.equals(v.id)){found=v;break;}
   DirectCloudModel.Vehicle result=found;
   if(!confirming&&"pandora".equals(provider)&&result!=null)tryPandoraWake();
   c.ui.post(()->{busy=false;readInFlight=false;if(!current())return;if(result==null){c.ready=false;c.message="Выбранный автомобиль недоступен";c.finishManual(false,c.message);c.queue();}else{latest=api.vehicles.getOrDefault(device,result);c.externalSnapshot(latest);if("pandora".equals(provider)&&reopenStream){reopenStream=false;if(stream!=null){stream.close();stream=null;streamReady=false;api.pandoraStreamLost(device);}}ensureStream();}next(confirming);});}
  catch(Exception e){c.ui.post(()->{
   busy=false;readInFlight=false;if(!current())return;
   String reason=e instanceof DirectCloudApi.Failure?e.getMessage():"Не удалось получить данные";
   if(e instanceof DirectCloudApi.Failure&&((DirectCloudApi.Failure)e).auth){deny(reason);return;}
   boolean limited=e instanceof DirectCloudApi.Failure&&((DirectCloudApi.Failure)e).limited;
   if(!limited||latest==null)c.ready=false;
   c.message=reason;c.finishManual(false,reason);c.queue();next(false);
  });}
 },"external-read").start();}
 void next(boolean confirming){if(!current())return;c.ui.removeCallbacks(poll);if(nextCommandRead(5000))return;// A cold Pandora HTTP snapshot can still contain the last offline state.
  // Read only, at most three short follow-ups, then resume normal polling.
  if("pandora".equals(provider)&&wakeObservationAfter>0&&latest!=null&&"Connected".equals(latest.state.optString("connection_state"))&&DirectCloudModel.measuredAt(latest,"pandora","guard",0)>=wakeObservationAfter-1000&&DirectCloudModel.pandoraFresh(latest,System.currentTimeMillis()))wakeObservationAfter=0;
  if("pandora".equals(provider)&&initialPandoraReads<3&&(wakeObservationAfter>0||latest==null||!"Connected".equals(latest.state.optString("connection_state")))){
   initialPandoraReads++;schedule(10000);return;
  }
  if("pandora".equals(provider)&&wake.pending()!=0&&latest!=null&&"Disconnected".equals(latest.state.optString("connection_state"))&&c.a.resumed&&!c.blocked){schedule(30000);return;}
  boolean unavailable=latest==null||!"Connected".equals(latest.state.optString("connection_state"))||
    "starline".equals(provider)&&!AutostartState.recent(latest.activity,System.currentTimeMillis(),AutostartState.SAMPLE_MS);
  long recovery=ReadRecovery.coldDelay(provider,unavailable,coldRecoveryUsed);
  if(recovery>0){coldRecoveryUsed=true;schedule(recovery);return;}
  schedule("pandora".equals(provider)&&streamReady?300000:"zont".equals(provider)||"starline".equals(provider)?300000:120000);}
 void command(String id,String key){if(!current()||busy||!device.equals(id)||DirectCloudApi.cooldown(provider)>0){c.endAction(false,"Команда не отправлена","Подключение занято");return;}busy=true;c.ui.removeCallbacks(poll);c.ui.removeCallbacks(commandPoll);commandReadUntil=0;
  CloudScreen.PendingAction pending=c.pendingAction;
  new Thread(()->{boolean executed=false,neutralRefused=false,offlineVeto=false;String rejected="";try{if(!current()||!LegalScreen.accepted(c.p)||SecureStorage.deviceLocked(c.a))return;if("autolaunch_on".equals(key)&&WidgetPresence.blocks(c.a,WidgetPresence.active(c.a,id),AutostartState.START)){offlineVeto=true;return;}if(pending!=null){
    String field=key.startsWith("guard_")?"guard":pending.entity.endsWith("_remote_start")?"remote_start":
      pending.entity.endsWith("_engine_running")?"engine_running":"rpm";
    if(latest!=null&&id.equals(latest.id))pending.externalBefore=DirectCloudModel.externalProofAt(latest,provider,field);
    pending.sentWall=System.currentTimeMillis();
   }executed=api.send(id,key,at->{if(pending!=null)pending.pandoraDispatch=at;});}
   catch(PandoraNeutralNotice.Refusal e){neutralRefused=true;}
   catch(DirectCloudApi.CommandRefused e){rejected=e.getMessage();}
   catch(Exception ignored){/* Delivery is uncertain; never resend. */}finally{
   final boolean refusal=neutralRefused,offline=offlineVeto;final String rejectedDetail=rejected;
   final boolean confirmed=executed&&"starline".equals(provider)&&!key.startsWith("autolaunch_");
   c.ui.post(()->{busy=false;if(!current())return;
    if(offline&&pending!=null&&c.pendingAction==pending)c.endAction(false,"Команда не отправлена","Автомобиль не в сети");
    else if(refusal&&pending!=null&&c.pendingAction==pending&&pending.session==generation&&device.equals(pending.device)&&SystemClock.elapsedRealtime()<pending.deadline){
     c.endAction(false,"Команда отклонена",PandoraNeutralNotice.HTTP_DETAIL);
    }else if(!rejectedDetail.isEmpty()&&pending!=null&&c.pendingAction==pending&&pending.session==generation&&device.equals(pending.device)&&SystemClock.elapsedRealtime()<pending.deadline)c.endAction(false,"Команда отклонена",rejectedDetail);
    else if(confirmed&&pending!=null&&c.pendingAction==pending)c.endAction(true,"Команда выполнена","StarLine подтвердил выполнение команды.");
    startCommandReads();
   });}},"external-command").start();
 }
 void additionalCommand(String id,String key,CloudScreen.PendingAction pending){
  if(!current()||busy||!device.equals(id)||DirectCloudApi.cooldown(provider)>0){c.endAction(false,"Команда не отправлена","Подключение занято");return;}
  busy=true;c.ui.removeCallbacks(poll);c.ui.removeCallbacks(commandPoll);commandReadUntil=0;
  new Thread(()->{
   boolean acknowledged=false;String rejected="";
   try{if(current()&&LegalScreen.accepted(c.p)&&!SecureStorage.deviceLocked(c.a))acknowledged=api.send(id,key);}catch(DirectCloudApi.CommandRefused e){rejected=e.getMessage();}catch(Exception ignored){/* Never retry an uncertain command. */}
   final boolean accepted=acknowledged;final String rejectedDetail=rejected;
   c.ui.post(()->{busy=false;if(!current())return;if(c.pendingAction==pending){
    if(!rejectedDetail.isEmpty())c.endAction(false,"Команда отклонена",rejectedDetail);
    else if(accepted&&"starline".equals(provider)&&!"autolaunch_extend".equals(key))c.endAction(true,"Команда выполнена","StarLine подтвердил выполнение команды.");else c.endAction(false,accepted?"Команда принята сервером":"Результат не подтверждён",accepted?"Выполнение автомобилем не подтверждено.":"Проверьте автомобиль перед повторной командой.");
   }startCommandReads();c.queue();});
  },"external-additional-command").start();
 }
 void publishWidget(){if(current()&&latest!=null)WidgetExternal.publish(c.a,latest,c.last);}
 @Override public void close(){if(closed)return;closed=true;active.decrementAndGet();c.ui.removeCallbacks(poll);c.ui.removeCallbacks(commandPoll);if(stream!=null)stream.close();api.close();}
}
