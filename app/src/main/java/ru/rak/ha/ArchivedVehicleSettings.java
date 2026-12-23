package ru.rak.ha;

import android.widget.Switch;

/** Local edits for a saved profile; never move its credentials into the active projection. */
final class ArchivedVehicleSettings {
 private ArchivedVehicleSettings(){}
 static boolean valid(MainActivity a,String id){return a.gate!=null&&!a.gate.locked&&!a.demo()&&!VehicleProfiles.drafting(a.prefs)&&LegalScreen.accepted(a.prefs)&&VehicleProfiles.ids(a.prefs).contains(id);}
 static void show(MainActivity a,String id){
  if(!valid(a,id)){VehicleProfiles.manage(a);return;}
  if(id.equals(VehicleProfiles.active(a.prefs))){a.vehicleSettings();return;}
  a.editedProfile=id;String before=VehicleProfiles.token(a.prefs);
  a.base("archived_vehicle_settings",VehicleProfiles.label(a.prefs,id),VehicleProfiles.summary(a.prefs,id)+" · неактивный");
  int from=a.root.getChildCount();
  a.settingsEntry("Название автомобиля",VehicleProfiles.label(a.prefs,id),R.drawable.ic_nav_car,()->VehicleProfiles.rename(a,id,()->show(a,id)));
  if((VariantFeatures.SMS||VariantFeatures.COMPOSER))a.settingsEntry("SMS-управление",VehicleProfiles.summary(a.prefs,id),R.drawable.ic_nav_sms,()->a.smsSettingsFor(id));
  a.settingsEntry("Управление командами","Подтверждения и удержание",R.drawable.ic_lock,()->commands(a,id));
  a.groupSettings(from);
  a.settingsEntry("Онлайн-подключение",VehicleProfiles.onlineConfigured(a.prefs,id)?OnlineSettings.label(VehicleProfiles.source(a.prefs,id))+" · сохранено":"Без онлайн-подключения",R.drawable.ic_signal,()->ProfileConnectionEdit.show(a,id));
  if(VehicleProfiles.onlineConfigured(a.prefs,id)){a.settingsEntry("Датчики и главный экран","Сохранённые показатели и видимость",R.drawable.ic_gauge,()->ArchivedSensorSettings.show(a,id));if("ha".equals(VehicleProfiles.source(a.prefs,id)))a.settingsEntry("Автоматизации","Сценарии этого Home Assistant",R.drawable.ic_automation,()->a.cloud.scenarios.openFor(id));}
  a.settingsEntry("Обслуживание","Напоминания этого автомобиля",R.drawable.ic_service,()->ServiceScreen.openFor(a.cloud,id));
  a.settingsEntry("Сделать активным","Открыть управление этим автомобилем",R.drawable.ic_nav_car,()->{if(valid(a,id)&&VehicleProfiles.current(a.prefs,before))VehicleProfiles.switchTo(a,id,null,null);});
  a.settingsEntry("Удалить автомобиль","Только с этого телефона",R.drawable.ic_delete_vehicle,()->VehicleProfiles.confirmRemove(a,id,false));
 }
 static void commands(MainActivity a,String id){
  if(!valid(a,id)){VehicleProfiles.manage(a);return;}
  a.editedProfile=id;String before=VehicleProfiles.token(a.prefs);
  a.base("archived_command_settings","Управление командами",VehicleProfiles.label(a.prefs,id));
  int from=a.root.getChildCount();Switch hold=new StyledToggle(a);hold.setText("Быстрая отправка удержанием");hold.setTextColor(MainActivity.TEXT);hold.setMinHeight(a.dp(52));hold.setChecked(a.prefs.getBoolean(VehicleProfiles.key(a.prefs,id,"hold_to_send"),true));a.root.addView(hold);
  a.root.addView(a.text("Касание — подтверждение. Удержание 1 секунды — отправка без дополнительного подтверждения, кроме включения блокировки двигателя.",13,MainActivity.MUTED));
  hold.setOnCheckedChangeListener((v,checked)->{synchronized(WidgetCommand.lock){if(valid(a,id)&&VehicleProfiles.allowed(a)&&VehicleProfiles.current(a.prefs,before))a.prefs.edit().putBoolean(VehicleProfiles.key(a.prefs,id,"hold_to_send"),checked).apply();}});
  a.wrapCard(from,"Команды",R.drawable.ic_lock);
 }
}
