package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.work.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Explicit read-only route for a pinned profile. Never changes the active projection. */
public final class ProfileWidgetRead extends Worker {
 static final String PREFIX="vehicle_widget_profile_";
 static final Handler ui=new Handler(Looper.getMainLooper());
 static final long QUEUE_LIMIT=90000;
 static final java.util.concurrent.atomic.AtomicInteger activeReads=new java.util.concurrent.atomic.AtomicInteger();
 static final class Route {
  final String id,source,device,cipher,iv,identity;
  final SecureStorage.Kind kind;
  Route(SharedPreferences p,String id)throws Exception{
   this.id=id;source=VehicleProfiles.source(p,id);
   device=p.getString(VehicleProfiles.key(p,id,"cloud_device"),"");
   kind=OnlineSettings.external(source)?SecureStorage.Kind.EXTERNAL:"tecel".equals(source)?SecureStorage.Kind.TECEL:SecureStorage.Kind.RAK_PAIR;
   cipher=p.getString(VehicleProfiles.key(p,id,kind.cipher),"");iv=p.getString(VehicleProfiles.key(p,id,kind.iv),"");
   if(!OnlineSettings.validSource(source)||cipher.isEmpty()||iv.isEmpty()||device.isEmpty()||"ha".equals(source)&&!device.startsWith("rak-v1:")||OnlineSettings.external(source)&&!device.equals(p.getString(VehicleProfiles.key(p,id,"external_device"),"")))throw new IllegalStateException("Profile not configured");
   identity=RakApiWire.b64(java.security.MessageDigest.getInstance("SHA-256").digest((id+"\n"+source+"\n"+device+"\n"+cipher+"\n"+iv).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
  }
  static Route capture(SharedPreferences p,String id){
   synchronized(WidgetCommand.lock){if(id==null||!VehicleProfiles.ids(p).contains(id)||id.equals(p.getString(VehicleProfiles.DRAFT,"")))return null;
    try{return new Route(p,id);}catch(Exception e){return null;}}
  }
  boolean current(Context c){
   SharedPreferences p=SecureStorage.prefs(c);Route r=capture(p,id);
   return r!=null&&identity.equals(r.identity)&&LegalScreen.accepted(p)&&!DemoSession.enabled(c)&&!VehicleProfiles.drafting(p);
  }
  String credentials(Context c)throws Exception{
   synchronized(WidgetCommand.lock){if(!current(c))throw new IllegalStateException("Profile changed");return SecureStorage.readProfileText(c,kind,id,cipher,iv);}
  }
 }
 static SharedPreferences cache(Context c,String profile){return c.getSharedPreferences(PREFIX+profile,0);}
 static void clear(Context c,String profile){if(VehicleProfiles.validId(profile))cache(c,profile).edit().clear().commit();}
 static String state(SharedPreferences p,Route r){
  if(r==null||!r.identity.equals(p.getString("read_identity","")))return "";
  String s=p.getString("read_state","");
  if(("queued".equals(s)||"reading".equals(s))&&p.getLong("read_deadline",0)<=System.currentTimeMillis())return "timeout";
  return s;
 }
 static boolean inProgress(SharedPreferences p,Route r){String s=state(p,r);return "queued".equals(s)||"reading".equals(s);}
 static void enqueue(Context c,int widgetId,Route r){enqueue(c,widgetId,r,false,false);}
 static void enqueue(Context c,int widgetId,Route r,boolean wake,boolean manual){enqueue(c,widgetId,r,wake,manual,0);}
 static void enqueue(Context c,int widgetId,Route r,boolean wake,boolean manual,long followupUntil){
  if(r==null||!r.current(c)||!WidgetBinding.owns(c,widgetId)||!r.id.equals(WidgetBinding.target(SecureStorage.prefs(c),widgetId)))return;
  SharedPreferences p=cache(c,r.id);String ticket=UUID.randomUUID().toString();long deadline=followupUntil>0?followupUntil:System.currentTimeMillis()+QUEUE_LIMIT;if(deadline<=System.currentTimeMillis())return;
  synchronized(WidgetCommand.lock){
   if(!r.current(c))return;if(inProgress(p,r)){if(wake)enqueueWake(c,widgetId,r,"",manual);return;}
   if(!p.edit().putString("read_identity",r.identity).putString("read_ticket",ticket).putString("read_state","queued").putLong("read_deadline",deadline).commit())return;
  }
  try{
   Data input=new Data.Builder().putInt("widget",widgetId).putString("profile",r.id).putString("identity",r.identity).putString("ticket",ticket).putLong("deadline",deadline).putLong("wake_until",wake?System.currentTimeMillis()+WidgetWakePolicy.LIMIT_MS:0).putBoolean("wake_manual",manual).build();
   WorkManager.getInstance(c).enqueueUniqueWork("rak-profile-widget-"+r.id,ExistingWorkPolicy.REPLACE,new OneTimeWorkRequest.Builder(ProfileWidgetRead.class).setInputData(input).build());
  }catch(Exception e){p.edit().putString("read_state","error").apply();}
  VehicleWidgets.refresh(c);ui.postDelayed(()->VehicleWidgets.refresh(c),QUEUE_LIMIT);
 }
 static boolean wakeBinding(Context c,Route r,int id,String activeToken,long until){
  SharedPreferences p=SecureStorage.prefs(c);return activeToken!=null&&r!=null&&"ha".equals(r.source)&&WidgetWakePolicy.fresh(System.currentTimeMillis(),until)&&r.current(c)&&WidgetBinding.owns(c,id)&&(activeToken.isEmpty()?r.id.equals(WidgetBinding.target(p,id)):r.id.equals(VehicleProfiles.active(p))&&VehicleProfiles.current(p,activeToken)&&WidgetBinding.permitted(p,id));
 }
 static void enqueueWake(Context c,int id,Route r,String activeToken,boolean manual){enqueueWake(c,id,r,activeToken,manual,System.currentTimeMillis()+WidgetWakePolicy.LIMIT_MS);}
 static void enqueueWake(Context c,int id,Route r,String activeToken,boolean manual,long until){
  if(!wakeBinding(c,r,id,activeToken,until)||WidgetCommand.busy(c)||WidgetCommand.appCommand.get())return;
  // A stale local capability must not suppress a new authorized gesture.
  // Live paired Gateway capabilities are checked before the RPC.
  try{Data input=new Data.Builder().putBoolean("wake_only",true).putInt("widget",id).putString("profile",r.id).putString("identity",r.identity).putString("wake_active_token",activeToken).putBoolean("wake_manual",manual).putLong("wake_until",until).build();WorkManager.getInstance(c).enqueue(new OneTimeWorkRequest.Builder(ProfileWidgetRead.class).setInputData(input).build());}catch(Exception ignored){}
 }
 /** Two bounded passive reads after an admitted wake. No further vehicle.refresh.
  * Re-enter the existing read workers, rather than adding a second publisher. */
 static void followUps(Context c,Route r,int id,String token){
  long until=System.currentTimeMillis()+WidgetWakePolicy.LIMIT_MS;
  if(!wakeBinding(c,r,id,token,until))return;
  try{for(int delay:new int[]{5,15}){
   Data data=new Data.Builder().putBoolean("wake_followup",true).putInt("widget",id).putString("profile",r.id).putString("identity",r.identity).putString("wake_active_token",token).putLong("wake_until",until).build();
   WorkManager.getInstance(c).enqueueUniqueWork("rak-widget-wake-followup:"+r.identity+":"+token+":"+delay,ExistingWorkPolicy.REPLACE,
      new OneTimeWorkRequest.Builder(ProfileWidgetRead.class).setInputData(data).setInitialDelay(delay,TimeUnit.SECONDS).build());
  }}catch(Exception ignored){}
 }
 void passiveFollowUp(Context c,Route r,Data in){
  int id=in.getInt("widget",0);String token=in.getString("wake_active_token");long until=in.getLong("wake_until",0);
  synchronized(WidgetCommand.lock){
   if(isStopped()||!wakeBinding(c,r,id,token,until)||WidgetCommand.busy(c)||WidgetCommand.appCommand.get())return;
   if(token.isEmpty())enqueue(c,id,r,false,false,until);
   else if(!WidgetRead.running.get()&&!WidgetRead.queued(c))WidgetRefreshWork.enqueue(c,0,false,r,id,until);
  }
 }
 void wakeOnly(Context c,Route r,Data in){
  int id=in.getInt("widget",0);String token=in.getString("wake_active_token");long until=in.getLong("wake_until",0);
  synchronized(WidgetCommand.lock){if(isStopped()||!wakeBinding(c,r,id,token,until)||WidgetCommand.busy(c)||WidgetCommand.appCommand.get())return;}
  VehicleReadScope.Read read=null;
  try{RakApiIdentity.Profile pairing=RakApiIdentity.Profile.parse(new JSONObject(r.credentials(c)));if(!r.device.equals(RakApiVehicle.device(pairing))||!wakeBinding(c,r,id,token,until)||isStopped())return;
   read=haReads.begin("ha");if(read==null)return;final VehicleReadScope.Read owner=read;
   long remaining=Math.min(5000L,until-System.currentTimeMillis());if(remaining<=0)return;
   try(WidgetReadDeadline budget=new WidgetReadDeadline(remaining,android.os.SystemClock::elapsedRealtime,()->haReads.cancel("ha"))){
    try(RakApiSession s=RakApiSession.connectReadOnly(c,pairing,owner)){session=s;if(isStopped()||!owner.current()||!wakeBinding(c,r,id,token,until))return;JSONObject caps=s.capabilities();
     if(WidgetTransport.wakeProvider(s,caps,()->!isStopped()&&owner.current()&&wakeBinding(c,r,id,token,until)&&!WidgetCommand.busy(c)&&!WidgetCommand.appCommand.get(),in.getBoolean("wake_manual",false)?"":r.identity))followUps(c,r,id,token);budget.accept();
    }catch(Exception e){throw budget.failure(e);}
   }
  }catch(Exception e){if(accessLost(e))invalidateTelemetry(c,r);}finally{session=null;if(read!=null)read.end();}
 }
 public ProfileWidgetRead(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}
 volatile TecelClient tecel;
 volatile RakApiSession session;
 volatile DirectCloudApi external;
 private final VehicleReadScope haReads=new VehicleReadScope();
 @Override public void onStopped(){haReads.cancel("ha");RakApiSession s=session;if(s!=null)s.close();DirectCloudApi api=external;if(api!=null)try{api.close();}catch(Exception ignored){}TecelClient t=tecel;if(t!=null)ui.post(t::close);super.onStopped();}
 boolean valid(Context c,Route r,SharedPreferences p,String ticket,int widgetId){
  return !isStopped()&&r.current(c)&&ticket.equals(p.getString("read_ticket",""))&&r.identity.equals(p.getString("read_identity",""))&&p.getLong("read_deadline",0)>System.currentTimeMillis()&&WidgetBinding.owns(c,widgetId)&&r.id.equals(WidgetBinding.target(SecureStorage.prefs(c),widgetId));
 }
 static final class DataSnapshot {
  final Map<String,String> values=new HashMap<>();
  final Map<String,String> units=new HashMap<>();
  final Map<String,Long> displayClock=new HashMap<>();final Map<String,Integer> displayRanks=new HashMap<>();
  final Set<String> commands=new HashSet<>();
  HaVehicleLink.Snapshot presence;long guardAt,rpmAt,connectionAt,activity;int autostartAction=AutostartState.NONE,presentationAutostart=AutostartState.NONE;
  String engine="",remote="";
  boolean stale=true,sessionIndependent,wakeCapable;
 }
 DataSnapshot ha(Context c,Route r,long deadline,java.util.function.BooleanSupplier wake,String autoScope,Runnable admitted)throws Exception{
  if(deadline<=System.currentTimeMillis())throw new java.net.SocketTimeoutException("Widget read expired");
  RakApiIdentity.Profile p=RakApiIdentity.Profile.parse(new JSONObject(r.credentials(c)));
  if(!r.device.equals(RakApiVehicle.device(p))||!r.current(c)||isStopped())throw new IllegalStateException();
  VehicleReadScope.Read read=haReads.begin("ha");if(read==null)throw new Busy();
  long remaining=deadline-System.currentTimeMillis();
  if(remaining<=0||isStopped()){read.end();throw new java.net.SocketTimeoutException("Widget read expired or cancelled");}
  try(WidgetReadDeadline budget=new WidgetReadDeadline(remaining,android.os.SystemClock::elapsedRealtime,()->haReads.cancel("ha"))){
   try(RakApiSession s=RakApiSession.connectReadOnly(c,p,read)){session=s;if(isStopped()||!read.current())throw new IllegalStateException();JSONObject caps=s.capabilities();
    if(!RakApiVehicle.available(caps,"vehicle_data_available")||!RakApiVehicle.permitted(caps,"vehicle.read"))throw new VehicleRemoved();
    if(WidgetTransport.wakeProvider(s,caps,()->!isStopped()&&read.current()&&r.current(c)&&wake.getAsBoolean(),autoScope))admitted.run();
    if(isStopped()||!read.current()||!r.current(c))throw new IllegalStateException();
    DataSnapshot out=haSnapshot(RakApiVehicle.fields(s.state()),caps);
    if(isStopped()||!read.current()||!r.current(c))throw new IllegalStateException();
    budget.accept();return out;
   }catch(Exception e){throw budget.failure(e);}
  }finally{session=null;read.end();}
 }
 DataSnapshot direct(Context c,Route r)throws Exception{
  if(ExternalCloudSession.active.get()>0||TecelClient.inUse()||WidgetCommand.busy(c)||WidgetCommand.appCommand.get())throw new Busy();
  try(DirectCloudApi api=new DirectCloudApi(r.source,new JSONObject(r.credentials(c)))){external=api;
   if(isStopped()||!r.current(c))throw new IllegalStateException();
   for(DirectCloudModel.Vehicle v:api.read(r.device,false))if(r.device.equals(v.id)){
    return directSnapshot(v,r.source);
   }throw new VehicleRemoved();
  }finally{external=null;}
 }
 static DataSnapshot haSnapshot(JSONObject fields,JSONObject caps){
  DataSnapshot out=new DataSnapshot();out.presence=HaVehicleLinkSnapshot.read(caps,fields,System.currentTimeMillis());
  for(String k:VehicleWidgets.KEYS){JSONObject field=fields.optJSONObject(k);out.values.put(k,RakApiVehicle.value(k,field));out.units.put(k,RakApiVehicle.unit(field));}
  for(String key:WidgetCommand.KEYS)if(RakApiVehicle.permittedCommand(caps,RakApiVehicle.action(key)))out.commands.add(key);
  out.sessionIndependent=RakApiVehicle.available(caps,"tecel_session_independent");out.wakeCapable=WidgetTransport.wakeCapable(caps);AutostartState auto=RakApiVehicle.engineReadout(RakApiVehicle.autostart(fields,caps,System.currentTimeMillis()),fields);out.autostartAction=RakApiVehicle.autostartAction(fields,caps,System.currentTimeMillis());out.presentationAutostart=HaVehicleLink.WidgetCacheAction.preserveOnlyPresenceVeto(out.autostartAction,RakApiVehicle.widgetAutostartAction(fields,caps,System.currentTimeMillis()),HaVehicleLinkSnapshot.presence(fields,caps,System.currentTimeMillis()));out.engine=auto.running==null?"unknown":auto.running?"on":"off";out.remote=auto.active==null?"unknown":auto.active?"on":"off";out.stale=!out.sessionIndependent&&!"on".equals(out.values.get("connection"));return out;
 }
 static DataSnapshot directSnapshot(DirectCloudModel.Vehicle v,String source){
  DataSnapshot out=new DataSnapshot();long now=System.currentTimeMillis();out.presence=DirectCloudModel.presenceSnapshot(v,source,now);
  for(String k:VehicleWidgets.KEYS)out.values.put(k,WidgetExternal.value(v,k));
  for(String[] m:TecelModel.SENSORS)out.units.put(m[0],m[2]);
  out.displayClock.putAll(WidgetViewStore.external(v,source));out.displayRanks.putAll(WidgetViewStore.ranks(v,source));
  out.commands.addAll(v.commands);AutostartState auto=DirectCloudModel.autostart(v,source,now,android.os.SystemClock.elapsedRealtime());out.autostartAction=DirectCloudModel.manualEngineAction(v,source,now,android.os.SystemClock.elapsedRealtime());out.presentationAutostart=HaVehicleLink.WidgetCacheAction.preserveOnlyPresenceVeto(out.autostartAction,DirectCloudModel.widgetEngineAction(v,source,now,android.os.SystemClock.elapsedRealtime()),DirectCloudModel.presence(v,source,now));out.engine=auto.running==null?"unknown":auto.running?"on":"off";out.remote=auto.active==null?"unknown":auto.active?"on":"off";out.activity=v.activity;
  out.guardAt=WidgetExternal.known(out.values.get("guard"))&&WidgetExternal.fresh(v,source)?DirectCloudModel.measuredAt(v,source,"guard",now):0;out.rpmAt=WidgetExternal.known(out.engine)&&WidgetExternal.fresh(v,source)?DirectCloudModel.measuredAt(v,source,"rpm",now):0;out.connectionAt=WidgetExternal.known(out.values.get("connection"))?now:0; // Existing action-admission receipt, not vehicle-presence clock.
  out.stale=!"on".equals(out.values.get("connection"))||!WidgetExternal.fresh(v,source);return out;
 }
 static void mirrorActive(Context c,String device,long received){synchronized(WidgetCommand.lock){SharedPreferences settings=SecureStorage.prefs(c);Route route=Route.capture(settings,VehicleProfiles.active(settings));if(route==null||!route.current(c)||!device.equals(route.device))return;SharedPreferences active=c.getSharedPreferences(VehicleWidgets.CACHE,0),saved=cache(c,route.id);if(!device.equals(active.getString("device",""))||!route.source.equals(active.getString("source",""))||active.getLong("received",0)!=received||received<saved.getLong("received",0)&&route.identity.equals(saved.getString("identity","")))return;SharedPreferences.Editor ed=saved.edit().putString("identity",route.identity).putString("source",route.source).putString("device",device).putLong("received",received).putBoolean("stale",active.getBoolean("stale",true)).putBoolean("tecel_session_independent",active.getBoolean("tecel_session_independent",false)).putBoolean("vehicle_refresh_resets_idle",active.getBoolean("vehicle_refresh_resets_idle",false));for(String key:VehicleWidgets.KEYS){ed.putString(key,active.getString(key,""));ed.putString("unit_"+key,active.getString("unit_"+key,""));}for(String key:WidgetCommand.KEYS)ed.putString("cmd_"+key,active.getString("cmd_"+key,""));for(String key:new String[]{"field_guard_at","field_rpm_at","field_connection_at","starline_activity"})ed.putLong(key,active.getLong(key,0));for(String key:new String[]{"engine_running","remote_start"})ed.putString(key,active.getString(key,""));ed.putInt(WidgetPresence.PRESENTATION_AUTOSTART,active.getInt(WidgetPresence.PRESENTATION_AUTOSTART,AutostartState.NONE)).putInt("autostart_action",active.getInt("autostart_action",-1)).putLong("autostart_checked",active.getLong("autostart_checked",0)).apply();}}
 // A successful authoritative device list missing the target is distinct from a network failure.
 static final class VehicleRemoved extends java.io.IOException {}
 static boolean accessLost(Exception e){
  return e instanceof VehicleRemoved||e instanceof RakApiTransport.Refused&&((RakApiTransport.Refused)e).forbidden
      ||e instanceof DirectCloudApi.Failure&&((DirectCloudApi.Failure)e).auth&&!((DirectCloudApi.Failure)e).limited;
 }
 // Clear only telemetry/derived grants. Keep the read ticket, dispatch barrier and receipts
 // so a revoked or timed-out command can never be sent twice as a consequence of cleanup.
 static void forgetValues(SharedPreferences p){
  SharedPreferences.Editor e=p.edit().putBoolean("stale",true);
  for(String k:new String[]{"identity","received","device","source","sig","engine_running","remote_start","autostart_action",
     WidgetPresence.PRESENTATION_AUTOSTART,WidgetPresence.ID,WidgetPresence.PHYSICAL,WidgetPresence.OFFLINE,WidgetPresence.ONLINE,WidgetPresence.OFFLINE_ACTIVITY,WidgetPresence.ONLINE_ACTIVITY,"autostart_checked","starline_activity","field_guard_at","field_rpm_at","field_connection_at","tecel_session_independent","vehicle_refresh_resets_idle",WidgetViewStore.KEY})e.remove(k);
  for(String k:VehicleWidgets.KEYS){e.remove(k);e.remove("id_"+k);e.remove("unit_"+k);}
  for(String k:WidgetCommand.KEYS)e.remove("cmd_"+k);e.apply();
 }
 static void invalidateTelemetry(Context c,Route r){
  synchronized(WidgetCommand.lock){if(r==null||!r.current(c))return;
   forgetValues(cache(c,r.id));
   if(r.id.equals(VehicleProfiles.active(SecureStorage.prefs(c)))){
    SharedPreferences active=c.getSharedPreferences(VehicleWidgets.CACHE,0);
    if(r.source.equals(active.getString("source",""))&&r.device.equals(active.getString("device","")))forgetValues(active);
   }
  }
 }
 static boolean publish(Context c,Route r,DataSnapshot out){
  synchronized(WidgetCommand.lock){
   if(!r.current(c))return false;
   WidgetPresence.record(c,r,out.presence);
   SharedPreferences.Editor ed=cache(c,r.id).edit().putString("identity",r.identity).putString("source",r.source).putString("device",r.device).putLong("received",System.currentTimeMillis()).putBoolean("stale",out.stale).putBoolean("tecel_session_independent",out.sessionIndependent).putBoolean("vehicle_refresh_resets_idle",out.wakeCapable).putLong("field_guard_at",out.guardAt).putLong("field_rpm_at",out.rpmAt).putLong("field_connection_at",out.connectionAt).putLong("starline_activity",out.activity).putString("engine_running",out.engine).putString("remote_start",out.remote).putInt(WidgetPresence.PRESENTATION_AUTOSTART,out.presentationAutostart).putInt("autostart_action",out.autostartAction).putLong("autostart_checked",System.currentTimeMillis());
   for(String k:VehicleWidgets.KEYS){ed.putString(k,out.values.getOrDefault(k,""));ed.putString("unit_"+k,out.units.getOrDefault(k,""));}
   for(String k:WidgetCommand.KEYS)ed.putString("cmd_"+k,out.commands.contains(k)?k:"");
   if(!ed.commit())return false;
   WidgetViewStore.write(c,r,out.values,out.displayClock,out.displayRanks,System.currentTimeMillis());return true;
  }
 }
 static final class Busy extends Exception {}
 DataSnapshot tecel(Context c,Route r)throws Exception{
  if(TecelClient.inUse()||ExternalCloudSession.active.get()>0||WidgetCommand.busy(c)||WidgetCommand.appCommand.get())throw new Busy();
  JSONObject credentials=new JSONObject(r.credentials(c));String user=credentials.optString("login",""),password=credentials.optString("password","");credentials.remove("login");credentials.remove("password");
  CountDownLatch done=new CountDownLatch(1);AtomicReference<DataSnapshot> result=new AtomicReference<>();java.util.concurrent.atomic.AtomicBoolean revoked=new java.util.concurrent.atomic.AtomicBoolean();JSONObject raw=new JSONObject();Map<String,Long> observed=new HashMap<>(),displayClock=new HashMap<>();
  ui.post(()->{
   if(isStopped()||!r.current(c)||TecelClient.inUse()){done.countDown();return;}
   tecel=new TecelClient(c,new TecelClient.AuthCache(),new TecelClient.Listener(){
    @Override public void manualStartRevoked(String id){if(r.current(c)&&r.device.equals(id))TecelStartAttempts.revoked(c,r.id,id);}
    @Override public void devices(JSONArray list){if(!r.current(c))return;TecelStartAttempts.catalog(c,r.id,r.device,list);boolean found=false;for(int i=0;i<list.length();i++){JSONObject d=list.optJSONObject(i);if(d!=null&&r.device.equals(String.valueOf(d.optLong("device_id",-1))))found=true;}if(!found){revoked.set(true);result.set(null);tecel.close();done.countDown();}}
    @Override public void event(String id,JSONObject patch){
     if(revoked.get()||!r.device.equals(id)||!r.current(c)||isStopped())return;
     try{TecelStartAttempts.observe(c,r.id,id,patch,tecel.ordinaryManualStream(id,android.os.SystemClock.elapsedRealtime()));TecelModel.merge(raw,patch);long wall=System.currentTimeMillis(),source=VehicleSafety.observedMillis(TecelModel.value(patch,"last_device_exchange_time"));long now=source>0&&source<=wall?source:wall;
      for(String[] m:TecelModel.BINARY)if(TecelModel.touched(patch,m[1]))displayClock.put(m[0],source);
      for(String[] m:TecelModel.SENSORS)if(TecelModel.touched(patch,m[1]))displayClock.put(m[0],source);
      for(String[] m:TecelModel.BINARY)if(TecelModel.touched(patch,m[1]))observed.put(m[0],now);
      for(String[] m:TecelModel.SENSORS)if(TecelModel.touched(patch,m[1]))observed.put(m[0],now);
      DataSnapshot out=new DataSnapshot();
      long exchange=VehicleSafety.observedMillis(TecelModel.value(raw,"last_device_exchange_time"));
      if(exchange>0&&exchange<=wall)out.presence=new HaVehicleLink.Snapshot(true,0,0,0,exchange);
      for(String[] m:TecelModel.BINARY)if(observed.containsKey(m[0]))out.values.put(m[0],TecelModel.binary(m[0],TecelModel.value(raw,m[1])));
      for(String[] m:TecelModel.SENSORS)if(observed.containsKey(m[0])){out.values.put(m[0],TecelModel.sensorValue(raw,m[0],m[1]));out.units.put(m[0],m[2]);}
      out.displayClock.putAll(displayClock);
      out.guardAt=observed.getOrDefault("guard",0L);out.rpmAt=observed.getOrDefault("rpm",0L);out.connectionAt=observed.getOrDefault("connection",0L);
      String evidence=VehicleSafety.engineField(out.rpmAt,observed.getOrDefault("engine_running",0L),out.values.get("engine_running"));
      out.engine=VehicleSafety.engineState(VehicleSafety.commandValue(evidence,out.values.getOrDefault(evidence,"unknown")));
      if("off".equals(out.engine)&&LinkStatus.observationRecent(observed.getOrDefault(evidence,0L),wall))out.autostartAction=AutostartState.START;
      out.sessionIndependent=true;out.stale=false;
      result.set(out);if(tecel.watchConfirmed&&out.guardAt>0&&observed.getOrDefault(evidence,0L)>0)done.countDown();
     }catch(Exception e){done.countDown();}
    }
    @Override public void completion(int id,boolean ok){}
    @Override public void accessRevoked(){revoked.set(true);result.set(null);done.countDown();}
    @Override public void failure(String reason,boolean credentials){done.countDown();}
   },r.device,user,password,true);
   tecel.start();
  });
  try{done.await(9,TimeUnit.SECONDS);if(revoked.get())throw new VehicleRemoved();DataSnapshot out=result.get();if(out==null)throw new IllegalStateException("No telemetry");return out;}
  finally{ui.post(()->{TecelClient t=tecel;tecel=null;if(t!=null)t.close();});}
 }
 @NonNull @Override public Result doWork(){
  Context c=getApplicationContext();androidx.work.Data in=getInputData();String profile=in.getString("profile"),ticket=in.getString("ticket");int widgetId=in.getInt("widget",0);
  if(!VehicleProfiles.validId(profile))return Result.success();
  SharedPreferences p=cache(c,profile);Route r=Route.capture(SecureStorage.prefs(c),profile);
  if(r==null||!r.identity.equals(in.getString("identity")))return Result.success();
  if(in.getBoolean("wake_only",false)){wakeOnly(c,r,in);return Result.success();}
  if(in.getBoolean("wake_followup",false)){passiveFollowUp(c,r,in);return Result.success();}
  if(ticket==null)return Result.success();
  synchronized(WidgetCommand.lock){if(!valid(c,r,p,ticket,widgetId))return Result.success();if(WidgetCommand.busy(c)||WidgetCommand.appCommand.get()){p.edit().putString("read_state","busy").apply();ui.post(()->VehicleWidgets.refresh(c));return Result.success();}activeReads.incrementAndGet();p.edit().putString("read_state","reading").apply();}
  ui.post(()->VehicleWidgets.refresh(c));String state="error";
  try{
   DataSnapshot out="ha".equals(r.source)?ha(c,r,p.getLong("read_deadline",0),()->WidgetWakePolicy.fresh(System.currentTimeMillis(),in.getLong("wake_until",0))&&valid(c,r,p,ticket,widgetId)&&!WidgetCommand.busy(c)&&!WidgetCommand.appCommand.get(),in.getBoolean("wake_manual",false)?"":r.identity,()->followUps(c,r,widgetId,"")):"tecel".equals(r.source)?tecel(c,r):direct(c,r);
   synchronized(WidgetCommand.lock){if(!valid(c,r,p,ticket,widgetId))return Result.success();
    if(publish(c,r,out))state="success";
   }
  }catch(Busy e){state="busy";}catch(java.net.SocketTimeoutException e){state="timeout";}catch(Exception e){if(accessLost(e))invalidateTelemetry(c,r);state="error";}
  finally{
   activeReads.decrementAndGet();synchronized(WidgetCommand.lock){if(r.current(c)&&ticket.equals(p.getString("read_ticket","")))p.edit().putString("read_state",state).apply();}
   ui.post(()->VehicleWidgets.refresh(c));
  }
  return Result.success();
 }
}
