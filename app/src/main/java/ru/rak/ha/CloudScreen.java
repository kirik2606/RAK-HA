package ru.rak.ha;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import android.util.Base64;
import org.json.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;

final class CloudScreen {
 final MainActivity a; final SharedPreferences p;
 HistoryScreen history;
 ServiceScreen serviceScreen;ServiceBanner serviceBanner;
 final Runnable serviceTick=new Runnable(){public void run(){if(!attached||!a.resumed)return;if(serviceBanner!=null)serviceBanner.refresh();if(serviceScreen!=null)serviceScreen.refreshOdometer();ui.postDelayed(this,2000);}};
 void closeService(){ui.removeCallbacks(serviceTick);if(serviceScreen!=null){ServiceScreen old=serviceScreen;serviceScreen=null;old.close();}if(serviceBanner!=null)serviceBanner.hide();serviceBanner=null;}
 java.math.BigDecimal serviceOdometer(){if(selected.isEmpty()||!ready)return null;if(!a.demo()&&OnlineSettings.direct(p)&&!fieldFresh("odometer"))return null;JSONObject s=states.get(exactSensor("odometer"));if(s==null)return null;
  boolean ha=!a.demo()&&!OnlineSettings.direct(p);long haAt=ha?RakApiVehicle.serviceObservation(s,HaVehicleLinkSnapshot.nativeSource(rakCaps,rakAutostartFields),System.currentTimeMillis()):0;
  if(ha&&haAt==0)return null;JSONObject entity=entities.get(exactSensor("odometer"));boolean verified=entity!=null&&"prizrak".equals(entity.optString("platform"))&&entity.optString("unique_id").matches("prizrak_.+_odometer");java.math.BigDecimal km=ServicePolicy.odometer(s.optString("state",""),sensorUnit("odometer"),verified);if(km!=null){
  long at=0;try{at=java.time.Instant.parse(s.optString("last_updated",s.optString("last_changed"))).toEpochMilli();}catch(RuntimeException ignored){}
  if(!a.demo()&&OnlineSettings.direct(p))at=VehicleSafety.wallTime(fieldAt(selected,"odometer"),SystemClock.elapsedRealtime(),System.currentTimeMillis());
  if(ha)at=haAt;
  if(at<=0)at=last;new ServiceReminders(a,ServiceReminders.sharedScope(this)).rememberOdometer(km,at);
 }return metricStale()?null:km;}
 java.math.BigDecimal knownServiceOdometer(){java.math.BigDecimal current=serviceOdometer();return current!=null?current:new ServiceReminders(a,ServiceReminders.sharedScope(this)).lastOdometer();}
 String serviceOdometerText(){java.math.BigDecimal current=serviceOdometer();if(current!=null)return ServiceScreen.km(current)+" км";ServiceReminders store=new ServiceReminders(a,ServiceReminders.sharedScope(this));java.math.BigDecimal old=store.lastOdometer();return old==null?"Пробег недоступен":ServiceScreen.km(old)+" км · последние данные";}
 void closeHistory(){if(history!=null){HistoryScreen old=history;history=null;old.close();}}
 String historyEntity(String domain,String key){String found="";for(JSONObject e:entities.values()){String[] m=metric(e);if(!belongs(e)||m==null||!domain.equals(m[3])||!key.equals(m[0]))continue;if(!found.isEmpty())return "";found=e.optString("entity_id");}return found;}
 void openSlotHistory(boolean car,int i){if(car&&i==4){HistoryScreen.journal(this);return;}JSONObject e=slotEntity(slotKey(car,i));if(e!=null){String id=e.optString("entity_id");if(CustomSensors.custom(id))CustomSensorScreen.edit(this,id);else if(!RakSensorCatalog.extra(id)&&!RakApiVehicle.presentationOnlyId(id))HistoryScreen.sensor(this,id);}}
 final Handler ui=new Handler(Looper.getMainLooper());
 final LinkedHashMap<String,JSONObject> devices=new LinkedHashMap<>(), entities=new LinkedHashMap<>(), states=new LinkedHashMap<>();
 final HashMap<Integer,String> requests=new HashMap<>();
 RakDashboard rakLive; RakCommandJob rakCommand; JSONObject rakCaps=new JSONObject(); TecelClient tecel;ExternalCloudSession external;final TecelClient.AuthCache tecelAuth=TecelClient.SHARED_AUTH;final HashMap<String,JSONObject> tecelRaw=new HashMap<>();final HashMap<String,Long> tecelSeen=new HashMap<>();final HashMap<String,HashMap<String,Long>> tecelFields=new HashMap<>();String freshnessSignature="";long tecelClock;int seq,gen,attempt; boolean active,ready,attached,blocked,all,queued,tecelRateLimited;
 final HashMap<String,AutostartState.TecelObservation> tecelAutostart=new HashMap<>();
 // Per-profile/device attempt history survives a foreground reconnect; its authorization does not.
 private final HashMap<String,TecelManualStart> manualStartInterlocks=new HashMap<>();
 private int manualInterlockGeneration=-1;
 private Object renderedDirectHumanChoice;
 final HashMap<String,TecelRetainedStart> tecelRetainedStarts=new HashMap<>();
 LinkStatus.InitialObservation initialTecel;String initialTecelDevice="";Runnable initialTecelDeadline;
 String selected,message="Не подключено"; long last; String routeKey=""; boolean backupRoute; boolean routeMonitorRegistered; ConnectivityManager.NetworkCallback routeCallback;
 JSONObject rakAutostartFields=new JSONObject();final AutostartState.DisplayClock haAutostartClock=new AutostartState.DisplayClock();
 final AutostartState.MinuteClock observedMinuteClock=new AutostartState.MinuteClock();
 final HaVehicleLink haVehicleLink=new HaVehicleLink();TextView vehicleLinkStatus;
 final HaVehicleLink.StartHint haStartHint=new HaVehicleLink.StartHint();
 volatile NativeCachedAutostart rakNativeAutostart;
 NativeCachedAutostart renderedNativeAutostart;
 LinearLayout autostartReadout,autostartHero,autostartShelf;TextView ignitionStatus,engineStatus,remoteStatus;
 AutostartLayout.Mode autostartLayout;
 final Runnable autostartTick=this::tickAutostart;
 boolean extendWasEnabled;
 void tickAutostart(){
  if(!attached||!active||!a.resumed)return;
  boolean before=extendWasEnabled;
  renderAutostart(displayedAutostart());
  boolean scopedPhase=!a.demo()&&(independentTecel()||!OnlineSettings.direct(p)&&RakApiVehicle.reportsAutostartPhase(rakAutostartFields));
  if(before!=extendWasEnabled||scopedPhase&&animatedEngine!=engineCommand())queue();
 }
 private static final int SHORT_PRIMARY_BODY_DP=132,TIGHT_PRIMARY_BODY_DP=64;
 private enum PrimaryActionLayout {STANDARD,COMPACT,TIGHT}
 LinearLayout compactPrimaryActions,primaryActionRow;
 private int normalPrimaryIndex;
 private PrimaryActionLayout primaryActionLayout=PrimaryActionLayout.STANDARD;
 LinearLayout actions,data,vehicleStatus,heroCar,heroMetrics; SwipeCard hero; TextView heroDots,primaryTab,allTab; boolean metricsPage=false; TextView name,status,doorSummary; VehicleDiagram diagram; String actionSignature="";int animatedEngine=-2,animatedGuard=-2; 
 static final long RESUME_COVER_IDLE_MS=30000;
 boolean startupSeen,interruptedStartup;long pausedAt=-1;StartupCover startup;
 void startStartup(){if(a.demo()||startupSeen)return;showStartup();startupSeen=startup!=null&&!startup.disposed;}
 void showStartup(){
  if(!attached||!"cloud".equals(a.page)||a.gate!=null&&a.gate.locked||a.dashboardPanes==null||a.bannerHost==null||a.bannerHost.getChildCount()==0||startup!=null&&!startup.disposed)return;
  startup=new StartupCover(a,a.bannerHost.getChildAt(0),a.dashboardPanes);a.bannerHost.addView(startup,new FrameLayout.LayoutParams(-1,-1));queue();
 }
 boolean startupResolved(){
  if(hasDisplayCache()||blocked||activeNetwork()==null||active&&attempt>0&&rakLive==null&&tecel==null)return true;
  if(OnlineSettings.direct(p))return !OnlineSettings.saved(p)||ready&&(selected.isEmpty()||(!directStartupPending()&&tecelSeen.containsKey(selected)));
  return !RakApiProfiles.configured(p)||ready;
 }
 String startupStage(){return startupResolved()?"Подготовка экрана":OnlineSettings.direct(p)?ready?"":"Подключение "+OnlineSettings.label(OnlineSettings.source(p)):"Подключение RAK HA";}
 void stopStartup(){if(startup!=null){startup.stop();startup=null;}}
 static final long ACTION_WAIT_MS=20000,BURST_MS=30000,POLL_MS=2000,READ_TIMEOUT_MS=8000,MANUAL_TIMEOUT_MS=15000;
 long burstUntil=0;boolean manualRefresh=false;final ReadRecovery.Manual manualRead=new ReadRecovery.Manual();boolean rakOptionalRecovering,rakProviderManual;int refreshRequest=-1;java.util.function.BiConsumer<Boolean,String> settingsReadResult;
 static final class PendingAction {
  final String key,device,entity,baseline;final int session;volatile long deadline;boolean haCommand;java.util.function.BooleanSupplier sameHaBinding;final long started=SystemClock.elapsedRealtime();volatile long sentWall,externalBefore,pandoraDispatch;boolean pandoraNeutralReported;int request=-1;boolean accepted,manualGuard,rakManualSession,rakRetainedStart,directManualSession;long humanStartAttempt;String rakBaseline="",rakStatus="";
  PendingAction(String k,String d,String e,String b,int s){key=k;device=d;entity=e;baseline=b;session=s;deadline=SystemClock.elapsedRealtime()+ACTION_WAIT_MS;}
 }
 PendingAction pendingAction;
 final HaObservationRecovery<PendingAction> passiveHa=new HaObservationRecovery<>();
 void preserveHaObservation(){
  PendingAction old=pendingAction;
  if(!retired&&!blocked&&old!=null&&old.haCommand&&old.accepted&&"sent".equals(old.rakStatus))
   passiveHa.hold(old,old.device,old.sameHaBinding,old.deadline,SystemClock.elapsedRealtime());
 }
 boolean haObserveAllowed(PendingAction action){
  return RakApiVehicle.permitted(rakCaps,"vehicle.read")&&RakApiVehicle.available(rakCaps,"vehicle_data_available")
      &&(action.rakRetainedStart?RakApiVehicle.permitted(rakCaps,"command.start"):RakApiVehicle.permittedCommand(rakCaps,RakApiVehicle.action(action.key)));
 }
 boolean haObserved(PendingAction action,String evidence,JSONObject state){
  return state!=null&&action.accepted&&haObserveAllowed(action)&&RakApiVehicle.phaseMatchesCommand(rakAutostartFields,action.key,System.currentTimeMillis())
     &&RakApiVehicle.directEvidence(state)&&RakCommandObservation.confirmed(action.key,action.rakBaseline,state.optString("last_changed",""),
        RakApiVehicle.proofMeasured(state),RakApiVehicle.sourcePacket(state),action.sentWall,evidence,state.optString("state",""));
 }
 void checkRecoveredHa(){
  long now=SystemClock.elapsedRealtime();PendingAction old=passiveHa.available(selected,active&&!retired&&!blocked&&ready&&!OnlineSettings.direct(p),now);
  if(old==null)return;
  if(!haObserveAllowed(old)){passiveHa.clear();return;}
  if(!a.resumed||a.gate==null||a.gate.locked)return;
  String id=old.key.startsWith("guard_")?old.entity:confirmationEntity(old.key);
  String evidence=haEvidenceKey(old.key,id);
  if((old.rakManualSession||"on".equals(stateOf("binary_sensor","connection")))&&haObserved(old,evidence,states.get(id))){
   passiveHa.clear();a.banner("Состояние изменилось",RakCommandObservation.label(old.key,evidence)+" · по показаниям HA",true);
  }else if(rakLive!=null){
   long left=passiveHa.readFor(gen,now);if(left>0)rakLive.fastReadFor(left);
  }
 }
 static String haEvidenceKey(String key,String entity){return key.startsWith("guard_")?"guard":entity.endsWith("_remote_start")?"remote_start":entity.endsWith("_engine_running")?"engine_running":"rpm";}

 // Visual state only. The existing PendingAction remains the authority for real commands.
 String demoWaitingKey="";Runnable demoWaitEnd;long waitingSince,completionAt;int completionGroup=-1;
 static int commandGroup(String key){return ExtraVehicleActions.known(key)?-1:key.startsWith("guard_")?1:0;}
 static String waitingLabel(String key){switch(key){case "guard_on":return "Закрытие…";case "guard_off":return "Открытие…";case "autolaunch_on":return "Автозапуск…";default:return "Отмена автозапуска…";}}
 String waitingKey(){return pendingAction!=null?pendingAction.key:demoWaitingKey;}
 void startWaitingVisual(){waitingSince=SystemClock.uptimeMillis();completionAt=0;completionGroup=-1;}
 void finishWaitingVisual(String key){if(attached&&active&&a.resumed&&"cloud".equals(a.page)){completionGroup=commandGroup(key);completionAt=SystemClock.uptimeMillis();}}
 void resetWaitingVisual(){if(demoWaitEnd!=null)ui.removeCallbacks(demoWaitEnd);demoWaitEnd=null;demoWaitingKey="";completionAt=0;completionGroup=-1;waitingSince=0;}
 void simulateWaiting(String key,String label,int group,int expected){
  if(!a.demo()||!a.resumed||a.gate.locked||dynamicCommand(group)!=expected||!usableCommand(expected))return;
  startWaitingVisual();demoWaitingKey=key;render();
  demoWaitEnd=()->{if(!key.equals(demoWaitingKey))return;demoWaitEnd=null;demoWaitingKey="";if(!a.demo()||!a.resumed||a.gate.locked||!attached||!"cloud".equals(a.page)){queue();return;}boolean simulated=DemoSession.online(key);DemoSession.load(this);finishWaitingVisual(key);render();a.banner(simulated?"Демо · выполнено":"Демо · действие не моделируется",label,simulated);};
  ui.postDelayed(demoWaitEnd,1400);
 }
 final Runnable actionTimeout=this::onActionTimeout;
 void onActionTimeout(){expireAction(SystemClock.elapsedRealtime());}
 void expireAction(long now){if(pendingAction==null)return;long remaining=pendingAction.deadline-now;if(remaining>0){ui.removeCallbacks(actionTimeout);ui.postDelayed(actionTimeout,remaining);return;}if(rakCommand!=null)rakCommand.close();PendingAction expired=pendingAction;
  // Only presentation after the original timeout: never complete a command early,
  // infer a remote session, or change the allowed actions.
  boolean runningReadout=!a.demo()&&!OnlineSettings.direct(p)&&!blocked&&ready&&expired.haCommand&&expired.accepted
      &&"autolaunch_on".equals(expired.key)&&expired.session==gen&&selected.equals(expired.device)
      &&expired.sameHaBinding!=null&&expired.sameHaBinding.getAsBoolean()&&haObserveAllowed(expired)
      &&RakApiVehicle.observedRunningAfter(rakAutostartFields,expired.sentWall,System.currentTimeMillis());
  boolean pandoraReadout=!a.demo()&&OnlineSettings.direct(p)&&"pandora".equals(OnlineSettings.source(p))&&!blocked&&ready
      &&"autolaunch_on".equals(expired.key)&&expired.session==gen&&selected.equals(expired.device)
      &&external!=null&&external.current()&&external.latest!=null&&expired.device.equals(external.latest.id)
      &&DirectCloudModel.observedPandoraRunningAfter(external.latest,"pandora",expired.pandoraDispatch,System.currentTimeMillis());
  String detail=expired.pandoraNeutralReported&&external!=null&&external.current()&&expired.session==gen&&selected.equals(expired.device)?PandoraNeutralNotice.WAIT_DETAIL:"Проверьте автомобиль перед повторной командой.";
  clearAction();if(active&&a.resumed&&!a.gate.locked){if(runningReadout||pandoraReadout)a.banner("Двигатель работает","По показаниям "+(runningReadout?"HA":"Pandora")+" · сеанс автозапуска не подтверждён.",true);else a.banner("Выполнение не подтверждено",detail,false);}
 }
 boolean starlineDirect(){return !a.demo()&&"starline".equals(OnlineSettings.source(p));}
 String engineEvidence(){if(!a.demo()&&!OnlineSettings.direct(p))return haEngineField();if(independentTecel())return tecelEngineField(false);return OnlineSettings.external(p)&&states.containsKey(tecelId("binary_sensor",selected,"remote_start"))?"remote_start":OnlineSettings.external(p)&&fieldFresh("engine_running")?"engine_running":"rpm";}
 String haEngineField(){
  JSONObject rpm=states.get(RakApiVehicle.id("rpm")),engine=states.get(RakApiVehicle.id("engine_running"));
  boolean remote=states.containsKey(RakApiVehicle.id("remote_start"));
  return VehicleSafety.haEngineField(remote,haEvidenceTime(rpm),haEvidenceTime(engine),engine==null?"":engine.optString("state"));
 }
 String haEvidenceTime(JSONObject value){return value==null?"":value.isNull("vehicle_measured_at")?value.optString("last_updated"):value.optString("vehicle_measured_at");}
 String tecelEngineField(boolean display){
  String rpm=OnlineSettings.direct(p)?tecelId("sensor",selected,"rpm"):RakApiVehicle.id("rpm"),engine=OnlineSettings.direct(p)?tecelId("binary_sensor",selected,"engine_running"):RakApiVehicle.id("engine_running");
  JSONObject r=display?displayState(rpm):states.get(rpm),e=display?displayState(engine):states.get(engine);
  boolean direct=OnlineSettings.direct(p);
  return VehicleSafety.engineField(direct?(r==null?"":r.optString("last_updated")):haEvidenceTime(r),direct?(e==null?"":e.optString("last_updated")):haEvidenceTime(e),e==null?"":e.optString("state"));
 }
 String tecelEngineValue(){String field=tecelEngineField(false);return VehicleSafety.commandValue(field,stateOf("rpm".equals(field)?"sensor":"binary_sensor",field));}
 String confirmationEntity(String key){if(ExtraVehicleActions.known(key))return "";String sensor=key.startsWith("guard_")?"guard":engineEvidence(),domain="rpm".equals(sensor)?"sensor":"binary_sensor";String found=null;for(JSONObject e:entities.values()){if(!belongs(e))continue;String id=e.optString("entity_id"),uid=e.optString("unique_id");if(id.startsWith(domain+".")&&(uid.endsWith("_"+sensor)||id.endsWith("_"+sensor))){if(found!=null)return "";found=id;}}return found==null?"":found;}
 void beginAction(String key){passiveHa.clear();startWaitingVisual();WidgetCommand.appCommand.set(true);String entity=confirmationEntity(key);JSONObject s=states.get(entity);pendingAction=new PendingAction(key,selected,entity,s==null?"":s.optString("last_changed",""),gen);
  if(rakCommand!=null){pendingAction.haCommand=true;pendingAction.deadline=rakCommand.expires;rakCommand.attempt=pendingAction;}
  ui.removeCallbacks(actionTimeout);ui.postDelayed(actionTimeout,Math.max(1,pendingAction.deadline-SystemClock.elapsedRealtime()));}
 void clearAction(){PendingAction old=pendingAction;pendingAction=null;if(old!=null){finishWaitingVisual(old.key);if(rakCommand==null)WidgetCommand.appCommand.set(false);stopBurst();}if(old!=null&&old.session==gen&&old.request>=0&&"command".equals(requests.get(old.request)))requests.remove(old.request);ui.removeCallbacks(actionTimeout);queue();}
 void endAction(boolean success,String title,String detail){if(pendingAction==null)return;long remaining=pendingAction.deadline-SystemClock.elapsedRealtime();clearAction();if(success&&independentTecel()&&rakLive!=null&&remaining>0)rakLive.fastReadFor(remaining);if(active&&a.resumed&&!a.gate.locked)a.banner(title,detail,success);}
 void checkAction(){PendingAction action=pendingAction;if(action!=null&&SystemClock.elapsedRealtime()>=action.deadline){actionTimeout.run();return;}if(action==null||ExtraVehicleActions.known(action.key)||action.session!=gen||!action.device.equals(selected)||!ready||!action.directManualSession&&!action.rakManualSession&&!"on".equals(stateOf("binary_sensor","connection")))return;
  if(OnlineSettings.direct(p)&&tecel!=null&&tecel.post!=null&&tecel.post.id==action.request){
   if(action.accepted&&tecel.postConfirmed(action.request))endAction(true,"Состояние изменилось",RakCommandObservation.label(action.key)+" · по показаниям Tecel");
   return; // A cache ACK or old/missing target field cannot confirm physical execution.
  }
  if(action.directManualSession&&action.key.startsWith("autolaunch_")){
   AutostartState.TecelObservation observation=tecelAutostart.get(action.device);
   if(observation!=null){
    AutostartState.Phase target="autolaunch_on".equals(action.key)?AutostartState.Phase.ON:AutostartState.Phase.OFF;
    if(action.accepted&&sourceReady()&&(tecel==null||!tecel.cacheReads.blocksProof(selected,"remote_start",action.started,action.sentWall))&&observation.confirms(target,action.started,SystemClock.elapsedRealtime()))
     endAction(true,"Состояние изменилось",(target==AutostartState.Phase.ON?"Автозапуск активен":"Автозапуск выключен")+" · по показаниям Tecel");
    return; // once Tecel reports a session, engine evidence alone cannot confirm it
   }
  }
  String entity=(!OnlineSettings.direct(p)||independentTecel())&&action.key.startsWith("autolaunch_")?confirmationEntity(action.key):action.entity;
  String evidence=haEvidenceKey(action.key,entity);
  if(OnlineSettings.direct(p)&&!fieldFresh(evidence))return;
  if(OnlineSettings.direct(p)&&tecel!=null&&tecel.cacheReads.blocksProof(selected,evidence,action.started,action.sentWall))return;
  if(starlineDirect()||OnlineSettings.direct(p)&&"pandora".equals(OnlineSettings.source(p))){
   if(starlineDirect()&&action.key.startsWith("autolaunch_")&&!"remote_start".equals(evidence))return;
   if(external==null||external.latest==null||!action.device.equals(external.latest.id)
      ||!DirectCloudModel.externalCommandProof(external.latest,OnlineSettings.source(p),evidence,
        action.externalBefore,action.sentWall,System.currentTimeMillis()))return;
  }
  JSONObject state=states.get(entity);if(state==null)return;
  boolean rak=!a.demo()&&!OnlineSettings.direct(p);
  if(rak){
   if(!haObserved(action,evidence,state))return;
   endAction(true,"Состояние изменилось",RakCommandObservation.label(action.key,evidence)+" · по показаниям HA");return;
  }else if(action.directManualSession){if(!action.accepted||fieldAt(selected,evidence)<=action.started)return;}else if(action.manualGuard){if(!action.accepted||fieldAt(selected,"guard")<=action.started)return;}else{String changed=state.optString("last_changed","");if(action.baseline.isEmpty()||changed.isEmpty()||changed.compareTo(action.baseline)<=0)return;}
  String v=state.optString("state","");boolean target=false;String result="";
  switch(action.key){case "guard_on":target="on".equals(v);result="Команда закрытия выполнена";break;case "guard_off":target="off".equals(v);result="Команда открытия выполнена";break;case "autolaunch_on":case "autolaunch_off":
   if(OnlineSettings.external(p)&&action.entity.endsWith("_remote_start")){target=action.key.equals("autolaunch_on")?"on".equals(v):"off".equals(v);result=action.key.equals("autolaunch_on")?"Автозапуск активен":"Автозапуск не активен";break;}
   if((OnlineSettings.external(p)||independentTecel())&&entity.endsWith("_engine_running")){target=action.key.equals("autolaunch_on")?"on".equals(v):"off".equals(v);result=action.key.equals("autolaunch_on")?"Двигатель запущен":"Двигатель остановлен";break;}
   try{double rpm=Double.parseDouble(v);if(Double.isNaN(rpm)||Double.isInfinite(rpm)||rpm<0)return;target=action.key.equals("autolaunch_on")?rpm>0:rpm==0;result=action.key.equals("autolaunch_on")?"Двигатель запущен":"Двигатель остановлен";}catch(NumberFormatException ignored){return;}break;}
  if(target&&"zont".equals(OnlineSettings.source(p))&&(external==null||!DirectCloudModel.zontCommandObservation(external.latest,action.key,action.sentWall,System.currentTimeMillis())))return;
  if(target&&action.directManualSession){endAction(true,"Состояние изменилось",RakCommandObservation.label(action.key)+" · по показаниям Tecel");return;}
  if(target&&action.manualGuard){endAction(true,"Состояние охраны получено","on".equals(v)?"Tecel сообщает: под охраной":"Tecel сообщает: снят с охраны");return;}
  if(target)endAction(true,rak||OnlineSettings.external(p)?"Состояние изменилось":"Команда выполнена",rak?RakCommandObservation.label(action.key)+" · по показаниям HA":OnlineSettings.external(p)?result+" · по показаниям облака":result);
 }

