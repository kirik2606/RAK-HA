package ru.rak.ha;
import org.json.*;
import java.util.*;
/** Same pure production methods as the Tecel transport / listeners; synthetic source times only. */
final class TecelFieldOrderChecks {
 static void check(boolean yes,String what){if(!yes)throw new AssertionError(what);}
 static JSONObject frame(String field,Object value,long source)throws Exception{return new JSONObject().put(field,value).put("last_device_exchange_time",java.time.Instant.ofEpochMilli(source).toString());}
 static void run()throws Exception{
  // Report all failing invariants independently, so each red test is observable.
  List<String> failed=new ArrayList<>();
  Map<String,Long> clocks=new HashMap<>(); JSONObject full=new JSONObject();
  TecelModel.merge(full,TecelModel.orderedCacheFields(frame("guard","SafeGuardOn",200),clocks,200,500,true));
  TecelModel.merge(full,TecelModel.orderedCacheFields(frame("rpm",800,150),clocks,150,500,false));
  if(!full.has("rpm")||!full.optString("last_device_exchange_time").endsWith(".200Z"))failed.add("older first RPM must survive without rewinding exchange");
  TecelModel.merge(full,TecelModel.orderedCacheFields(frame("accum_voltage",14.2,300),clocks,300,500,false));
  TecelModel.merge(full,TecelModel.orderedCacheFields(frame("accum_voltage",12.1,200),clocks,200,500,false));
  if(full.getDouble("accum_voltage")!=14.2)failed.add("out-of-order noncache push must not revert same field");
  TecelModel.merge(full,TecelModel.orderedCacheFields(frame("geo",new JSONObject().put("lat",56.1),410),clocks,410,500,true));
  TecelModel.merge(full,TecelModel.orderedCacheFields(frame("geo",new JSONObject().put("lon",36.1),390),clocks,390,500,false));
  TecelModel.merge(full,TecelModel.orderedCacheFields(frame("geo",JSONObject.NULL,400),clocks,400,500,true));
  if(!"56.1".equals(TecelModel.value(full,"geo.lat"))||!TecelModel.value(full,"geo.lon").isEmpty())failed.add("clear only older children of null parent");
  TecelModel.merge(full,TecelModel.orderedCacheFields(frame("speed",42,430),clocks,430,500,false));
  TecelModel.merge(full,TecelModel.orderedCacheFields(frame("speed",JSONObject.NULL,440),clocks,440,500,false));
  TecelModel.merge(full,TecelModel.orderedCacheFields(frame("battery_voltage",13,450),clocks,450,500,false));
  if(!full.isNull("speed")||!full.has("guard"))failed.add("explicit null clears only itself");
  for(String[] pair:new String[][]{{"ignition_switch","EngineOff","EngineStarted"},{"autolaunch_remaining_time","7","5"},{"fuel_level","15","14"}}){
   String k=pair[0];JSONObject before=frame(k,pair[1],100);Map<String,Long> sequence=new HashMap<>();
   JSONObject st=new JSONObject();TecelModel.merge(st,TecelModel.orderedCacheFields(before,sequence,100,1000,false));
   JSONObject bad=frame(k,"ignition_switch".equals(k)?(Object)new JSONObject().put("value","bad"):-5,400).put("outside_temp",-4);
   TecelModel.merge(st,TecelModel.orderedCacheFields(bad,sequence,400,1000,false));
   TecelModel.merge(st,TecelModel.orderedCacheFields(frame(k,pair[2],300),sequence,300,1000,false));
   if(!pair[2].equals(TecelModel.value(st,k))||st.optInt("outside_temp")!=-4)failed.add(k+" malformed poisoned subsequent valid update");
   TecelModel.merge(st,TecelModel.orderedCacheFields(frame(k,JSONObject.NULL,500),sequence,500,1000,false));
   TecelModel.merge(st,TecelModel.orderedCacheFields(frame(k,pair[2],450),sequence,450,1000,false));
   if(!st.isNull(k))failed.add(k+" old value resurrected dated null");
  }
  check(failed.isEmpty(),failed.toString());
 }
 public static void main(String[] args)throws Exception{run();System.out.println("Tecel field ordering checks passed");}
}
