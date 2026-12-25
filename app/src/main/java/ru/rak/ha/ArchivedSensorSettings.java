package ru.rak.ha;

import android.content.SharedPreferences;
import android.widget.*;
import org.json.*;
import java.util.*;

/** Edit only saved/known sensor choices for another profile. No active telemetry is consulted. */
final class ArchivedSensorSettings {
 final MainActivity a;final String id,epoch,scope;final ProfileWidgetRead.Route route;
 final Map<String,String> labels=new TreeMap<>();final Map<String,String> entities=new LinkedHashMap<>();
 ArchivedSensorSettings(MainActivity a,String id,ProfileWidgetRead.Route route){this.a=a;this.id=id;this.route=route;epoch=VehicleProfiles.token(a.prefs);scope=(VehicleProfiles.PRIMARY.equals(id)?"":"profile:"+id+":")+route.source+":"+route.device+":";load();}
 boolean valid(){return ArchivedVehicleSettings.valid(a,id)&&VehicleProfiles.allowed(a)&&VehicleProfiles.current(a.prefs,epoch)&&route.current(a)&&"archived_sensor_settings".equals(a.page)&&id.equals(a.editedProfile);}
 String label(String key){String name=labels.get(key);if(name!=null)return name;for(String[] m:CloudScreen.METRICS)if(key.equals(m[0]))return m[1];return key;}
 void load(){
  String snapshot=DashboardSnapshot.keyForProfile(a.prefs,id);
  try{JSONArray definitions=new JSONArray(a.prefs.getString(CustomSensors.PREF+scope,"[]"));
   if(definitions.length()<=CustomSensors.LIMIT)for(int i=0;i<definitions.length();i++){try{CustomSensors.Definition d=CustomSensors.Definition.read(definitions.getJSONObject(i));labels.put(d.id,d.name);entities.put(d.id,d.name);}catch(Exception ignored){}}
  }catch(JSONException ignored){}
  if(snapshot.isEmpty())return;
  try{JSONObject root=new JSONObject(a.getSharedPreferences("dashboard_snapshot",0).getString(snapshot,"{}"));
   JSONObject catalog=root.optJSONObject("extra_labels");
   if(catalog!=null)for(Iterator<String> it=catalog.keys();it.hasNext();){String key=it.next();Object name=catalog.opt(key);if(RakSensorCatalog.extra(key)&&name instanceof String&&!((String)name).isEmpty()){labels.put(key,(String)name);entities.put(key,(String)name);}}
   JSONArray rows=root.getJSONArray("rows");
   for(int i=0;i<rows.length();i++){JSONObject e=rows.getJSONObject(i).getJSONObject("entity");String key=e.optString("entity_id","");if(key.isEmpty()||!key.startsWith("sensor.")&&!key.startsWith("binary_sensor.")&&!key.startsWith("device_tracker."))continue;
    String title=e.optString("name",e.optString("original_name",""));if(title.isEmpty())title=e.optString("original_name","");if(title.isEmpty())title=key;
    if("ha".equals(route.source)&&!RakSensorCatalog.extra(key)){String field=RakApiVehicle.field(key);for(String[] m:CloudScreen.METRICS)if(m[0].equals(field))title=m[1];}
    labels.put(key,title);entities.put(key,title);
   }
  }catch(Exception ignored){}
 }
 String pref(boolean car,int i){return "metric_slot:"+scope+(car?"car:":"hero:")+i;}
 static void show(MainActivity a,String id){
  if(!ArchivedVehicleSettings.valid(a,id)){VehicleProfiles.manage(a);return;}
  ProfileWidgetRead.Route r=ProfileWidgetRead.Route.capture(a.prefs,id);if(r==null){a.notice("Сначала настройте онлайн-подключение");return;}
  a.editedProfile=id;new ArchivedSensorSettings(a,id,r).render();
 }
 void render(){
  a.base("archived_sensor_settings","Датчики и главный экран",VehicleProfiles.label(a.prefs,id));
  a.root.addView(a.text("Показаны только сохранённые настройки и ранее полученный список датчиков этого автомобиля. Текущие показания не проверяются.",14,MainActivity.MUTED));
  for(int g=0;g<2;g++){final boolean car=g==0;String[] defaults=car?CloudScreen.CAR_DEFAULTS:CloudScreen.HERO_DEFAULTS;a.section(car?"Схема автомобиля":"Карточки показателей");int from=a.root.getChildCount();
   for(int i=0;i<defaults.length;i++){final int index=i;String choice=a.prefs.getString(pref(car,i),"");a.settingsEntry((i+1)+". "+label(choice.isEmpty()?defaults[i]:choice),choice.isEmpty()?"Стандартный показатель":"Сохранённый выбор",R.drawable.ic_gauge,()->pick(car,index));}
   a.groupSettings(from);
  }
  a.settingsEntry("Видимость датчиков","Только известные датчики этого профиля",R.drawable.ic_gauge,this::visibility);
  a.settingsEntry("Восстановить стандартные показатели","Не затрагивает другие автомобили",R.drawable.ic_nav_settings,()->new UiDialog(a).setTitle("Восстановить показатели?").setNegativeButton("Отмена",null).setPositiveButton("Восстановить",(d,k)->{if(!valid())return;SharedPreferences.Editor ed=a.prefs.edit();for(int i=0;i<CloudScreen.CAR_DEFAULTS.length;i++)ed.remove(pref(true,i));for(int i=0;i<CloudScreen.HERO_COUNT;i++)ed.remove(pref(false,i));ed.apply();render();}).show());
 }
 void pick(boolean car,int index){
  if(!valid())return;
  LinearLayout form=a.vertical(),results=a.vertical();EditText search=new EditText(a);search.setSingleLine(true);search.setHint("Поиск датчика");a.styleField(search);form.addView(search);form.addView(results);
  final android.app.Dialog[] dialog={null};
  java.util.function.Consumer<String> choose=key->{if(!valid())return;SharedPreferences.Editor ed=a.prefs.edit();if(key==null)ed.remove(pref(car,index));else if(entities.containsKey(key))ed.putString(pref(car,index),key);else return;ed.apply();if(dialog[0]!=null)dialog[0].dismiss();render();};
  Runnable filter=()->{results.removeAllViews();Button reset=a.button("Стандартный показатель",false);results.addView(reset);reset.setOnClickListener(v->choose.accept(null));String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);for(Map.Entry<String,String> e:entities.entrySet())if(e.getValue().toLowerCase(Locale.ROOT).contains(q)||e.getKey().toLowerCase(Locale.ROOT).contains(q)){Button item=a.button(e.getValue(),false);results.addView(item);item.setOnClickListener(v->choose.accept(e.getKey()));}if(entities.isEmpty())results.addView(a.text("Список датчиков ещё не получен. Подключитесь к этому автомобилю, чтобы заполнить его.",13,MainActivity.MUTED));};
  search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int x,int c,int f){}public void onTextChanged(CharSequence s,int x,int b,int c){filter.run();}public void afterTextChanged(android.text.Editable e){}});filter.run();
  dialog[0]=new UiDialog(a).setTitle("Выберите датчик").setView(form).setNegativeButton("Отмена",null).show();
 }
 void visibility(){
  if(!valid())return;String pref="sensor_visibility:"+scope;Set<String> hidden=SensorVisibility.hidden(a.prefs,pref),shown=SensorVisibility.shown(a.prefs,pref);ArrayList<String> ids=new ArrayList<>(entities.keySet()),names=new ArrayList<>();names.add("Скрывать датчики без показаний");boolean[] enabled=new boolean[ids.size()+1];enabled[0]=a.prefs.getBoolean(pref+":hide_missing",true);for(int i=0;i<ids.size();i++){names.add(entities.get(ids.get(i)));enabled[i+1]=SensorVisibility.visible(ids.get(i),hidden,shown);}
  new UiDialog(a).setTitle("Датчики автомобиля").setMultiChoiceItems(names.toArray(new String[0]),enabled,(d,i,on)->enabled[i]=on).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,k)->{if(!valid())return;Set<String> next=SensorVisibility.hidden(a.prefs,pref),selected=SensorVisibility.shown(a.prefs,pref);for(int i=0;i<ids.size();i++)SensorVisibility.choose(ids.get(i),enabled[i+1],next,selected);SensorVisibility.save(a.prefs,pref,next,selected).putBoolean(pref+":hide_missing",enabled[0]).apply();render();}).show();
 }
}
