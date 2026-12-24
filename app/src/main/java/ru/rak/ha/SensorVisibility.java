package ru.rak.ha;

import android.content.SharedPreferences;
import java.util.*;

/** Presentation-only defaults. No filtering of telemetry, history, formulas or commands. */
final class SensorVisibility {
 static final Set<String> NUMERIC=Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
  "battery_voltage","fuel_level","fuel_percent","odometer","speed","rpm",
  "temperature","outside_temperature","engine_temperature","gsm_level","latitude","longitude")));
 static final Set<String> BINARY=Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
  "guard","central_lock","driver_door","front_pass_door","rear_left_door","rear_right_door",
  "doors","siren","hood","trunk","ignition","engine_running","remote_start","gps","alarm")));
 static boolean defaultVisible(String id){
  if(id==null)return false;
  if(CustomSensors.custom(id))return true;
  if(RakSensorCatalog.extra(id))return false;
  int dot=id.indexOf('.');if(dot<0)return false;
  String domain=id.substring(0,dot),name=id.substring(dot+1);
  Set<String> keys="sensor".equals(domain)?NUMERIC:"binary_sensor".equals(domain)?BINARY:Collections.emptySet();
  for(String key:keys)if(name.equals(key)||name.endsWith("_"+key))return true;
  return false;
 }
 static boolean visible(String id,Set<String> hidden,Set<String> shown){
  if(hidden.contains(id))return false;
  return shown.contains(id)||defaultVisible(id);
 }
 static Set<String> hidden(SharedPreferences p,String pref){return new HashSet<>(p.getStringSet(pref,Collections.emptySet()));}
 static Set<String> shown(SharedPreferences p,String pref){return new HashSet<>(p.getStringSet(pref+":shown",Collections.emptySet()));}
 static boolean visible(SharedPreferences p,String pref,String id){return visible(id,hidden(p,pref),shown(p,pref));}
 static void choose(String id,boolean enabled,Set<String> hidden,Set<String> shown){
  hidden.remove(id);shown.remove(id);
  if(enabled!=defaultVisible(id)){if(enabled)shown.add(id);else hidden.add(id);}
 }
 static SharedPreferences.Editor save(SharedPreferences p,String pref,Set<String> hidden,Set<String> shown){
  return p.edit().putStringSet(pref,hidden).putStringSet(pref+":shown",shown);
 }
}
