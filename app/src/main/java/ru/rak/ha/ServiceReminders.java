package ru.rak.ha;

import android.content.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.json.*;

/** One local vehicle service list shared by HA/Tecel; demo remains isolated. */
final class ServiceReminders {
 final SharedPreferences prefs;final String key;
 static final class Item {
  String id=UUID.randomUUID().toString(),name="";BigDecimal target;LocalDate date;boolean completed;long snooze;int triggered;
  int reason(BigDecimal odo){return ServicePolicy.reason(target,date,odo,LocalDate.now(),completed,snooze,System.currentTimeMillis(),triggered);}
 }
 ServiceReminders(Context c,String scope){prefs=c.getSharedPreferences("service_reminders",0);key=scope;}
 static String sharedScope(CloudScreen c){if(c.a.demo())return c.metricScope();if(!VehicleProfiles.PRIMARY.equals(VehicleProfiles.active(c.p)))return "vehicle:"+VehicleProfiles.scope(c.p);String scope="vehicle:local:";ServiceReminders shared=new ServiceReminders(c.a,scope);if(shared.prefs.getBoolean("local_migration_done",false))return scope;shared.migrate(c.metricScope());for(String entry:new ArrayList<>(shared.prefs.getAll().keySet())){String legacy=entry.endsWith(":last_odometer")?entry.substring(0,entry.length()-"last_odometer".length()):entry;if((legacy.startsWith("ha:")||legacy.startsWith("tecel:"))&&legacy.endsWith(":"))shared.migrate(legacy);}shared.prefs.edit().putBoolean("local_migration_done",true).apply();return scope;}
 void migrate(String legacy){if(key.equals(legacy)||prefs.getBoolean(key+"migrated:"+legacy,false))return;ServiceReminders old=new ServiceReminders(prefs,legacy);List<Item> all=read();for(Item item:old.read()){Item same=null;for(Item current:all)if(current.id.equals(item.id)){same=current;break;}if(same==null)for(Item current:all)if(current.name.equals(item.name)&&ServicePolicy.sameTarget(current.target,item.target)&&Objects.equals(current.date,item.date)){same=current;break;}if(same==null)all.add(item);else{same.completed|=item.completed;same.snooze=Math.max(same.snooze,item.snooze);same.triggered|=item.triggered;}}if(!save(all))return;long at=old.prefs.getLong(legacy+"odometer_time",0);if(at>prefs.getLong(key+"odometer_time",0))rememberOdometer(old.lastOdometer(),at);prefs.edit().putBoolean(key+"migrated:"+legacy,true).apply();}
 private ServiceReminders(SharedPreferences prefs,String scope){this.prefs=prefs;key=scope;}
 BigDecimal lastOdometer(){return ServicePolicy.kilometers(prefs.getString(key+"last_odometer",""),"km");}
 void rememberOdometer(BigDecimal km,long at){if(km==null||at<=0)return;String value=km.stripTrailingZeros().toPlainString();if(at<prefs.getLong(key+"odometer_time",0))return;if(at==prefs.getLong(key+"odometer_time",0)&&value.equals(prefs.getString(key+"last_odometer","")))return;prefs.edit().putString(key+"last_odometer",value).putLong(key+"odometer_time",at).apply();}
 List<Item> read(){ArrayList<Item> result=new ArrayList<>();try{JSONArray a=new JSONArray(prefs.getString(key,"[]"));for(int i=0;i<a.length();i++){try{JSONObject o=a.getJSONObject(i);Item v=new Item();v.id=o.getString("id");v.name=o.getString("name");String target=o.optString("target",""),date=o.optString("date","");if(!target.isEmpty())v.target=ServicePolicy.kilometers(target,"km");if(!date.isEmpty())v.date=LocalDate.parse(date);v.completed=o.optBoolean("completed");v.snooze=o.optLong("snooze",0);v.triggered=o.optInt("triggered",0)&3;if(!v.name.trim().isEmpty()&&(v.target!=null||v.date!=null))result.add(v);}catch(Exception ignored){}}}catch(Exception ignored){}return result;}
 boolean save(List<Item> list){if(list.size()>Math.max(ServicePolicy.LIMIT,read().size())&& !key.equals("vehicle:local:"))return false;try{JSONArray a=new JSONArray();for(Item v:list)a.put(new JSONObject().put("id",v.id).put("name",v.name).put("target",v.target==null?"":v.target.toPlainString()).put("date",v.date==null?"":v.date.toString()).put("completed",v.completed).put("snooze",v.snooze).put("triggered",v.triggered));return prefs.edit().putString(key,a.toString()).commit();}catch(Exception e){return false;}}
}
