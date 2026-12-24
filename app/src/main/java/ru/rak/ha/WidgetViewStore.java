package ru.rak.ha;
import android.content.*;
import java.util.*;
import org.json.*;
/** Storage for diagram paint only. HA snapshots are authoritative, including ACL removals. */
final class WidgetViewStore {
 static final String KEY="direct_diagram_fields_v1";
 static ProfileWidgetRead.Route active(Context c,String device){
  SharedPreferences p=SecureStorage.prefs(c);ProfileWidgetRead.Route r=ProfileWidgetRead.Route.capture(p,VehicleProfiles.active(p));
  return r!=null&&r.device.equals(device)?r:null;
 }
 static WidgetFieldView read(Context c,ProfileWidgetRead.Route r){
  if(r==null||"ha".equals(r.source)||!r.current(c))return null;
  return new WidgetFieldView(r.identity,ProfileWidgetRead.cache(c,r.id).getString(KEY,""));
 }
 static void write(Context c,ProfileWidgetRead.Route r,Map<String,String> values,Map<String,Long> clocks,long received){
  write(c,r,values,clocks,Collections.emptyMap(),received);
 }
 static Map<String,Integer> ranks(DirectCloudModel.Vehicle v,String source){Map<String,Integer> out=new HashMap<>();
  for(String key:VehicleWidgets.KEYS){int rank=DirectCloudModel.widgetRank(v,source,key);if(rank>0)out.put(key,rank);}return out;
 }
 static void write(Context c,ProfileWidgetRead.Route r,Map<String,String> values,Map<String,Long> clocks,Map<String,Integer> ranks,long received){
  synchronized(WidgetCommand.lock){WidgetFieldView previous=read(c,r);if(previous==null||clocks.isEmpty())return;
   try{SharedPreferences p=ProfileWidgetRead.cache(c,r.id);
    for(Map.Entry<String,Long> e:clocks.entrySet())if(values.containsKey(e.getKey()))
      previous.record(e.getKey(),values.get(e.getKey()),e.getValue(),received,ranks.getOrDefault(e.getKey(),0));
    String next=previous.encode();if(!next.equals(p.getString(KEY,"")))p.edit().putString(KEY,next).apply();
   }catch(JSONException ignored){}
  }
 }
 static Map<String,String> values(String[] result){Map<String,String> out=new HashMap<>();
  for(int i=0;i<result.length&&i<VehicleWidgets.KEYS.length;i++)out.put(VehicleWidgets.KEYS[i],result[i]);return out;
 }
 static boolean explicit(DirectCloudModel.Vehicle v,String source,String key,String path){
  if(TecelModel.touched(v.state,path))return true;
  if("starline".equals(source))return DirectCloudModel.starlineFieldKnown(v,key);
  if("pandora".equals(source)){JSONObject marks=v.state.optJSONObject("provider_field_at");return marks!=null&&marks.has(PandoraStreamState.rawField(key));}
  if("zont".equals(source))return ZontGps.field(key)?v.state.has("provider_gps_at"):"battery_voltage".equals(key)?v.state.has("provider_voltage_at"):DirectCloudModel.zontFieldKnown(v,key);
  return false;
 }
 static Map<String,Long> external(DirectCloudModel.Vehicle v,String source){
  Map<String,Long> clocks=new HashMap<>();
  for(String key:VehicleWidgets.KEYS){
   String path="";
   for(String[] m:TecelModel.SENSORS)if(m[0].equals(key))path=m[1];
   for(String[] m:TecelModel.BINARY)if(m[0].equals(key))path=m[1];
   if(!path.isEmpty()&&explicit(v,source,key,path))clocks.put(key,DirectCloudModel.measuredAt(v,source,key,0));
  }
  return clocks;
 }
 static String paint(WidgetFieldView saved,String key,String fallback){String v=saved==null?null:saved.value(key);return v==null?fallback:v;}
 static boolean stale(WidgetFieldView saved,String key,long now){long at=saved==null?0:saved.at(key);return at>0&&now-at>=120000;}
}