 final Runnable retry=()->connect(), redraw=()->{queued=false;render();};
 final Runnable burstTick=new Runnable(){public void run(){if(!active||SystemClock.elapsedRealtime()>=burstUntil){burstUntil=0;queue();return;}if(ready)readStates();ui.postDelayed(this,POLL_MS);}};
 final HaVehicleRefresh.ManualFeedback haManualFeedback=new HaVehicleRefresh.ManualFeedback();
 final Runnable expireHaManualFeedback=()->queue();
 final Runnable manualTimeout=()->{
  long ticket=haManualTicket();
  HaVehicleRefresh.Outcome admitted=haManualFeedback.timeout(ticket,haVehicleScope());
  if(rakProviderManual&&admitted!=null&&ready){
   if(!RakApiVehicle.permitted(rakCaps,"vehicle.read")||!RakApiVehicle.available(rakCaps,"vehicle_data_available"))
    rakProviderRefreshFinished(ticket,HaVehicleRefresh.Outcome.NO_READ);
   else if(!RakApiVehicle.available(rakCaps,"vehicle_refresh_available"))
    rakProviderRefreshFinished(ticket,HaVehicleRefresh.Outcome.UNAVAILABLE);
   else rakProviderRefreshFinished(ticket,admitted);
  }else finishManual(false,rakProviderManual&&ready?"Новых данных пока нет":"Не удалось обновить данные · проверьте соединение");
 };
 void startBurst(){if(a.demo()||!active)return;burstUntil=SystemClock.elapsedRealtime()+BURST_MS;ui.removeCallbacks(burstTick);if(rakLive!=null&&!OnlineSettings.direct(p))rakLive.fastReadFor(pendingAction==null?ACTION_WAIT_MS:Math.max(0,pendingAction.deadline-SystemClock.elapsedRealtime()));else ui.post(burstTick);queue();}
 void stopBurst(){burstUntil=0;ui.removeCallbacks(burstTick);if(rakLive!=null)rakLive.stopFastRead();}
 void finishManual(boolean ok,String error){if(!manualRefresh)return;manualRefresh=false;haVehicleLink.finishManual();manualRead.complete(ok);if(rakProviderManual&&rakLive!=null)rakLive.cancelProviderRefresh();rakProviderManual=false;haManualFeedback.end();if(OnlineSettings.direct(p))refreshRequest=-1;ui.removeCallbacks(manualTimeout);if(a.dashboardPanes!=null)a.dashboardPanes.refreshing(false);java.util.function.BiConsumer<Boolean,String> result=settingsReadResult;settingsReadResult=null;
  if(result!=null)result.accept(ok,error==null?(ok?a.vehicleConnectionSummary():"Проверка прервана"):error);
  else if(attached&&!ok&&error!=null)a.notice(error);queue();}
 void checkConnection(java.util.function.BiConsumer<Boolean,String> result){
  if(!a.resumed||a.gate.locked||VehicleProfiles.drafting(p)||!a.haConfigured()||!"online_settings".equals(a.page)){result.accept(false,"Сначала настройте подключение");return;}
  if(manualRefresh){result.accept(false,"Обновление уже выполняется");return;}
  if(!active)resume();
  if(!active){result.accept(false,"Подключение недоступно");return;}
  settingsReadResult=result;manualUpdate();
 }
 boolean canRepeatHaRefresh(){return manualRefresh&&settingsReadResult==null&&rakProviderManual&&rakLive!=null&&rakLive.current()&&!haVehicleScope().isEmpty()&&haManualFeedbackEligible()&&RakApiVehicle.available(rakCaps,"tecel_session_independent")&&RakApiVehicle.available(rakCaps,"vehicle_refresh_resets_idle");}
 void manualUpdate(){if(a.demo()){DemoSession.load(this);queue();return;}if((!attached&&settingsReadResult==null)||!active)return;if(manualRefresh){if(!canRepeatHaRefresh())return;checkRoute();if(!canRepeatHaRefresh())return;long ticket=haManualFeedback.begin(haVehicleScope());if(ticket<=0)return;ui.removeCallbacks(expireHaManualFeedback);ui.removeCallbacks(manualTimeout);ui.postDelayed(manualTimeout,MANUAL_TIMEOUT_MS);rakLive.requestProviderRefresh(ticket);queue();return;}checkRoute();clearHaManualFeedback();manualRefresh=true;manualRead.request();
  if(!OnlineSettings.direct(p)&&settingsReadResult==null)haVehicleLink.beginManual(haVehicleScope(),SystemClock.elapsedRealtime());
  if(!OnlineSettings.external(p))startManualFeedback();
  if(OnlineSettings.external(p)){if(blocked){finishManual(false,message);return;}if(external!=null){if(external.current())external.manualRefresh();else finishManual(false,"Подключение изменилось");}else connect();return;}if(OnlineSettings.direct(p)){if(ready){readStates();return;}String restriction=TecelClient.restriction(a);if(!restriction.isEmpty()){finishManual(false,restriction);return;}if(blocked&&tecelRateLimited){blocked=false;tecelRateLimited=false;}if(blocked){finishManual(false,message);return;}if(tecel==null){ui.removeCallbacks(retry);attempt=0;connect();}return;}
  long ticket=settingsReadResult==null?haManualFeedback.begin(haVehicleScope()):0;
  rakProviderManual=ticket>0;
  if(rakLive!=null){if(rakProviderManual)rakLive.requestProviderRefresh(ticket);else rakLive.refresh();return;}
  if(!RakApiProfiles.configured(p)){finishManual(false,"Сначала подключите RAK HA по QR");return;}blocked=false;ui.removeCallbacks(retry);attempt=0;connect();}
 long haManualTicket(){return haManualFeedback.ticket(haVehicleScope());}
 void clearHaManualFeedback(){haManualFeedback.clear();ui.removeCallbacks(expireHaManualFeedback);}
 boolean haManualFeedbackEligible(){return ready&&active&&attached&&a.resumed&&a.gate!=null&&!a.gate.locked
         &&"cloud".equals(a.page)&&!a.demo()&&!OnlineSettings.direct(p)
         &&RakApiVehicle.permitted(rakCaps,"vehicle.read")&&RakApiVehicle.available(rakCaps,"vehicle_data_available")
         &&RakApiVehicle.available(rakCaps,"vehicle_refresh_available");}
 void rakProviderRefreshAdmitted(long ticket,HaVehicleRefresh.Status status){
  if(rakProviderManual)haManualFeedback.admitted(ticket,haVehicleScope(),status);
 }
 void rakProviderRefreshFinished(long ticket,HaVehicleRefresh.Outcome outcome){
  String scope=haVehicleScope();
  if(outcome==HaVehicleRefresh.Outcome.OBSERVED&&haManualFeedback.observed(ticket,scope))queue();
  if(!rakProviderManual||!haManualFeedback.waiting(ticket,scope))return;
  if(outcome==HaVehicleRefresh.Outcome.NO_READ){finishManual(false,outcome.message());return;}
  if(outcome.inline()){
   if(haManualFeedbackEligible()&&haManualFeedback.show(ticket,scope,outcome,SystemClock.elapsedRealtime())){
    ui.removeCallbacks(expireHaManualFeedback);ui.postDelayed(expireHaManualFeedback,HaVehicleRefresh.ManualFeedback.SHOW_MS);
   }
   finishManual(true,null);return;
  }
  finishManual(true,null);if(outcome.message()!=null&&attached)a.notice(outcome.message());
 }
 void deferExternalManual(long delay,boolean limited){
  if(!manualRefresh||!manualRead.defer(delay,limited))return;
  ui.removeCallbacks(manualTimeout);if(a.dashboardPanes!=null)a.dashboardPanes.refreshing(false);queue();
 }
 void startManualFeedback(){
  if(!manualRefresh||!manualRead.begin())return;
  if(a.dashboardPanes!=null)a.dashboardPanes.refreshing(true);
  ui.removeCallbacks(manualTimeout);ui.postDelayed(manualTimeout,MANUAL_TIMEOUT_MS);queue();
 }
 void externalAccessDenied(String reason){
  blocked=true;ready=false;last=0;states.clear();entities.clear();devices.clear();rakAutostartFields=new JSONObject();
  String key=snapshot.key(this);if(!key.isEmpty())snapshot.prefs(this).edit().remove(key).apply();
  snapshot.scope="";snapshot.values.clear();snapshot.entities.clear();snapshot.time=0;
  ProfileWidgetRead.clear(a,VehicleProfiles.active(p));VehicleWidgets.clear(a);
  message=reason;clearAction();finishManual(false,reason);queue();
 }
 void rakOptionalInterrupted(){if(ready&&!OnlineSettings.direct(p)){rakOptionalRecovering=true;queue();}}
 void readStates(){if(!active||!ready||refreshRequest>=0)return;if(OnlineSettings.external(p)){if(manualRefresh&&external!=null)external.refresh();return;}if(OnlineSettings.direct(p)){if(manualRefresh&&tecel!=null)try{if(!tecel.watchConfirmed)return;if(tecel.refreshSnapshot(selected))refreshRequest=0;else finishManual(false,"Чтение недоступно · подписка остаётся активной");}catch(Exception e){finishManual(false,"Не удалось обновить Tecel");}return;}
  if(rakLive!=null)rakLive.refresh();}


