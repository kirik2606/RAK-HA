package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageButton;
import android.view.Gravity;
import java.util.*;

/** One atomic active projection; archived credentials remain encrypted with their original purpose. */
final class VehicleProfiles {
 static final String PRIMARY="primary", ACTIVE="vehicle_profile_active", IDS="vehicle_profile_ids", EPOCH="vehicle_profile_epoch";
 static final String PREFIX="vehicle_profile_archive:", TITLE="vehicle_profile_title";
 static final int LIMIT=16;
 static final String DRAFT="vehicle_setup_draft", PREVIOUS="vehicle_setup_previous", ORIGIN="vehicle_setup_origin", VERIFIED="vehicle_setup_verified";
 static String draftId(SharedPreferences p){return p.getString(DRAFT,"");}
 static boolean drafting(SharedPreferences p){return validId(draftId(p));}
 static boolean legacyDraft(SharedPreferences p){return drafting(p)&&active(p).equals(draftId(p));}
 static boolean editingDraft(SharedPreferences p,String id){return drafting(p)&&draftId(p).equals(id);}
 static boolean editable(SharedPreferences p,String id){return ids(p).contains(id)||editingDraft(p,id);}
 static boolean canCreateDraft(SharedPreferences p,String id){return validId(id)&&!id.equals(active(p))&&!ids(p).contains(id)&&!drafting(p)&&ids(p).size()<LIMIT;}
 static boolean createDraft(SharedPreferences p,String id,String source,String origin){
  if(!canCreateDraft(p,id)||!Arrays.asList(SETUP_SOURCES).contains(source))return false;
  SharedPreferences.Editor ed=p.edit();for(String k:KEYS)ed.remove(prefix(id)+k);
  ed.putString(prefix(id)+"online_source","sms".equals(source)?"none":source);
  if(!"ha".equals(source)&&!"sms".equals(source))ed.putString(prefix(id)+"direct_provider",source);
  return ed.putString(DRAFT,id).putString(PREVIOUS,active(p)).putString(ORIGIN,origin).putString("vehicle_setup_source",source).remove(VERIFIED).commit();
 }
 static SharedPreferences.Editor clearDraft(SharedPreferences.Editor ed){return ed.remove(DRAFT).remove(PREVIOUS).remove(ORIGIN).remove(VERIFIED).remove("vehicle_setup_source");}
 static boolean discardDetachedDraft(SharedPreferences p,String id){if(!editingDraft(p,id)||legacyDraft(p))return false;SharedPreferences.Editor ed=p.edit();for(String k:p.getAll().keySet())if(k.startsWith(prefix(id))||metricKey(k,id))ed.remove(k);return clearDraft(ed).commit();}
 static boolean promoteDetachedDraft(SharedPreferences p,String id,String name){
  if(!(VariantFeatures.SMS||VariantFeatures.COMPOSER)&&"sms".equals(p.getString("vehicle_setup_source","")))return false;
  if(!editingDraft(p,id)||legacyDraft(p)||name==null||name.trim().isEmpty()||name.trim().length()>80)return false;
  String old=active(p);ArrayList<String> known=ids(p);if(known.size()>=LIMIT)return false;Map<String,?> all=p.getAll();SharedPreferences.Editor ed=p.edit();
  for(String k:KEYS){put(ed,prefix(old)+k,known.contains(old)?all.get(k):null);put(ed,k,all.get(prefix(id)+k));ed.remove(prefix(id)+k);}
  known.add(id);ed.putString(TITLE,name.trim()).putStringSet(IDS,new HashSet<>(known)).putString(ACTIVE,id).putLong(EPOCH,p.getLong(EPOCH,0)+1).putBoolean("onboarding_seen",true).remove("demo_setup_pending");return clearDraft(ed).commit();
 }
 static boolean cancelDraft(MainActivity a){if(!drafting(a.prefs))return false;if(!allowed(a)||!OnlineSettings.canSwitch(a)||a.cloud.pairing.permissionInFlight){a.notice("Дождитесь завершения операции");return true;}if(legacyDraft(a.prefs)){removeFromApp(a,active(a.prefs),false);return true;}
  String id=draftId(a.prefs),origin=a.prefs.getString(ORIGIN,"");boolean ok;
  synchronized(WidgetCommand.lock){synchronized(RakApiProfiles.class){synchronized(SecureStorage.class){Set<String> aliases=RakApiProfiles.profileAliases(a,id);ok=discardDetachedDraft(a.prefs,id);if(ok){SecureStorage.cleanup(a);RakApiProfiles.removeUnusedAliases(a,aliases);clearProfileCaches(a,id);}}}}
  if(!ok){a.notice("Не удалось отменить добавление");return true;}
  a.settingsTrail.clear();if("onboarding".equals(origin)&&a.demoSetupPending()){a.cancelDemoSetup();return true;}
  a.restorePage=origin.isEmpty()?a.defaultPage():origin;a.restoreScreen();a.startUnlocked();VehicleWidgets.refresh(a);return true;
 }
 private static final Set<String> KEYS=new HashSet<>(Arrays.asList(
  TITLE,"direct_provider","external_device","external_name","external_cipher","external_iv","online_source","cloud_device","ha_device","tecel_device","cloud_name","tecel_name",
  "cloud_cipher","cloud_iv","tecel_cipher","tecel_iv","rak_pair_cipher","rak_pair_iv","rak_pending_cipher","rak_pending_iv",
  "cloud_wifi_names","cloud_url","cloud_backup_url","cloud_http","number","cipher","iv","legacy","sms_contact_number","sms_contact_name",
  OnlineSettings.TECEL_MINUTES,"parameters_expanded","hold_to_send",ExtraVehicleActions.PREF,SmsProfile.MODEL,SmsProfile.PASSWORD));
 static String active(SharedPreferences p){return p.getString(ACTIVE,PRIMARY);}
 static String token(SharedPreferences p){return active(p)+":"+p.getLong(EPOCH,0);}
 static String token(Context c){return token(SecureStorage.prefs(c));}
 static boolean current(SharedPreferences p,String token){return token!=null&&token.equals(token(p));}
 static String prefix(String id){return PREFIX+id+":";}
 static boolean validId(String id){return PRIMARY.equals(id)||id!=null&&id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");}
 static boolean localProfileExists(SharedPreferences p){
  for(String k:new String[]{TITLE,"number","rak_pair_cipher","rak_pending_cipher","tecel_cipher","external_cipher","cloud_cipher","cloud_name","tecel_name","cloud_device"})
   if(p.contains(k)&&!p.getString(k,"").isEmpty())return true;
  return legacyDraft(p);
 }
 static ArrayList<String> ids(SharedPreferences p){
  TreeSet<String> list=new TreeSet<>(p.getStringSet(IDS,Collections.emptySet()));
  if(localProfileExists(p))list.add(active(p));
  // Older releases manufactured an empty primary profile when the final car was removed.
  if(list.size()==1&&list.contains(PRIMARY)&&PRIMARY.equals(active(p))&&!localProfileExists(p))list.clear();
  list.removeIf(id->!validId(id)||editingDraft(p,id)&&!legacyDraft(p));ArrayList<String> result=new ArrayList<>(list);
  if(result.remove(PRIMARY))result.add(0,PRIMARY);return result;
 }
 static String key(SharedPreferences p,String id,String name){return active(p).equals(id)?name:prefix(id)+name;}
 static String source(SharedPreferences p,String id){String source=p.getString(key(p,id,"online_source"),"ha");return !VariantFeatures.SMS&&"sms".equals(source)?"none":source;}
 static boolean onlineConfigured(SharedPreferences p,String id){String source=source(p,id);if("none".equals(source))return false;return OnlineSettings.external(source)?p.contains(key(p,id,"external_cipher")):"tecel".equals(source)?p.contains(key(p,id,"tecel_cipher")):p.contains(key(p,id,"rak_pair_cipher"));}
 static String summary(SharedPreferences p,String id){
  String source=source(p,id);
  boolean online=onlineConfigured(p,id);
  boolean sms=(VariantFeatures.SMS||VariantFeatures.COMPOSER)&&p.contains(key(p,id,"number"))&&p.contains(key(p,id,"cipher"));
  return online?OnlineSettings.label(source)+(sms?" + SMS":""):sms?"SMS":"Не настроен · "+OnlineSettings.label(source);
 }
 static String label(SharedPreferences p,String id){String name=p.getString(key(p,id,TITLE),"");if(name.isEmpty()){String source=source(p,id);name=p.getString(key(p,id,OnlineSettings.external(source)?"external_name":"tecel".equals(source)?"tecel_name":"cloud_name"),"");}return name.isEmpty()?(PRIMARY.equals(id)?"Автомобиль 1":"Автомобиль"):name;}
 static String scope(SharedPreferences p){String id=active(p);return PRIMARY.equals(id)?"":"profile:"+id+":";}
 static List<String> credentialPrefixes(SharedPreferences p){ArrayList<String> out=new ArrayList<>();out.add("");for(String id:ids(p))if(!id.equals(active(p)))out.add(prefix(id));if(drafting(p)&&!legacyDraft(p))out.add(prefix(draftId(p)));return out;}
 static boolean anyCredential(SharedPreferences p,SecureStorage.Kind k){for(String pre:credentialPrefixes(p))if(p.contains(pre+k.cipher)||p.contains(pre+k.iv))return true;return false;}
 static void put(SharedPreferences.Editor ed,String key,Object value){
  if(value instanceof String)ed.putString(key,(String)value);else if(value instanceof Boolean)ed.putBoolean(key,(Boolean)value);else if(value instanceof Integer)ed.putInt(key,(Integer)value);else if(value instanceof Long)ed.putLong(key,(Long)value);else if(value instanceof Float)ed.putFloat(key,(Float)value);else if(value instanceof Set){Set<String> copy=new HashSet<>();for(Object o:(Set<?>)value)if(o instanceof String)copy.add((String)o);else throw new IllegalArgumentException("Profile preference type");ed.putStringSet(key,copy);}else if(value==null)ed.remove(key);else throw new IllegalArgumentException("Profile preference type");
 }
 /** Single commit; no plaintext is read or copied. Existing primary profile stays backward compatible. */
 static boolean swap(SharedPreferences p,String target,String newName,String newSource){return swap(p,target,newName,newSource,false);}
 static boolean swap(SharedPreferences p,String target,String newName,String newSource,boolean draft){return swap(p,target,newName,newSource,draft,"");}
 static boolean swap(SharedPreferences p,String target,String newName,String newSource,boolean draft,String origin){
  String old=active(p);ArrayList<String> known=ids(p);boolean create=newName!=null;
  if(!validId(target)||target.equals(old)||create&&(known.contains(target)||known.size()>=LIMIT||newName.trim().isEmpty()||!OnlineSettings.validSource(newSource)&&!((VariantFeatures.SMS||VariantFeatures.COMPOSER)&&"sms".equals(newSource)))||!create&&!known.contains(target))return false;
  Map<String,?> all=p.getAll();SharedPreferences.Editor ed=p.edit();
  for(String k:KEYS){put(ed,prefix(old)+k,known.contains(old)?all.get(k):null);put(ed,k,create?null:all.get(prefix(target)+k));ed.remove(prefix(target)+k);}
  if(create){known.add(target);if(!draft)ed.putString(TITLE,newName.trim());ed.putString("online_source","sms".equals(newSource)?"none":newSource);if(!"ha".equals(newSource)&&!"sms".equals(newSource))ed.putString("direct_provider",newSource);if(draft)ed.putString(DRAFT,target).putString(PREVIOUS,old).putString(ORIGIN,origin).remove(VERIFIED).putString("vehicle_setup_source",newSource); }
  return ed.putStringSet(IDS,new HashSet<>(known)).putString(ACTIVE,target).putLong(EPOCH,p.getLong(EPOCH,0)+1).putBoolean("onboarding_seen",true).commit();
 }
 /** Remove a profile and, if active, restore another in the same preference transaction. */
 static boolean remove(SharedPreferences p,String target){
  ArrayList<String> known=ids(p);if(!validId(target)||!known.remove(target))return false;
  boolean selected=target.equals(active(p));Map<String,?> all=p.getAll();SharedPreferences.Editor ed=p.edit();
  String next=active(p);
  if(selected){
   String previous=p.getString(PREVIOUS,"");next=known.isEmpty()?PRIMARY:drafting(p)&&known.contains(previous)?previous:known.get(0);
   for(String k:KEYS){put(ed,k,known.isEmpty()?null:all.get(prefix(next)+k));ed.remove(prefix(next)+k);}
   ed.putString(ACTIVE,next).putLong(EPOCH,p.getLong(EPOCH,0)+1);
  }
  for(String k:all.keySet())if(k.startsWith(prefix(target))||metricKey(k,target))ed.remove(k);
  WidgetBinding.invalidate(p,ed,target);
  if(target.equals(p.getString(DRAFT,"")))ed.remove(DRAFT).remove(PREVIOUS).remove(ORIGIN).remove(VERIFIED).remove("vehicle_setup_source");
  return ed.putStringSet(IDS,new HashSet<>(known)).commit();
 }
 static boolean metricKey(String key,String id){
  for(String prefix:new String[]{"sensor_visibility:","metric_slot:","custom_sensors:","sensor_precision:"})if(key.startsWith(prefix)&&scopeKey(key.substring(prefix.length()),id))return true;
  return false;
 }
 static boolean scopeKey(String key,String id){
  if(!PRIMARY.equals(id))return key.startsWith("profile:"+id+":");
  for(String source:new String[]{"ha:","tecel:","pandora:","starline:","zont:"})if(key.startsWith(source))return true;
  return false;
 }
 static void clearProfileCaches(Context c,String id){
  SharedPreferences snapshots=c.getSharedPreferences("dashboard_snapshot",0),reminders=c.getSharedPreferences("service_reminders",0);
  SharedPreferences.Editor snapshotEdit=snapshots.edit(),reminderEdit=reminders.edit();
  for(String key:snapshots.getAll().keySet())if(scopeKey(key,id))snapshotEdit.remove(key);
  for(String key:reminders.getAll().keySet())if(scopeKey(key,id)||key.startsWith(PRIMARY.equals(id)?"vehicle:local:":"vehicle:profile:"+id+":"))reminderEdit.remove(key);
  snapshotEdit.commit();reminderEdit.commit();ProfileWidgetRead.clear(c,id);
 }
 static boolean allowed(MainActivity a){return a.resumed&&a.gate!=null&&!a.gate.locked&&!a.demo()&&LegalScreen.accepted(a.prefs);}
 /** Every local profile list uses the same explicit, accessible delete action. */
 static ImageButton trashButton(MainActivity a,String id,Runnable action){
  ImageButton trash=new ImageButton(a);trash.setImageResource(R.drawable.ic_delete_vehicle);trash.setColorFilter(MainActivity.WARN);
  trash.setContentDescription("Удалить автомобиль "+label(a.prefs,id));trash.setPadding(a.dp(12),a.dp(12),a.dp(12),a.dp(12));
  trash.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(a.ripple()),null,new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)));
  trash.setLayoutParams(new LinearLayout.LayoutParams(a.dp(DesignTokens.TOUCH),a.dp(DesignTokens.TOUCH)));trash.setOnClickListener(v->action.run());return trash;
 }
 static void choose(MainActivity a){
  if(!allowed(a)||drafting(a.prefs))return;ArrayList<String> ids=ids(a.prefs);if(ids.isEmpty()){a.noVehicles();return;}String before=token(a.prefs);LinearLayout list=a.vertical();
  final android.app.Dialog[] picker=new android.app.Dialog[1];
  for(String id:ids){
   LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setBaselineAligned(false);
   android.widget.Button select=a.button((id.equals(active(a.prefs))?"✓  ":"")+label(a.prefs,id)+" · "+summary(a.prefs,id),false);
   row.addView(select,new LinearLayout.LayoutParams(0,-2,1));
   select.setOnClickListener(v->{picker[0].dismiss();if(!allowed(a)||!current(a.prefs,before)||!ids(a.prefs).contains(id))return;if(!id.equals(active(a.prefs)))switchTo(a,id,null,null);});
   row.addView(trashButton(a,id,()->{picker[0].dismiss();if(allowed(a)&&current(a.prefs,before)&&ids(a.prefs).contains(id))confirmRemove(a,id,true);}));
   list.addView(row,new LinearLayout.LayoutParams(-1,-2));
  }
  android.widget.Button add=a.button("Добавить автомобиль",false);list.addView(add,new LinearLayout.LayoutParams(-1,-2));add.setOnClickListener(v->{picker[0].dismiss();if(allowed(a)&&current(a.prefs,before))add(a);});
  android.widget.Button manage=a.button("Управление автомобилями",false);list.addView(manage,new LinearLayout.LayoutParams(-1,-2));manage.setOnClickListener(v->{picker[0].dismiss();if(allowed(a)&&current(a.prefs,before))manage(a);});
  picker[0]=new UiDialog(a).setTitle("Выберите автомобиль").setView(list).setNegativeButton("Отмена",null).show();
 }
 static void manage(MainActivity a){if(a.gate==null||a.gate.locked||a.demo()||drafting(a.prefs)||!LegalScreen.accepted(a.prefs))return;a.base("vehicle_profiles","Автомобили","Отдельные подключения и настройки");a.settingsBack(()->a.settings());
  for(String id:ids(a.prefs)){
   a.settingsEntry(label(a.prefs,id),summary(a.prefs,id)+(id.equals(active(a.prefs))?" · выбран":""),R.drawable.ic_nav_car,()->{if(id.equals(active(a.prefs)))a.vehicleSettings();else ArchivedVehicleSettings.show(a,id);});
   LinearLayout row=(LinearLayout)a.root.getChildAt(a.root.getChildCount()-1);
   row.removeViewAt(row.getChildCount()-1);
   row.addView(trashButton(a,id,()->confirmRemove(a,id,false)));
  }
  a.settingsEntry("Добавить автомобиль","Новая учётная запись или сопряжение HA",R.drawable.ic_nav_car,()->add(a));
  a.root.addView(a.text("Активен один автомобиль. Привязка виджетов настраивается отдельно; перед командой проверьте название автомобиля. PIN, оформление и ограничения Tecel общие.",13,MainActivity.MUTED));
 }
 static void confirmRemove(MainActivity a,String target,boolean picker){
  if(!allowed(a)||!ids(a.prefs).contains(target))return;
  String before=token(a.prefs);String name=label(a.prefs,target);
  android.app.Dialog confirmation=new UiDialog(a).setTitle("Удалить автомобиль?").setMessage(name+"\nБудут удалены локальные подключения HA, сигнализации, "+((VariantFeatures.SMS||VariantFeatures.COMPOSER)?"SMS, ":"")+"настройки и напоминания этого профиля. Автомобиль в облаке производителя и на сервере HA останется.").setNegativeButton("Отмена",(d,k)->{if(picker&&allowed(a)&&current(a.prefs,before))choose(a);}).setPositiveButton("Удалить",(d,k)->{
   if(allowed(a)&&current(a.prefs,before)&&ids(a.prefs).contains(target))removeFromApp(a,target,picker);
  }).show();
  confirmation.setOnCancelListener(d->{if(picker&&allowed(a)&&current(a.prefs,before))choose(a);});
 }
 static void removeFromApp(MainActivity a,String target,boolean picker){
  if(!allowed(a)||!OnlineSettings.canSwitch(a)||a.cloud.pairing.permissionInFlight||a.pendingCode!=null||a.smsContactPicking||a.rakExportPending){a.notice("Дождитесь завершения операции");return;}
  boolean cancelledDraft=target.equals(a.prefs.getString(DRAFT,""));String origin=a.prefs.getString(ORIGIN,"");boolean ok;boolean selected=target.equals(active(a.prefs));
  synchronized(WidgetCommand.lock){
   if(WidgetCommand.sending.get()||WidgetCommand.appCommand.get()||WidgetCommand.busy(a)||WidgetRead.running.get())return;
   if(selected){
    a.cloud.pause();a.cloud.detach();a.pendingCode=null;a.pendingLabel=null;a.widgetAction="";a.widgetDevice="";a.widgetTimer.removeCallbacks(a.widgetTimeout);a.clearSmsNotices();a.dismissBanner();
    if(a.observing){a.getContentResolver().unregisterContentObserver(a.observer);a.observing=false;}
    for(android.app.Dialog dialog:new ArrayList<>(a.dialogs))dialog.dismiss();a.dialogs.clear();
    TecelClient.SHARED_AUTH.clear();VehicleWidgets.clear(a);
   }
   synchronized(RakApiProfiles.class){synchronized(SecureStorage.class){
    Set<String> aliases=RakApiProfiles.profileAliases(a,target);ok=remove(a.prefs,target);
    if(ok){for(SecureStorage.Kind kind:SecureStorage.Kind.values())SecureStorage.delete(a,kind);RakApiProfiles.removeUnusedAliases(a,aliases);clearProfileCaches(a,target);}
   }}
   if(selected){a.cloud=new CloudScreen(a);a.smsArrival.highest=-1;a.smsArrival.sender="";a.lastMainPage="";a.restorePage=a.defaultPage();VehicleWidgets.clear(a);}
  }
  if(!ok){a.notice("Не удалось удалить автомобиль");if(selected){a.restoreScreen();a.startUnlocked();}return;}
  VehicleWidgets.refresh(a);
  if(cancelledDraft){a.settingsTrail.clear();if("onboarding".equals(origin)&&a.demoSetupPending()){a.cancelDemoSetup();return;}if(!origin.isEmpty())a.restorePage=origin;a.restoreScreen();a.startUnlocked();return;}
  if(ids(a.prefs).isEmpty()){a.settingsTrail.clear();a.noVehicles();return;}
  if(picker){if(selected)a.restoreScreen();if(selected)a.startUnlocked();choose(a);}
  else{manage(a);if(selected)a.startUnlocked();}
 }
 static void profileActions(MainActivity a,String id){
  if(!allowed(a)||!ids(a.prefs).contains(id))return;
  String before=token(a.prefs);
  new UiDialog(a).setTitle(label(a.prefs,id)).setItems(new String[]{"Переименовать","Сделать активным"},(d,i)->{
   if(!allowed(a)||!current(a.prefs,before)||!ids(a.prefs).contains(id))return;
   if(i==0)rename(a,id,()->manage(a));else switchTo(a,id,null,null);
  }).setNegativeButton("Отмена",null).show();
 }
 static void rename(MainActivity a){rename(a,active(a.prefs),()->manage(a));}
 static void rename(MainActivity a,String id,Runnable done){
  if(!allowed(a)||!ids(a.prefs).contains(id))return;String before=token(a.prefs);
  EditText name=new EditText(a);name.setSingleLine(true);name.setText(label(a.prefs,id));a.styleField(name);
  new UiDialog(a).setTitle("Название автомобиля").setView(name).setNegativeButton("Отмена",null).setPositiveValidator(()->!name.getText().toString().trim().isEmpty()&&name.getText().toString().trim().length()<=80).setPositiveButton("Сохранить",(d,k)->{
   if(!allowed(a)||!current(a.prefs,before)||!ids(a.prefs).contains(id))return;String n=name.getText().toString().trim();
   if(a.prefs.edit().putString(key(a.prefs,id,TITLE),n).commit()){VehicleWidgets.refresh(a);done.run();}else a.notice("Не удалось сохранить название");
  }).show();
 }
 static final String[] SETUP_SOURCES=(VariantFeatures.SMS||VariantFeatures.COMPOSER)?new String[]{"ha","tecel","pandora","starline","zont","sms"}:new String[]{"ha","tecel","pandora","starline","zont"};
 static final String[] SETUP_LABELS=(VariantFeatures.SMS||VariantFeatures.COMPOSER)?new String[]{"Home Assistant · рекомендуется","Призрак (Tecel) · экспериментально","Pandora · экспериментально","StarLine · экспериментально","ZONT · экспериментально","Только SMS · без онлайн-подключения"}:new String[]{"Home Assistant · рекомендуется","Призрак (Tecel) · экспериментально","Pandora · экспериментально","StarLine · экспериментально","ZONT · экспериментально"};
 static void add(MainActivity a){
  if(!allowed(a)||drafting(a.prefs))return;
  if(ids(a.prefs).size()>=LIMIT){a.notice("Достигнут лимит автомобилей");return;}
  String before=token(a.prefs);
  new UiDialog(a).setTitle("Новый автомобиль · способ подключения").setItems(SETUP_LABELS,(d,i)->{
   if(!allowed(a)||!current(a.prefs,before)||i<0||i>=SETUP_SOURCES.length)return;
   beginSetup(a,SETUP_SOURCES[i]);
  }).setNegativeButton("Отмена",null).show();
 }
 static void beginSetup(MainActivity a,String source){
  if(!allowed(a)||drafting(a.prefs)||!Arrays.asList(SETUP_SOURCES).contains(source))return;
  if(ids(a.prefs).size()>=LIMIT){a.notice("Достигнут лимит автомобилей");return;}
  String before=token(a.prefs);Runnable create=()->{if(!allowed(a)||!current(a.prefs,before)||!OnlineSettings.canSwitch(a))return;String id=UUID.randomUUID().toString();
   synchronized(WidgetCommand.lock){if(WidgetCommand.busy(a)||WidgetCommand.appCommand.get()||WidgetRead.running.get())return;if(!createDraft(a.prefs,id,source,a.page)){a.notice("Не удалось начать добавление");return;}}
   a.cloud.pause();a.pendingCode=null;a.pendingLabel=null;a.widgetAction="";a.clearSmsNotices();a.connectionProfile=id;a.smsSettingsProfile=id;a.settingsProvider=source;a.restorePage=a.defaultPage();a.restoreScreen();VehicleWidgets.refresh(a);
  };
  if("tecel".equals(source))OnlineSettings.confirmTecel(a,create);else create.run();
 }
 static boolean draftVerified(MainActivity a){
  String id=draftId(a.prefs),source=a.prefs.getString("vehicle_setup_source","");
  if(!drafting(a.prefs))return false;
  if("sms".equals(source)){if(!(VariantFeatures.SMS||VariantFeatures.COMPOSER))return false;SmsProfile.Config sms=SmsProfile.capture(a.prefs,id);return sms!=null&&sms.ready();}
  if(!source.equals(VehicleProfiles.source(a.prefs,id)))return false;
  if("ha".equals(source))return a.prefs.contains(key(a.prefs,id,"rak_pair_cipher"))&&a.prefs.contains(key(a.prefs,id,"rak_pair_iv"));
  if(OnlineSettings.external(source))return a.prefs.contains(key(a.prefs,id,"external_cipher"))&&a.prefs.contains(key(a.prefs,id,"external_iv"))&&!a.prefs.getString(key(a.prefs,id,"external_device"),"").isEmpty();
  return "tecel".equals(source)&&a.prefs.contains(key(a.prefs,id,"tecel_cipher"))&&a.prefs.contains(key(a.prefs,id,"tecel_iv"))&&!a.prefs.getString(key(a.prefs,id,"cloud_device"),"").isEmpty()&&(a.prefs.getBoolean(VERIFIED,false)||legacyDraft(a.prefs)&&a.cloud.ready&&a.cloud.devices.containsKey(a.cloud.selected));
 }
 static String possibleDuplicate(SharedPreferences p,String id){String source=source(p,id),device=p.getString(key(p,id,"cloud_device"),""),number=p.getString(key(p,id,"number"),"");for(String other:ids(p)){if(id.equals(other))continue;if((VariantFeatures.SMS||VariantFeatures.COMPOSER)&&!number.isEmpty()&&SmsSenderName.same(number,p.getString(key(p,other,"number"),"")))return label(p,other);if(!"ha".equals(source)&&!"none".equals(source)&&!device.isEmpty()&&source.equals(source(p,other))&&device.equals(p.getString(key(p,other,"cloud_device"),"")))return label(p,other);}return "";}
 static void finishDraft(MainActivity a){
  if(!drafting(a.prefs)||!allowed(a)||!draftVerified(a)||a.draftFinishDialog!=null&&a.draftFinishDialog.isShowing())return;
  String id=draftId(a.prefs),profile=token(a.prefs);EditText name=new EditText(a);name.setSingleLine(true);name.setText(label(a.prefs,id));a.styleField(name);
  String intro="sms".equals(a.prefs.getString("vehicle_setup_source",""))?"Настройки SMS заполнены.":"Подключение проверено.";
  String duplicate=possibleDuplicate(a.prefs,id);android.app.Dialog dialog=new UiDialog(a).setTitle("Название нового автомобиля").setMessage(intro+" Название будет использоваться во всех разделах и виджетах."+(duplicate.isEmpty()?"":"\n\nВозможное совпадение с профилем «"+duplicate+"». Убедитесь, что добавляете отдельный автомобиль.")).setView(name).setPositiveValidator(()->!name.getText().toString().trim().isEmpty()&&name.getText().toString().trim().length()<=80).setPositiveButton("Готово",(d,k)->completeDraft(a,id,profile,name.getText().toString().trim())).setNegativeButton("Отменить добавление",(d,k)->new UiDialog(a).setTitle("Отменить добавление автомобиля?").setMessage("Незавершённый профиль будет удалён.").setNegativeButton("Продолжить настройку",(x,y)->finishDraft(a)).setPositiveButton("Отменить",(x,y)->cancelDraft(a)).show()).show();
  a.draftFinishDialog=dialog;
  dialog.setCanceledOnTouchOutside(false);dialog.setCancelable(false);
  dialog.setOnDismissListener(d->{a.dialogs.remove(dialog);if(a.draftFinishDialog==dialog)a.draftFinishDialog=null;});
 }
 static void completeDraft(MainActivity a,String id,String profile,String name){
  if(!allowed(a)||!current(a.prefs,profile)||!editingDraft(a.prefs,id)||!draftVerified(a))return;
  boolean ok;
  synchronized(WidgetCommand.lock){if(WidgetCommand.busy(a)||WidgetCommand.appCommand.get()||WidgetCommand.sending.get()||WidgetRead.running.get()){a.notice("Дождитесь завершения операции");return;}
   if(legacyDraft(a.prefs))ok=clearDraft(a.prefs.edit().putString(TITLE,name).remove("demo_setup_pending")).commit();
   else{
    a.cloud.pause();a.cloud.detach();
    synchronized(RakApiProfiles.class){synchronized(SecureStorage.class){ok=promoteDetachedDraft(a.prefs,id,name);}}
    if(ok){a.pendingCode=null;a.pendingLabel=null;a.widgetAction="";a.clearSmsNotices();if(a.observing){a.getContentResolver().unregisterContentObserver(a.observer);a.observing=false;}TecelClient.SHARED_AUTH.clear();VehicleWidgets.clear(a);a.cloud=new CloudScreen(a);a.smsArrival.highest=-1;a.smsArrival.sender="";}
   }
  }
  if(!ok){a.notice("Не удалось завершить добавление автомобиля");return;}
  a.connectionProfile=id;a.smsSettingsProfile=id;a.editedProfile=id;a.settingsTrail.clear();a.lastMainPage="";
  if(a.haConfigured())a.cloud.show();else if(a.smsConfigured())a.controls();else a.restoreScreen();
  a.startUnlocked();VehicleWidgets.refresh(a);offerSms(a,token(a.prefs));
 }
 static void offerSms(MainActivity a,String profile){if(!(VariantFeatures.SMS||VariantFeatures.COMPOSER)||!allowed(a)||!current(a.prefs,profile)||a.smsConfigured())return;new UiDialog(a).setTitle("Дополнительное SMS-управление").setMessage(VariantFeatures.COMPOSER?"Настройте номер и шаблоны, если сигнализация их поддерживает. Онлайн-подключение сохраняется. RAK открывает SMS-приложение с подготовленной командой; отправляете её самостоятельно.":"Настройте SMS для этого автомобиля, если сигнализация поддерживает такие команды. Онлайн-подключение сохраняется; автоматической отправки SMS нет.").setNegativeButton("Позже",null).setPositiveButton("Настроить",(d,k)->{if(allowed(a)&&current(a.prefs,profile)){a.vehicleSettings();a.smsSettings();}}).show();}
 static void switchTo(MainActivity a,String target,String name,String source){switchTo(a,target,name,source,false);}
 static void switchTo(MainActivity a,String target,String name,String source,boolean draft){
  if(drafting(a.prefs)){a.notice("Сначала завершите или отмените добавление автомобиля");return;}
  if(!allowed(a))return;
  boolean choosing=!draft&&name==null&&target!=null&&ids(a.prefs).contains(target);
  if(!(choosing?OnlineSettings.canChooseVehicle(a):OnlineSettings.canSwitch(a)))return;
  if(a.cloud.pairing.permissionInFlight||a.pendingCode!=null||a.smsContactPicking){a.notice("Дождитесь завершения операции");return;}
  boolean ok;String origin=a.page;
  synchronized(WidgetCommand.lock){if(WidgetCommand.sending.get()||WidgetCommand.busy(a)||WidgetCommand.appCommand.get()&&!(choosing&&a.cloud.canDetachHaCommand())){a.notice("Дождитесь завершения команды");return;}
   if(!choosing&&WidgetRead.running.get())return;
   if(choosing){String before=token(a.prefs);a.cloud.retireVehicle();WidgetRead.cancelProfile(a,before);ProfileConnectionCheck.reads.cancel(before);}
   a.cloud.pause();a.cloud.detach();a.pendingCode=null;a.pendingLabel=null;a.widgetAction="";a.widgetDevice="";a.widgetTimer.removeCallbacks(a.widgetTimeout);a.clearSmsNotices();a.dismissBanner();
   if(a.observing){a.getContentResolver().unregisterContentObserver(a.observer);a.observing=false;}
   for(android.app.Dialog dialog:new ArrayList<>(a.dialogs))dialog.dismiss();a.dialogs.clear();
   TecelClient.SHARED_AUTH.clear();VehicleWidgets.clear(a);
   synchronized(RakApiProfiles.class){synchronized(SecureStorage.class){ok=swap(a.prefs,target,name,source,draft,origin);}}
   a.cloud=new CloudScreen(a);a.smsArrival.highest=-1;a.smsArrival.sender="";a.lastMainPage="";a.restorePage=a.defaultPage();VehicleWidgets.clear(a);
  }
  if(!ok){a.restoreScreen();a.startUnlocked();a.notice("Не удалось сменить автомобиль");return;}
  a.settingsTrail.clear();
  if((VariantFeatures.SMS||VariantFeatures.COMPOSER)&&draft&&"sms".equals(source))a.smsSettings();
  else if(name==null&&a.smsConfigured()&&!a.haConfigured())a.controls();
  else if(name!=null||!a.haConfigured()){if(OnlineSettings.external(a.prefs))ExternalSettings.show(a,OnlineSettings.source(a.prefs));else if(OnlineSettings.direct(a.prefs))OnlineSettings.tecel(a);else a.cloud.settings();}
  else a.cloud.show();a.startUnlocked();
 }
}
