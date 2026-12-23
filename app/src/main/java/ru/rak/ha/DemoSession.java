package ru.rak.ha;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.*;

/** In-memory simulated vehicle. Never invokes a transport or writes a real vehicle cache. */
final class DemoSession {
 static final String FLAG="demo_mode",ID="demo-only";
 static boolean enabled(Context c){return c.getSharedPreferences("settings",0).getBoolean(FLAG,false);}
 static final LinkedHashMap<String,String[]> values=new LinkedHashMap<>();
 static final ArrayList<String> inbox=new ArrayList<>();
 private static int autostartMinutes;
 static void put(String domain,String key,String value,String unit){values.put(key,new String[]{domain,value,unit});}
 static void binary(String key,boolean on){put("binary_sensor",key,on?"on":"off","");}
 static boolean on(String key){return values.containsKey(key)&&"on".equals(values.get(key)[1]);}
 static void reset(){autostartMinutes=0;values.clear();inbox.clear();ExtraVehicleActions.demoSelection.clear();
  for(String k:new String[]{"driver_door","front_pass_door","rear_left_door","rear_right_door","hood","trunk","central_lock","alarm","ignition","parking_brake"})binary(k,false);
  binary("guard",true);binary("connection",true);binary("gps",true);binary("engine_block",false);binary("service_mode",false);binary("search",false);
  put("sensor","battery_voltage","12.5","В");put("sensor","rpm","0","об/мин");put("sensor","speed","0","км/ч");put("sensor","temperature","18","°C");put("sensor","outside_temperature","8","°C");put("sensor","engine_temperature","25","°C");put("sensor","fuel_level","63","%");put("sensor","odometer","48520","км");put("sensor","gsm_level","4","");put("sensor","satellites","14","");put("sensor","latitude","55.7522","");put("sensor","longitude","37.6156","");put("sensor","driver_seat_heating","0","");put("sensor","gnss_speed","0","км/ч");put("sensor","altitude","150","м");put("sensor","azimuth","90","°");put("sensor","sim_vendor","Демо-оператор","");put("sensor","sim_balance","150","руб.");put("sensor","serial_no","DEMO","");
 }
 static void ensure(){if(values.isEmpty())reset();}
 static void engine(boolean on){autostartMinutes=on?20:0;binary("ignition",on);put("sensor","rpm",on?"850":"0","об/мин");put("sensor","engine_temperature",on?"64":"25","°C");put("sensor","battery_voltage",on?"14.2":"12.5","В");}
 static void guard(boolean on){binary("guard",on);binary("central_lock",!on);}
 // This is a deliberately bounded in-memory simulation, not a provider capability catalogue.
 static boolean supportsExtra(String key){return Arrays.asList("autolaunch_extend","trunk_open","trunk_close","search_on","search_off","heater_on","heater_off","alarm_on","alarm_off").contains(key);}
 static Integer remainingMinutes(){return autostartMinutes>0?autostartMinutes:null;}
 static boolean online(String key){ensure();switch(key){
  case "guard_on":guard(true);break;case "guard_off":guard(false);break;
  case "autolaunch_on":engine(true);break;case "autolaunch_off":engine(false);break;
  case "autolaunch_extend":if(autostartMinutes<=0||autostartMinutes>=1440)return false;autostartMinutes=Math.min(1440,autostartMinutes+10);break;
  case "trunk_open":binary("trunk",true);break;case "trunk_close":binary("trunk",false);break;
  case "search_on":binary("search",true);break;case "search_off":binary("search",false);break;
  case "heater_on":binary("heater",true);break;case "heater_off":binary("heater",false);break;
  case "alarm_on":binary("alarm",true);break;case "alarm_off":binary("alarm",false);break;
  default:return false;
 }return true;}
 static String sms(String code){if(!VariantFeatures.SMS)return "";ensure();switch(code){case "822#":guard(true);break;case "823#":guard(false);break;case "835#":case "834#":engine(true);break;case "836#":engine(false);break;case "828#On":binary("trunk",true);break;case "824#On":binary("alarm",true);break;case "824#Off":binary("alarm",false);break;case "832#":put("sensor","driver_seat_heating","1","");break;case "833#":put("sensor","driver_seat_heating","0","");break;case "825#On":binary("engine_block",true);break;case "825#Off":binary("engine_block",false);break;case "829#On":binary("service_mode",true);break;case "829#Off":binary("service_mode",false);break;case "827#On":binary("search",true);break;case "827#Off":binary("search",false);break;}
  String raw="842#".equals(code)?"Баланс SIM-карты: 150 руб.":"Команда "+code+" выполнена.";inbox.add(0,raw);if(inbox.size()>100)inbox.remove(100);return raw;
 }
 static void load(CloudScreen c){ensure();c.devices.clear();c.entities.clear();c.states.clear();c.selected=ID;c.ready=true;c.last=System.currentTimeMillis();c.message="Деморежим";
  try{c.devices.put(ID,c.obj("name","Демо-автомобиль"));for(Map.Entry<String,String[]> entry:values.entrySet()){String[] v=entry.getValue();String id=v[0]+".demo_"+entry.getKey();c.entities.put(id,c.obj("entity_id",id,"device_id",ID,"unique_id",id));c.states.put(id,c.obj("entity_id",id,"state",v[1],"attributes",c.obj("unit_of_measurement",v[2])));}
   for(String k:CloudScreen.KEYS){String id="button.demo_"+k;c.entities.put(id,c.obj("entity_id",id,"device_id",ID,"unique_id",id));c.states.put(id,c.obj("entity_id",id,"state","available"));}
  }catch(org.json.JSONException e){throw new IllegalStateException(e);}
 }
 static void controls(MainActivity a,android.widget.LinearLayout host){
  android.widget.Button b=a.button("Имитация датчиков",false);host.addView(b);b.setOnClickListener(v->{String[] keys={"driver_door","front_pass_door","rear_left_door","rear_right_door","hood","trunk","connection","gps"};String[] labels={"Дверь водителя открыта","Передняя правая открыта","Задняя левая открыта","Задняя правая открыта","Капот открыт","Багажник открыт","Автомобиль на связи","GPS актуален"};boolean[] checked=new boolean[keys.length];for(int i=0;i<keys.length;i++)checked[i]=on(keys[i]);new UiDialog(a).setTitle("Демо · датчики").setMultiChoiceItems(labels,checked,(d,k,on)->{if(a.demo()){binary(keys[k],on);load(a.cloud);a.cloud.render();}}).setPositiveButton("Готово",null).show();});
 }
 static void map(MainActivity a){new UiDialog(a).setTitle("Демо · карта").setMessage("Пример координат: 55.7522, 37.6156. В деморежиме карта не обращается к внешним сервисам.").setPositiveButton("Закрыть",null).show();}
}