 final Runnable networkWatch=new Runnable(){public void run(){if(!active)return;checkRoute();ensureForegroundConnection();if(ready){String next=(OnlineSettings.direct(p)?tecelFreshnessSignature():"ha")+":"+haRecentSession()+":"+directRecentSession()+":"+manualClosedAction(0)+":"+manualClosedAction(1)+":"+manualClosedAction(2)+":"+manualClosedAction(3);JSONObject speed=slotEntity("speed");if(speed!=null)next+=":"+displayStale(speed.optString("entity_id"));if(!a.demo()&&!OnlineSettings.direct(p)){long wall=System.currentTimeMillis();if(rakAutostartFields.has("rpm"))next+=":rpm:"+currentHaRpm(wall);next+=":vehicle:"+haVehicleView(wall,SystemClock.elapsedRealtime()).phase;}if(!next.equals(freshnessSignature)){freshnessSignature=next;queue();}}ui.postDelayed(this,3000);}};
 static final String[] KEYS={"guard_on","guard_off","autolaunch_on","autolaunch_off"}, LABELS={"Закрыть","Открыть","Автозапуск","Отменить запуск"};
 boolean retired;
 boolean canDetachHaCommand(){return pendingAction!=null&&pendingAction.haCommand;}
 void retireVehicle(){passiveHa.clear();retired=true;settingsReadResult=null;if(canDetachHaCommand()){if(rakCommand!=null){rakCommand.close();rakCommand=null;}clearAction();}}
 CloudScreen(MainActivity activity){a=activity;p=a.prefs;selected=p.getString("cloud_device","");}
 android.widget.ProgressBar connectionProgress;
 Button connectionHelp;
 int statusPaletteTone,statusDotColor;
 void show(){
  if(a.demo())DemoSession.load(this);
  if(!a.haConfigured()){a.settings();return;}if(a.gate!=null&&a.gate.locked)return;
  a.base("cloud","Автомобиль","");attached=true;all=true;
  name=a.screenTitle;status=a.screenSubtitle;statusPaletteTone=0;statusDotColor=0;status.setPadding(a.dp(8),a.dp(4),a.dp(8),a.dp(4));status.setCompoundDrawablePadding(a.dp(6));if(!a.demo()&&!VehicleProfiles.drafting(p)){name.setFocusable(true);name.setOnClickListener(v->VehicleProfiles.choose(a));name.setCompoundDrawablesWithIntrinsicBounds(0,0,R.drawable.ic_chevron_down,0);}
  vehicleLinkStatus=a.text("",12,MainActivity.MUTED);vehicleLinkStatus.setVisibility(View.GONE);
  vehicleLinkStatus.setPadding(a.dp(8),a.dp(3),a.dp(8),a.dp(3));
  if(status.getParent() instanceof LinearLayout)((LinearLayout)status.getParent()).addView(vehicleLinkStatus);
  boolean wide=a.wide();FoldPanes panes=a.createDashboardPanes();panes.onRefresh=()->manualUpdate();panes.repeatRefresh=this::canRepeatHaRefresh;LinearLayout left=panes.controls,right=panes.sensors;if(a.demo())a.demoCard(left);if(VehicleProfiles.drafting(p)){draftFinish=a.button("Завершить подключение",true);draftFinish.setEnabled(false);left.addView(draftFinish);draftFinish.setOnClickListener(v->{if(ready&&!selected.isEmpty()&&devices.containsKey(selected))VehicleProfiles.finishDraft(a);});Button cancel=a.button("Отменить добавление",false);left.addView(cancel);cancel.setOnClickListener(v->a.handleInternalBack());}else draftFinish=null;
  connectionProgress=new android.widget.ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);connectionProgress.setIndeterminate(true);connectionProgress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(MainActivity.ACCENT));connectionProgress.setVisibility(View.GONE);left.addView(connectionProgress,new LinearLayout.LayoutParams(-1,a.dp(4)));
  connectionHelp=a.button("Восстановить связь",false);connectionHelp.setVisibility(View.GONE);
  LinearLayout.LayoutParams helpParams=new LinearLayout.LayoutParams(-1,-2);helpParams.bottomMargin=a.dp(DesignTokens.GAP);
  left.addView(connectionHelp,helpParams);connectionHelp.setOnClickListener(v->showConnectionRecovery());
  compactPrimaryActions=a.vertical();compactPrimaryActions.setVisibility(View.GONE);
  // Keep actual connection recovery above controls. The demo remains identified in the fixed header.
  left.addView(compactPrimaryActions,a.demo()?0:left.getChildCount(),new LinearLayout.LayoutParams(-1,-2));
  hero=new SwipeCard(a,delta->{metricsPage=!metricsPage;updateHeroDots();});hero.setBackground(a.panel(MainActivity.PANEL,DesignTokens.HERO));hero.setPadding(a.dp(8),a.dp(8),a.dp(8),a.dp(8));left.addView(hero,new LinearLayout.LayoutParams(-1,-2));
  heroCar=a.vertical();hero.addView(heroCar);autostartHero=a.vertical();heroCar.addView(autostartHero);
  diagram=new VehicleDiagram(a);diagram.reserveMetricSpace=true;carMetricHold=new MetricHold((v,x,y)->{VehicleDiagram d=(VehicleDiagram)v;int hit=d.metricAt(x,y);return hit>=0?hit:HistoryScreen.allowed(this)&&d.bodyAt(x,y)?4:-1;},i->{if(i<4)pickSlot(true,i);},i->openSlotHistory(true,i));diagram.setOnTouchListener(carMetricHold);diagram.setOnLongClickListener(v->{pickCarSlot();return true;});autostartHero.addView(diagram,new LinearLayout.LayoutParams(-1,a.dp(180)));
  left.addOnLayoutChangeListener((view,ll,tt,rr,bb,ol,ot,orr,ob)->{if(rr-ll!=orr-ol)queue();view.post(()->reflowAutostart(panes));});
  panes.addOnLayoutChangeListener((view,ll,tt,rr,bb,ol,ot,orr,ob)->{if(rr-ll!=orr-ol||bb-tt!=ob-ot)view.post(()->reflowAutostart(panes));});
  autostartReadout=a.vertical();autostartLayout=null;
  ignitionStatus=a.text("",14,MainActivity.MUTED);engineStatus=a.text("",14,MainActivity.MUTED);remoteStatus=a.text("",14,MainActivity.MUTED);
  for(TextView view:new TextView[]{ignitionStatus,engineStatus,remoteStatus}){view.setPadding(0,a.dp(3),0,a.dp(3));autostartReadout.addView(view);}
  doorSummary=a.text("",13,MainActivity.MUTED);doorSummary.setGravity(Gravity.CENTER);heroCar.addView(doorSummary);
  heroMetrics=a.vertical();hero.addView(heroMetrics);heroLayoutKey="";heroCards.clear();heroIcons.clear();heroValues.clear();heroLabels.clear();heroAge=null;heroMetricHold=new MetricHold((v,x,y)->x>=0&&y>=0&&x<v.getWidth()&&y<v.getHeight()?(Integer)v.getTag():-1,i->pickSlot(false,i),i->openSlotHistory(false,i));
  heroDots=a.text("",12,MainActivity.ACCENT);heroDots.setGravity(Gravity.CENTER);heroDots.setPadding(0,a.dp(8),0,a.dp(8));heroDots.setMinHeight(a.dp(DesignTokens.TOUCH));left.addView(heroDots);heroDots.setOnClickListener(v->{if(hero!=null)hero.advance(1);});switchHero();

  actionSignature="";animatedEngine=-2;animatedGuard=-2;actions=a.vertical();left.addView(actions);
  autostartShelf=a.vertical();autostartShelf.setVisibility(View.GONE);left.addView(autostartShelf,new LinearLayout.LayoutParams(-1,-2));
  boolean expanded=p.getBoolean("parameters_expanded",wide);Button expand=DashboardButtons.disclosure(a,expanded);LinearLayout.LayoutParams expandParams=new LinearLayout.LayoutParams(-1,-2);expandParams.setMargins(a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.GAP),a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.CARD_MARGIN));right.addView(expand,expandParams);serviceBanner=new ServiceBanner(this);ui.removeCallbacks(serviceTick);ui.post(serviceTick);data=a.vertical();dashboardLayout="";dashboardRows.clear();right.addView(data);right.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(attached&&v==panes.sensors&&r-l!=or-ol)queue();});
  data.setVisibility(expanded?View.VISIBLE:View.GONE);expand.setOnClickListener(v->{boolean open=data.getVisibility()!=View.VISIBLE;data.setVisibility(open?View.VISIBLE:View.GONE);DashboardButtons.setExpanded(a,expand,open);p.edit().putBoolean("parameters_expanded",open).apply();render();if(open)MotionUi.reveal(data,a.dp(8));else MotionUi.reset(data);MotionUi.state(expand);});panes.post(()->panes.arrange());startStartup();render();if(!active&&a.resumed)resume();else if(active&&rakLive==null&&!blocked)connect();
 }
 void updateSensorTabs(){
  if(primaryTab==null||allTab==null)return;TextView[] tabs={primaryTab,allTab};for(int i=0;i<tabs.length;i++){TextView tab=tabs[i];boolean chosen=all==(i==1);tab.setSelected(chosen);tab.setTextColor(chosen?MainActivity.onAccent(MainActivity.ACCENT):MainActivity.MUTED);tab.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(a.ripple()),a.panel(chosen?MainActivity.ACCENT:MainActivity.PANEL,12),null));tab.setContentDescription(tab.getText()+(chosen?", выбрано":""));}
 }
 void switchHero(){if(hero!=null)hero.setPage(metricsPage?1:0);updateHeroDots();}
 void updateHeroDots(){if(heroDots==null)return;heroDots.setText(metricsPage?"•  ━  Датчики":"━  •  Автомобиль");heroDots.setContentDescription((metricsPage?"Датчики":"Автомобиль")+" · следующая карточка, свайп в любую сторону");}
 void detach(){resetWaitingVisual();clearHaManualFeedback();pairing.cancel();scenarios.close();closeHistory();closeService();cancelMetricHolds();heroLayoutKey="";heroCards.clear();heroIcons.clear();heroValues.clear();heroLabels.clear();heroAge=null;stopStartup();displayedMetrics.clear();if(hero!=null)hero.cancelMotion();if(data!=null)MotionUi.reset(data);finishManual(false,null);attached=false;ui.removeCallbacks(redraw);ui.removeCallbacks(autostartTick);autostartHero=null;autostartReadout=null;autostartShelf=null;autostartLayout=null;ignitionStatus=null;engineStatus=null;remoteStatus=null;vehicleLinkStatus=null;queued=false;data=null;actions=null;compactPrimaryActions=null;primaryActionRow=null;vehicleStatus=null;diagram=null;doorSummary=null;heroCar=null;heroMetrics=null;hero=null;heroDots=null;primaryTab=null;allTab=null;actionSignature="";}
 void resume(){
  if(!LegalScreen.accepted(p))return;
  if(attached){ui.removeCallbacks(serviceTick);ui.post(serviceTick);}
  if(a.demo()){active=true;DemoSession.load(this);queue();return;}
  long now=SystemClock.elapsedRealtime();boolean reload=(interruptedStartup||pausedAt>=0&&now-pausedAt>=RESUME_COVER_IDLE_MS)&&!hasDisplayCache();pausedAt=-1;interruptedStartup=false;if(reload)showStartup();
  boolean wasActive=active;active=true;if(wasActive)checkRoute();else routeKey=networkKey();
  startRouteMonitor();ui.removeCallbacks(networkWatch);ui.post(networkWatch);
  if(blocked)return;
  // A package update or foreground transition can leave an old session object
  // alive after its first read/socket was interrupted. Refresh it, or rebuild
  // the transport if it is no longer usable. Never replay a vehicle command.
  if(rakLive!=null){
   if(!rakLive.current()||!rakLive.running()){disconnect("Переподключение после возврата");if(!blocked)connect();}
   else rakLive.refresh();
   return;
  }
  if(tecel!=null){
   if(!ready||directStartupPending())return;
   tecel.refreshSnapshot(selected);
   return;
  }
  if(external!=null){
   if(!external.current()){disconnect("Переподключение облака");if(!blocked)connect();}
   else external.refresh();
   return;
  }
  connect();
 }
 void pause(){resetWaitingVisual();preserveHaObservation();hideConnectionRecovery();pairing.cancel();scenarios.close();closeHistory();ui.removeCallbacks(serviceTick);if(serviceScreen!=null){serviceScreen.close();serviceScreen=null;}if(serviceBanner!=null)serviceBanner.hide();cancelMetricHolds();if(pausedAt<0)pausedAt=SystemClock.elapsedRealtime();if(startup!=null&&!startup.disposed&&!startup.closing)interruptedStartup=true;stopStartup();if(hero!=null)hero.cancelMotion();if(data!=null)MotionUi.reset(data);active=false;stopRouteMonitor();clearAction();stopBurst();finishManual(false,null);haVehicleLink.clear();ui.removeCallbacks(networkWatch);ui.removeCallbacks(retry);disconnect("Соединение приостановлено");}
 Network activeNetwork(){try{ConnectivityManager manager=(ConnectivityManager)a.getSystemService(Context.CONNECTIVITY_SERVICE);return manager.getActiveNetwork();}catch(Exception e){return null;}}
 final Runnable routeChanged=this::onRouteChanged;
 void onRouteChanged(){if(active&&a.resumed)checkRoute();}
 void scheduleRouteCheck(){if(!active)return;ui.removeCallbacks(routeChanged);ui.postDelayed(routeChanged,400);}
 void startRouteMonitor(){
  if(routeMonitorRegistered||a.demo()||OnlineSettings.direct(p))return;
  ConnectivityManager manager=(ConnectivityManager)a.getSystemService(Context.CONNECTIVITY_SERVICE);
  if(manager==null)return;
  ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
   @Override public void onAvailable(Network n){scheduleRouteCheck();}
   @Override public void onLost(Network n){scheduleRouteCheck();}
   @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities caps){scheduleRouteCheck();}
   @Override public void onLinkPropertiesChanged(Network n,android.net.LinkProperties links){scheduleRouteCheck();}
  };
  try{manager.registerDefaultNetworkCallback(callback,ui);routeCallback=callback;routeMonitorRegistered=true;}catch(RuntimeException ignored){}
 }
 void stopRouteMonitor(){
  ui.removeCallbacks(routeChanged);
  ConnectivityManager.NetworkCallback old=routeCallback;routeCallback=null;routeMonitorRegistered=false;
  if(old!=null)try{((ConnectivityManager)a.getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(old);}catch(RuntimeException ignored){}
 }
 String networkKey(){
  Network n=activeNetwork();String key=n==null?"none":n.toString();
  if(OnlineSettings.direct(p))return key+"|"+OnlineSettings.source(p);
  // Compare only in memory. Never request Wi-Fi identity, location or log network addresses.
  if(n!=null)try{
   ConnectivityManager cm=(ConnectivityManager)a.getSystemService(Context.CONNECTIVITY_SERVICE);
   NetworkCapabilities caps=cm.getNetworkCapabilities(n);
   if(caps!=null)key+="|"+caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)+"|"+caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)+"|"+caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)+"|"+caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
   android.net.LinkProperties lp=cm.getLinkProperties(n);
   if(lp!=null){
    java.util.ArrayList<String> links=new java.util.ArrayList<>();
    for(android.net.LinkAddress x:lp.getLinkAddresses())if(x.getAddress() instanceof java.net.Inet4Address)links.add(x.toString());
    for(android.net.RouteInfo x:lp.getRoutes())if(x.isDefaultRoute())links.add(x.toString());
    java.util.Collections.sort(links);key+="|"+links.toString();
   }
  }catch(RuntimeException ignored){}
  return key+"|rak-https|"+RakLanPermission.missing(a);
 }
 void checkRoute(){
  if(a.demo()||!active)return;
  String next=networkKey();if(next.equals(routeKey))return;
  routeKey=next;
  // Do not bypass security, authorization or server rate-limit failures on a network change.
  if(blocked)return;
  attempt=0;ui.removeCallbacks(retry);
  preserveHaObservation();finishManual(false,null);disconnect(activeNetwork()==null?"Нет сети · ожидание подключения":"Сеть изменилась · переподключение");
  if(activeNetwork()!=null)connect();
 }
 // Recover a skipped first connection even when the network route itself did not change.
 void ensureForegroundConnection(){
  if(!active||!a.resumed||a.demo()||blocked||a.gate==null||a.gate.locked||!LegalScreen.accepted(p)||!a.haConfigured()||pairing.busy.get()||rakLive!=null||tecel!=null||external!=null||ui.hasCallbacks(retry))return;
  if(activeNetwork()!=null)connect();
 }
 void close(){pause();}
 void disconnect(String m){clearHaManualFeedback();rakOptionalRecovering=false;rakAutostartFields=new JSONObject();haVehicleLink.detach();haStartHint.clear();rakNativeAutostart=null;haAutostartClock.clear();observedMinuteClock.clear();ui.removeCallbacks(autostartTick);clearInitialTecel();closeHistory();scenarios.close();if(a.vehicleMapDialog!=null)a.vehicleMapDialog.dismiss();clearAction();gen++;tecelAutostart.clear();refreshRequest=-1;if(rakLive!=null){rakLive.close();rakLive=null;}if(rakCommand!=null)rakCommand.close();rakCaps=new JSONObject();if(tecel!=null){tecel.close();tecel=null;}if(external!=null){external.close();external=null;}ready=false;requests.clear();message=m;queue();}
 EditText field(String label,String hint,String value,int type){a.root.addView(a.text(label,15,MainActivity.TEXT));if((type&InputType.TYPE_MASK_VARIATION)==InputType.TYPE_TEXT_VARIATION_PASSWORD){SecretField entry=SecretField.themed(a,hint,false);entry.input.setText(value);a.root.addView(entry);return entry.input;}EditText e=new EditText(a);e.setSingleLine(true);e.setInputType(type);e.setHint(hint);e.setText(value);a.styleField(e);a.root.addView(e);return e;}
 final RakPairingScreen pairing=new RakPairingScreen(this);
 final RakScenarioScreen scenarios=new RakScenarioScreen(this);
 void settings(){if(OnlineSettings.direct(p)){OnlineSettings.show(a);return;}pairing.showFor(VehicleProfiles.active(p));}
 void connect(){
  if(a.demo()||!LegalScreen.accepted(p)||!active||rakLive!=null||tecel!=null||external!=null||blocked||a.gate==null||a.gate.locked||pairing.busy.get())return;
  if(OnlineSettings.external(p)){connectExternal();return;}
  if(OnlineSettings.direct(p)){connectTecel();return;}
  if(!RakApiProfiles.configured(p)){message="Подключите RAK HA по QR";queue();return;}if(activeNetwork()==null){message="Нет сети · ожидание подключения";queue();return;}
  try{gen++;ready=false;message="Подключение RAK HA…";rakLive=new RakDashboard(this);rakLive.start();queue();}
  catch(Exception e){rakFailure("Проверьте настройки RAK HA",true,false);}
 }
 void rakSnapshot(JSONObject caps,JSONObject state,JSONObject location,boolean external,long received,boolean full){
  rakSnapshot(caps,state,location,Collections.emptyList(),external,received,full);
 }
 void rakSnapshot(JSONObject caps,JSONObject state,JSONObject location,java.util.List<RakSensorCatalog.Sensor> extras,boolean external,long received,boolean full){
  if(retired||!active||a.gate==null||a.gate.locked||OnlineSettings.direct(p))return;
  try{
   boolean permissionsChanged=!rakCaps.toString().equals(caps.toString());
   if(permissionsChanged){closeHistory();scenarios.close();}
   if(!RakApiVehicle.available(caps,"location_available")&&a.vehicleMapDialog!=null)a.vehicleMapDialog.dismiss();
   devices.clear();entities.clear();states.clear();rakCaps=caps;backupRoute=external;
   devices.put(selected,obj("id",selected,"name","Автомобиль"));
   boolean canRead=RakApiVehicle.available(caps,"vehicle_data_available");
   if(!canRead||!RakApiVehicle.permitted(caps,"vehicle.read")||!RakApiVehicle.available(caps,"vehicle_refresh_available"))haManualFeedback.hide();
   rakAutostartFields=canRead?state:new JSONObject();
   if(!canRead||!RakApiVehicle.permitted(caps,"vehicle.read")||independentTecel()
       &&!RakApiVehicle.scopedTecelTimer(rakAutostartFields,caps)
       &&RakApiVehicle.autostart(rakAutostartFields,caps,received).minutes==null)observedMinuteClock.clear();
   boolean startGranted=canRead&&RakApiVehicle.hasTecelStartUiPermission(caps);
   haStartHint.accept(received,startGranted,startGranted&&RakApiVehicle.tecelStartUiProjectionMissing(state,received),
       startGranted?RakApiVehicle.tecelStartUiProof(state,caps,received):0);
   NativeCachedAutostart start=NativeCachedAutostart.capture(AutostartState.START,
       haStartHint.originalObservation(received,startGranted),received,RakApiVehicle.nativeCachedAutostart(caps,"start"));
   NativeCachedAutostart previous=rakNativeAutostart;
   String humanGeneration=RakApiVehicle.manualTecelStartGeneration(caps);
   if(independentTecel())observeHaManualInterlocks(state,received);
   boolean humanOffered=!humanGeneration.isEmpty()&&manualInterlocks(true).nativeOfferAllowed(humanGeneration,state,received);
   int advertised=RakApiVehicle.tecelAdvertisedFixedAction(state,caps,received);
   if(humanOffered)
    rakNativeAutostart=NativeCachedAutostart.captureManualTecelStart(received,humanGeneration).continuing(previous,received);
   else if(advertised!=AutostartState.NONE)
    rakNativeAutostart=NativeCachedAutostart.captureRetainedStart(received,RakApiVehicle.retainedStartGeneration(caps,received))
        .continuing(previous,received);
   else if(start!=null)rakNativeAutostart=start.continuing(previous,received);
   else if(canRead&&state.length()==0&&previous!=null&&previous.action==AutostartState.STOP)
    rakNativeAutostart=previous.keepAcrossEmpty(received,RakApiVehicle.nativeCachedAutostart(caps,"stop"));
   else{
    NativeCachedAutostart stop=NativeCachedAutostart.capture(AutostartState.STOP,
        RakApiVehicle.tecelStopUiProof(rakAutostartFields,caps,received),received,RakApiVehicle.nativeCachedAutostart(caps,"stop"));
    rakNativeAutostart=stop==null?null:stop.continuing(previous,received);
   }
   if(canRead&&RakApiVehicle.permitted(caps,"vehicle.read")){HaVehicleLink.Snapshot presence=HaVehicleLinkSnapshot.read(caps,state,received);haVehicleLink.accept(haVehicleScope(),presence,SystemClock.elapsedRealtime());WidgetPresence.record(a,WidgetPresence.active(a,selected),presence);}
   else{haVehicleLink.clear();WidgetPresence.clear(a,WidgetPresence.active(a,selected));}
   if(canRead){
    for(String key:RakApiVehicle.presentationKeys(state))rakField(key,state.optJSONObject(key));
    if(state.has("remote_start_session"))rakField("remote_start",state.optJSONObject("remote_start_session"));
   }
   if(RakApiVehicle.available(caps,"location_available"))for(String key:RakApiVehicle.LOCATION)if(location.has(key))rakField(key,location.optJSONObject(key));
   if(RakApiVehicle.available(caps,"vehicle_data_available")&&RakSensorCatalog.enabled(caps))for(RakSensorCatalog.Sensor sensor:extras){
    entities.put(sensor.id,obj("entity_id",sensor.id,"unique_id",sensor.id,"device_id",selected,"platform","rak_v1","name",sensor.name,"catalog_kind",sensor.kind));
    states.put(sensor.id,sensor.presentation());
   }
   // These are view-model keys only; the server receives logical action names, never button/entity IDs.
   for(String key:KEYS)if(RakApiVehicle.permittedCommand(caps,RakApiVehicle.action(key))
       ||"autolaunch_on".equals(key)&&(advertised==AutostartState.START||humanOffered)){
    String id="button.rak_v1_"+key;entities.put(id,obj("entity_id",id,"unique_id",id,"device_id",selected,"platform","rak_v1"));states.put(id,obj("entity_id",id,"state","available"));
   }
   last=received;ready=true;rakOptionalRecovering=false;attempt=0;message="RAK HA · показания HA";syncDisplay();serviceOdometer();checkAction();checkRecoveredHa();
   if(permissionsChanged)publishWidget();
   if(!rakProviderManual&&(full||RakApiVehicle.available(caps,"vehicle_data_available")))finishManual(RakApiVehicle.available(caps,"vehicle_data_available")||settingsReadResult!=null,null);queue();
  }catch(Exception e){rakFailure("Некорректные данные RAK HA",true,false);}
 }
 void rakField(String key,JSONObject field)throws JSONException{
  String id=RakApiVehicle.id(key);
  entities.put(id,obj("entity_id",id,"unique_id",id,"device_id",selected,"platform","rak_v1"));
  try{states.put(id,RakApiVehicle.presentation(key,field));}catch(Exception invalid){states.remove(id);}
 }
 void rakFailure(String reason,boolean block,boolean revoked){
  blocked=block;
  if(block||revoked){passiveHa.clear();if(a.vehicleMapDialog!=null)a.vehicleMapDialog.dismiss();states.clear();entities.clear();devices.clear();last=0;snapshot.scope="";snapshot.values.clear();snapshot.entities.clear();DashboardSnapshot.clearSource(a,false);ProfileWidgetRead.clear(a,VehicleProfiles.active(p));VehicleWidgets.clear(a);}
  if(revoked)haVehicleLink.clear();
  failed(revoked?"Нет доступа к данным автомобиля":reason);finishManual(false,reason);
 }
 void rakCommandFinished(RakCommandJob job,String result){
  if(rakCommand!=job)return;rakCommand=null;
  PendingAction action=pendingAction;
  if(action==null||!active||!a.resumed||a.gate.locked||OnlineSettings.direct(p)||!job.access.current()||action.session!=gen||!action.key.equals(job.key)||!action.device.equals(selected)){
   clearAction();WidgetCommand.appCommand.set(false);queue();return;
  }
  if(SystemClock.elapsedRealtime()>=action.deadline){actionTimeout.run();return;}
  if(ExtraVehicleActions.known(job.key)){
   endAction(false,"sent".equals(job.status)?"Команда принята HA":job.mayHaveExecuted&&!"blocked".equals(job.status)?"Выполнение не подтверждено":"Команда не выполнена",result);
   if(rakLive!=null&&job.mayHaveExecuted&&!"blocked".equals(job.status))rakLive.fastReadFor(8000);queue();return;
  }
  // HA acceptance/unknown delivery is intermediate, not a user-facing outcome.
  if(job.mayHaveExecuted&&!"blocked".equals(job.status)){
   action.accepted=true;action.rakBaseline=job.baseline;action.sameHaBinding=job.access::current;action.rakStatus=job.status;action.sentWall=job.attemptedWall;
   // Keep both command buttons locked until a new observed target state or the deadline.
   checkAction();if(pendingAction!=null&&rakLive!=null)startBurst();
  }else{endAction(false,"Команда не выполнена",result);}
  queue();
 }

 void resetSource(){passiveHa.clear();finishManual(false,null);haVehicleLink.clear();disconnect("Подключение");tecelAuth.clear();tecelRaw.clear();tecelSeen.clear();tecelFields.clear();freshnessSignature="";states.clear();entities.clear();devices.clear();last=0;selected=p.getString("cloud_device","");blocked=false;tecelRateLimited=false;attempt=0;ui.removeCallbacks(retry);}
 String tecelId(String domain,String device,String key){return domain+"."+(OnlineSettings.external(p)?OnlineSettings.source(p):"tecel")+"_"+device+"_"+key;}
 void tecelEntity(String domain,String device,String key)throws JSONException{String id=tecelId(domain,device,key);entities.put(id,obj("entity_id",id,"unique_id",(OnlineSettings.external(p)?OnlineSettings.source(p):"tecel")+"_"+device+"_"+key,"device_id",device,"platform",OnlineSettings.external(p)?"rak_direct":"prizrak"));}
 String tecelTimestamp(){tecelClock=Math.max(System.currentTimeMillis(),tecelClock+1);java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date(tecelClock));}
 void tecelState(String domain,String device,String key,String value,String unit,String stamp)throws JSONException{String id=tecelId(domain,device,key);JSONObject old=states.get(id);String changed=old!=null&&value.equals(old.optString("state"))?old.optString("last_changed",stamp):stamp;JSONObject attrs=obj("unit_of_measurement",unit);states.put(id,obj("entity_id",id,"state",value,"attributes",attrs,"last_changed",changed,"last_updated",stamp));}
 void updateTecelExtras(String device,JSONObject full,JSONObject patch,Map<String,Long> fields,long now,String sourceStamp)throws Exception{
  TecelTelemetry.clearAbsentSim2(full);
  for(TecelTelemetry.Definition d:TecelTelemetry.DEFINITIONS){
   String id=d.id(device);
   if(d.sim2&&TecelModel.secondSimAbsent(full)){fields.remove(d.key);entities.remove(id);states.remove(id);continue;}
   boolean touched=TecelModel.touched(patch,d.path);
   if(touched)fields.put(d.key,now);
   if(!d.allowed(full)){entities.remove(id);states.remove(id);continue;}
   Long at=fields.get(d.key);
   if(at==null||!touched&&states.containsKey(id))continue;
   String value=d.value(full);
   if("unknown".equals(value)&&!entities.containsKey(id))continue;
   String observed=sourceStamp;
   RakSensorCatalog.Sensor sensor=new RakSensorCatalog.Sensor(id,d.name,d.kind,value,d.unit,"unknown".equals(value)?"unavailable":"unverified",observed);
   entities.put(id,obj("entity_id",id,"unique_id",id,"device_id",device,"platform","tecel_extra","name",d.name,"catalog_kind",d.kind,"catalog_key",d.key,"catalog_group",d.group));
   states.put(id,sensor.presentation());
  }
 }
 void connectExternal(){if(WidgetRead.running.get()||WidgetCommand.busy(a)){deferExternalManual(1000,false);ui.removeCallbacks(retry);ui.postDelayed(retry,1000);return;}if(!OnlineSettings.externalSaved(p)){message="Настройте подключение";finishManual(false,message);queue();return;}if(activeNetwork()==null){message="Нет сети";finishManual(false,message);queue();return;}
  String saved=p.getString("external_device",""),selection=p.getString("cloud_device","");
  String bound=ReadRecovery.savedDevice(saved,selection);
  if(bound.isEmpty()){blocked=true;message="Проверьте выбранный автомобиль в настройках подключения";finishManual(false,message);queue();return;}
  selected=bound;if(selection.isEmpty())p.edit().putString("cloud_device",bound).apply();
  try{gen++;ready=false;message="Подключение "+OnlineSettings.label(OnlineSettings.source(p))+"…";external=new ExternalCloudSession(this);external.refresh();queue();}catch(Exception e){blocked=true;message=SecureStorage.error(e);finishManual(false,message);queue();}}
 String externalStamp(DirectCloudModel.Vehicle v,String key){
  long at=DirectCloudModel.measuredAt(v,OnlineSettings.source(p),key,System.currentTimeMillis());
  return at>0?java.time.Instant.ofEpochMilli(at).toString():java.time.Instant.EPOCH.toString();
 }
 // The normalized provider vehicle carries per-field clocks and tombstones.
 // Re-rendering it must not turn carried telemetry into a new physical sample.
 void externalMetric(DirectCloudModel.Vehicle v,String key,String path,String domain,String value,String unit,
                     Map<String,Long> fields,long wall,long elapsed)throws Exception{
  String provider=OnlineSettings.source(p);
  boolean gps=ZontGps.field(key)&&("zont".equals(provider)||"pandora".equals(provider));
  boolean noObd="starline".equals(provider)&&v.state.optBoolean("starline_obd_unavailable")
      &&Arrays.asList("fuel_level","fuel_percent","odometer").contains(key);
  String sourceKey="starline".equals(provider)&&"fuel_percent".equals(path)?"fuel_percent":key;
  boolean present=WidgetViewStore.explicit(v,provider,sourceKey,path);
  if(!present&&!gps&&!noObd)return;
  String id=tecelId(domain,v.id,key);
  if(noObd){snapshot.load(this);snapshot.values.remove(id);snapshot.entities.remove(id);return;}
  if(!present){snapshot.load(this);snapshot.values.remove(id);snapshot.entities.remove(id);return;}
  tecelEntity(domain,v.id,key);
  boolean aggregate=RakApiVehicle.presentationOnly(key);
  long source=DirectCloudModel.measuredAt(v,provider,sourceKey,aggregate?0:wall);
  // No invented receipt date for an undated aggregate; leave it unavailable.
  if(aggregate&&(source<=0||source>wall)){source=0;value="unknown";}
  // Preserve existing direct action-admission transport clock; presence has its own source timestamps.
  fields.put(key,"connection".equals(key)?elapsed:aggregate&&source==0?0:TecelModel.elapsedObservation(source,wall,elapsed));
  tecelState(domain,v.id,key,value,unit,source>0?java.time.Instant.ofEpochMilli(source).toString():java.time.Instant.EPOCH.toString());
 }
 void externalSnapshot(DirectCloudModel.Vehicle v){try{
  if(retired||!selected.equals(v.id))return;
  WidgetPresence.record(a,WidgetPresence.active(a,selected),DirectCloudModel.presenceSnapshot(v,OnlineSettings.source(p),System.currentTimeMillis()));
  devices.clear();entities.clear();devices.put(v.id,obj("id",v.id,"name",v.name));
  HashMap<String,Long> fields=new HashMap<>();long elapsed=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis();
  tecelSeen.put(v.id,elapsed);tecelFields.put(v.id,fields);
  for(String[] m:TecelModel.SENSORS)
   externalMetric(v,m[0],m[1],"sensor",TecelModel.sensorValue(v.state,m[0],m[1]),
       starlineDirect()&&"fuel_level".equals(m[0])?"L":m[2],fields,wall,elapsed);
  for(String[] m:TecelModel.BINARY)if(!"engine_running".equals(m[0]))
   externalMetric(v,m[0],m[1],"binary_sensor",TecelModel.binary(m[0],TecelModel.value(v.state,m[1])),"",fields,wall,elapsed);
  for(String key:new String[]{"remote_start","engine_running"}){
   Object flag=v.state.opt(key);externalMetric(v,key,key,"binary_sensor",flag instanceof Boolean?((Boolean)flag?"on":"off"):"unknown","",fields,wall,elapsed);}
  // Aggregates are not individual doors or command proof. Read-only cards share provider field clocks.
  String provider=OnlineSettings.source(p);
  for(String key:RakApiVehicle.PRESENTATION_ONLY)if("zont".equals(provider)||"starline".equals(provider)&&"doors".equals(key)){
   Object flag=v.state.opt(key);externalMetric(v,key,key,"binary_sensor",flag instanceof Boolean?((Boolean)flag?"on":"off"):"unknown","",fields,wall,elapsed);
  }
  // StarLine has separate litres and percent. Pandora reports percent as fuel_level.
  if(v.state.has("fuel_percent")||starlineDirect()&&(DirectCloudModel.starlineFieldKnown(v,"fuel_percent")||v.state.optBoolean("starline_obd_unavailable"))){
   String key=starlineDirect()&&(v.state.has("fuel_level")||v.state.optBoolean("starline_obd_unavailable"))?"fuel_percent":"fuel_level";
   externalMetric(v,key,"fuel_percent","sensor",v.state.optString("fuel_percent"),"%",fields,wall,elapsed);
  }
  String stamp=tecelTimestamp();
  for(String key:v.commands){tecelEntity("button",v.id,key);tecelState("button",v.id,key,"unknown","",stamp);}
  states.keySet().retainAll(entities.keySet());ready=true;attempt=0;last=wall;message=OnlineSettings.label(OnlineSettings.source(p));
  syncDisplay();checkAction();finishManual(true,null);queue();
 }catch(Exception e){failed("Некорректные данные облака");}}
 void clearInitialTecel(){if(initialTecelDeadline!=null)ui.removeCallbacks(initialTecelDeadline);initialTecelDeadline=null;initialTecel=null;initialTecelDevice="";}
 boolean directStartupPending(){return initialTecel!=null&&active&&ready&&tecel!=null&&!blocked&&!initialTecelDevice.isEmpty()&&initialTecelDevice.equals(selected)&&initialTecel.pending(SystemClock.elapsedRealtime());}
 void initialTecelAcknowledged(int session){
  final LinkStatus.InitialObservation observation=initialTecel;final TecelClient client=tecel;final String device=initialTecelDevice;
  if(observation==null||client==null||session!=gen||observation!=client.initialObservation||device.isEmpty()||!device.equals(selected)||!active||!a.resumed||blocked||!LegalScreen.accepted(p)||a.gate==null||a.gate.locked)return;
  boolean observing=client.initialSnapshot(device,()->session==gen&&client==tecel&&device.equals(selected)&&active&&a.resumed
      &&!blocked&&LegalScreen.accepted(p)&&a.gate!=null&&!a.gate.locked
      &&pendingAction==null&&!WidgetCommand.appCommand.get()&&!WidgetCommand.busy(a));
  // A swipe which initiated/joined this new Watch gets its push or the same bounded fallback.
  // A later explicit swipe on an established subscription still calls readStates normally.
  if(manualRefresh){if(!observing)readStates();else if(!observation.lacksDashboardState())finishManual(true,null);}
  queue();
  initialTecelDeadline=()->{if(session==gen&&observation==initialTecel&&client==tecel)queue();};
  ui.postDelayed(initialTecelDeadline,LinkStatus.InitialObservation.WINDOW_MS);
 }
 void connectTecel(){if(a.demo())return;
  String restriction=TecelClient.restriction(a);if(!restriction.isEmpty()){blocked=true;tecelRateLimited=TecelClient.rateLimited(a);message=restriction;ui.removeCallbacks(retry);finishManual(false,restriction);queue();return;}
  if(TecelClient.inUse()){ui.removeCallbacks(retry);ui.postDelayed(retry,1000);return;}
  if(!OnlineSettings.saved(p)){message="Настройте подключение Tecel";queue();return;}
  clearInitialTecel();
  final int session=++gen;ready=false;backupRoute=false;requests.clear();states.clear();entities.clear();devices.clear();tecelRaw.clear();tecelSeen.clear();tecelFields.clear();freshnessSignature="";last=0;message="Подключение к Tecel…";queue();
  final String profile=VehicleProfiles.token(p);
  tecel=new TecelClient(a,tecelAuth,new TecelClient.Listener(){
   boolean current(){return a.cloud==CloudScreen.this&&session==gen&&active&&VehicleProfiles.current(p,profile)&&"tecel".equals(OnlineSettings.source(p))&&tecel!=null;}
   public String selectedDevice(){return current()?selected:"";}
   public void devices(JSONArray list){if(!current())return;try{
    for(int i=0;i<list.length();i++){JSONObject d=list.optJSONObject(i);long n=d==null?-1:d.optLong("device_id",-1);if(n<=0)continue;String id=String.valueOf(n);devices.put(id,obj("id",id,"name",d.optString("name","Автомобиль")));for(String[] m:TecelModel.SENSORS)tecelEntity("sensor",id,m[0]);for(String[] m:TecelModel.BINARY)tecelEntity("binary_sensor",id,m[0]);for(String key:KEYS){tecelEntity("button",id,key);tecelState("button",id,key,"unknown","",tecelTimestamp());}}
    ArrayList<String> ids=cars();if(selected.isEmpty()&&ids.size()==1)selected=ids.get(0);p.edit().putString("cloud_device",selected).apply();initialTecelDevice=ids.contains(selected)?selected:"";if(!selected.isEmpty()){TecelStartAttempts.catalog(a,VehicleProfiles.active(p),selected,list);VehicleWidgets.refresh(a);}ready=true;attempt=0;message=ids.isEmpty()?"Tecel: автомобили не найдены":!selected.isEmpty()&&!ids.contains(selected)?"Выбранный автомобиль недоступен":"Tecel · ожидание данных";if(ids.isEmpty())finishManual(false,"Автомобили не найдены");queue();
   }catch(Exception e){failed("Некорректный список автомобилей Tecel");}}
   public void watchRequested(){if(current()){
    for(AutostartState.TecelObservation state:tecelAutostart.values())state.watchRenewed();
    for(TecelRetainedStart state:tecelRetainedStarts.values())state.endGroup();
    for(TecelManualStart state:manualStartInterlocks.values())state.newWatch();
   }}
   public void cacheRequested(String device){if(!current())return;
    AutostartState.TecelObservation phase=tecelAutostart.get(device);if(phase!=null)phase.watchRenewed();
    TecelRetainedStart retained=tecelRetainedStarts.get(retainedStartKey(device));if(retained!=null)retained.endGroup();
    if(device.equals(selected))manualInterlocks(false).newWatch();
   }
   public void cacheUnavailable(String device){if(current()&&manualRefresh&&device.equals(selected))finishManual(false,"Кэш недоступен · подписка остаётся активной");}
   public void subscriptionConfirmed(){if(current())initialTecelAcknowledged(session);}
   public void event(String device,JSONObject patch){if(!current()||!device.equals(selected)||!devices.containsKey(device))return;try{
    JSONObject full=tecelRaw.get(device);if(full==null){full=new JSONObject();tecelRaw.put(device,full);}
    long incoming=VehicleSafety.observedMillis(TecelModel.value(patch,"last_device_exchange_time"));
    long oldExchange=VehicleSafety.observedMillis(TecelModel.value(full,"last_device_exchange_time"));
    if(incoming<=0||tecel.watchReplayWindow(device,SystemClock.elapsedRealtime())&&incoming==oldExchange){
     patch=TecelModel.changedCacheFieldsWithExchange(full,patch);
     if(patch.length()==0){if(device.equals(selected)&&manualRefresh)finishManual(true,null);return;}
    }
    for(String[] pair:new String[][]{{"guard","guard"},{"rpm","rpm"},{"engine_running","ignition_switch"},{"remote_start","autolaunch"}})
     if(patch.has(pair[1]))tecel.cacheReads.field(device,pair[0],incoming,System.currentTimeMillis());
    String previousConnection=TecelModel.value(full,"connection_state");
    TecelModel.merge(full,patch);long now=SystemClock.elapsedRealtime(),receivedWall=System.currentTimeMillis();
    long at=TecelModel.elapsedObservation(incoming,receivedWall,now);
    String receivedStamp=tecelTimestamp(),stamp=incoming>0&&incoming<=receivedWall?java.time.Instant.ofEpochMilli(incoming).toString():receivedStamp;
    tecelSeen.put(device,now);
    HashMap<String,Long> fields=tecelFields.get(device);if(fields==null){fields=new HashMap<>();tecelFields.put(device,fields);}
    if(patch.has("connection_state")&&!previousConnection.equals(TecelModel.value(full,"connection_state")))fields.put("@connection",now);
    for(String key:new String[]{"guard","rpm","connection"})if(patch.has(VehicleSafety.field(key)))fields.put(key,at);
    for(String[] m:TecelModel.SENSORS){
     if(!"last_update".equals(m[0])&&!TecelModel.touched(patch,m[1]))continue;
     if("last_device_exchange_time".equals(m[0])&&oldExchange>0&&incoming<oldExchange)continue;
     boolean receipt="last_update".equals(m[0]);
     String value=receipt?receivedStamp:TecelModel.sensorValue(full,m[0],m[1]);fields.put(m[0],receipt?now:at);
     tecelState("sensor",device,m[0],value,m[2],receipt?receivedStamp:stamp);
    }
    for(String[] m:TecelModel.BINARY){
     if(!TecelModel.touched(patch,m[1]))continue;
     Object raw=TecelModel.raw(full,m[1]);fields.put(m[0],at);
     tecelState("binary_sensor",device,m[0],TecelModel.binary(m[0],raw instanceof String?(String)raw:""),"",stamp);
    }
    long wall=System.currentTimeMillis();observeTecelAutostart(device,patch,now,wall);
    if(device.equals(selected)){
     TecelRetainedStart proof=retainedStartState(device);long previous=proof.pendingAttempt();
     TecelManualStart manual=manualInterlocks(false);
     String was=manual.saved();manual.direct(session,patch,wall,tecel.ordinaryManualStream(device,now));
     String key=retainedStartKey(device);long human=retainedStartAttempts().getLong("manual:"+key,0);
     boolean humanPending=human>0&&human==previous;
     if(manual.newCycle(patch,wall,humanPending?human:0,tecel.ordinaryManualStream(device,now)))clearHumanReceipt(device,proof,human);
     saveManualInterlocks(false,manual,was);
     proof.observe(session,patch,wall,now,tecel.splitTelemetryAllowed(device,now));
     if(previous>0&&proof.pendingAttempt()==0){
      if(!humanPending)retainedStartAttempts().edit().remove(key).apply();
      else proof.syncAttempt(retainedStartAttempts().getLong(key,0)); // cached-proof rearm cannot bypass a manual receipt
     }
    }
    updateTecelExtras(device,full,patch,fields,at,stamp);
    if(device.equals(selected)){last=System.currentTimeMillis();serviceOdometer();syncDisplay();checkAction();if(!directStartupPending()||patch.has("connection_state"))finishManual(true,null);}queue();
   }catch(Exception e){failed("Неподдерживаемые данные Tecel");}}
   public void manualStartRevoked(String device){
    if(current()&&device.equals(selected)){TecelStartAttempts.revoked(a,VehicleProfiles.active(p),device);manualInterlocks(false).newWatch();VehicleWidgets.refresh(a);queue();}
   }
   public void confirmedRefusal(int request){
    if(!current()||pendingAction==null||pendingAction.session!=session||pendingAction.request!=request||pendingAction.humanStartAttempt<=0)return;
    String key=retainedStartKey(selected);long recorded=retainedStartAttempts().getLong("manual:"+key,0);
    if(recorded==pendingAction.humanStartAttempt){
     retainedStartAttempts().edit().putLong("refused:"+key,System.currentTimeMillis()+10000).apply();
     ui.postDelayed(()->{if(current())queue();},10000); // repaint only; never retry the command
    }
   }
   public boolean postReadCurrent(String device){return current()&&device.equals(selected)&&a.resumed&&a.gate!=null&&!a.gate.locked;}
   public void completion(int request,boolean ok){if(!current()||pendingAction==null||pendingAction.session!=session||pendingAction.request!=request)return;if(SystemClock.elapsedRealtime()>=pendingAction.deadline){actionTimeout.run();return;}if(ok&&ExtraVehicleActions.known(pendingAction.key)){endAction(false,"Команда принята сервером","Выполнение автомобилем пока не подтверждено.");queue();return;}if(ok){pendingAction.accepted=true;checkAction();}else if(pendingAction.directManualSession)endAction(false,"Результат не подтверждён","Tecel не подтвердил команду. Проверьте автомобиль; не повторяйте вслепую.");else endAction(false,"Команда отклонена","Tecel вернул ошибку выполнения.");queue();}
   public void failure(String reason,boolean credentials){if(!current())return;if(credentials){blocked=true;tecelRateLimited=TecelClient.rateLimited(a);ui.removeCallbacks(retry);disconnect(reason);finishManual(false,reason);}else failed(reason);}
  });initialTecel=tecel.initialObservation;tecel.start();
 }
 long fieldAt(String device,String key){HashMap<String,Long> fields=tecelFields.get(device);Long at=fields==null?null:fields.get(key);return at==null?0:at;}
 boolean fieldFresh(String key){
  if(!a.demo()&&"zont".equals(OnlineSettings.source(p))&&ZontGps.field(key)&&(external==null||external.latest==null||!ZontGps.fresh(external.latest.state.optLong("provider_gps_at",0),System.currentTimeMillis())))return false;
  if(starlineDirect()&&!"connection".equals(key)){long at=external==null||external.latest==null?0:DirectCloudModel.measuredAt(external.latest,"starline","fuel_level".equals(key)&&!external.latest.state.has("fuel_level")&&external.latest.state.has("fuel_percent")?"fuel_percent":key,0);if(!DirectCloudModel.starlineFresh(at,System.currentTimeMillis()))return false;}
  if(!a.demo()&&"zont".equals(OnlineSettings.source(p))&&"battery_voltage".equals(key)){long at=external==null||external.latest==null?0:external.latest.state.optLong("provider_voltage_at",0),age=System.currentTimeMillis()-at;if(at<=0||age<0||age>660000)return false;}
  if(!a.demo()&&"pandora".equals(OnlineSettings.source(p))&&!"connection".equals(key)){
   if(external==null||external.latest==null)return false;
   long now=System.currentTimeMillis(),stamp=DirectCloudModel.measuredAt(external.latest,"pandora",key,0);
   if(stamp<=0||now<stamp-30000||now-stamp>180000)return false;
  }
  if(starlineDirect()&&Arrays.asList("guard","connection","remote_start","central_lock").contains(key)&&(external==null||external.latest==null||!DirectCloudModel.starlineFresh(external.latest.activity,System.currentTimeMillis())))return false;long at=fieldAt(selected,key);return VehicleSafety.fresh(at,SystemClock.elapsedRealtime())&&(!OnlineSettings.external(p)||SystemClock.elapsedRealtime()-at<360000);}
 String tecelFreshnessSignature(){StringBuilder signature=new StringBuilder(selected);if(!a.demo()&&"tecel".equals(OnlineSettings.source(p))&&!selected.isEmpty())signature.append(":human_start=").append(retainedStartState(selected).humanStartAvailable(System.currentTimeMillis()));Map<String,Long> fields=tecelFields.get(selected);if(fields!=null)for(String key:new TreeSet<>(fields.keySet()))signature.append(':').append(key).append('=').append(independentTecel()?LinkStatus.observationRecent(fieldAt(selected,key),SystemClock.elapsedRealtime()):fieldFresh(key));return signature.toString();}
 long[] criticalTimes(){long now=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis();return new long[]{fieldFresh("guard")?VehicleSafety.wallTime(fieldAt(selected,"guard"),now,wall):0,fieldFresh("rpm")?VehicleSafety.wallTime(fieldAt(selected,"rpm"),now,wall):0,fieldFresh("connection")?VehicleSafety.wallTime(fieldAt(selected,"connection"),now,wall):0};}
 boolean tecelFresh(){return a.demo()||fieldFresh("connection");}
 static long rakRetryDelay(int attempt){return new long[]{5000,15000,30000,60000,120000}[Math.min(attempt,4)];}
 void failed(String reason){disconnect(reason);if(active&&!blocked){long delay=OnlineSettings.direct(p)?Math.min(60000,5000L<<Math.min(attempt++,4)):rakRetryDelay(attempt++);ui.removeCallbacks(retry);ui.postDelayed(retry,delay);}}
 JSONObject obj(Object... v)throws JSONException{JSONObject j=new JSONObject();for(int i=0;i<v.length;i+=2)j.put((String)v[i],v[i+1]);return j;}
 ArrayList<String> cars(){LinkedHashSet<String> ids=new LinkedHashSet<>();for(JSONObject e:entities.values()){String id=e.optString("device_id","");if(!id.isEmpty()&&!"null".equals(id)&&devices.containsKey(id))ids.add(id);}return new ArrayList<>(ids);}
 String display(String id){if(!a.demo()&&id.equals(selected)&&!p.getString(VehicleProfiles.TITLE,"").isEmpty())return p.getString(VehicleProfiles.TITLE,"");JSONObject d=devices.get(id);if(d==null){snapshot.load(this);return id.equals(selected)&&!snapshot.name.isEmpty()?snapshot.name:"Автомобиль";}String n=d.optString("name_by_user","");return n.isEmpty()||"null".equals(n)?d.optString("name","Автомобиль"):n;}
 boolean belongs(JSONObject e){return !selected.isEmpty()&&selected.equals(e.optString("device_id"));}
 String command(String key){String found=null;for(JSONObject e:entities.values()){if(!belongs(e))continue;String id=e.optString("entity_id"),uid=e.optString("unique_id");if(id.startsWith("button.")&&(uid.endsWith("_"+key)||id.endsWith("_"+key))){if(found!=null)return null;found=id;}}return found;}
 boolean available(String id){JSONObject s=states.get(id);return s!=null&&!"unavailable".equals(s.optString("state"));}
 // Guard commands are not independent central-lock commands. Never infer engine operation from ignition alone.
 // Scope monotonic countdown anchors to a specific profile/vehicle and absolute provider deadline.
 // This is a display-only wrapper; it is never input to command availability, dispatch or proof.
 AutostartState displayedAutostart(){
  AutostartState state=autostartStatus();if(a.demo()||!ready||selected.isEmpty())return state;
  long now=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime(),until=0;
  if(!OnlineSettings.direct(p)){
   state=RakApiVehicle.engineReadout(state,rakAutostartFields);
   until=RakApiVehicle.zontDisplayDeadline(rakAutostartFields,now);
  }else if("zont".equals(OnlineSettings.source(p))&&external!=null&&external.latest!=null&&Boolean.TRUE.equals(state.active)&&state.connected){
   long sec=external.latest.state.optLong("remote_until",0);if(sec>0&&sec<=Long.MAX_VALUE/1000)until=sec*1000;
  }
  if(until<=0)return state;
  String key="display_deadline:"+metricScope();int boot=android.provider.Settings.Global.getInt(a.getContentResolver(),android.provider.Settings.Global.BOOT_COUNT,-1);
  if(boot<0)boot=AutostartState.DISPLAY_PROCESS_EPOCH;
  long stored=p.getLong(key+":wall",0),expiry=p.getLong(key+":elapsed",0);int priorBoot=p.getInt(key+":boot",-2);
  long anchor=AutostartState.displayDeadline(until,now,elapsed,stored,expiry,boot,priorBoot);
  if(stored!=until||expiry!=anchor||boot!=priorBoot)p.edit().putLong(key+":wall",until).putLong(key+":elapsed",anchor).putInt(key+":boot",boot).apply();
  int left=AutostartState.exactDeadlineSeconds(anchor,elapsed);
  return state.withSeconds(left<0?null:left);
 }
 AutostartState autostartStatus(){
  long now=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
  if(!a.demo()&&OnlineSettings.external(p)){
   String provider=OnlineSettings.source(p);DirectCloudModel.Vehicle v=external==null?null:external.latest;
   AutostartState auto=DirectCloudModel.autostart(v,provider,now,elapsed);
   if(v!=null&&"pandora".equals(provider)&&auto.minutes!=null)
    return auto.withMinutes(observedMinuteClock.read(provider+":"+selected,auto.minutes,
       DirectCloudModel.measuredAt(v,provider,"remote_start_remaining_minutes",0),now,elapsed));
   observedMinuteClock.clear();return auto;
  }
  if(!a.demo()&&!OnlineSettings.direct(p)){
   AutostartState auto=RakApiVehicle.autostart(rakAutostartFields,rakCaps,now);
   if(auto.minutes!=null){
    JSONObject row=rakAutostartFields.optJSONObject("remote_start_remaining_minutes");
    boolean tecel=independentTecel();Integer raw=RakApiVehicle.rawTecelMinutes(row);
    long at=tecel?RakApiVehicle.tecelTimerReference(row):VehicleSafety.observedMillis(RakApiVehicle.evidenceTime(row));
    return auto.withMinutes(raw==null?null:observedMinuteClock.read("ha:"+haVehicleScope(),raw,at,now,elapsed));
   }
   if(auto.connected&&RakApiVehicle.scopedTecelTimer(rakAutostartFields,rakCaps)){
    JSONObject row=rakAutostartFields.optJSONObject("remote_start_remaining_minutes");
    Integer raw=RakApiVehicle.rawTecelMinutes(row);
    if(raw!=null){
     Integer left=observedMinuteClock.retained("ha:"+haVehicleScope(),raw,RakApiVehicle.tecelTimerReference(row),elapsed);
     if(left!=null)return auto.withMinutes(left);
    }
   }
   observedMinuteClock.clear();
   if(auto.seconds==null)return auto;
   JSONObject expiry=rakAutostartFields.optJSONObject("remote_start_until"),remaining=rakAutostartFields.optJSONObject("remote_start_remaining_seconds");
   String absolute=RakApiVehicle.freshValue(rakAutostartFields,"remote_start_until",now,true);
   String key=AutostartState.exactDeadlineSeconds(VehicleSafety.observedMillis(absolute),now)>=0?"until:"+absolute:
     remaining==null?"":"remaining:"+remaining.optString("value")+":"+RakApiVehicle.observed(remaining);
   return auto.withSeconds(haAutostartClock.seconds(key,auto.seconds,elapsed));
  }
  Boolean ignition=fieldFresh("ignition")||a.demo()?AutostartState.flag(stateOf("binary_sensor","ignition")):null;
  long rpmAt=fieldAt(selected,"rpm"),physicalAt=fieldAt(selected,"engine_running");
  String rev=a.demo()||LinkStatus.observationRecent(rpmAt,elapsed)?stateOf("sensor","rpm"):"";
  Boolean explicit=!a.demo()&&LinkStatus.observationRecent(physicalAt,elapsed)?AutostartState.flag(stateOf("binary_sensor","engine_running")):null;
  Boolean running=AutostartState.physical(explicit,physicalAt,rev,rpmAt);
  if(!a.demo())return tecelAutostartState(ignition,running,ready&&sourceReady(),elapsed);
  return new AutostartState(ignition,running,running,null,AutostartState.phase(running,false),AutostartState.Readiness.LEGACY,
    ready,true,null,DemoSession.remainingMinutes());
 }
 void observeTecelAutostart(String device,JSONObject patch,long elapsed,long wall){
  if(!patch.has("autolaunch")&&!patch.has("autolaunch_remaining_time"))return;
  long exchange=VehicleSafety.observedMillis(TecelModel.value(patch,"last_device_exchange_time"));
  AutostartState.TecelObservation o=tecelAutostart.computeIfAbsent(device,k->new AutostartState.TecelObservation());
  if(patch.has("autolaunch"))o.observe(TecelModel.raw(patch,"autolaunch"),elapsed,exchange,wall,tecel==null?-1:tecel.timerReplayFloor(device,elapsed));
  if(patch.has("autolaunch_remaining_time")&&(!patch.has("last_device_exchange_time")||exchange>0))o.observeTimer(TecelModel.raw(patch,"autolaunch_remaining_time"),elapsed,exchange,wall,patch.has("autolaunch"),tecel!=null&&tecel.ordinaryManualStream(device,elapsed),tecel==null?-1:tecel.timerReplayFloor(device,elapsed));
 }
 AutostartState tecelAutostartState(Boolean ignition,Boolean running,boolean connected,long elapsed){
  AutostartState.TecelObservation observation=tecelAutostart.get(selected);
  return observation==null?new AutostartState(ignition,running,null,null,AutostartState.Phase.UNKNOWN,
    AutostartState.Readiness.LEGACY,connected,false,null,null):observation.state(ignition,running,connected,elapsed);
 }
 private String retainedStartKey(String device){return TecelRetainedStart.privateBinding(VehicleProfiles.active(p),device);}
 private SharedPreferences retainedStartAttempts(){return TecelStartAttempts.prefs(a);}
 private String safetyKey(boolean ha){return "interlocks:"+TecelRetainedStart.privateBinding(VehicleProfiles.active(p),(ha?"ha:":"direct:")+selected);}
 private TecelManualStart manualInterlocks(boolean ha){
  // Another foreground widget may update the shared record while this screen is
  // paused. A reconnect must reload its facts, not reuse an older in-memory copy.
  if(manualInterlockGeneration!=gen){manualStartInterlocks.clear();manualInterlockGeneration=gen;}
  String key=safetyKey(ha);
  TecelManualStart state=manualStartInterlocks.computeIfAbsent(key,k->new TecelManualStart(retainedStartAttempts().getString(k,"")));
  state.session(gen);return state;
 }
 private void saveManualInterlocks(boolean ha,TecelManualStart state,String was){
  String updated=state.saved();if(!was.equals(updated))retainedStartAttempts().edit().putString(safetyKey(ha),updated).apply();
 }
 private void observeHaManualInterlocks(JSONObject fields,long wall){
  TecelManualStart state=manualInterlocks(true);String was=state.saved();state.gateway(gen,fields,wall);saveManualInterlocks(true,state,was);
 }
 private void clearHumanReceipt(String device,TecelRetainedStart state,long at){
  String key=retainedStartKey(device);SharedPreferences sp=retainedStartAttempts();
  if(at>0&&sp.getLong(key,0)==at&&sp.getLong("manual:"+key,0)==at
      &&sp.edit().remove(key).remove("manual:"+key).remove("refused:"+key).commit())state.settledHuman(at);
 }
 private boolean storeHumanAttempt(String device,long expected,long at){
  String key=retainedStartKey(device);SharedPreferences sp=retainedStartAttempts();
  if(sp.getLong(key,0)!=expected||expected==0&&sp.contains(key))return false;
  long oldManual=sp.getLong("manual:"+key,0),oldRefused=sp.getLong("refused:"+key,0);
  boolean stored=sp.edit().putLong(key,at).putLong("manual:"+key,at).remove("refused:"+key).commit();
  if(!stored&&sp.getLong(key,0)==at){
   SharedPreferences.Editor restore=sp.edit();
   if(expected>0)restore.putLong(key,expected);else restore.remove(key);
   if(oldManual>0)restore.putLong("manual:"+key,oldManual);else restore.remove("manual:"+key);
   if(oldRefused>0)restore.putLong("refused:"+key,oldRefused);else restore.remove("refused:"+key);
   restore.apply();
  }
  return stored;
 }
 private TecelRetainedStart retainedStartState(String device){
  String key=retainedStartKey(device);long attempt=retainedStartAttempts().getLong(key,0);
  TecelRetainedStart proof=tecelRetainedStarts.computeIfAbsent(key,k->new TecelRetainedStart(attempt));
  proof.syncAttempt(attempt);
  long retry=retainedStartAttempts().getLong("refused:"+key,0);
  if(retry>0&&System.currentTimeMillis()>=retry)clearHumanReceipt(device,proof,attempt);
  return proof;
 }
 private boolean storeRetainedStartAttempt(String device,long at){
  SharedPreferences attempts=retainedStartAttempts();String key=retainedStartKey(device);
  if(attempts.contains(key))return false;
  boolean stored=attempts.edit().putLong(key,at).commit();
  // A failed local write may still update the process preference cache; no RPC followed it.
  if(!stored&&attempts.getLong(key,0)==at)attempts.edit().remove(key).apply();
  return stored;
 }
 long directRetainedStartOffer(){
  if(!OnlineSettings.direct(p)||!independentTecel()||!manualDirectAction(AutostartState.START)
      ||tecel==null||!tecel.retainedStartSupported(selected))return 0;
  String id=command("autolaunch_on");if(id==null||!available(id))return 0;
  return retainedStartState(selected).offer(gen);
 }
 Object directHumanStartChoice(){
  if(!OnlineSettings.direct(p)||!independentTecel()||!manualDirectAction(AutostartState.START)||tecel==null
      ||!tecel.explicitHumanStartSupported(selected)||!devices.containsKey(selected))return null;
  String id=command("autolaunch_on");if(id==null||!available(id))return null;
  AutostartState state=autostartStatus();
  if(Boolean.TRUE.equals(state.running)||Boolean.TRUE.equals(state.active)||state.phase==AutostartState.Phase.STARTING||state.phase==AutostartState.Phase.ON||state.readiness==AutostartState.Readiness.BLOCKED)return null;
  return manualInterlocks(false).choice(gen,true,!retainedStartState(selected).humanStartAvailable(System.currentTimeMillis()));
 }
 int engineCommand(){
  int live=liveEngineCommand();
  if(live!=AutostartState.STOP&&vehicleOffline())return AutostartState.NONE;
  if(independentTecel()&&live!=AutostartState.STOP){
   TecelManualStart local=manualInterlocks(!OnlineSettings.direct(p));
   NativeCachedAutostart serverReadiness=OnlineSettings.direct(p)?null:visibleNativeAutostart();
   boolean serverManual=serverReadiness!=null&&serverReadiness.manualTecelStart;
   if(serverManual?local.physicalBlocked():local.blocked())return AutostartState.NONE;
  }
  if(OnlineSettings.direct(p)&&independentTecel()){
   if(live==AutostartState.NONE&&directHumanStartChoice()!=null)return AutostartState.START;
   return TecelRetainedStart.select(live,live==AutostartState.NONE?directRetainedStartOffer():0);
  }
  NativeCachedAutostart nativeOffer=visibleNativeAutostart();
  if(live==AutostartState.NONE&&nativeOffer!=null)return nativeOffer.action;
  if(live==AutostartState.NONE&&ready&&!a.demo()&&!OnlineSettings.direct(p)&&!rakOptionalRecovering&&rakLive!=null
      &&rakLive.current()&&haStartHint.available(System.currentTimeMillis(),RakApiVehicle.hasTecelStartUiPermission(rakCaps)))
   return AutostartState.START;
  return live;
 }
 NativeCachedAutostart visibleNativeAutostart(){
  NativeCachedAutostart offer=rakNativeAutostart;
  return offer!=null&&ready&&!a.demo()&&!OnlineSettings.direct(p)&&!rakOptionalRecovering&&rakLive!=null
      &&rakLive.current()&&offer.current(offer,System.currentTimeMillis())
      &&(offer.manualTecelStart?offer.proofGeneration.equals(RakApiVehicle.manualTecelStartGeneration(rakCaps))&&!manualInterlocks(true).physicalBlocked():
         offer.retained?offer.proofGeneration.equals(RakApiVehicle.retainedStartGeneration(rakCaps,System.currentTimeMillis())):
         RakApiVehicle.nativeCachedAutostart(rakCaps,offer.action==AutostartState.START?"start":"stop"))?offer:null;
 }
 int liveEngineCommand(){
  if(!ready)return -1;
  if(!a.demo()&&OnlineSettings.external(p))return DirectCloudModel.manualEngineAction(external==null?null:external.latest,OnlineSettings.source(p),System.currentTimeMillis(),SystemClock.elapsedRealtime());
  AutostartState state=autostartStatus();
  if(!state.connected&&OnlineSettings.direct(p)&&independentTecel())return AutostartState.NONE;
  if(independentTecel()){
   int action=state.action(OnlineSettings.direct(p)||RakApiVehicle.explicitManualAction(rakCaps,"start"));
   return OnlineSettings.direct(p)&&action==AutostartState.START?retainedStartState(selected).ordinary(action):action;
  }
  return !a.demo()&&!OnlineSettings.direct(p)?RakApiVehicle.autostartAction(rakAutostartFields,rakCaps,System.currentTimeMillis()):state.action();
 }
 // The disabled control must explain an actual blocker. No generic freshness
 // warning is a reason to block a new explicit Start on an authenticated route.
 String engineUnavailableReason(int action){
  if(a.demo()||action>=0&&usableCommand(action))return "";
  if(pendingAction!=null||requests.containsValue("command")||WidgetCommand.busy(a)||WidgetCommand.appCommand.get())return "Выполняется предыдущая команда";
  if(VehicleProfiles.drafting(p))return "Сначала сохраните автомобиль";
  if(!ready||selected.isEmpty())return "Подключение автомобиля не завершено";
  if(action!=AutostartState.STOP&&vehicleOffline())return "Автомобиль не в сети";
  String key=action==AutostartState.STOP?"autolaunch_off":"autolaunch_on";
  if(independentTecel()&&action!=AutostartState.STOP){
   String reason=manualInterlocks(!OnlineSettings.direct(p)).blockReason();if(!reason.isEmpty())return reason;
  }
  AutostartState state=autostartStatus();
  if(action!=AutostartState.STOP){
   if(state.phase==AutostartState.Phase.STARTING)return "Автозапуск уже запускается";
   if(Boolean.TRUE.equals(state.running))return "Двигатель работает";
   if(state.readiness==AutostartState.Readiness.BLOCKED)return "Сигнализация сообщила о неготовности";
   if(independentTecel()&&Boolean.FALSE.equals(state.neutral))return "Программная нейтраль не подготовлена";
  }
  if(OnlineSettings.direct(p)&&independentTecel()){
   if(tecel==null)return "Нет подключения к Tecel";
   String reason=tecel.commandBlockReason(selected,key);if(!reason.isEmpty())return reason;
   if(action!=AutostartState.STOP&&!retainedStartState(selected).humanStartAvailable(System.currentTimeMillis()))return "Ожидаем завершения предыдущей команды";
   if(action==AutostartState.NONE&&!tecel.explicitHumanStartSupported(selected))return "Tecel не подтвердил право на автозапуск";
  }
  if(!OnlineSettings.direct(p)&&!a.demo()&&(rakLive==null||!rakLive.current()))return "Нет подтверждённого подключения к Home Assistant";
  String id=command(key);if(id==null||!available(id))return "Источник не предоставил доступную команду";
  return "Источник пока не предоставил разрешение на команду";
 }
 int guardCommand(){if(!ready||!independentTecel()&&!"on".equals(stateOf("binary_sensor","connection")))return -1;String guard=independentTecel()?displayValue("binary_sensor","guard"):stateOf("binary_sensor","guard");return "on".equals(guard)?1:"off".equals(guard)?0:-1;}
 int dynamicCommand(int group){return group==0?engineCommand():guardCommand();}
 boolean haNonTecelManualStart(int i){return i==AutostartState.START&&!a.demo()&&!OnlineSettings.direct(p)&&!independentTecel()&&ready&&rakLive!=null&&rakLive.current()&&RakApiVehicle.nonTecelManualStart(rakAutostartFields,rakCaps,System.currentTimeMillis());}
 boolean externalManualStart(int i){return i==AutostartState.START&&!a.demo()&&OnlineSettings.external(p)&&external!=null&&external.current()&&external.latest!=null&&selected.equals(external.latest.id)&&liveEngineCommand()==i;}
 boolean usableCommand(int i){if(VehicleProfiles.drafting(p))return false;if(independentTecel())return i>=0&&i<KEYS.length&&dynamicCommand(commandGroup(KEYS[i]))==i&&manualClosedAction(i);if(a.demo())return demoWaitingKey.isEmpty()&&i>=0&&i<KEYS.length&&ready&&"on".equals(stateOf("binary_sensor","connection"));if(!OnlineSettings.direct(p)&&rakOptionalRecovering)return false;if(OnlineSettings.external(p)&&(external==null||external.busy||DirectCloudApi.cooldown(OnlineSettings.source(p))>0))return false;if(OnlineSettings.direct(p)&&(!externalManualStart(i)&&!tecelFresh()||i<0||i>=KEYS.length||(i<2?guardCommand()!=i:engineCommand()!=i)))return false;if(OnlineSettings.direct(p)&&"tecel".equals(OnlineSettings.source(p))&&(tecel==null||!tecel.manualSessionAvailable(selected,KEYS[i])))return false;if(WidgetCommand.busy(a)||WidgetCommand.appCommand.get())return false;if(i<0||i>=KEYS.length||!ready||!externalManualStart(i)&&!haNonTecelManualStart(i)&&!"on".equals(stateOf("binary_sensor","connection"))||(pendingAction!=null||requests.containsValue("command")))return false;String id=command(KEYS[i]);return id!=null&&available(id);}
 // Unknown guard is not a toggle. Tecel supports independent explicit GuardOn/GuardOff.
 boolean manualTecelGuard(int i){
  if(VehicleProfiles.drafting(p)||a.demo()||!"tecel".equals(OnlineSettings.source(p))||i<0||i>1||!active||!ready||selected.isEmpty()||!devices.containsKey(selected)||tecel==null||!tecel.watchConfirmed||!tecelFresh()||!"on".equals(stateOf("binary_sensor","connection"))||guardCommand()!=-1||WidgetCommand.busy(a)||WidgetCommand.appCommand.get()||pendingAction!=null||requests.containsValue("command"))return false;
  String id=command(KEYS[i]);return id!=null&&available(id)&&tecel.manualSessionAvailable(selected,KEYS[i]);
 }
 boolean explicitUnknownGuard(String key,int group,int expected,boolean hold){
  return !hold&&group==1&&expected==-1&&("guard_on".equals(key)&&manualTecelGuard(0)||"guard_off".equals(key)&&manualTecelGuard(1));
 }
 String dynamicLabel(int group,int index){if(group==0)return index==2?"Автозапуск":index==3?"Отменить запуск":"Двигатель";return index==0?"Закрыть":index==1?"Открыть":"Открыть / закрыть";}
 boolean haSessionClosed(){return ready&&!a.demo()&&!OnlineSettings.direct(p)&&"off".equals(stateOf("binary_sensor","connection"))&&RakApiVehicle.available(rakCaps,"tecel_session_closed");}
 boolean haRecentSession(){if(!haSessionClosed())return false;JSONObject s=states.get(RakApiVehicle.id("connection"));try{return s!=null&&LinkStatus.recentClosedSession(java.time.Instant.parse(s.optString("last_updated")).toEpochMilli(),System.currentTimeMillis());}catch(RuntimeException invalid){return false;}}
 boolean manualHaAction(int i){return i>=0&&i<KEYS.length&&ready&&!a.demo()&&!OnlineSettings.direct(p)&&(RakApiVehicle.explicitManualAction(rakCaps,RakApiVehicle.action(KEYS[i]))
    ||i==AutostartState.START&&visibleNativeAutostart()!=null&&(visibleNativeAutostart().retained||visibleNativeAutostart().manualTecelStart))&&!VehicleProfiles.drafting(p)&&active&&a.resumed&&a.gate!=null&&!a.gate.locked&&!selected.isEmpty()&&rakLive!=null&&rakCommand==null&&!WidgetCommand.busy(a)&&!WidgetCommand.appCommand.get()&&pendingAction==null&&!requests.containsValue("command");}
 boolean directSessionClosed(){JSONObject raw=tecelRaw.get(selected);return ready&&!a.demo()&&"tecel".equals(OnlineSettings.source(p))&&tecel!=null&&raw!=null&&"Disconnected".equals(TecelModel.value(raw,"connection_state"));}
 boolean directRecentSession(){return directSessionClosed()&&LinkStatus.recentClosedSession(fieldAt(selected,"@connection"),SystemClock.elapsedRealtime());}
 boolean manualDirectAction(int i){return i>=0&&i<KEYS.length&&ready&&!a.demo()&&OnlineSettings.direct(p)&&"tecel".equals(OnlineSettings.source(p))&&tecel!=null&&!VehicleProfiles.drafting(p)&&active&&a.resumed&&a.gate!=null&&!a.gate.locked&&!selected.isEmpty()&&!WidgetCommand.busy(a)&&!WidgetCommand.appCommand.get()&&pendingAction==null&&!requests.containsValue("command")&&tecel.manualSessionAvailable(selected,KEYS[i]);}
 boolean manualClosedAction(int i){return manualHaAction(i)||manualDirectAction(i);}
 void invoke(String key,String label,boolean direct,int group,int expected,boolean allowCached,NativeCachedAutostart nativeIntent){invoke(key,label,direct,group,expected,allowCached,nativeIntent,null);}
 void invoke(String key,String label,boolean direct,int group,int expected,boolean allowCached,NativeCachedAutostart nativeIntent,Object humanChoice){if(VehicleProfiles.drafting(p)||!LegalScreen.accepted(p)||a.gate==null||a.gate.locked||!a.resumed)return;if(expected==AutostartState.START&&vehicleOffline()){a.notice("Автомобиль не в сети");queue();return;}if(a.demo()){Runnable simulate=()->simulateWaiting(key,label,group,expected);if(direct)simulate.run();else new UiDialog(a).setTitle(label+"?").setMessage("Имитация команды · без обращения к автомобилю").setNegativeButton("Отмена",null).setPositiveButton("Подтвердить",(d,k)->simulate.run()).show();return;}if(WidgetCommand.busy(a)){a.notice("Дождитесь обновления после команды виджета");return;}checkRoute();final boolean independent=independentTecel();String id=command(key);if(expected<0||expected>=KEYS.length||!key.equals(KEYS[expected])||!usableCommand(expected)||!ready||!independent&&!externalManualStart(expected)&&!haNonTecelManualStart(expected)&&!"on".equals(stateOf("binary_sensor","connection"))||id==null||!available(id)||(pendingAction!=null||requests.containsValue("command"))||dynamicCommand(group)!=expected){a.notice("Состояние изменилось или команда недоступна");queue();return;}
  final int session=gen;final String device=selected;final String profile=VehicleProfiles.token(p);
  final boolean tecelStart=independent&&OnlineSettings.direct(p)&&expected==AutostartState.START;
  final boolean manualHuman=allowCached&&tecelStart&&humanChoice!=null;
  final long priorHumanAttempt=manualHuman?retainedStartState(device).pendingAttempt():0;
  if(humanChoice!=null&&(!manualHuman||humanChoice!=directHumanStartChoice())){a.notice("Состояние изменилось или команда недоступна");queue();return;}
  final boolean retainedTecelStart=!manualHuman&&tecelStart&&liveEngineCommand()!=AutostartState.START;
  final long tecelStartProof=allowCached&&retainedTecelStart?directRetainedStartOffer():0;
  if(retainedTecelStart&&tecelStartProof==0){a.notice("Состояние изменилось или команда недоступна");queue();return;}
  // A rendered native choice must not become an ordinary command if revoked
  // between the initial tap/hold and the confirmation.
  if(nativeIntent!=null&&(nativeIntent.action!=expected
      ||!nativeIntent.current(visibleNativeAutostart(),System.currentTimeMillis()))){
   a.notice("Состояние изменилось. Выберите действие заново.");queue();return;
  }
  Runnable sendNow=()->{
   if(!LegalScreen.accepted(p)||a.gate==null||a.gate.locked||!a.resumed)return;
   checkRoute();
   if(expected==AutostartState.START&&vehicleOffline()){a.notice("Автомобиль не в сети");queue();return;}
   boolean unchanged=nativeIntent==null?usableCommand(expected)&&dynamicCommand(group)==expected:
       !OnlineSettings.direct(p)&&manualHaAction(expected)&&nativeIntent.current(visibleNativeAutostart(),System.currentTimeMillis());
   if(tecelStart&&(!VehicleProfiles.current(p,profile)||(manualHuman?directHumanStartChoice()!=humanChoice:retainedTecelStart?directRetainedStartOffer()!=tecelStartProof:
       liveEngineCommand()!=AutostartState.START)))unchanged=false;
   if(independent!=independentTecel()||!unchanged||session!=gen||!device.equals(selected)||!ready||!independent&&!externalManualStart(expected)&&!haNonTecelManualStart(expected)&&!"on".equals(stateOf("binary_sensor","connection"))||!id.equals(command(key))||!available(id)||(pendingAction!=null||requests.containsValue("command"))){a.notice("Состояние изменилось. Выберите действие заново.");queue();return;}
   try{
    if(OnlineSettings.external(p)){synchronized(WidgetCommand.lock){if(WidgetCommand.busy(a)||WidgetCommand.appCommand.get()||external==null||external.busy)return;beginAction(key);}external.command(device,key);}
    else if(OnlineSettings.direct(p)){synchronized(WidgetCommand.lock){
     if(WidgetCommand.busy(a)||WidgetCommand.appCommand.get())return;
     long humanAttempt=0;
     if(manualHuman){
      humanAttempt=System.currentTimeMillis();TecelRetainedStart receipt=retainedStartState(device);
      if(humanChoice!=directHumanStartChoice()||!receipt.reserveConfirmedHuman(priorHumanAttempt,humanAttempt,at->storeHumanAttempt(device,priorHumanAttempt,at))){a.notice("Команда не отправлена");queue();return;}
      manualInterlocks(false).consumed();
     }else if(retainedTecelStart){
      TecelRetainedStart proof=tecelRetainedStarts.get(retainedStartKey(device));
      if(directRetainedStartOffer()!=tecelStartProof||proof==null)return;
      if(!proof.consume(gen,tecelStartProof,System.currentTimeMillis(),
          at->storeRetainedStartAttempt(device,at))){
       a.notice("Команда не отправлена");queue();return;
      }
     }
     beginAction(key);pendingAction.humanStartAttempt=humanAttempt;
    }if(tecel==null)throw new IllegalStateException();pendingAction.directManualSession=independent;pendingAction.sentWall=System.currentTimeMillis();pendingAction.request=tecel.command(device,key);}
    else{
     if(expected<0||rakLive==null||rakCommand!=null)return;
     if(nativeIntent!=null&&!nativeIntent.current(rakNativeAutostart,System.currentTimeMillis())){
      a.notice("Состояние изменилось. Выберите действие заново.");queue();return;
     }
     RakCommandJob job=new RakCommandJob(this,key,expected,independent,nativeIntent);
     synchronized(WidgetCommand.lock){if(WidgetCommand.busy(a)||!WidgetCommand.appCommand.compareAndSet(false,true))return;rakCommand=job;beginAction(key);pendingAction.rakManualSession=independent;pendingAction.rakRetainedStart=nativeIntent!=null&&(nativeIntent.retained||nativeIntent.manualTecelStart);}
     job.start();
    }
    queue();
   }catch(Exception e){if(rakCommand!=null){rakCommand.close();rakCommand=null;WidgetCommand.appCommand.set(false);}if(pendingAction!=null)endAction(false,"Выполнение не подтверждено","Проверьте автомобиль перед повторной командой.");else a.notice("Команда не отправлена");}
  };
  if(direct)sendNow.run();else new UiDialog(a).setTitle(label+"?").setMessage(display(selected)+" · "+OnlineSettings.name(p)+("autolaunch_on".equals(key)?"\nНе запускайте двигатель в закрытом помещении.":"")+((manualHuman||nativeIntent!=null&&nativeIntent.manualTecelStart)?(priorHumanAttempt>0?"\nПредыдущий запуск не подтверждён RAK. Убедитесь, что автомобиль остановлен.":"")+"\nВозможность запуска проверит сигнализация.":retainedTecelStart?"\nПо последним показаниям. Tecel может отклонить команду.":"")).setNegativeButton("Отмена",null).setPositiveButton("Отправить",(d,w)->sendNow.run()).show();
 }
 void widgetCommand(String action){int desired;switch(action){case "open":desired=1;break;case "close":desired=0;break;case "start":desired=2;break;case "stop":desired=3;break;default:return;}int group=desired>=2?0:1,current=group==0?liveEngineCommand():guardCommand();if(current!=desired||!usableCommand(desired)){if(current>=0&&current!=desired)a.notice(group==0?"Двигатель уже в нужном состоянии":"Охрана уже в нужном состоянии");else a.notice("Команда виджета недоступна: проверьте состояние автомобиля");return;}invoke(KEYS[desired],LABELS[desired],false,group,desired,false,null);}
 void queue(){if(!retired&&a.cloud==this&&attached&&!queued){queued=true;ui.postDelayed(redraw,300);}}
 int rank(JSONObject e){String id=e.optString("unique_id").toLowerCase(Locale.ROOT);String[] keys={"guard","engine","battery","fuel","temperature","gsm","door","gps"};for(int i=0;i<keys.length;i++)if(id.contains(keys[i]))return i;return 99;}
 String label(JSONObject e,JSONObject s){JSONObject at=s==null?null:s.optJSONObject("attributes");String id=e.optString("entity_id"),n=e.optString("name","");if(!valid(n))n=e.optString("original_name","");if(!valid(n))n=at==null?id:at.optString("friendly_name",id);return valid(n)?n:id;}
 String exactSensor(String key){String found="";for(JSONObject e:entities.values()){if(!belongs(e))continue;String[] m=metric(e);if(m==null||!"sensor".equals(m[3])||!key.equals(m[0]))continue;if(!found.isEmpty())return "";found=e.optString("entity_id");}return found;}
 String sensorUnit(String key){JSONObject s=states.get(exactSensor(key));JSONObject at=s==null?null:s.optJSONObject("attributes");return at==null?"":at.optString("unit_of_measurement","");}
 // User-chosen read-only metric slots; separate layout per source/vehicle and demo.
 static final String[] CAR_DEFAULTS={"battery_voltage","rpm","speed","temperature"};
 // Exactly six default slots. Outside temperature and speed are alternatives, never extra cards.
 static final String[] HERO_DEFAULTS={"battery_voltage","fuel_level","odometer","temperature","gsm_level","engine_temperature"};
 static final String[] HERO_ALTERNATES={"outside_temperature","speed"};
 static final int HERO_COUNT=6;
 MetricHold carMetricHold,heroMetricHold;String heroLayoutKey="";
 final ArrayList<LinearLayout> heroCards=new ArrayList<>();final ArrayList<ImageView> heroIcons=new ArrayList<>();final ArrayList<TextView> heroValues=new ArrayList<>(),heroLabels=new ArrayList<>();
 TextView heroAge;
 final DashboardSnapshot snapshot=new DashboardSnapshot();
 final CustomSensors customSensors=new CustomSensors(this);
 void syncDisplay(){snapshot.sync(this);}
 boolean hasDisplayCache(){snapshot.load(this);return !snapshot.values.isEmpty();}
 Collection<JSONObject> displayEntities(){ArrayList<JSONObject> shown=new ArrayList<>(rawDisplayEntities());customSensors.append(shown);return shown;}
 Collection<JSONObject> rawDisplayEntities(){snapshot.load(this);if(a.demo()||ready&&!OnlineSettings.direct(p))return entities.values();if(ready&&!devices.containsKey(selected))return entities.values();LinkedHashMap<String,JSONObject> shown=new LinkedHashMap<>(snapshot.entities);shown.putAll(entities);return shown.values();}
 JSONObject displayState(String id){if(CustomSensors.custom(id))return customSensors.state(id);JSONObject s=states.get(id);if(ready&&!a.demo()&&!OnlineSettings.direct(p))return RakApiVehicle.displayProjection(s);if(a.demo())return s;if(ready&&OnlineSettings.direct(p)&&!devices.containsKey(selected))return s;snapshot.load(this);JSONObject saved=snapshot.values.get(id);if(ready&&OnlineSettings.direct(p)&&s!=null&&saved!=null&&DisplayFieldOrder.older(s,saved))return saved;if(ready&&OnlineSettings.direct(p)&&s!=null&&!valid(s.optString("state","")))return s;if(ready&&s!=null&&valid(s.optString("state",""))){if(pandoraSpeed(id)&&saved!=null)return saved;return s;}return saved!=null?saved:s;}
 boolean pandoraSpeed(String id){return !a.demo()&&"pandora".equals(OnlineSettings.source(p))&&id.equals(tecelId("sensor",selected,"speed"));}
 static boolean oldSpeed(JSONObject s,long now){if(s==null)return false;try{return now-java.time.Instant.parse(s.optString("last_updated")).toEpochMilli()>120000;}catch(Exception invalid){return false;}}
 // Display warnings are optional presentation, never a change to formula input quality.
 boolean showAgeWarning(String id){return !CustomSensors.custom(id)&&displayStale(id);}
 boolean displayStale(String id){if(CustomSensors.custom(id)){JSONObject value=customSensors.state(id);return value==null||!"valid".equals(value.optString("quality"));}JSONObject s=states.get(id);if(!a.demo()&&(pandoraSpeed(id)||!OnlineSettings.direct(p)&&id.equals(RakApiVehicle.id("speed")))&&oldSpeed(displayState(id),System.currentTimeMillis()))return true;if(metricStale()||s==null||"stale".equals(s.optString("quality"))||!valid(s.optString("state","")))return true;if(!a.demo()&&OnlineSettings.direct(p)){JSONObject e=entities.get(id);String[] m=e==null?null:metric(e);if(e!=null&&RakSensorCatalog.extra(id))return independentTecel()?!LinkStatus.observationRecent(fieldAt(selected,e.optString("catalog_key")),SystemClock.elapsedRealtime()):!fieldFresh(e.optString("catalog_key"));if(m!=null)return independentTecel()?!LinkStatus.observationRecent(fieldAt(selected,m[0]),SystemClock.elapsedRealtime()):!fieldFresh(m[0]);}return false;}
 String displayValue(String domain,String key){String found=null;for(JSONObject e:displayEntities()){String[] m=metric(e);if(belongs(e)&&m!=null&&domain.equals(m[3])&&key.equals(m[0])){if(found!=null)return "";JSONObject s=displayState(e.optString("entity_id"));if(s!=null)found=s.optString("state","");}}return found==null?"":found;}
 String metricScope(){return (a.demo()?"":VehicleProfiles.scope(p))+(a.demo()?"demo":OnlineSettings.source(p))+":"+selected+":";}
 // Read-only visibility preference scoped to the paired vehicle. Never used by stateOf, commands, map or widgets.
 boolean rakPresentation(){return !a.demo()&&!OnlineSettings.direct(p)&&selected.startsWith("rak-v1:");}
 boolean sensorInventoryPresentation(){return rakPresentation()||!a.demo()&&OnlineSettings.direct(p)&&!selected.isEmpty();}
 String visibilityPref(){return "sensor_visibility:"+metricScope();}
 Set<String> hiddenSensors(){return SensorVisibility.hidden(p,visibilityPref());}
 boolean missingSensor(String id){
  JSONObject current=states.get(id);
  if(current==null&&CustomSensors.custom(id))current=customSensors.state(id);
  if(current==null)return true;
  String quality=current.optString("quality","");
  if("unavailable".equals(quality)||"unknown".equals(quality)||"invalid".equals(quality))return true;
  JSONObject s=displayState(id);return s==null||!valid(s.optString("state",""));
 }
 boolean missingSensor(JSONObject e){return e==null||missingSensor(e.optString("entity_id"));}
 boolean hiddenRakSensor(JSONObject e){
  if(!sensorInventoryPresentation())return false;
  String id=e.optString("entity_id");
  return !SensorVisibility.visible(p,visibilityPref(),id)
    ||ready&&p.getBoolean(visibilityPref()+":hide_missing",true)&&missingSensor(e);
 }
 boolean metricSettingsOpen(){return a.cloud==this&&a.resumed&&a.gate!=null&&!a.gate.locked&&!VehicleProfiles.drafting(p)&&((attached&&"cloud".equals(a.page))||"sensor_settings".equals(a.page));}
 void metricSettingsChanged(){if("sensor_settings".equals(a.page))sensorSettings();else render();}
 void sensorSettings(){
  if(!a.haConfigured()||a.gate.locked||VehicleProfiles.drafting(p))return;
  a.base("sensor_settings","Датчики и главный экран",VehicleProfiles.label(p,VehicleProfiles.active(p)));
  a.root.addView(a.text("Показатели на схеме и карточках можно менять здесь или удержанием на главном экране. Недоступные данные не означают, что датчик отсутствует.",14,MainActivity.MUTED));
  if(selected.isEmpty()){a.root.addView(a.text("Сначала подключитесь и выберите автомобиль.",15,MainActivity.WARN));return;}
  if(metricStale())a.root.addView(a.text("Нет свежих данных · доступны сохранённые настройки и известные датчики.",13,MainActivity.MUTED));
  for(int group=0;group<2;group++){final boolean car=group==0;int count=car?CAR_DEFAULTS.length:HERO_COUNT;
   a.section(car?"Схема автомобиля":"Карточки показателей");int from=a.root.getChildCount();
   for(int i=0;i<count;i++){final int index=i;String key=slotKey(car,i);JSONObject e=slotEntity(key);
    String value=slotValue(key,false),hint=value+(e!=null&&showAgeWarning(e.optString("entity_id"))?" · неактуально":"");
    a.settingsEntry((i+1)+". "+slotLabel(key,false),hint,slotIcon(key),()->pickSlot(car,index));
   }a.groupSettings(from);
  }
  if(sensorInventoryPresentation())a.settingsEntry("Видимость датчиков","Показатели в расширенном списке",R.drawable.ic_gauge,()->sensorVisibility());
  a.settingsEntry("Пользовательские датчики","Формулы и шаблоны для этого автомобиля",R.drawable.ic_gauge,()->CustomSensorScreen.show(this));
  a.settingsEntry("Точность показаний","Автоматическое округление и исключения",R.drawable.ic_gauge,()->SensorPrecisionSettings.show(this));
  a.settingsEntry("Восстановить стандартные показатели","Только схема и шесть карточек этого автомобиля",R.drawable.ic_nav_settings,()->{
   String scope=metricScope(),profile=VehicleProfiles.token(p);
   new UiDialog(a).setTitle("Восстановить показатели?").setMessage("Настройки других автомобилей и видимость датчиков сохранятся.").setNegativeButton("Отмена",null).setPositiveButton("Восстановить",(d,k)->{
    if(!metricSettingsOpen()||!scope.equals(metricScope())||!VehicleProfiles.current(p,profile))return;
    SharedPreferences.Editor ed=p.edit();for(int i=0;i<CAR_DEFAULTS.length;i++)ed.remove(slotPref(true,i));for(int i=0;i<HERO_COUNT;i++)ed.remove(slotPref(false,i));ed.apply();metricSettingsChanged();
   }).show();
  });
 }
 void sensorVisibility(){
  if(!sensorInventoryPresentation()||!metricSettingsOpen())return;
  String scope=metricScope(),pref=visibilityPref();Set<String> hidden=hiddenSensors(),shown=SensorVisibility.shown(p,pref);
  LinkedHashSet<String> all=new LinkedHashSet<>();
  if(rakPresentation()){
   for(String key:RakApiVehicle.STATE)all.add(RakApiVehicle.id(key));
   for(String key:RakApiVehicle.LOCATION)all.add(RakApiVehicle.id(key));
   // Legacy gateways omit aggregates; don't add unsupported options to their list.
   for(String key:RakApiVehicle.PRESENTATION_ONLY){String id=RakApiVehicle.id(key);if(entities.containsKey(id))all.add(id);}
   ArrayList<String> extraIds=new ArrayList<>();for(JSONObject e:entities.values())if(belongs(e)&&RakSensorCatalog.extra(e.optString("entity_id")))extraIds.add(e.optString("entity_id"));Collections.sort(extraIds);all.addAll(extraIds);
   for(CustomSensors.Definition d:customSensors.all())all.add(d.id);
  }else{for(JSONObject e:displayEntities())if(slotSensor(e))all.add(e.optString("entity_id"));}
  ArrayList<String> availableIds=new ArrayList<>(),availableLabels=new ArrayList<>(),unavailableIds=new ArrayList<>(),unavailableLabels=new ArrayList<>();
  for(String id:all){
   boolean extra=RakSensorCatalog.extra(id);JSONObject e=entities.get(id);
   if(e==null)e=CustomSensors.custom(id)?customSensors.entity(id):snapshot.entities.get(id);
   String key=rakPresentation()&&!extra&&!CustomSensors.custom(id)?RakApiVehicle.field(id):id;String[] spec=extra||CustomSensors.custom(id)?null:rakPresentation()?metricSpec(key):e==null?null:metric(e);
   String label=spec!=null?spec[1]:e!=null?label(e,states.get(id)):key;
   String suffix=!ready?" · нет текущих данных":e==null&&states.get(id)==null?" · не получен":missingSensor(id)?" · нет показаний":"";
   if(ready&&missingSensor(id)){unavailableIds.add(id);unavailableLabels.add(label+suffix);}
   else{availableIds.add(id);availableLabels.add(label+suffix);}
  }
  LinearLayout form=a.vertical();StyledToggle hideMissing=new StyledToggle(a);hideMissing.setText("Скрывать датчики без показаний");hideMissing.setChecked(p.getBoolean(pref+":hide_missing",true));form.addView(hideMissing);
  form.addView(a.text("По умолчанию показаны основные датчики. Остальные можно включить вручную; показания и пользовательские карточки сохраняются.",13,MainActivity.MUTED));
  HashMap<String,StyledToggle> toggles=new HashMap<>();
  for(int i=0;i<availableIds.size();i++){String id=availableIds.get(i);StyledToggle toggle=new StyledToggle(a);toggle.setText(availableLabels.get(i));toggle.setChecked(SensorVisibility.visible(id,hidden,shown));form.addView(toggle,new LinearLayout.LayoutParams(-1,-2));toggles.put(id,toggle);}
  if(!unavailableIds.isEmpty()){
   Button more=a.button("Недоступные датчики ("+unavailableIds.size()+")",false);form.addView(more);more.setOnClickListener(v->showUnavailableSensors(pref,scope,unavailableIds,unavailableLabels));
  }else if(!ready)form.addView(a.text("После подключения список автоматически разделит доступные и недоступные датчики.",13,MainActivity.MUTED));
  new UiDialog(a).setTitle("Датчики автомобиля").setView(form).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,k)->{
   if(!metricSettingsOpen()||!scope.equals(metricScope()))return;
   Set<String> next=SensorVisibility.hidden(p,pref),enabled=SensorVisibility.shown(p,pref);
   for(String id:availableIds)SensorVisibility.choose(id,toggles.get(id).isChecked(),next,enabled);
   SensorVisibility.save(p,pref,next,enabled).putBoolean(pref+":hide_missing",hideMissing.isChecked()).apply();metricSettingsChanged();
  }).show();
 }
 void showUnavailableSensors(String pref,String scope,List<String> ids,List<String> labels){
  if(!metricSettingsOpen()||!scope.equals(metricScope()))return;
  Set<String> hidden=SensorVisibility.hidden(p,pref),shown=SensorVisibility.shown(p,pref);boolean[] enabled=new boolean[ids.size()];
  for(int i=0;i<ids.size();i++)enabled[i]=SensorVisibility.visible(ids.get(i),hidden,shown);
  new UiDialog(a).setTitle("Недоступные датчики").setMessage("Сейчас эти датчики не передают показания. Выбор сохранится и будет применён, когда данные появятся.")
   .setMultiChoiceItems(labels.toArray(new String[0]),enabled,(d,i,on)->enabled[i]=on).setNegativeButton("Назад",null).setPositiveButton("Сохранить",(d,k)->{
    if(!metricSettingsOpen()||!scope.equals(metricScope()))return;Set<String> next=SensorVisibility.hidden(p,pref),selected=SensorVisibility.shown(p,pref);
    for(int i=0;i<ids.size();i++)SensorVisibility.choose(ids.get(i),enabled[i],next,selected);
    SensorVisibility.save(p,pref,next,selected).apply();metricSettingsChanged();
   }).show();
 }
 String slotPref(boolean car,int i){return "metric_slot:"+metricScope()+(car?"car:":"hero:")+i;}
 String[] metricSpec(String key){for(String[] m:METRICS)if(key.equals(m[0]))return m;return null;}
 // The slot inventory is the authorized vehicle registry, not METRICS or
 // the optional visibility filter for the full sensor list. Persist entity
 // IDs for dynamic/ambiguous metrics; retain existing logical preferences.
 boolean slotSensor(JSONObject e){String id=e.optString("entity_id");return belongs(e)&&(id.startsWith("sensor.")||id.startsWith("binary_sensor.")||id.startsWith("device_tracker."));}
 JSONObject slotEntity(String key){JSONObject found=null;for(JSONObject e:displayEntities()){if(!slotSensor(e))continue;String id=e.optString("entity_id");String[] m=metric(e);if(!key.equals(id)&&(m==null||!key.equals(m[0])))continue;if(found!=null)return null;found=e;}return found;}
 String slotOptionKey(JSONObject e){String[] m=metric(e);String id=e.optString("entity_id");JSONObject unique=m==null?null:slotEntity(m[0]);return unique!=null&&id.equals(unique.optString("entity_id"))?m[0]:id;}
 ArrayList<String> slotOptions(){ArrayList<String> out=new ArrayList<>();for(JSONObject e:displayEntities())if(slotSensor(e))out.add(slotOptionKey(e));Collections.sort(out,(x,y)->{String a=slotLabel(x,false),b=slotLabel(y,false);int byName=a.compareToIgnoreCase(b);return byName!=0?byName:x.compareTo(y);});return out;}
 String slotDisplayValue(JSONObject entity){JSONObject s=displayState(entity.optString("entity_id"));return s==null?"":s.optString("state","");}
 String[] heroDefaults(){if(a.demo())return HERO_DEFAULTS.clone();String[] keys=new String[HERO_COUNT];ArrayList<String> order=new ArrayList<>();for(String preferred:HERO_DEFAULTS){String k=preferred;
   if("fuel_level".equals(k)&&!OnlineSettings.direct(p)){
    JSONObject liters=slotEntity(k),percent=slotEntity("fuel_percent");
    boolean placed=false;
    for(int pos=0;percent!=null&&pos<HERO_COUNT;pos++){String chosen=p.getString(slotPref(false,pos),"");if("fuel_percent".equals(chosen)||percent.optString("entity_id").equals(chosen))placed=true;}
    if(!placed&&percent!=null&&valid(slotDisplayValue(percent))&&(liters==null||!valid(slotDisplayValue(liters))))k="fuel_percent";
   }
   if(slotEntity(k)!=null)order.add(k);
  }for(String k:HERO_ALTERNATES)if(slotEntity(k)!=null)order.add(k);for(String k:HERO_DEFAULTS)if(!order.contains(k))order.add(k);for(int i=0;i<HERO_COUNT;i++)keys[i]=order.get(i);return keys;}
 String slotKey(boolean car,int i){String pref=slotPref(car,i),fallback=(car?CAR_DEFAULTS:heroDefaults())[i];String key=p.getString(pref,"");if(!key.isEmpty())return key; // Explicit choice survives missing values and registry changes.
  if(slotEntity(fallback)!=null||!rakPresentation())return fallback;ArrayList<String> options=slotOptions();options.removeIf(CustomSensors::custom);return options.isEmpty()?fallback:options.get(i%options.size());}
 String slotLabel(String key,boolean compact){CustomSensors.Definition custom=customSensors.get(key);if(custom!=null)return customSensors.title(custom,compact);if(compact){switch(key){case "battery_voltage":return "АКБ";case "rpm":return "Обороты";case "temperature":return "Салон";case "engine_temperature":return "Двигатель";case "outside_temperature":return "Улица";case "gsm_level":return "GSM";case "fuel_level":return "Топливо";case "odometer":return "Пробег";case "gps":return "GPS";case "central_lock":return "Замок";}}JSONObject e=slotEntity(key);String[] m=e==null?metricSpec(key):metric(e);if(m!=null)return m[1];if(e!=null)return label(e,displayState(e.optString("entity_id")));return "Датчик";}
 int slotIcon(String key){CustomSensors.Definition custom=customSensors.get(key);if(custom!=null)return customSensors.icon(custom);JSONObject e=slotEntity(key);String[] m=e==null?metricSpec(key):metric(e);if(m!=null)return metricIcon(m);if(e==null)return R.drawable.ic_nav_inbox;String id=e.optString("entity_id"),name=e.optString("catalog_key",id).toLowerCase(Locale.ROOT);if(name.contains("battery")||name.contains("voltage"))return R.drawable.ic_battery;if(name.contains("temp"))return R.drawable.ic_temperature;if(name.contains("heat"))return R.drawable.ic_heat;if(name.contains("gsm")||name.contains("signal")||name.contains("sim"))return R.drawable.ic_signal;if(name.contains("gps")||name.contains("gnss"))return R.drawable.ic_map_pin;if(id.startsWith("binary_sensor."))return R.drawable.ic_guard_status;return "text".equals(e.optString("catalog_kind"))?R.drawable.ic_nav_inbox:R.drawable.ic_gauge;}
 boolean independentTecel(){return !a.demo()&&(OnlineSettings.direct(p)?"tecel".equals(OnlineSettings.source(p)):RakApiVehicle.available(rakCaps,"tecel_session_independent"));}
 boolean sourceReady(){return ready&&(!OnlineSettings.direct(p)||!independentTecel()||tecel!=null&&tecel.watchConfirmed);}
 boolean metricStale(){return independentTecel()?!sourceReady():!ready||!"on".equals(stateOf("binary_sensor","connection"))||(OnlineSettings.direct(p)&&!tecelFresh());}
 // The HA vehicle diagram uses the same measured-first age check as the Engine readout.
 boolean currentHaRpm(long now){return VehicleSafety.rpm(RakApiVehicle.freshValue(rakAutostartFields,"rpm",now,false))>=0;}
 String slotValue(String key,boolean compact){JSONObject e=slotEntity(key);
  if(compact&&!a.demo()&&!OnlineSettings.direct(p)&&e!=null&&RakApiVehicle.id("rpm").equals(e.optString("entity_id"))&&!currentHaRpm(System.currentTimeMillis()))return "—";
  JSONObject s=e==null?null:displayState(e.optString("entity_id"));String[] m=e==null?null:metric(e);if(s==null||!valid(s.optString("state","")))return "—";if("odometer".equals(key)){JSONObject at=s.optJSONObject("attributes");String u=at==null?"":at.optString("unit_of_measurement","");java.math.BigDecimal km=ServicePolicy.odometer(s.optString("state",""),u,e!=null&&"prizrak".equals(e.optString("platform"))&&e.optString("unique_id").matches("prizrak_.+_odometer"));if(km!=null)return SensorPrecisionSettings.withUnit(p,metricScope(),"odometer",km.toPlainString(),"км");}
  return dashboardValue(e,s,m);
 }
 void pickSlot(boolean car,int index){
  if(!metricSettingsOpen()||index<0||index>=(car?CAR_DEFAULTS.length:HERO_COUNT))return;
  ArrayList<String> keys=slotOptions();if(keys.isEmpty()&&!p.contains(slotPref(car,index))){a.notice("Дождитесь списка датчиков автомобиля");return;}
  String scope=metricScope(),profile=VehicleProfiles.token(p),pref=slotPref(car,index),current=slotKey(car,index);
  LinearLayout body=a.vertical();EditText search=new EditText(a);search.setSingleLine(true);search.setHint("Поиск датчика");a.styleField(search);body.addView(search);
  LinearLayout results=a.vertical();body.addView(results);final android.app.Dialog[] dialog={null};
  java.util.function.Consumer<String> choose=key->{
   if(!metricSettingsOpen()||!scope.equals(metricScope())||!VehicleProfiles.current(p,profile))return;
   if(key==null)p.edit().remove(pref).apply();else if(slotEntity(key)!=null)p.edit().putString(pref,key).apply();else{a.notice("Датчик сейчас недоступен");return;}
   if(dialog[0]!=null)dialog[0].dismiss();metricSettingsChanged();
  };
  Runnable filter=()->{
   results.removeAllViews();String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);
   Button reset=a.button("По умолчанию",false);results.addView(reset);reset.setOnClickListener(v->choose.accept(null));int visible=0;
   for(String key:keys){String label=slotLabel(key,false);if(!query.isEmpty()&&!label.toLowerCase(Locale.ROOT).contains(query)&&!key.toLowerCase(Locale.ROOT).contains(query))continue;
    JSONObject entity=slotEntity(key);String value=slotValue(key,false);Button item=a.button((key.equals(current)?"✓  ":"")+label+" · "+value+(entity!=null&&showAgeWarning(entity.optString("entity_id"))?" · неактуально":""),false);
    results.addView(item);item.setOnClickListener(v->choose.accept(key));visible++;
   }if(visible==0)results.addView(a.text("Нет подходящих датчиков",14,MainActivity.MUTED));
  };
  search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence t,int a,int c,int f){}public void onTextChanged(CharSequence t,int a,int b,int c){filter.run();}public void afterTextChanged(android.text.Editable e){}});
  filter.run();dialog[0]=new UiDialog(a).setTitle("Выберите датчик").setView(body).setNegativeButton("Отмена",null).show();
 }
 void pickCarSlot(){String[] names=new String[4];for(int i=0;i<4;i++)names[i]=slotLabel(slotKey(true,i),false);new UiDialog(a).setTitle("Показатель автомобиля").setItems(names,(d,i)->pickSlot(true,i)).setNegativeButton("Отмена",null).show();}
 void renderCarMetrics(boolean nativeHa,long wall){String[] values=new String[4],labels=new String[4];int[] icons=new int[4];boolean[] muted=new boolean[4];for(int i=0;i<4;i++){String key=slotKey(true,i);values[i]=slotValue(key,true);labels[i]=slotLabel(key,true);icons[i]=slotIcon(key);JSONObject e=slotEntity(key);muted[i]="—".equals(values[i])||e==null||diagramMetricOld(e.optString("entity_id"),nativeHa,wall);}diagram.customMetrics(values,labels,icons,muted);}
 boolean diagramMetricOld(String id,boolean nativeHa,long wall){
  if(nativeHa&&(id.startsWith("sensor.rak_v1_")||id.startsWith("binary_sensor.rak_v1_")))
   return !currentNativeDiagramField(RakApiVehicle.field(id),wall);
  return showAgeWarning(id);
 }
 void cancelMetricHolds(){if(carMetricHold!=null)carMetricHold.cancel();if(heroMetricHold!=null)heroMetricHold.cancel();}

 String stateOf(String domain,String key){
  // HTTPS API uses exact logical field IDs. Suffix matching can confuse speed with gnss_speed,
  // or temperature with engine_temperature, even when the other field is unavailable.
  if(!a.demo()&&!OnlineSettings.direct(p)){
   try{String id=RakApiVehicle.id(key);if(!id.startsWith(domain+"."))return "";JSONObject e=entities.get(id),s=states.get(id);return e!=null&&belongs(e)&&s!=null?s.optString("state",""):"";}catch(IllegalArgumentException absent){return "";}
  }
  if(!a.demo()&&OnlineSettings.direct(p)){if(!fieldFresh(key))return "unknown";String id=tecelId(domain,selected,key);JSONObject e=entities.get(id),s=states.get(id);return e!=null&&belongs(e)&&s!=null?s.optString("state",""):"";}
  String found=null;for(JSONObject e:entities.values()){if(!belongs(e))continue;String id=e.optString("entity_id"),uid=e.optString("unique_id");if(!id.startsWith(domain+"."))continue;
   if(uid.endsWith("_"+key)||id.endsWith("_"+key)){JSONObject s=states.get(id);if(s==null)continue;if(found!=null)return "";found=s.optString("state","");}}
  return found==null?"":found;
 }
 void publishWidget(){if(VehicleProfiles.drafting(p)||a.demo()||!ready||selected.isEmpty()||last<=0)return;if(OnlineSettings.external(p)){if(external!=null)external.publishWidget();return;}String[] values=new String[VehicleWidgets.KEYS.length];Map<String,String> ids=new HashMap<>();for(int i=0;i<values.length;i++){String key=VehicleWidgets.KEYS[i],domain=i==8||i>=10?"sensor":"binary_sensor";if("sensor".equals(domain)){String entity=exactSensor(key);JSONObject s=states.get(entity);values[i]=OnlineSettings.direct(p)?stateOf(domain,key):s==null?"":s.optString("state","");if(!entity.isEmpty())ids.put(key,entity);continue;}values[i]=stateOf(domain,key);String found=null;for(JSONObject e:entities.values()){if(!belongs(e))continue;String id=e.optString("entity_id"),uid=e.optString("unique_id");if(id.startsWith(domain+".")&&(uid.endsWith("_"+key)||id.endsWith("_"+key))){if(found!=null){found="";break;}found=id;}}if(found!=null&&!found.isEmpty())ids.put(key,found);}SharedPreferences.Editor widgetCommands=a.getSharedPreferences(VehicleWidgets.CACHE,0).edit();for(String metric:new String[]{"battery_voltage","rpm","speed","temperature"})widgetCommands.putString("unit_"+metric,sensorUnit(metric));for(String key:KEYS){String id=command(key);widgetCommands.putString("cmd_"+key,id==null?"":OnlineSettings.direct(p)?id:"v1");}long presenceWall=System.currentTimeMillis();int cachedEngine=widgetEngineCommand();int presentationStart=!OnlineSettings.direct(p)&&!independentTecel()?HaVehicleLink.WidgetCacheAction.preserveOnlyPresenceVeto(cachedEngine,RakApiVehicle.widgetAutostartAction(rakAutostartFields,rakCaps,presenceWall),vehiclePresenceView(presenceWall,SystemClock.elapsedRealtime())):AutostartState.NONE;
 widgetCommands.putInt(WidgetPresence.PRESENTATION_AUTOSTART,presentationStart);widgetCommands.putBoolean("vehicle_refresh_resets_idle",!OnlineSettings.direct(p)&&WidgetTransport.wakeCapable(rakCaps)).putBoolean("tecel_session_independent",independentTecel()).putInt("autostart_action",cachedEngine).putLong("autostart_checked",last).apply();boolean direct=OnlineSettings.direct(p);String engine=null,remote=null;
 if(direct){if(independentTecel())engine=VehicleSafety.engineState(tecelEngineValue());}
 else{String control=haEngineField();remote="remote_start".equals(control)?stateOf("binary_sensor","remote_start"):"";
  Boolean physical=displayedAutostart().running;engine=physical==null?"unknown":physical?"on":"off";}
 if(direct){JSONObject raw=tecelRaw.get(selected);long exchange=raw==null?0:VehicleSafety.observedMillis(TecelModel.value(raw,"last_device_exchange_time"));if(exchange>0&&exchange<=System.currentTimeMillis())WidgetPresence.record(a,WidgetPresence.active(a,selected),new HaVehicleLink.Snapshot(true,0,0,0,exchange));Map<String,Long> clocks=new HashMap<>();for(String key:VehicleWidgets.KEYS){String id=tecelId(Arrays.asList("rpm","last_device_exchange_time","battery_voltage","speed","temperature").contains(key)?"sensor":"binary_sensor",selected,key);JSONObject state=states.get(id);if(state!=null)clocks.put(key,VehicleSafety.observedMillis(state.optString("last_updated")));}WidgetViewStore.write(a,WidgetViewStore.active(a,selected),WidgetViewStore.values(values),clocks,last);}
 VehicleWidgets.publish(a,selected,values,metricStale(),last,ids,direct?criticalTimes():null,engine,remote);}
 int widgetEngineCommand(){
  int action=liveEngineCommand();
  // This direct widget execution path still accepts only Start. Do not display a dead Stop.
  return action==AutostartState.STOP&&OnlineSettings.direct(p)&&independentTecel()?AutostartState.NONE:action;
 }
 // Each field has its own display quality. The connection is the only global mute.
 boolean diagramFieldOld(String domain,String key,String value){
  if(metricStale()||!valid(value))return true;if(a.demo())return false;
  String id=OnlineSettings.direct(p)?tecelId(domain,selected,key):RakApiVehicle.id(key);return displayStale(id)||!value.equals(stateOf(domain,key));
 }
 // Partial closed telemetry is not proof that the entire vehicle is closed.
 static String doorStatusSummary(List<String> open,int known,boolean cached){
  if(!open.isEmpty())return "Открыто: "+android.text.TextUtils.join(", ",open);
  if(cached)return "";
  return known==6?"Всё закрыто":"";
 }
 String haVehicleScope(){return selected.startsWith("rak-v1:")?VehicleProfiles.active(p)+"\n"+selected:"";}
 boolean currentNativeDiagramField(String key,long wall){
  return haVehicleLink.fieldCurrent(haVehicleScope(),HaVehicleLinkSnapshot.currentField(rakAutostartFields,key,wall),wall);
 }
 HaVehicleLink.View haVehicleView(long wall,long elapsed){
  boolean ha=!a.demo()&&!OnlineSettings.direct(p)&&ready;
  return haVehicleLink.view(haVehicleScope(),ha,ha&&RakApiVehicle.available(rakCaps,"vehicle_data_available")&&RakApiVehicle.permitted(rakCaps,"vehicle.read"),wall,elapsed);
 }
 HaVehicleLink.View vehiclePresenceView(long wall,long elapsed){
  if(a.demo())return new HaVehicleLink.View(HaVehicleLink.Phase.HIDDEN,0);
  if(!OnlineSettings.direct(p)){
   HaVehicleLink.View live=haVehicleView(wall,elapsed);
   if(live.phase==HaVehicleLink.Phase.HIDDEN)return live;
   HaVehicleLink.View persisted=WidgetPresence.view(a,WidgetPresence.active(a,selected),wall);
   return persisted.phase==HaVehicleLink.Phase.OFFLINE&&persisted.at>=live.at?persisted:live;
  }
  if(!ready)return new HaVehicleLink.View(HaVehicleLink.Phase.HIDDEN,0);
  if(OnlineSettings.external(p)){
   HaVehicleLink.View scoped=WidgetPresence.view(a,WidgetPresence.active(a,selected),wall);
   return scoped.phase!=HaVehicleLink.Phase.UNCONFIRMED?scoped:DirectCloudModel.presence(external==null?null:external.latest,OnlineSettings.source(p),wall);
  }
  JSONObject raw=tecelRaw.get(selected);long exchange=raw==null?0:VehicleSafety.observedMillis(TecelModel.value(raw,"last_device_exchange_time"));
  HaVehicleLink.View contact=HaVehicleLink.presenceView(exchange,0,0,wall,AutostartState.SAMPLE_MS);
  return new HaVehicleLink.View(contact.phase,contact.at,true);
 }
 boolean vehicleOffline(){return !a.demo()&&!independentTecel()&&vehiclePresenceView(System.currentTimeMillis(),SystemClock.elapsedRealtime()).phase==HaVehicleLink.Phase.OFFLINE;}
 void renderHaVehicleLink(HaVehicleLink.View view){
  if(vehicleLinkStatus==null)return;
  String label=view.label();
  if(label.isEmpty()){vehicleLinkStatus.setVisibility(View.GONE);return;}
  if(!label.contentEquals(vehicleLinkStatus.getText())){
   vehicleLinkStatus.setText(label);
   vehicleLinkStatus.setContentDescription(label);
   boolean alert=view.phase==HaVehicleLink.Phase.OFFLINE;
   int tone=alert?MainActivity.WARN:MainActivity.MUTED;
   vehicleLinkStatus.setTextColor(tone);
   vehicleLinkStatus.setBackground(alert?a.panel(AppPalette.statusSurface(MainActivity.BG,tone),DesignTokens.CARD):null);
   vehicleLinkStatus.setAccessibilityLiveRegion(alert?View.ACCESSIBILITY_LIVE_REGION_POLITE:View.ACCESSIBILITY_LIVE_REGION_NONE);
  }
  vehicleLinkStatus.setVisibility(View.VISIBLE);
 }
 void renderVehicleStatus(){
  if(diagram==null)return;int neutral=MainActivity.MUTED,good=MainActivity.ACCENT,amber=MainActivity.WARN;
  String lock=displayValue("binary_sensor","central_lock"),guard=displayValue("binary_sensor","guard"),ignition=displayValue("binary_sensor","ignition"),rpm=displayValue("sensor","rpm");
  boolean ha=!a.demo()&&!OnlineSettings.direct(p);
  long wall=System.currentTimeMillis();
  boolean haUnavailable=ha&&haVehicleView(wall,SystemClock.elapsedRealtime()).phase==HaVehicleLink.Phase.OFFLINE;
  boolean nativeHa=ha&&ready&&RakApiVehicle.available(rakCaps,"vehicle_data_available")
      &&haVehicleLink.matches(haVehicleScope())&&HaVehicleLinkSnapshot.nativeSource(rakCaps,rakAutostartFields);
  boolean offline=nativeHa?haUnavailable:metricStale()||haUnavailable;
  boolean lockOld=offline||(nativeHa?!currentNativeDiagramField("central_lock",wall):diagramFieldOld("binary_sensor","central_lock",lock));
  boolean guardOld=offline||(nativeHa?!currentNativeDiagramField("guard",wall):diagramFieldOld("binary_sensor","guard",guard));
  String[] doors=new String[6];boolean[] doorOld=new boolean[6];
  String[] keys={"driver_door","front_pass_door","rear_left_door","rear_right_door","hood","trunk"};
  String[] labels={"водительская","передняя правая","задняя левая","задняя правая","капот","багажник"};
  ArrayList<String> open=new ArrayList<>();int known=0;boolean doorsCached=false;
  for(int i=0;i<keys.length;i++){
   doors[i]=displayValue("binary_sensor",keys[i]);
   doorOld[i]=nativeHa?offline||!currentNativeDiagramField(keys[i],wall):ha||diagramFieldOld("binary_sensor",keys[i],doors[i]);
   if("on".equals(doors[i])||"off".equals(doors[i])){
    doorsCached|=doorOld[i];
    if(doorOld[i])continue;
    known++;
    if("on".equals(doors[i]))open.add(labels[i]);
   }
  }
  AutostartState independent=displayedAutostart();
  int engineState=!independent.connected||independent.running==null?-1:independent.running?1:0;
  boolean engineOld=engineState<0||offline;
  String engine=engineState<0?"Двигатель: нет данных":engineState==1?"Двигатель работает":"Двигатель заглушён";
  diagram.updateFields(doors,offline,doorOld,lock,lockOld,guard,guardOld,engineState,engineOld,engine);
  renderAutostart(independent);renderCarMetrics(nativeHa,wall);
  ArrayList<String> cached=new ArrayList<>();if(valid(guard)&&guardOld)cached.add("охрана");if(valid(lock)&&lockOld)cached.add("замок");if(engineState>=0&&engineOld)cached.add("двигатель");if(doorsCached)cached.add("двери");
  for(int i=0;i<CAR_DEFAULTS.length;i++){JSONObject e=slotEntity(slotKey(true,i));if(e!=null&&diagramMetricOld(e.optString("entity_id"),nativeHa,wall)&&!"—".equals(slotValue(slotKey(true,i),true)))cached.add(slotLabel(slotKey(true,i),true));}
  String summary=doorStatusSummary(open,known,!nativeHa&&doorsCached);
  String note=nativeHa?(!offline&&!cached.isEmpty()?"Часть данных не обновлялась":""):offline||!cached.isEmpty()?"Данные неактуальны":"";
  String shown=summary.isEmpty()?note:note.isEmpty()?summary:summary+" · "+note;doorSummary.setText(shown);doorSummary.setVisibility(shown.isEmpty()?View.GONE:View.VISIBLE);doorSummary.setTextColor(nativeHa&&!open.isEmpty()?amber:!note.isEmpty()?neutral:open.isEmpty()?(known==6?good:neutral):amber);
 }
 void vehicleStateLabel(TextView view,String text,boolean live){
  if(view==null)return;
  if(!android.text.TextUtils.equals(view.getText(),text))view.setText(text);
  view.setTextColor(live?MainActivity.TEXT:MainActivity.MUTED);
 }
 /** Keep the existing primary controls reachable when the bottom bar consumes a short landscape viewport. */
 private void layoutPrimaryActions(FoldPanes panes){
  if(!attached||panes==null||a.dashboardPanes!=panes||actions==null||primaryActionRow==null||compactPrimaryActions==null)return;
  boolean compact=a.wide()&&a.navigation!=null&&!a.navigation.rail&&panes.getHeight()>0
      &&panes.getHeight()<a.dp(SHORT_PRIMARY_BODY_DP)&&!VehicleProfiles.drafting(p);
  boolean tight=compact&&panes.getHeight()<a.dp(TIGHT_PRIMARY_BODY_DP);
  PrimaryActionLayout layout=tight?PrimaryActionLayout.TIGHT:compact?PrimaryActionLayout.COMPACT:PrimaryActionLayout.STANDARD;
  LinearLayout parent=compact?compactPrimaryActions:actions;
  boolean move=primaryActionRow.getParent()!=parent;
  panes.tightPrimaryInset(tight);
  if(!move&&primaryActionLayout==layout)return;
  a.cancelHolds(primaryActionRow);
  if(move){
   if(primaryActionRow.getParent() instanceof ViewGroup)((ViewGroup)primaryActionRow.getParent()).removeView(primaryActionRow);
   compactPrimaryActions.setVisibility(compact?View.VISIBLE:View.GONE);
   parent.addView(primaryActionRow,compact?0:Math.min(normalPrimaryIndex,parent.getChildCount()));
  }
  primaryActionLayout=layout;
  for(int i=0;i<primaryActionRow.getChildCount();i++){
   Button tile=(Button)primaryActionRow.getChildAt(i);
   // Remove only vertical chrome when the measured body is very short. A smaller
   // body still scrolls rather than reducing the target or truncating the label.
   int min=a.dp(tight?DesignTokens.TOUCH:compact?56:92),verticalPadding=a.dp(tight?0:compact?5:10);
   LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)tile.getLayoutParams();
   lp.topMargin=lp.bottomMargin=a.dp(tight?0:DesignTokens.CARD_MARGIN);
   tile.setLayoutParams(lp);
   tile.setMinHeight(min);tile.setMinimumHeight(min);tile.setPadding(a.dp(8),verticalPadding,a.dp(8),verticalPadding);
   android.graphics.drawable.Drawable[] drawables=tile.getCompoundDrawablesRelative();
   android.graphics.drawable.Drawable icon=drawables[1]!=null?drawables[1]:drawables[0];
   if(icon!=null){
    int size=a.dp(compact?20:DesignTokens.ICON);icon.setBounds(0,0,size,size);
    tile.setCompoundDrawablesRelative(compact?icon:null,compact?null:icon,null,null);
   }
   tile.setCompoundDrawablePadding(a.dp(5));
  }
 }
 /** Run after measurement, not from inside the hero's layout traversal. */
 void reflowAutostart(FoldPanes panes){
  if(!attached||a.dashboardPanes!=panes||autostartHero==null||autostartShelf==null||diagram==null||autostartHero.getWidth()<=0)return;
  layoutPrimaryActions(panes);
  float density=a.getResources().getDisplayMetrics().density;
  // Use the window's shape, not the width of the one-column Fold panel.
  boolean portrait=UiInsets.availableWidth(a)<=UiInsets.availableHeight(a);
  AutostartLayout.Mode mode=AutostartLayout.mode(Math.round(autostartHero.getWidth()/density),a.getResources().getConfiguration().fontScale,portrait);
  int height=a.dp(AutostartLayout.height(mode,Math.round(panes.controls.getWidth()/density),Math.round(panes.getHeight()/density)));
  boolean changed=mode!=autostartLayout,side=mode==AutostartLayout.Mode.SIDE,stack=mode==AutostartLayout.Mode.STACK,columns=stack||mode==AutostartLayout.Mode.ROW;
  if(changed){
   autostartLayout=mode;
   if(autostartReadout.getParent() instanceof ViewGroup)((ViewGroup)autostartReadout.getParent()).removeView(autostartReadout);
   autostartHero.setOrientation(side?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
   autostartReadout.setOrientation(columns?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
   autostartReadout.setPadding(a.dp(columns?2:12),a.dp(columns?1:4),a.dp(columns?2:12),a.dp(columns?3:8));
   for(TextView view:new TextView[]{ignitionStatus,engineStatus,remoteStatus}){
    view.setTextSize(columns?13:14);view.setGravity(columns?Gravity.CENTER:Gravity.START);view.setIncludeFontPadding(!columns);
    view.setPadding(a.dp(columns?2:0),a.dp(columns?2:3),a.dp(columns?2:0),a.dp(columns?2:3));
    view.setLayoutParams(columns?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2));
   }
   autostartShelf.setVisibility(mode==AutostartLayout.Mode.SHELF?View.VISIBLE:View.GONE);
   if(mode==AutostartLayout.Mode.SHELF)autostartShelf.addView(autostartReadout,new LinearLayout.LayoutParams(-1,-2));
   else if(stack)heroCar.addView(autostartReadout,new LinearLayout.LayoutParams(-1,-2));
   else autostartHero.addView(autostartReadout,side?0:1,new LinearLayout.LayoutParams(side?a.dp(200):-1,-2));
  }
  LinearLayout.LayoutParams d=(LinearLayout.LayoutParams)diagram.getLayoutParams();
  if(changed||d.height!=height){d.width=side?0:-1;d.weight=side?1:0;d.height=height;diagram.setLayoutParams(d);}
  if(changed)renderAutostart(displayedAutostart());
 }
 void autostartLabel(TextView view,String title,String full,String compact,boolean live){
  String accessible=title+" · "+full;
  boolean row=autostartLayout==AutostartLayout.Mode.ROW;
  boolean stack=autostartLayout==AutostartLayout.Mode.STACK;
  vehicleStateLabel(view,row||stack?title+"\n"+(stack?full:compact):accessible,live);
  CharSequence description=row||stack?accessible:null;
  if(!android.text.TextUtils.equals(view.getContentDescription(),description))view.setContentDescription(description);
 }
 void renderAutostart(AutostartState state){
  ui.removeCallbacks(autostartTick);
  if(autostartReadout==null)return;
  extendWasEnabled=ExtraVehicleActions.enabled(this,"autolaunch_extend");
  Boolean ignition=state.connected?state.ignition:null,running=state.connected?state.running:null;
  AutostartState.Phase phase=state.connected?state.phase:AutostartState.Phase.UNKNOWN;
  String key=ignition==null?"нет данных":ignition?"включено":"выключено";
  String motor=running==null?"нет данных":running?"работает":"заглушён";
  if(phase==AutostartState.Phase.UNKNOWN&&state.activeMinuteTimer())phase=AutostartState.Phase.ON; // presentation only
  String timer=phase==AutostartState.Phase.ON?AutostartState.timer(state.seconds,state.minutes):"";
  String remote=phase==AutostartState.Phase.STARTING?"запускается":phase==AutostartState.Phase.ON?
    timer.isEmpty()?"активен · время неизвестно":"активен · "+timer:phase==AutostartState.Phase.OFF?"выключен":"нет данных";
  boolean estimated=state.connected&&phase==AutostartState.Phase.UNKNOWN&&state.seconds!=null;
  if(estimated)remote="по расчёту осталось "+AutostartState.timer(state.seconds,null);
  if(state.connected&&state.readiness==AutostartState.Readiness.BLOCKED&&phase!=AutostartState.Phase.ON)remote+=" · запуск недоступен";
  if(state.readiness==AutostartState.Readiness.UNKNOWN&&phase==AutostartState.Phase.OFF)remote+=" · готовность неизвестна";
  if(state.readiness==AutostartState.Readiness.LEGACY&&phase==AutostartState.Phase.OFF&&!a.demo())remote+=" · готовность не передаётся";
  if(state.connected&&phase!=AutostartState.Phase.ON&&state.neutral!=null)remote+=state.neutral?" · нейтраль подготовлена":" · программная нейтраль не активна";
  String remoteShort=phase==AutostartState.Phase.STARTING?"Запускается":phase==AutostartState.Phase.ON?
      (timer.isEmpty()?"Активен · —":timer):phase==AutostartState.Phase.OFF?
      (state.readiness==AutostartState.Readiness.BLOCKED?"Недоступен":"Выключен"):"Нет данных";
  if(estimated)remoteShort="≈ "+AutostartState.timer(state.seconds,null);
  autostartLabel(ignitionStatus,"Зажигание",key,ignition==null?"Нет данных":ignition?"Вкл.":"Выкл.",ignition!=null);
  autostartLabel(engineStatus,"Двигатель",motor,running==null?"Нет данных":running?"Работает":"Заглушён",running!=null);
  autostartLabel(remoteStatus,"Автозапуск",remote,remoteShort,phase!=AutostartState.Phase.UNKNOWN);
  if(attached&&active&&a.resumed&&(state.connected||state.seconds!=null))ui.postDelayed(autostartTick,state.seconds!=null?1000:3000);
 }
 Button draftFinish;
 String connectionIssue="";
 void hideConnectionRecovery(){connectionIssue="";if(connectionHelp!=null)connectionHelp.setVisibility(View.GONE);}
 void showConnectionRecovery(){
  if(!attached||!a.resumed||a.gate.locked||a.demo()||connectionIssue.isEmpty())return;
  String profile=VehicleProfiles.token(p);
  UiDialog sheet=new UiDialog(a).setTitle("Связь с автомобилем").setMessage(connectionIssue).setNegativeButton("Закрыть",null);
  if(!manualRefresh)sheet.setPositiveButton("Обновить данные",(d,k)->{if(VehicleProfiles.current(p,profile)&&attached)manualUpdate();});
  Button settings=null;
  if(!VehicleProfiles.drafting(p)){settings=a.button("Настройки подключения",false);sheet.setView(settings);}
  Dialog dialog=sheet.show();
  if(settings!=null)settings.setOnClickListener(v->{if(!VehicleProfiles.current(p,profile)||!OnlineSettings.canSwitch(a))return;
   dialog.dismiss();OnlineSettings.show(a);a.settingsTrail.addLast("cloud");
  });
 }
 void render(){
  if(!attached||data==null||actions==null)return;
  if(a.extraActionsButton!=null)a.extraActionsButton.setVisibility(ExtraVehicleActions.editorAvailable(this)?View.VISIBLE:View.GONE);
  if(draftFinish!=null)draftFinish.setEnabled(VehicleProfiles.drafting(p)&&ready&&!selected.isEmpty()&&devices.containsKey(selected));syncDisplay();serviceOdometer();if(history!=null&&!history.valid())closeHistory();if(serviceScreen!=null&&!serviceScreen.valid()){serviceScreen.close();serviceScreen=null;}String alias=a.demo()?"":p.getString(VehicleProfiles.TITLE,p.getString(OnlineSettings.external(p)?"external_name":OnlineSettings.direct(p)?"tecel_name":"cloud_name",""));name.setText(alias.isEmpty()?display(selected):alias);if(!a.demo())name.setContentDescription(name.getText()+" · выбрать автомобиль");
  String connection=stateOf("binary_sensor","connection");
  boolean direct=OnlineSettings.direct(p)&&!a.demo();boolean connecting=active&&!blocked&&(rakLive!=null||tecel!=null||external!=null||attempt==0&&a.haConfigured()&&activeNetwork()!=null);
  boolean cloudHeader=!a.demo();
  boolean initialData=direct&&!selected.isEmpty()&&("tecel".equals(OnlineSettings.source(p))?directStartupPending():!tecelSeen.containsKey(selected));
  int dotColor=cloudHeader?LinkStatus.cloudColor(sourceReady(),connecting):LinkStatus.color(ready,connecting,initialData,!direct||tecelFresh(),connection);
  String sourceName=direct?OnlineSettings.label(OnlineSettings.source(p)):"HA";
  String link=cloudHeader?LinkStatus.cloudLabel(sourceName,dotColor)+(direct||dotColor!=LinkStatus.ONLINE?"":(" · "+(backupRoute?"удалённо":"локально"))):ready?("on".equals(connection)?"На связи":"off".equals(connection)?"Авто офлайн":"Связь не подтверждена"):message;
  boolean noData=!a.demo()&&!direct&&(ready&&!RakApiVehicle.available(rakCaps,"vehicle_data_available")
      ||"Нет доступа к данным автомобиля".equals(message));
  if(noData)link="Нет доступа к данным автомобиля";
  boolean lanMissing=!noData&&!a.demo()&&!direct&&!ready&&RakLanPermission.missing(a);
  connectionIssue=!a.resumed||a.demo()?"":noData?"Попросите администратора Home Assistant выдать этому телефону доступ к данным автомобиля.":lanMissing
      ?"Разрешите RAK HA доступ к локальной сети в настройках подключения."
      :dotColor==LinkStatus.OFFLINE?ready?link:(message.isEmpty()?link:message):"";
  connectionHelp.setVisibility(connectionIssue.isEmpty()?View.GONE:View.VISIBLE);
  boolean haHeader=!a.demo()&&!direct;
  long elapsed=SystemClock.elapsedRealtime();
  HaVehicleLink.View vehicleView=vehiclePresenceView(System.currentTimeMillis(),elapsed);
  String inlineRefresh=haManualFeedbackEligible()&&vehicleView.phase!=HaVehicleLink.Phase.OFFLINE?
          haManualFeedback.label(haVehicleScope(),elapsed):"";
  renderHaVehicleLink(vehicleView);
  if(!inlineRefresh.isEmpty()&&(vehicleView.phase==HaVehicleLink.Phase.CHECKING||vehicleView.phase==HaVehicleLink.Phase.EMPTY))
   vehicleLinkStatus.setVisibility(View.GONE);
  long shownTime=!a.demo()?vehicleView.at:last>0?last:snapshot.time;String time="";
  if(shownTime>0){java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("yyyyMMdd",Locale.ROOT);boolean today=day.format(new Date(shownTime)).equals(day.format(new Date()));time=new java.text.SimpleDateFormat(today?"HH:mm":"dd.MM.yyyy HH:mm",Locale.getDefault()).format(new Date(shownTime));}
  String pendingRead=manualRead.phase==ReadRecovery.ManualPhase.LIMITED?" · обновление после ограничения":
   manualRead.phase==ReadRecovery.ManualPhase.DEFERRED?" · обновление в очереди":rakOptionalRecovering?" · переподключение":"";
  if(pendingRead.isEmpty()&&OnlineSettings.external(p)&&DirectCloudApi.cooldown(OnlineSettings.source(p))>0)pendingRead=" · обновления ограничены";
  String statusBase=link+pendingRead;
  String statusText=a.demo()?"Деморежим · имитация данных":!inlineRefresh.isEmpty()?
          statusBase+" · "+inlineRefresh+(time.isEmpty()?"":" · "+time):
          statusBase+(time.isEmpty()?"":(!a.demo()?(vehicleView.report||vehicleView.phase==HaVehicleLink.Phase.OFFLINE?" · статус авто ":vehicleView.exchange?" · последний обмен с авто ":vehicleView.phase==HaVehicleLink.Phase.QUIET?" · последние данные авто ":" · данные авто "):" · ")+time)+(lanMissing?" · нет доступа к локальной сети":"");
  if(!statusText.contentEquals(status.getText())){
   if(inlineRefresh.isEmpty())status.setText(statusText);
   else{
    android.text.SpannableString tone=new android.text.SpannableString(statusText);
    tone.setSpan(new android.text.style.ForegroundColorSpan(MainActivity.MUTED),statusBase.length(),statusText.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    status.setText(tone);
   }
   status.setContentDescription(statusText);
  }
  int statusTone=ready&&dotColor==LinkStatus.ONLINE?MainActivity.ACCENT:MainActivity.MUTED;if(lanMissing)statusTone=MainActivity.WARN;
  if(statusPaletteTone!=statusTone){statusPaletteTone=statusTone;status.setTextColor(statusTone);status.setBackground(a.panel(AppPalette.statusSurface(MainActivity.BG,statusTone),DesignTokens.CARD));}
  if(connectionProgress!=null)connectionProgress.setVisibility(!a.demo()&&dotColor==LinkStatus.CONNECTING?View.VISIBLE:View.GONE);
  if(statusDotColor!=dotColor){statusDotColor=dotColor;GradientDrawable dot=new GradientDrawable();dot.setShape(GradientDrawable.OVAL);dot.setColor(dotColor);dot.setBounds(0,0,a.dp(8),a.dp(8));status.setCompoundDrawables(dot,null,null,null);}



  renderVehicleStatus();
  String waiting=waitingKey();int waitingGroup=waiting.isEmpty()?-1:commandGroup(waiting);
  StringBuilder signature=new StringBuilder(selected).append("|").append(ready).append("|").append(waiting).append("|").append(requests.containsValue("command")).append("|").append(completionAt).append("|").append(p.getBoolean("hold_to_send",true)).append("|").append(cars().toString());
  final int engineAction=engineCommand(),guardAction=guardCommand();final String engineBlock=waiting.isEmpty()?engineUnavailableReason(engineAction):"";signature.append("|").append(engineBlock);signature.append("|").append(manualClosedAction(0)).append("|").append(manualClosedAction(1)).append("|").append(manualClosedAction(2)).append("|").append(manualClosedAction(3));signature.append("|").append(WidgetCommand.busy(a)).append("|").append(manualTecelGuard(0)).append("|").append(manualTecelGuard(1)).append("|").append(engineAction).append("|").append(guardAction).append("|").append(stateOf("binary_sensor","central_lock")).append("|").append(stateOf("binary_sensor","connection"));
  for(String key:KEYS){String id=command(key);signature.append("|").append(id).append(":").append(id!=null&&available(id));}
  signature.append(ExtraVehicleActions.signature(this));
  NativeCachedAutostart offered=visibleNativeAutostart();
  final NativeCachedAutostart engineOffer=offered!=null&&offered.action==engineAction?offered:null;
  boolean nativeChanged=renderedNativeAutostart==null?engineOffer!=null:
      !renderedNativeAutostart.current(engineOffer,System.currentTimeMillis());
  final Object boardChoice=engineAction==AutostartState.START&&OnlineSettings.direct(p)?directHumanStartChoice():null;
  boolean humanChoiceChanged=boardChoice!=renderedDirectHumanChoice;
  boolean rebuild=nativeChanged||humanChoiceChanged||!signature.toString().equals(actionSignature);if(rebuild){renderedDirectHumanChoice=boardChoice;renderedNativeAutostart=engineOffer;actionSignature=signature.toString();actions.removeAllViews();compactPrimaryActions.removeAllViews();compactPrimaryActions.setVisibility(View.GONE);ArrayList<String> ids=cars();if(selected.isEmpty()&&ids.size()>1){Button choose=a.button("Выбрать автомобиль из учётной записи",false);actions.addView(choose);choose.setOnClickListener(v->{if(!OnlineSettings.canChooseVehicle(a))return;final int pickerGen=gen;String[] names=new String[ids.size()];for(int i=0;i<names.length;i++)names[i]=display(ids.get(i));new UiDialog(a).setTitle("Автомобиль").setItems(names,(d,k)->{if(a.cloud!=this||gen!=pickerGen||!OnlineSettings.canChooseVehicle(a)||!selected.isEmpty()||!devices.containsKey(ids.get(k)))return;closeHistory();if(serviceScreen!=null){serviceScreen.close();serviceScreen=null;}if(serviceBanner!=null)serviceBanner.hide();clearAction();resetWaitingVisual();selected=ids.get(k);displayedMetrics.clear();p.edit().putString("cloud_device",selected).apply();if("tecel".equals(OnlineSettings.source(p))){settingsReadResult=null;finishManual(false,null);disconnect("Подключение");tecelRaw.clear();tecelSeen.clear();tecelFields.clear();states.clear();entities.clear();last=0;if(active)connect();}VehicleWidgets.clear(a);render();}).show();});}
  boolean hold=p.getBoolean("hold_to_send",true);LinearLayout row=new LinearLayout(a);row.setBaselineAligned(false);normalPrimaryIndex=actions.getChildCount();actions.addView(row);primaryActionRow=row;primaryActionLayout=PrimaryActionLayout.STANDARD;
  for(int n=0;n<2;n++){final int group=n;final int k=n==0?engineAction:guardAction;final int fallback=n==0?2:0;Button b=a.tile(k>=0?k:fallback);b.setText(dynamicLabel(group,k));b.setContentDescription(k>=0?LABELS[k]:(group==0?"Автозапуск":"Состояние охраны неизвестно"));if(group==0&&!engineBlock.isEmpty())b.setContentDescription("Автозапуск недоступен: "+engineBlock);boolean enabled=k>=0&&usableCommand(k);b.setEnabled(enabled);b.setAlpha(enabled?1f:.45f);
   android.graphics.drawable.Drawable icon=b.getCompoundDrawables()[1];if(icon!=null)icon.setTint(k<0?MainActivity.MUTED:MainActivity.ACCENT);if(enabled&&k>=0){int tone=MainActivity.ACCENT;android.graphics.drawable.GradientDrawable surface=a.panel(DesignTokens.tint(MainActivity.PANEL,tone,12),DesignTokens.BUTTON);surface.setStroke(a.dp(1),DesignTokens.tint(MainActivity.BORDER,tone,30));b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(a.ripple()),surface,null));}
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.CARD_MARGIN));row.addView(b,lp);int previous=n==0?animatedEngine:animatedGuard;if((startup==null||startup.disposed)&&previous>=0&&k>=0&&previous!=k&&enabled&&(n!=completionGroup||SystemClock.uptimeMillis()-completionAt>=HoldButton.COMPLETION_MS))MotionUi.state(b);if(n==0)animatedEngine=k;else animatedGuard=k;
   HoldButton tile=(HoldButton)b;NativeCachedAutostart confirmedChoice=group==0?engineOffer:null;
   if(k<0)tile.configure(false,()->{},()->{});
   else tile.configure(hold,()->invoke(KEYS[k],LABELS[k],false,group,k,true,confirmedChoice,group==0?boardChoice:null),
      ()->invoke(KEYS[k],LABELS[k],true,group,k,true,confirmedChoice,group==0?boardChoice:null));
   if(group==waitingGroup){tile.setEnabled(false);tile.setAlpha(1f);tile.setText(waitingLabel(waiting));tile.setTextColor(MainActivity.ACCENT);tile.setContentDescription(waitingLabel(waiting)+" Ожидаем изменения состояния автомобиля");GradientDrawable surface=a.panel(AppPalette.statusSurface(MainActivity.PANEL,MainActivity.ACCENT,12),DesignTokens.BUTTON);surface.setStroke(a.dp(1),MainActivity.ACCENT);tile.setBackground(surface);tile.showCommandWaiting(waitingSince>0?waitingSince:SystemClock.uptimeMillis());}
   else if(waitingGroup<0&&group==completionGroup)tile.showCommandCompletion(completionAt);
  }
  layoutPrimaryActions(a.dashboardPanes);
  ExtraVehicleActions.render(this,actions,hold);
  if(!engineBlock.isEmpty())actions.addView(a.text("Автозапуск: "+engineBlock,12,MainActivity.MUTED));
  actions.addView(a.text(!waiting.isEmpty()?"Ожидаем результат команды…":hold?"Касание — подтверждение · удержание 1 с — отправка":"Касание — подтверждение команды",12,MainActivity.MUTED));actions.addView(a.text("Не запускайте двигатель в закрытом помещении.",12,MainActivity.MUTED));if(!a.demo()&&!OnlineSettings.direct(p))actions.addView(a.text("Показания получены от HA; физическое состояние автомобиля не подтверждено.",12,MainActivity.MUTED));if(a.demo())DemoSession.controls(a,actions);}
  if(data.getVisibility()==View.VISIBLE)renderDashboard();renderHeroMetrics();if(startup!=null)startup.rendered(startupResolved(),startupStage());publishWidget();a.consumeWidgetAction();if(a.serviceButton!=null)a.serviceButton.setVisibility(selected.isEmpty()?View.GONE:View.VISIBLE);if(a.scenarioButton!=null)a.scenarioButton.setVisibility(scenarios.available()?View.VISIBLE:View.GONE);if(serviceBanner!=null)serviceBanner.refresh();
 }
 static final String[][] METRICS={
 {"battery_voltage","Аккумулятор","0","sensor"},{"fuel_level","Топливо","0","sensor"},{"fuel_percent","Топливо (%)","0","sensor"},{"odometer","Пробег","0","sensor"},{"speed","Скорость","0","sensor"},{"rpm","Обороты","0","sensor"},
 {"temperature","Температура салона","1","sensor"},{"outside_temperature","Температура снаружи","1","sensor"},{"engine_temperature","Температура двигателя","1","sensor"},
 {"gsm_level","Уровень сигнала GSM","2","sensor"},{"sim_vendor","Оператор SIM","2","sensor"},{"sim_balance","Баланс SIM","2","sensor"},{"sim_1_vendor","Оператор SIM 1","2","sensor"},{"sim_2_vendor","Оператор SIM 2","2","sensor"},{"sim_1_balance","Баланс SIM 1","2","sensor"},{"sim_2_balance","Баланс SIM 2","2","sensor"},
 {"gps","Координаты GPS","3","binary_sensor"},{"satellites","Спутники","3","sensor"},{"gnss_speed","Скорость GPS","3","sensor"},{"altitude","Высота","3","sensor"},{"azimuth","Азимут","3","sensor"},
 {"doors","Двери (общий датчик)","4","binary_sensor"},{"siren","Сирена","4","binary_sensor"},{"driver_door","Дверь водителя","4","binary_sensor"},{"front_pass_door","Передняя правая","4","binary_sensor"},{"rear_left_door","Задняя левая","4","binary_sensor"},{"rear_right_door","Задняя правая","4","binary_sensor"},{"hood","Капот","4","binary_sensor"},{"trunk","Багажник","4","binary_sensor"},{"central_lock","Центральный замок","4","binary_sensor"},{"guard","Охрана","4","binary_sensor"},{"alarm","Тревога","4","binary_sensor"},{"ignition","Зажигание","4","binary_sensor"},{"engine_running","Двигатель работает","4","binary_sensor"},{"parking_brake","Стояночный тормоз","4","binary_sensor"},{"engine_block","Блокировка двигателя","4","binary_sensor"},{"service_mode","Сервисный режим","4","binary_sensor"},{"search","Поиск автомобиля","4","binary_sensor"},
 {"driver_seat_heating","Подогрев водителя","5","sensor"},{"front_pass_seat_heating","Подогрев пассажира","5","sensor"},{"rear_left_seat_heating","Подогрев задний левый","5","sensor"},{"rear_right_seat_heating","Подогрев задний правый","5","sensor"},{"front_window_heating","Обогрев лобового стекла","5","sensor"},{"rear_window_heating","Обогрев заднего стекла","5","sensor"},{"mirror_heating","Обогрев зеркал","5","sensor"},{"wheel_heating","Обогрев руля","5","sensor"},
 {"connection","Связь с автомобилем","6","binary_sensor"},{"last_device_exchange_time","Обмен с автомобилем","6","sensor"},{"last_update","Обновление данных","6","sensor"},{"serial_no","Серийный номер","6","sensor"},{"latitude","Широта","3","sensor"},{"longitude","Долгота","3","sensor"}
 };
 String[] metric(JSONObject e){String id=e.optString("entity_id"),uid=e.optString("unique_id");if(RakSensorCatalog.extra(id)||CustomSensors.custom(id))return null;String[] found=null;for(String[] m:METRICS){if(id.startsWith(m[3]+".")&&(uid.endsWith("_"+m[0])||id.endsWith("_"+m[0]))&&(found==null||m[0].length()>found[0].length()))found=m;}return found;}
 boolean valid(String s){return s!=null&&!s.trim().isEmpty()&&!"unknown".equalsIgnoreCase(s)&&!"unavailable".equalsIgnoreCase(s)&&!"null".equalsIgnoreCase(s)&&!"none".equalsIgnoreCase(s);}
 String metricValue(JSONObject s,String[] m){String v=s.optString("state","");if(m!=null&&RakApiVehicle.textField(m[0])){if(RakApiVehicle.timeField(m[0]))try{return java.time.OffsetDateTime.parse(v).atZoneSameInstant(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"));}catch(java.time.DateTimeException ignored){}return v;}if(m!=null&&"binary_sensor".equals(m[3])){
  if(!"on".equals(v)&&!"off".equals(v))return v;boolean on="on".equals(v);String k=m[0];
  if("doors".equals(k))return on?"Открыты":"Закрыты";if("siren".equals(k))return on?"Включена":"Выключена";
  if(k.contains("door")||"hood".equals(k)||"trunk".equals(k)||"central_lock".equals(k))return on?"Открыт":"Закрыт";
  if("connection".equals(k))return independentTecel()?LinkStatus.sessionLabel(v):on?"На связи":"Нет связи";if("gps".equals(k))return on?"Актуальны":"Неактуальны";if("guard".equals(k))return on?"Включена":"Выключена";if("alarm".equals(k))return on?"Тревога":"Нет тревоги";return on?"Вкл.":"Выкл.";
 }JSONObject at=s.optJSONObject("attributes");String u=at==null?"":at.optString("unit_of_measurement","");if(m!=null&&"odometer".equals(m[0])){JSONObject e=entities.get(s.optString("entity_id",""));java.math.BigDecimal km=ServicePolicy.odometer(v,u,e!=null&&"prizrak".equals(e.optString("platform"))&&e.optString("unique_id").matches("prizrak_.+_odometer"));if(km!=null)return SensorPrecisionSettings.withUnit(p,metricScope(),"odometer",km.toPlainString(),"км");}if(m==null||"sensor".equals(m[3])&&!m[0].contains("vendor")&&!m[0].contains("heating"))v=SensorPrecisionSettings.number(p,metricScope(),m==null?s.optString("entity_id",""):m[0],v,u);return v+(valid(u)?" "+u:"");}
 int metricIcon(String[] m){if(m==null)return R.drawable.ic_nav_inbox;String k=m[0];if(k.contains("temperature"))return R.drawable.ic_temperature;if(k.contains("heating"))return R.drawable.ic_heat;if(k.equals("battery_voltage"))return R.drawable.ic_battery;if(k.equals("fuel_level"))return R.drawable.ic_fuel;if(k.equals("gsm_level")||k.equals("connection"))return R.drawable.ic_signal;if(k.contains("door")||k.equals("hood")||k.equals("trunk"))return R.drawable.ic_nav_car;if(k.equals("guard")||k.equals("central_lock"))return R.drawable.ic_lock;if(k.equals("siren"))return R.drawable.ic_alarm;if(k.equals("rpm")||k.equals("ignition"))return R.drawable.ic_engine;if(k.equals("gps")||k.equals("latitude")||k.equals("longitude"))return R.drawable.ic_map_pin;if(k.equals("satellites"))return R.drawable.ic_satellite;return R.drawable.ic_gauge;}
 final HashMap<String,String> displayedMetrics=new HashMap<>();
 void animateMetric(TextView view,String key,boolean stale){String value=view.getText().toString()+"|"+stale;String before=displayedMetrics.put(key,value);if(before!=null&&!before.equals(value)&&MotionUi.enabled()&&(startup==null||startup.disposed)){view.setAlpha(.65f);view.animate().alpha(1f).setDuration(180).start();}}
 void renderHeroMetrics(){
  if(heroMetrics==null)return;int columns=metricColumns(heroMetrics);String layout=metricScope()+columns;
  // Do not reconstruct touch targets on each incoming telemetry event.
  if(!layout.equals(heroLayoutKey)||heroCards.size()!=HERO_COUNT){
   cancelMetricHolds();heroLayoutKey=layout;heroMetrics.removeAllViews();heroCards.clear();heroIcons.clear();heroValues.clear();heroLabels.clear();LinearLayout row=null;
   for(int i=0;i<HERO_COUNT;i++){final int index=i;if(i%columns==0){row=new LinearLayout(a);row.setBaselineAligned(false);heroMetrics.addView(row);}
    LinearLayout card=a.vertical();card.setBackground(a.panel(MainActivity.BG,DesignTokens.CARD));card.setPadding(a.dp(10),a.dp(6),a.dp(10),a.dp(6));card.setMinimumHeight(a.dp(82));card.setTag(i);
    ImageView im=new ImageView(a);card.addView(im,new LinearLayout.LayoutParams(a.dp(20),a.dp(20)));TextView val=a.text("",21,MainActivity.TEXT);val.setTypeface(null,Typeface.BOLD);val.setMaxLines(2);val.setEllipsize(android.text.TextUtils.TruncateAt.END);card.addView(val);TextView label=a.text("",11,MainActivity.MUTED);label.setMaxLines(2);label.setEllipsize(android.text.TextUtils.TruncateAt.END);card.addView(label);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);int margin=a.dp(DesignTokens.CARD_MARGIN);lp.setMargins(margin,margin,margin,margin);row.addView(card,lp);heroCards.add(card);heroIcons.add(im);heroValues.add(val);heroLabels.add(label);
    card.setOnTouchListener(heroMetricHold);card.setOnClickListener(v->openSlotHistory(false,index));card.setOnLongClickListener(v->{pickSlot(false,index);return true;});
   }
   if(HERO_COUNT%columns!=0)for(int i=HERO_COUNT%columns;i<columns;i++){LinearLayout.LayoutParams filler=new LinearLayout.LayoutParams(0,1,1);int margin=a.dp(DesignTokens.CARD_MARGIN);filler.setMargins(margin,0,margin,0);row.addView(new View(a),filler);}
   heroAge=a.text("Данные неактуальны",12,MainActivity.MUTED);heroMetrics.addView(heroAge);
  }
  boolean anyStale=false;for(int i=0;i<HERO_COUNT;i++){String key=slotKey(false,i),value=slotValue(key,false),label=slotLabel(key,false);JSONObject source=slotEntity(key);boolean muted="—".equals(value)||source==null||showAgeWarning(source.optString("entity_id"));if(source!=null&&showAgeWarning(source.optString("entity_id"))&&!"—".equals(value))anyStale=true;ImageView im=heroIcons.get(i);int icon=slotIcon(key);if(!Integer.valueOf(icon).equals(im.getTag())){im.setImageResource(icon);im.setTag(icon);}im.setColorFilter(muted?MainActivity.MUTED:MainActivity.ACCENT);
   TextView val=heroValues.get(i);if(!value.contentEquals(val.getText()))val.setText(value);val.setTextColor(muted?MainActivity.MUTED:MainActivity.TEXT);animateMetric(val,"hero:"+i+":"+key,muted);TextView title=heroLabels.get(i);if(!label.contentEquals(title.getText()))title.setText(label);heroCards.get(i).setContentDescription(label+", "+value+". Удерживайте для выбора датчика");
  }heroAge.setVisibility(anyStale?View.VISIBLE:View.GONE);
 }
 boolean hiddenMetric(JSONObject e){String id=e.optString("entity_id"),uid=e.optString("unique_id");if("rak_v1".equals(e.optString("platform"))){String[] spec=metric(e);return spec!=null&&("6".equals(spec[2])||"sim_vendor".equals(spec[0])||"sim_balance".equals(spec[0]));}if(id.startsWith("sensor.")){for(String key:new String[]{"sim_vendor","sim_balance","sim_1_vendor","sim_2_vendor","sim_1_balance","sim_2_balance"})if(uid.endsWith("_"+key)||id.endsWith("_"+key))return true;}return id.startsWith("binary_sensor.")&&(uid.endsWith("_connection")||id.endsWith("_connection"));}
 int metricColumns(View panel){int width=panel.getWidth();if(width<=0&&panel.getParent() instanceof View)width=((View)panel.getParent()).getWidth();if(width<=0)return 2;return width<a.dp(250)?1:width>=a.dp(510)?3:2;}
 double[] mapCoordinates(){if(!a.demo()&&!OnlineSettings.direct(p)&&(!ready||!RakApiVehicle.available(rakCaps,"location_available")))return null;if(!a.demo()&&OnlineSettings.direct(p)&&(!ready||!fieldFresh("latitude")||!fieldFresh("longitude")))return null;JSONObject lat=states.get(exactSensor("latitude")),lon=states.get(exactSensor("longitude"));return lat==null||lon==null?null:VehicleMap.coordinates(lat.optString("state",""),lon.optString("state",""));}
 // Read-only inventory of every registered sensor for the selected vehicle.
 // Preserve the familiar top sections and map; append the restored groups below.
 boolean dashboardSensor(JSONObject e){return slotSensor(e);}
 static final String[] DASHBOARD_GROUPS={"Навигация","Безопасность и двери","Комфорт и обогрев","Показатели автомобиля","Температура","Мобильная связь","Дополнительные данные GPS","Другие датчики","Информация об автомобиле","Пользовательские датчики"};
 int dashboardGroup(String[] m){if(m==null)return 7;switch(Integer.parseInt(m[2])){case 0:return 3;case 1:return 4;case 2:return 5;case 3:return Arrays.asList("gps","satellites","latitude","longitude").contains(m[0])?0:6;case 4:return 1;case 5:return 2;case 6:return 8;default:return 7;}}
 int sensorGroup(JSONObject e){if(CustomSensors.custom(e.optString("entity_id")))return 9;return "tecel_extra".equals(e.optString("platform"))?e.optInt("catalog_group",7):dashboardGroup(metric(e));}
 String dashboardLabel(JSONObject e,JSONObject s,String[] m){
  String name=m==null?label(e,s):m[1];String id=e.optString("entity_id");
  if(CustomSensors.custom(id))return name;
  if(s!=null&&"unverified".equals(s.optString("quality"))&&RakSensorCatalog.extra(id))return name+" · не подтверждено";
  if(s!=null&&valid(s.optString("state",""))&&displayStale(id))return name+" · неактуально";
  if(RakSensorCatalog.extra(id)&&s!=null&&"unverified".equals(s.optString("quality")))return name+" · не подтверждено";
  return name;
 }
 String dashboardValue(JSONObject e,JSONObject s,String[] m){if(s==null||!valid(s.optString("state","")))return "—";String raw=s.optString("state","");
  if(CustomSensors.custom(e.optString("entity_id"))){CustomSensors.Definition d=customSensors.get(e.optString("entity_id"));return d==null?"—":customSensors.format(d,raw);}
  if("text".equals(e.optString("catalog_kind")))return raw;
  if(m==null&&!"number".equals(e.optString("catalog_kind"))&&e.optString("entity_id").startsWith("sensor."))return raw+(CustomSensors.unit(s).isEmpty()?"":" "+CustomSensors.unit(s));
  if(m!=null&&"odometer".equals(m[0])){JSONObject at=s.optJSONObject("attributes");String u=at==null?"":at.optString("unit_of_measurement","");java.math.BigDecimal km=ServicePolicy.odometer(raw,u,"prizrak".equals(e.optString("platform"))&&e.optString("unique_id").matches("prizrak_.+_odometer"));if(km!=null)return SensorPrecisionSettings.withUnit(p,metricScope(),"odometer",km.toPlainString(),"км");}if(m!=null)return metricValue(s,m);
  String id=e.optString("entity_id");if(id.startsWith("binary_sensor.")){if("on".equals(raw))return "Вкл.";if("off".equals(raw))return "Выкл.";}
  if(id.startsWith("device_tracker.")){if("home".equals(raw))return "Дома";if("not_home".equals(raw))return "Вне дома";}
  return metricValue(s,null);
 }
 String groupPreference(int group){return visibilityPref()+":group:"+group;}
 boolean dashboardGroupExpanded(int group){return p.getBoolean(groupPreference(group),true);}
 final HashMap<Integer,View> dashboardHeaders=new HashMap<>();
 final HashMap<Integer,LinearLayout> dashboardGroups=new HashMap<>();
 LinearLayout addDashboardGroup(int group,int count,int margin){
  String key=groupPreference(group),title=DASHBOARD_GROUPS[group];
  LinearLayout header=new LinearLayout(a);header.setGravity(Gravity.CENTER_VERTICAL);
  header.setMinimumHeight(a.dp(48));header.setPadding(a.dp(12),a.dp(8),a.dp(12),a.dp(8));
  header.setBackground(a.panel(MainActivity.PANEL,DesignTokens.CARD));
  LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.setMargins(margin,a.dp(DesignTokens.GAP),margin,margin);data.addView(header,hp);
  ImageView icon=new ImageView(a);icon.setImageResource(new int[]{R.drawable.ic_map_pin,R.drawable.ic_lock,R.drawable.ic_heat,R.drawable.ic_gauge,R.drawable.ic_temperature,R.drawable.ic_signal,R.drawable.ic_satellite,R.drawable.ic_nav_inbox,R.drawable.ic_gauge,R.drawable.ic_gauge}[group]);icon.setColorFilter(MainActivity.ACCENT);
  header.addView(icon,new LinearLayout.LayoutParams(a.dp(20),a.dp(20)));
  TextView label=a.text(title,15,MainActivity.TEXT);label.setTypeface(null,Typeface.BOLD);label.setPadding(a.dp(10),0,a.dp(6),0);
  header.addView(label,new LinearLayout.LayoutParams(0,-2,1));
  TextView number=a.text(String.valueOf(count),12,MainActivity.MUTED);number.setPadding(0,0,a.dp(10),0);header.addView(number);
  TextView arrow=a.text("",18,MainActivity.ACCENT);header.addView(arrow);
  LinearLayout body=a.vertical();data.addView(body);boolean expanded=dashboardGroupExpanded(group);
  body.setVisibility(expanded?View.VISIBLE:View.GONE);arrow.setText(expanded?"⌃":"⌄");
  header.setContentDescription(title+", "+count+". "+(expanded?"Свернуть":"Раскрыть"));
  header.setFocusable(true);header.setOnClickListener(v->{
   if(!key.equals(groupPreference(group)))return;
   boolean open=body.getVisibility()!=View.VISIBLE;
   p.edit().putBoolean(key,open).apply();
   if(MotionUi.enabled())android.transition.TransitionManager.beginDelayedTransition(data,new android.transition.AutoTransition().setDuration(180));
   body.setVisibility(open?View.VISIBLE:View.GONE);arrow.setText(open?"⌃":"⌄");
   header.setContentDescription(title+", "+count+". "+(open?"Свернуть":"Раскрыть"));
  });
  dashboardHeaders.put(group,header);dashboardGroups.put(group,body);
  return body;
 }
 String dashboardLayout="";final HashMap<String,TextView> dashboardRows=new HashMap<>(),dashboardLabels=new HashMap<>();final HashMap<String,ImageView> dashboardIcons=new HashMap<>();TextView dashboardAge;Button dashboardMap;
 void renderDashboard(){
  ArrayList<JSONObject> ss=new ArrayList<>();for(JSONObject e:displayEntities())if(dashboardSensor(e)&&!hiddenRakSensor(e))ss.add(e);
  Collections.sort(ss,(x,y)->{String[] mx=metric(x),my=metric(y);int ix=mx==null?999:Arrays.asList(METRICS).indexOf(mx),iy=my==null?999:Arrays.asList(METRICS).indexOf(my);int order=Integer.compare(ix,iy);return order!=0?order:x.optString("entity_id").compareTo(y.optString("entity_id"));});
  boolean stale=false;for(JSONObject e:ss){String id=e.optString("entity_id");if(showAgeWarning(id)&&displayState(id)!=null&&valid(displayState(id).optString("state",""))){stale=true;break;}}int columns=metricColumns(data);StringBuilder layout=new StringBuilder(metricScope()).append(columns).append("|").append(mapCoordinates()!=null).append("|").append(HistoryScreen.sensorAllowed(this)).append("|").append(sensorInventoryPresentation()).append("|").append(VehicleProfiles.drafting(p)).append("|").append(selected.isEmpty()).append("|").append(ss.isEmpty()&&ready);for(JSONObject e:ss)layout.append("|").append(e.optString("entity_id"));
  if(layout.toString().equals(dashboardLayout)&&dashboardAge!=null){dashboardAge.setVisibility(stale?View.VISIBLE:View.GONE);for(JSONObject e:ss){String id=e.optString("entity_id");TextView val=dashboardRows.get(id);if(val==null)continue;String[] m=metric(e);JSONObject s=displayState(id);String value=dashboardValue(e,s,m);boolean muted=showAgeWarning(id)||"—".equals(value);if(!value.contentEquals(val.getText()))val.setText(value);val.setTextColor(muted?MainActivity.MUTED:MainActivity.TEXT);dashboardIcons.get(id).setColorFilter(muted?MainActivity.MUTED:MainActivity.ACCENT);TextView title=dashboardLabels.get(id);String label=dashboardLabel(e,s,m);if(!label.contentEquals(title.getText()))title.setText(label);animateMetric(val,"all:"+id,muted);}return;}
  dashboardLayout=layout.toString();android.transition.TransitionManager.endTransitions(data);data.removeAllViews();dashboardRows.clear();dashboardLabels.clear();dashboardIcons.clear();dashboardHeaders.clear();dashboardGroups.clear();dashboardAge=a.text("Данные неактуальны",13,MainActivity.MUTED);data.addView(dashboardAge);dashboardAge.setVisibility(stale&&!ss.isEmpty()?View.VISIBLE:View.GONE);
  if(sensorInventoryPresentation()){Button visibility=a.button("Настроить датчики",false);LinearLayout.LayoutParams vp=new LinearLayout.LayoutParams(-1,-2);vp.setMargins(a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.GAP),a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.GAP));data.addView(visibility,vp);visibility.setOnClickListener(v->sensorVisibility());}
  if(!selected.isEmpty()&&!VehicleProfiles.drafting(p)){Button custom=a.button("Пользовательские датчики",false);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.setMargins(a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.GAP),a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.GAP));data.addView(custom,cp);custom.setOnClickListener(v->CustomSensorScreen.show(this));}
  boolean mapAdded=false;int visible=0;int cardMargin=a.dp(DesignTokens.CARD_MARGIN);for(int group=0;group<DASHBOARD_GROUPS.length;group++){int n=0;LinearLayout row=null,body=null;
   int count=0;for(JSONObject e:ss)if(sensorGroup(e)==group)count++;
   if(count==0)continue;
   for(JSONObject e:ss){String[] m=metric(e);if(sensorGroup(e)!=group)continue;
    String id=e.optString("entity_id");JSONObject s=displayState(id);String value=dashboardValue(e,s,m);boolean muted=showAgeWarning(id)||"—".equals(value);
    if(n==0)body=addDashboardGroup(group,count,cardMargin);
    if(n%columns==0){row=new LinearLayout(a);row.setBaselineAligned(false);body.addView(row);}LinearLayout card=a.vertical();GradientDrawable bg=new GradientDrawable();bg.setColor(MainActivity.PANEL);bg.setCornerRadius(a.dp(DesignTokens.CARD));card.setBackground(bg);card.setPadding(a.dp(9),a.dp(5),a.dp(9),a.dp(5));card.setMinimumHeight(a.dp(70));
    ImageView im=new ImageView(a);im.setImageResource(CustomSensors.custom(id)?slotIcon(id):metricIcon(m));im.setColorFilter(muted?MainActivity.MUTED:MainActivity.ACCENT);card.addView(im,new LinearLayout.LayoutParams(a.dp(18),a.dp(18)));TextView val=a.text(value,19,muted?MainActivity.MUTED:MainActivity.TEXT);val.setTypeface(null,Typeface.BOLD);card.addView(val);animateMetric(val,"all:"+id,muted);TextView title=a.text(dashboardLabel(e,s,m),12,MainActivity.MUTED);card.addView(title);dashboardRows.put(id,val);dashboardLabels.put(id,title);dashboardIcons.put(id,im);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(cardMargin,cardMargin,cardMargin,cardMargin);row.addView(card,lp);if(CustomSensors.custom(id))card.setOnClickListener(v->CustomSensorScreen.edit(this,id));else if(HistoryScreen.sensorAllowed(this)&&HistoryScreen.sensorField(this,id))card.setOnClickListener(v->HistoryScreen.sensor(this,id));n++;
   }if(n%columns!=0)for(int i=n%columns;i<columns;i++){LinearLayout.LayoutParams filler=new LinearLayout.LayoutParams(0,1,1);int margin=a.dp(DesignTokens.CARD_MARGIN);filler.setMargins(margin,0,margin,0);row.addView(new View(a),filler);}
   visible+=n;if(group==0&&n>0){mapAdded=true;Button map=DashboardButtons.map(a,mapCoordinates()!=null);LinearLayout.LayoutParams mapParams=new LinearLayout.LayoutParams(-1,-2);mapParams.setMargins(cardMargin,cardMargin,cardMargin,cardMargin);body.addView(map,mapParams);map.setOnClickListener(v->{double[] coordinates=mapCoordinates();if(coordinates!=null){if(a.demo())DemoSession.map(a);else VehicleMap.open(a,coordinates);}});}
  }
  if(!mapAdded&&mapCoordinates()!=null){Button map=DashboardButtons.map(a,true);data.addView(map);map.setOnClickListener(v->{double[] coordinates=mapCoordinates();if(coordinates!=null){if(a.demo())DemoSession.map(a);else VehicleMap.open(a,coordinates);}});}
  if(visible==0)data.addView(a.text(ready?"Нет доступных параметров":"Ожидание параметров автомобиля…",14,MainActivity.MUTED));
 }
}
