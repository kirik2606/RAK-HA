package ru.rak.ha;

import android.content.SharedPreferences;
import org.json.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Display-only last known snapshot. Never copied into the live command model. */
final class DashboardSnapshot {
 final LinkedHashMap<String,JSONObject> entities=new LinkedHashMap<>(),values=new LinkedHashMap<>();
 String scope="",name="";long time;String serialized="";
 String key(CloudScreen c){
  if(c.a.demo()||c.selected.isEmpty())return "";
  boolean direct=OnlineSettings.direct(c.p);String identity=c.metricScope()+":"+c.p.getString(OnlineSettings.external(c.p)?"external_cipher":direct?"tecel_cipher":"rak_pair_cipher","");
  try{byte[] hash=MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));StringBuilder k=new StringBuilder();for(byte b:hash)k.append(String.format(Locale.ROOT,"%02x",b&255));return VehicleProfiles.scope(c.p)+(direct?"tecel:":"ha:")+k.toString();}catch(Exception e){return "";}
 }
 static String keyForProfile(SharedPreferences p,String id){
  ProfileWidgetRead.Route r=ProfileWidgetRead.Route.capture(p,id);if(r==null)return "";String pre=VehicleProfiles.PRIMARY.equals(id)?"":"profile:"+id+":";boolean direct=!"ha".equals(r.source);String identity=pre+r.source+":"+r.device+"::"+r.cipher;
  try{byte[] hash=MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));StringBuilder k=new StringBuilder();for(byte b:hash)k.append(String.format(Locale.ROOT,"%02x",b&255));return pre+(direct?"tecel:":"ha:")+k;}catch(Exception e){return "";}
 }
 static void clearSource(MainActivity a,boolean direct){SharedPreferences p=a.getSharedPreferences("dashboard_snapshot",0);String prefix=VehicleProfiles.scope(SecureStorage.prefs(a))+(direct?"tecel:":"ha:");SharedPreferences.Editor ed=p.edit();for(String key:p.getAll().keySet())if(key.startsWith(prefix))ed.remove(key);ed.apply();}
 SharedPreferences prefs(CloudScreen c){return c.a.getSharedPreferences("dashboard_snapshot",0);}
 void load(CloudScreen c){
  String next=key(c);if(next.equals(scope))return;scope=next;entities.clear();values.clear();name="";time=0;serialized="";
  if(scope.isEmpty())return;
  try{serialized=prefs(c).getString(scope,"");JSONObject root=new JSONObject(serialized);name=root.optString("name","");time=root.optLong("time",0);JSONArray rows=root.getJSONArray("rows");
   for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i),e=row.getJSONObject("entity"),s=row.optJSONObject("state");String id=e.optString("entity_id");if(!id.isEmpty()&&!RakSensorCatalog.extra(id)&&c.dashboardSensor(e)){entities.put(id,e);if(s!=null&&!id.equals(RakApiVehicle.id("serial_no"))&&(c.valid(s.optString("state",""))||OnlineSettings.direct(c.p)&&s.optBoolean("invalidated")))values.put(id,s);}}
  }catch(Exception ignored){entities.clear();values.clear();name="";time=0;serialized="";}
 }
 static boolean retainDirect(CloudScreen c,JSONObject e){String id=e.optString("entity_id");return !RakSensorCatalog.extra(id)&&c.belongs(e)&&!id.equals(c.tecelId("sensor",c.selected,"serial_no"));}
 void sync(CloudScreen c){
  load(c);if(scope.isEmpty()||!c.ready)return;
  // HA registry is permission-bound; direct provider snapshots can omit previously observed sensors.
  LinkedHashMap<String,JSONObject> next=new LinkedHashMap<>();JSONObject extraLabels=new JSONObject();
  try{boolean direct=OnlineSettings.direct(c.p);if(direct&&c.devices.containsKey(c.selected))for(JSONObject e:entities.values())if(c.dashboardSensor(e)&&retainDirect(c,e))next.put(e.optString("entity_id"),e);
  for(JSONObject e:c.entities.values())if(c.dashboardSensor(e)){
   String id=e.optString("entity_id");if(RakSensorCatalog.extra(id)){
    // Archived settings show labels only, not cached readings or resurrected live entities.
    String title=e.optString("name","");if(title.isEmpty())title=e.optString("original_name","");
    if(!title.isEmpty())extraLabels.put(id,title);continue;
   }JSONObject clean=c.obj("entity_id",id,"device_id",e.optString("device_id"),"unique_id",e.optString("unique_id"),"platform",e.optString("platform"),"name",e.optString("name",""),"original_name",e.optString("original_name",""));next.put(id,clean);
   JSONObject s=c.states.get(id);if("rak_v1".equals(e.optString("platform")))s=RakApiVehicle.displayProjection(s);
   // Only the server-authorized display projection may retain last-known values; no fallback for missing fields.
   if("rak_v1".equals(e.optString("platform"))&&(id.equals(RakApiVehicle.id("serial_no"))||s==null||!c.valid(s.optString("state","")))){values.remove(id);continue;}
   if(direct&&!retainDirect(c,e)){values.remove(id);continue;}
   if(s==null)continue;
   if(direct&&DisplayFieldOrder.older(s,values.get(id)))continue;
   if(!c.valid(s.optString("state",""))){
    if(direct&&VehicleSafety.observedMillis(s.optString("last_updated",""))>0)
     values.put(id,c.obj("state","unknown","last_updated",s.optString("last_updated"),"invalidated",true));
    else values.remove(id);continue;
   }
   JSONObject at=s.optJSONObject("attributes");JSONObject attr=c.obj("unit_of_measurement",at==null?"":at.optString("unit_of_measurement",""),"friendly_name",at==null?"":at.optString("friendly_name",""));
   // Use the field's source timestamp. Replays keep it; a new equal-value sample advances it.
   String observed=s.optString("last_updated","");
   values.put(id,c.obj("entity_id",id,"state",s.optString("state"),"last_updated",observed,"attributes",attr));
  }
  entities.clear();entities.putAll(next);values.keySet().retainAll(next.keySet());name=c.display(c.selected);if(c.last>0&&!values.isEmpty())time=c.last;
  JSONArray rows=new JSONArray();for(Map.Entry<String,JSONObject> entry:entities.entrySet()){JSONObject row=c.obj("entity",entry.getValue());JSONObject state=values.get(entry.getKey());if(state!=null)row.put("state",state);rows.put(row);}
  String json=c.obj("name",name,"time",time,"rows",rows,"extra_labels",extraLabels).toString();if(!json.equals(serialized)){serialized=json;prefs(c).edit().putString(scope,json).apply();}
  }catch(Exception ignored){}
 }
}
