package ru.rak.ha;

import android.content.SharedPreferences;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;

/** An explicit, local connection edit. No active-profile projection is changed for archived cars. */
final class ProfileConnectionEdit {
 final MainActivity a;final String id,epoch,oldSource,oldDevice;final boolean archived;
 final String[] fields={"online_source","cloud_device","ha_device","tecel_device","external_device","tecel_cipher","tecel_iv","external_cipher","external_iv","rak_pair_cipher","rak_pair_iv"};
 final java.util.Map<String,String> before=new java.util.HashMap<>();
 ProfileConnectionEdit(MainActivity a,String id){
  this.a=a;this.id=id;epoch=VehicleProfiles.token(a.prefs);archived=!id.equals(VehicleProfiles.active(a.prefs));
  oldSource=VehicleProfiles.source(a.prefs,id);oldDevice=get("cloud_device");for(String k:fields)before.put(k,get(k));
 }
 String key(String k){return VehicleProfiles.key(a.prefs,id,k);}
 String get(String k){return a.prefs.getString(key(k),"");}
 boolean current(){
  if(!VehicleProfiles.allowed(a)||!VehicleProfiles.current(a.prefs,epoch)||!VehicleProfiles.editable(a.prefs,id))return false;
  for(String k:fields)if(!before.get(k).equals(get(k)))return false;return true;
 }
 boolean configured(){return VehicleProfiles.onlineConfigured(a.prefs,id)||(VariantFeatures.SMS||VariantFeatures.COMPOSER)&&SmsProfile.capture(a.prefs,id)!=null&&SmsProfile.capture(a.prefs,id).ready();}
 JSONObject credentials(SecureStorage.Kind kind)throws Exception{
  String cipher=get(kind.cipher),iv=get(kind.iv);return cipher.isEmpty()&&iv.isEmpty()?new JSONObject():new JSONObject(SecureStorage.readProfileText(a,kind,id,cipher,iv));
 }
 void confirm(String next,String device,String name,Runnable save){
  if(!current())return;
  if(next.equals(oldSource)&&!oldDevice.isEmpty()&&!oldDevice.equals(device)){a.notice("Выбран другой автомобиль. Добавьте отдельный профиль. Прежнее подключение сохранено.");return;}
  if(!VehicleProfiles.drafting(a.prefs)&&configured()&&!next.equals(oldSource)){
   new UiDialog(a).setTitle("Это тот же автомобиль?").setMessage(VehicleProfiles.label(a.prefs,id)+" → "+name+"\nДля другой машины добавьте отдельный профиль.").setNegativeButton("Отмена",null).setPositiveButton("Это тот же автомобиль",(d,k)->{if(current())save.run();}).show();
  }else save.run();
 }
 void commitDirect(String next,String device,String name,JSONObject credentials)throws Exception{
  synchronized(WidgetCommand.lock){synchronized(SecureStorage.class){
   if(!current()||WidgetCommand.busy(a)||WidgetCommand.appCommand.get()||WidgetCommand.sending.get()||WidgetRead.running.get())throw new IllegalStateException("Profile changed or busy");
   String title=VehicleProfiles.label(a.prefs,id);SharedPreferences.Editor ed=a.prefs.edit();
   SecureStorage.Kind kind="tecel".equals(next)?SecureStorage.Kind.TECEL:SecureStorage.Kind.EXTERNAL;
   SecureStorage.writeProfile(a,ed,kind,id,credentials.toString().getBytes(StandardCharsets.UTF_8));
   ed.remove(key(OnlineSettings.TECEL_MINUTES)); // credentials/connection replaced: confirm units again
   if(!oldSource.equals(next)&&OnlineSettings.validSource(oldSource))ed.putString(key(OnlineSettings.deviceKey(oldSource)),oldDevice);
   ed.putString(key("online_source"),next).putString(key("direct_provider"),next).putString(key("cloud_device"),device).putString(key(OnlineSettings.deviceKey(next)),device).putString(key("tecel".equals(next)?"tecel_name":"external_name"),name);
   if(!VehicleProfiles.drafting(a.prefs))ed.putString(key(VehicleProfiles.TITLE),title);
   if("tecel".equals(next)){for(String k:new String[]{"external_cipher","external_iv","external_device","external_name"})ed.remove(key(k));}
   else for(String k:new String[]{"tecel_cipher","tecel_iv","tecel_device","tecel_name"})ed.remove(key(k));
   if(VehicleProfiles.drafting(a.prefs))ed.putBoolean(VehicleProfiles.VERIFIED,true);
   if(!ed.putBoolean("onboarding_seen",true).commit())throw new IllegalStateException("Commit failed");
   SecureStorage.cleanup(a);ProfileWidgetRead.clear(a,id);
  }}
 }
 void completed(){
  a.connectionForm.clear();if(VehicleProfiles.editingDraft(a.prefs,id)){VehicleProfiles.finishDraft(a);return;}
  if(archived){a.editedProfile=id;a.returnToSettings("archived_online_settings");VehicleWidgets.refresh(a);a.startUnlocked();}
  else{DashboardSnapshot.clearSource(a,OnlineSettings.direct(a.prefs));a.cloud.resetSource();VehicleWidgets.clear(a);if(VehicleProfiles.drafting(a.prefs))VehicleProfiles.finishDraft(a);else if(a.settingsTrail.contains("online_settings"))a.returnToSettings("online_settings");else a.cloud.show();a.startUnlocked();}
  a.banner("Подключение сохранено","Авторизация и выбор автомобиля подтверждены",true);
 }
 void disable(){
  if(!current()||!OnlineSettings.canSwitch(a)||VehicleProfiles.drafting(a.prefs))return;
  new UiDialog(a).setTitle("Отключить онлайн-подключение?").setMessage(VehicleProfiles.label(a.prefs,id)+"\n"+((VariantFeatures.SMS||VariantFeatures.COMPOSER)?"SMS, имя":"Имя")+" и сохранённые учётные данные останутся. Для повторного включения выберите и проверьте источник.").setNegativeButton("Отмена",null).setPositiveButton("Отключить",(d,k)->{
   if(!current()||!OnlineSettings.canSwitch(a))return;
   synchronized(WidgetCommand.lock){
    if(!current()||WidgetCommand.busy(a)||WidgetCommand.appCommand.get()||WidgetRead.running.get())return;
    if(!archived)a.cloud.pause();
    SharedPreferences.Editor ed=a.prefs.edit().putString(key(VehicleProfiles.TITLE),VehicleProfiles.label(a.prefs,id)).putString(key("online_source"),"none").remove(key("cloud_device"));
    if(OnlineSettings.validSource(oldSource))ed.putString(key(OnlineSettings.deviceKey(oldSource)),oldDevice);
    if(!ed.commit()){a.notice("Не удалось отключить источник");a.startUnlocked();return;}
    ProfileWidgetRead.clear(a,id);
    if(!archived){a.cloud.resetSource();VehicleWidgets.clear(a);}else VehicleWidgets.refresh(a);
   }
   if(archived)show(a,id);else OnlineSettings.show(a);a.startUnlocked();
  }).show();
 }
 static void show(MainActivity a,String id){
  if(!ArchivedVehicleSettings.valid(a,id)){VehicleProfiles.manage(a);return;}
  if(id.equals(VehicleProfiles.active(a.prefs))){OnlineSettings.show(a);return;}
  a.editedProfile=id;a.connectionProfile=id;ProfileConnectionEdit edit=new ProfileConnectionEdit(a,id);
  a.base("archived_online_settings","Онлайн-подключение",VehicleProfiles.label(a.prefs,id));
  a.root.addView(a.text(VehicleProfiles.onlineConfigured(a.prefs,id)?OnlineSettings.label(edit.oldSource)+" · сохранено":"Без онлайн-подключения",18,MainActivity.TEXT));
  a.root.addView(a.text("Изменения относятся только к этому автомобилю. Активный автомобиль не меняется.",13,MainActivity.MUTED));
  if(OnlineSettings.validSource(edit.oldSource))a.settingsEntry("Настроить подключение",OnlineSettings.label(edit.oldSource),R.drawable.ic_signal,()->open(a,id,edit.oldSource));
  if(VehicleProfiles.onlineConfigured(a.prefs,id)){android.widget.Button check=a.button("Проверить подключение",false);android.widget.TextView result=a.text("Проверка не меняет активный автомобиль",13,MainActivity.MUTED);a.root.addView(check);android.widget.ProgressBar progress=ConnectionProgress.add(a);a.root.addView(result);check.setOnClickListener(v->ProfileConnectionCheck.start(a,id,check,result,progress));}
  a.settingsEntry("Изменить источник","Выберите способ связи",R.drawable.ic_nav_car,()->{if(!edit.current()||!OnlineSettings.canSwitch(a))return;String[] sources=OnlineSettings.connectionSources(true);new UiDialog(a).setTitle("Источник для "+VehicleProfiles.label(a.prefs,id)).setItems(OnlineSettings.connectionLabels(sources),(d,k)->{if(edit.current())open(a,id,sources[k]);}).setNegativeButton("Отмена",null).show();});
  if(OnlineSettings.validSource(edit.oldSource))a.settingsEntry("Инструкция подключения",OnlineSettings.label(edit.oldSource),R.drawable.ic_signal,()->ConnectionHelp.show(a,edit.oldSource));
  if(VehicleProfiles.onlineConfigured(a.prefs,id))a.settingsEntry("Отключить онлайн-подключение",(VariantFeatures.SMS||VariantFeatures.COMPOSER)?"SMS и профиль сохранятся":"Профиль сохранится",R.drawable.ic_signal,edit::disable);
 }
 static void open(MainActivity a,String id,String source){
  if(!ArchivedVehicleSettings.valid(a,id)||!OnlineSettings.canSwitch(a))return;
  if("ha".equals(source)){a.cloud.pairing.showFor(id);return;}
  if("tecel".equals(source))OnlineSettings.confirmTecel(a,()->OnlineSettings.tecel(a,id));
  else if(OnlineSettings.external(source))ExternalSettings.show(a,source,id);
 }
}
