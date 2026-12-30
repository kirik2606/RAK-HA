package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;

/** Scoped clocks only. Cache is never command proof or a source of a new dispatch. */
final class WidgetPresence {
 static final String PRESENTATION_AUTOSTART="widget_presentation_autostart";
 static final String ID="vehicle_presence_identity",PHYSICAL="vehicle_presence_physical_at",OFFLINE="vehicle_presence_offline_at",ONLINE="vehicle_presence_online_at",OFFLINE_ACTIVITY="vehicle_presence_offline_activity_at",ONLINE_ACTIVITY="vehicle_presence_online_activity_at";
 static ProfileWidgetRead.Route active(Context c,String device){return WidgetViewStore.active(c,device);}
 static void record(Context c,ProfileWidgetRead.Route route,HaVehicleLink.Snapshot sample){
  if(route==null||sample==null)return;
  synchronized(WidgetCommand.lock){
   if(!route.current(c))return;
   SharedPreferences p=ProfileWidgetRead.cache(c,route.id);
   boolean same=route.identity.equals(p.getString(ID,""));
   long physical=Math.max(sample.latestAt,sample.exchangeAt),offline=sample.offlineAt,online=sample.onlineAt;
   long offActivity=sample.offlineActivity,onActivity=sample.onlineActivity;
   if(same){
    physical=Math.max(physical,p.getLong(PHYSICAL,0));
    if(p.getLong(OFFLINE,0)>=offline||HaVehicleLink.repeatedActivity(offActivity,p.getLong(OFFLINE_ACTIVITY,0))||HaVehicleLink.olderActivity(offActivity,p.getLong(ONLINE_ACTIVITY,0))){offline=p.getLong(OFFLINE,0);offActivity=p.getLong(OFFLINE_ACTIVITY,0);}
    if(p.getLong(ONLINE,0)>=online||HaVehicleLink.repeatedActivity(onActivity,p.getLong(ONLINE_ACTIVITY,0))||HaVehicleLink.onlineAfterLoss(online,onActivity,offActivity)==0){online=p.getLong(ONLINE,0);onActivity=p.getLong(ONLINE_ACTIVITY,0);}
   }
   p.edit().putString(ID,route.identity).putLong(PHYSICAL,physical).putLong(OFFLINE,offline).putLong(ONLINE,online).putLong(OFFLINE_ACTIVITY,offActivity).putLong(ONLINE_ACTIVITY,onActivity).apply();
  }
 }
 static void clear(Context c,ProfileWidgetRead.Route route){
  if(route==null)return;
  synchronized(WidgetCommand.lock){SharedPreferences p=ProfileWidgetRead.cache(c,route.id);
   if(route.identity.equals(p.getString(ID,"")))p.edit().remove(ID).remove(PHYSICAL).remove(OFFLINE).remove(ONLINE).remove(OFFLINE_ACTIVITY).remove(ONLINE_ACTIVITY).remove(PRESENTATION_AUTOSTART).apply();}
 }
 static HaVehicleLink.View view(Context c,ProfileWidgetRead.Route route,long now){
  if(route==null||!route.current(c))return HaVehicleLink.presenceView(0,0,0,now,AutostartState.SAMPLE_MS);
  SharedPreferences p=ProfileWidgetRead.cache(c,route.id);
  if(!route.identity.equals(p.getString(ID,"")))return HaVehicleLink.presenceView(0,0,0,now,AutostartState.SAMPLE_MS);
  return HaVehicleLink.presenceView(p.getLong(PHYSICAL,0),p.getLong(OFFLINE,0),HaVehicleLink.onlineAfterLoss(p.getLong(ONLINE,0),p.getLong(ONLINE_ACTIVITY,0),p.getLong(OFFLINE_ACTIVITY,0)),p.getLong(ONLINE_ACTIVITY,0),now,DirectCloudModel.presenceWindow(route.source));
 }
 static boolean hasScopedLoss(Context c,ProfileWidgetRead.Route route){
  if(route==null||!route.current(c))return false;
  SharedPreferences p=ProfileWidgetRead.cache(c,route.id);
  return route.identity.equals(p.getString(ID,""))&&p.getLong(OFFLINE,0)>0;
 }
 static boolean blocks(Context c,ProfileWidgetRead.Route route,int action){return view(c,route,System.currentTimeMillis()).blocksStart(action);}
}
