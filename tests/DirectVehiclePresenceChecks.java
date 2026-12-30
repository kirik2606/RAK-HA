package ru.rak.ha;

import org.json.JSONObject;
import java.util.Set;

/** Synthetic normalized provider state only; no external transport or command calls. */
final class DirectVehiclePresenceChecks {
 static final long NOW=1800000000000L;
 static void require(boolean value,String label){if(!value)throw new AssertionError(label);}
 static DirectCloudModel.Vehicle vehicle(JSONObject state){return new DirectCloudModel.Vehicle("1","synthetic",state,Set.of("autolaunch_on","autolaunch_off"));}
 static JSONObject pandora(boolean online,long status,long physics)throws Exception{
  return new JSONObject().put("connection_state",online?"Connected":"Disconnected").put("provider_online_at",status)
   .put("provider_state_at",physics).put("rpm",0).put("engine_running",false).put("remote_start",false)
   .put("provider_field_at",new JSONObject().put("bit_state_1",physics).put("engine_rpm",physics));
 }
 static int widgetAction(DirectCloudModel.Vehicle v,String provider,long now)throws Exception{
  try{return ((HaVehicleLink.WidgetCacheAction)DirectCloudModel.class.getDeclaredMethod("widgetEngineAction",DirectCloudModel.Vehicle.class,String.class,long.class,long.class).invoke(null,v,provider,now,1L)).cacheValue();}
  catch(NoSuchMethodException previous){return DirectCloudModel.manualEngineAction(v,provider,now,1);}
 }
 public static void main(String[] args)throws Exception{
  JSONObject stale=pandora(true,NOW-600000,NOW-600000);
  require(DirectCloudModel.measuredAt(vehicle(stale),"pandora","connection",NOW)==NOW-600000,"Pandora HTTP receipt must not advance retained provider link clock");
  require(DirectCloudModel.manualEngineAction(vehicle(stale),"pandora",NOW,1)==AutostartState.START,"stale cache is not explicit refusal");
  JSONObject offline=pandora(false,NOW-1000,NOW-600000);
  require(DirectCloudModel.manualEngineAction(vehicle(offline),"pandora",NOW,1)==AutostartState.NONE,"explicit current provider offline must veto START");
  int cached=widgetAction(vehicle(offline),"pandora",NOW);
  require(cached==AutostartState.START,"widget cache must retain original otherwise valid START while presence separately blocks rendering");
  require(DirectCloudModel.presence(vehicle(offline),"pandora",NOW).blocksStart(cached),"current offline greys cached START");
  require(!DirectCloudModel.presence(vehicle(offline),"pandora",NOW+180001).blocksStart(cached),"expired offline must restore cached START without new read");
  HaVehicleLink.View loss=DirectCloudModel.presence(vehicle(offline),"pandora",NOW),expired=DirectCloudModel.presence(vehicle(offline),"pandora",NOW+180001);
  int separated=HaVehicleLink.WidgetCacheAction.preserveOnlyPresenceVeto(AutostartState.NONE,new HaVehicleLink.WidgetCacheAction(cached),loss);
  require(HaVehicleLink.WidgetCacheAction.render(AutostartState.NONE,separated,loss)==AutostartState.NONE,"separate render key cannot show START during offline");
  require(HaVehicleLink.WidgetCacheAction.render(AutostartState.NONE,separated,expired)==AutostartState.START,"separate render key restores START only after expiry");
  require(HaVehicleLink.WidgetCacheAction.render(AutostartState.NONE,AutostartState.NONE,expired)==AutostartState.NONE,"old cache NONE with absent new key never turns into START");
  require(HaVehicleLink.WidgetCacheAction.render(AutostartState.STOP,separated,loss)==AutostartState.STOP,"render veto never changes STOP");
  require(HaVehicleLink.WidgetCacheAction.preserveOnlyPresenceVeto(AutostartState.NONE,new HaVehicleLink.WidgetCacheAction(AutostartState.NONE),loss)==AutostartState.NONE,"existing non-presence veto is not preserved as presentation START");
  require(widgetAction(vehicle(new JSONObject(offline.toString()).put("remote_start_readiness","blocked")),"pandora",NOW)==AutostartState.NONE,"existing readiness veto is not bypassed by cache projection");
  JSONObject running=pandora(true,NOW-1000,NOW-1000).put("engine_running",true).put("rpm",900).put("remote_start",true);
  require(widgetAction(vehicle(running),"pandora",NOW)==AutostartState.STOP,"STOP projection unchanged");
  require(DirectCloudModel.manualEngineAction(vehicle(pandora(false,NOW-600000,NOW-600000)),"pandora",NOW,1)==AutostartState.START,"old reported offline is not definite");
  require(DirectCloudModel.manualEngineAction(vehicle(pandora(false,NOW-1000,NOW-100)),"pandora",NOW,1)==AutostartState.START,"newer physical sample supersedes old offline");
  require(DirectCloudModel.manualEngineAction(vehicle(pandora(false,0,NOW-600000)),"pandora",NOW,1)==AutostartState.START,"undated offline cannot veto START");
  long now=System.currentTimeMillis(),old=(now/1000-30)*1000;
  PandoraStreamState stream=new PandoraStreamState(new JSONObject().put("id",1).put("type","alarm"));
  stream.seed(new JSONObject().put("online",false).put("online_utc",old/1000),null);
  require(DirectCloudModel.presence(stream.vehicle(),"pandora",now).phase==HaVehicleLink.Phase.OFFLINE,"scoped dated offline");
  stream.seed(new JSONObject().put("online_utc",now/1000),null);
  require(DirectCloudModel.presence(stream.vehicle(),"pandora",now).at==old,"timestamp without status does not renew retained loss");
  stream.seed(new JSONObject().put("online",true),null);
  require(DirectCloudModel.presence(stream.vehicle(),"pandora",now).phase==HaVehicleLink.Phase.OFFLINE,"untimestamped positive cannot clear a dated newer loss");
  stream.seed(new JSONObject().put("online",true).put("online_utc",now/1000),null);
  require(DirectCloudModel.presence(stream.vehicle(),"pandora",now).phase==HaVehicleLink.Phase.LIVE,"newer explicit positive clears loss without rewriting physical clocks");
  JSONObject row=new JSONObject().put("device_id",2).put("status",0).put("ts_activity",now/1000-900);
  DirectCloudModel.Vehicle star=DirectCloudModel.starline(row,true);
  require(DirectCloudModel.presence(star,"starline",System.currentTimeMillis()).phase==HaVehicleLink.Phase.OFFLINE,"explicit StarLine loss is a scoped status, not merely an old activity");
  long initial=DirectCloudModel.presence(star,"starline",System.currentTimeMillis()).at;
  Thread.sleep(2);
  star=DirectCloudModel.reconcileStarline(star,DirectCloudModel.starline(row,true));
  require(DirectCloudModel.presence(star,"starline",System.currentTimeMillis()).at==initial,"identical StarLine status/activity never renews receipt clock");
  row.put("status",1);star=DirectCloudModel.reconcileStarline(star,DirectCloudModel.starline(row,true));
  require(DirectCloudModel.presence(star,"starline",System.currentTimeMillis()).phase==HaVehicleLink.Phase.OFFLINE,"same activity positive cannot clear loss");
  row.put("ts_activity",now/1000);star=DirectCloudModel.reconcileStarline(star,DirectCloudModel.starline(row,true));
  require(DirectCloudModel.presence(star,"starline",System.currentTimeMillis()).phase==HaVehicleLink.Phase.LIVE,"newer explicit StarLine status restores link");
  row.put("ts_activity",now/1000-900);star=DirectCloudModel.starline(row,true);
  require(DirectCloudModel.presence(star,"starline",System.currentTimeMillis()).phase!=HaVehicleLink.Phase.LIVE,"cached positive with old activity is not a heartbeat");
  row.put("ts_activity",now/1000).put("status",1);star=DirectCloudModel.starline(row,true);
  row.put("status",0);star=DirectCloudModel.reconcileStarline(star,DirectCloudModel.starline(row,true));
  require(DirectCloudModel.presence(star,"starline",System.currentTimeMillis()).phase==HaVehicleLink.Phase.OFFLINE,"equal timestamp conflicting status conservatively accepts explicit false");
  JSONObject future=pandora(false,NOW-1000,NOW-100).put("provider_future_on_receipt",new JSONObject().put("bit_state_1",true).put("engine_rpm",true));
  require(DirectCloudModel.presence(vehicle(future),"pandora",NOW).phase==HaVehicleLink.Phase.OFFLINE,"future-marked data cannot mature into recovery evidence");
  System.out.println("PASS: direct Pandora + StarLine scoped status, original clocks, stale, replay and recovery");
 }
}
