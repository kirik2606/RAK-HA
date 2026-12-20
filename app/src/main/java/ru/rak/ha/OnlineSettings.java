package ru.rak.ha;
import android.content.*;
import android.text.InputType;
import android.widget.*;
import android.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** One online source; separate encrypted credentials and saved vehicle selections. */
final class OnlineSettings {
 static String source(SharedPreferences p){return p.getString("online_source","ha");}
 /** Shared, ordered catalog for both creating a vehicle and changing its direct connection. */
 static String[] connectionSources(boolean includeHa){return includeHa?new String[]{"ha","tecel","pandora","starline","zont"}:new String[]{"tecel","pandora","starline","zont"};}
 static boolean validSource(String source){for(String candidate:connectionSources(true))if(candidate.equals(source))return true;return false;}
 static String[] connectionLabels(String[] sources){String[] labels=new String[sources.length];for(int i=0;i<sources.length;i++)labels[i]=label(sources[i])+("ha".equals(sources[i])?"":" · экспериментально");return labels;}
 static boolean external(String source){return "pandora".equals(source)||"starline".equals(source)||"zont".equals(source);}
 static boolean external(SharedPreferences p){return external(source(p));}
 static boolean direct(SharedPreferences p){return "tecel".equals(source(p))||external(p);}
 static String label(String source){switch(source){case "none":return "Без онлайн-подключения";case "tecel":return "Tecel";case "pandora":return "Pandora";case "starline":return "StarLine";case "zont":return "ZONT";default:return "Home Assistant";}}
 static String directProvider(SharedPreferences p){String v=p.getString("direct_provider",direct(p)?source(p):"tecel");return external(v)?v:"tecel";}
 static String deviceKey(String source){return external(source)?"external_device":"tecel".equals(source)?"tecel_device":"ha_device";}
 static boolean direct(Context c){return direct(c.getSharedPreferences("settings",0));}
 static boolean saved(SharedPreferences p){return external(p)?externalSaved(p):tecelSaved(p);}
 static final String TECEL_MINUTES="tecel_timer_minutes_device";
 static boolean tecelMinutes(SharedPreferences p,String device){
  return device!=null&&!device.isEmpty()&&"tecel".equals(source(p))&&tecelSaved(p)
      &&device.equals(p.getString("cloud_device",""))&&device.equals(p.getString(TECEL_MINUTES,""));
 }
 static boolean tecelSaved(SharedPreferences p){return p.contains("tecel_cipher")&&p.contains("tecel_iv");}
 static boolean externalSaved(SharedPreferences p){return p.contains("external_cipher")&&p.contains("external_iv")&&!p.getString("external_device","").isEmpty();}
 static boolean haSaved(SharedPreferences p){return RakApiProfiles.configured(p);}
 static String name(SharedPreferences p){return direct(p)?label(source(p))+" · экспериментально":label(source(p));}
 static JSONObject credentials(Context c)throws Exception{byte[] bytes=SecureStorage.read(c,SecureStorage.Kind.TECEL);try{return bytes.length==0?new JSONObject():new JSONObject(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));}finally{java.util.Arrays.fill(bytes,(byte)0);}}
 static void store(MainActivity a,SharedPreferences.Editor ed,String login,String password)throws Exception{byte[] bytes=new JSONObject().put("login",login).put("password",password).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);SecureStorage.write(a,ed,SecureStorage.Kind.TECEL,bytes);}
 static boolean canSwitch(MainActivity a){
  if(a.tecelSetup!=null||ExternalSettings.busy.get()||a.cloud.pairing.busy.get()||ProfileConnectionCheck.busy.get()){a.notice("Дождитесь завершения проверки подключения");return false;}
  if(a.cloud.pendingAction!=null||WidgetCommand.busy(a)||WidgetCommand.appCommand.get()||a.cloud.rakCommand!=null){a.notice("Дождитесь завершения команды");return false;}
  if(WidgetRead.running.get()||a.cloud.manualRefresh||a.cloud.external!=null&&a.cloud.external.busy){a.notice("Дождитесь завершения обновления данных");return false;}
  if(a.cloud.scenarios.busy()){a.notice("Дождитесь завершения операции со сценарием");return false;}
  return true;
 }
 static void select(MainActivity a,SharedPreferences.Editor ed,boolean direct,boolean changed)throws Exception{
  String old=source(a.prefs),next=direct?"tecel":"ha";a.cloud.pause();if(!old.equals(next)){ed.putString(deviceKey(old),a.prefs.getString("cloud_device",""));ed.putString("cloud_device",changed?"":a.prefs.getString(deviceKey(next),""));}else if(changed)ed.remove("cloud_device");
  if(direct)ed.putString("direct_provider","tecel").remove("external_cipher").remove("external_iv").remove("external_device").remove("external_name");
  if(direct&&changed)ed.remove(TECEL_MINUTES);
  ed.putString("online_source",direct?"tecel":"ha").putBoolean("onboarding_seen",true);if(!ed.commit())throw new Exception();SecureStorage.cleanup(a);if(changed)DashboardSnapshot.clearSource(a,direct);a.cloud.resetSource();VehicleWidgets.clear(a);if(a.resumed)a.cloud.resume();a.cloud.show();
 }
 static final String TECEL_TERMS="https://tecel.ru/terms.html",TECEL_PRIVACY="https://tecel.ru/privacy.html";
 static void openPolicy(MainActivity a,String url){try{a.startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url)));}catch(Exception e){a.notice(url);}}
 static void confirmTecel(MainActivity a,Runnable next){
  if(!a.resumed||a.gate==null||a.gate.locked||!LegalScreen.accepted(a.prefs))return;
  LinearLayout links=a.vertical();Button terms=a.button("Условия сервиса Tecel",false);links.addView(terms);terms.setOnClickListener(v->openPolicy(a,TECEL_TERMS));Button privacy=a.button("Политика конфиденциальности Tecel",false);LinearLayout.LayoutParams linkGap=new LinearLayout.LayoutParams(-1,-2);linkGap.topMargin=a.dp(DesignTokens.GAP);links.addView(privacy,linkGap);privacy.setOnClickListener(v->openPolicy(a,TECEL_PRIVACY));
  boolean source=direct(a.prefs);
  new UiDialog(a).setTitle("Прямое подключение Tecel").setMessage("Это экспериментальный независимый клиент, использующий неофициальный протокол. Поставщик не подтверждал разрешение на использование этого API сторонним приложением. Используйте только свою учётную запись и разрешённый доступ, в личных некоммерческих целях. Соблюдайте условия сервиса. Доступ может быть ограничен или прекращён; не обходите ограничения. Возможны конфликты с другими клиентами. Home Assistant остаётся рекомендуемым режимом. Продолжить?").setView(links).setNegativeButton("Отмена",null).setPositiveButton("Продолжить",(dialog,k)->{if(a.resumed&&!a.gate.locked&&LegalScreen.accepted(a.prefs)&&direct(a.prefs)==source&&canSwitch(a))next.run();}).show();
 }
 static void startTecelSetup(MainActivity a){confirmTecel(a,()->tecel(a));}
 static void chooseSetup(MainActivity a,boolean direct){if(direct!=direct(a.prefs)){switchSource(a,direct);return;}if(direct)confirmTecel(a,()->tecel(a));else a.cloud.settings();}
 static void switchSource(MainActivity a,boolean direct){if(direct){if(!direct(a.prefs)&&canSwitch(a)){String provider=directProvider(a.prefs);if(external(provider)&&externalSaved(a.prefs))switchSourceNow(a,provider);else if(tecelSaved(a.prefs))confirmTecel(a,()->tecel(a));else chooseDirect(a);}}else switchSourceNow(a,"ha");}
 static void chooseDirect(MainActivity a){chooseSource(a,false);}
 static void chooseSource(MainActivity a,boolean includeHa){if(!VehicleProfiles.allowed(a)||!canSwitch(a))return;String profile=VehicleProfiles.token(a.prefs);String[] providers=connectionSources(includeHa);String[] labels=connectionLabels(providers);if(includeHa)for(int i=0;i<providers.length;i++)if(providers[i].equals(source(a.prefs)))labels[i]="✓  "+labels[i];
  new UiDialog(a).setTitle("Способ подключения").setItems(labels,(d,i)->{if(!VehicleProfiles.allowed(a)||!VehicleProfiles.current(a.prefs,profile)||!canSwitch(a))return;String provider=providers[i];
   if(includeHa&&provider.equals(source(a.prefs))){if(!a.haConfigured()){if("ha".equals(provider))a.cloud.settings();else if("tecel".equals(provider))tecel(a);else ExternalSettings.show(a,provider);}return;}
   if("ha".equals(provider)){new UiDialog(a).setTitle("Подключить Home Assistant?").setMessage("Прежний источник останется рабочим до успешной проверки HA. Убедитесь, что в интеграции назначен этот же автомобиль.").setNegativeButton("Отмена",null).setPositiveButton("Продолжить",(dd,k)->{if(VehicleProfiles.current(a.prefs,profile)&&VehicleProfiles.allowed(a)&&canSwitch(a))a.cloud.pairing.showFor(VehicleProfiles.active(a.prefs));}).show();return;}
   // Even a saved direct source must be verified before replacing the working source.
   if("tecel".equals(provider))confirmTecel(a,()->tecel(a));else ExternalSettings.show(a,provider);
  }).setNegativeButton("Отмена",null).show();
 }
 private static void switchSourceNow(MainActivity a,String next){
  if(next.equals(source(a.prefs))){if("tecel".equals(next))tecel(a);return;}if(!canSwitch(a))return;
  try{
   String old=source(a.prefs);a.cloud.pause();
   SharedPreferences.Editor ed=a.prefs.edit().putString(deviceKey(old),a.prefs.getString("cloud_device","")).putString("cloud_device",a.prefs.getString(deviceKey(next),"")).putString("online_source",next);if(!"ha".equals(next))ed.putString("direct_provider",next);
   if(!ed.commit())throw new Exception();a.cloud.resetSource();VehicleWidgets.clear(a);
   if(a.haConfigured()){if(a.resumed)a.cloud.resume();show(a);}else if(external(next))ExternalSettings.show(a,next);else if("tecel".equals(next))tecel(a);else a.cloud.settings();
  }catch(Exception e){a.notice("Не удалось сменить источник");}
 }
 static void show(MainActivity a){a.base("online_settings","Онлайн-подключение",VehicleProfiles.label(a.prefs,VehicleProfiles.active(a.prefs)));a.settingsBack(()->a.settings());
  boolean direct=direct(a.prefs);int from=a.root.getChildCount();
  a.root.addView(a.text(a.haConfigured()?name(a.prefs):"Онлайн-подключение не настроено",18,MainActivity.TEXT));a.root.addView(a.text(a.vehicleConnectionSummary(),13,MainActivity.MUTED));a.wrapCard(from,"Активный источник",R.drawable.ic_signal);
  if(external(a.prefs))a.settingsEntry("Настроить подключение",label(source(a.prefs))+" · учётная запись",R.drawable.ic_signal,()->ExternalSettings.show(a,source(a.prefs)));
  else if(direct)a.settingsEntry("Настроить подключение","Tecel · логин и пароль",R.drawable.ic_signal,()->tecel(a));
  else if("ha".equals(source(a.prefs)))a.settingsEntry("Настроить подключение","Home Assistant · сопряжение и адреса",R.drawable.ic_signal,()->a.cloud.settings());
  if("tecel".equals(source(a.prefs))&&tecelSaved(a.prefs)&&!a.prefs.getString("cloud_device","").isEmpty()){
   String device=a.prefs.getString("cloud_device","");
   a.settingsEntry("Время автозапуска",tecelMinutes(a.prefs,device)?"Приблизительные минуты включены":"Подтвердите единицы для этой машины",
      R.drawable.ic_nav_settings,()->tecelTimerSettings(a));
  }
  a.settingsEntry("Изменить источник","Home Assistant или прямая сигнализация",R.drawable.ic_nav_car,()->chooseSource(a,true));
  int checkFrom=a.root.getChildCount();
  TextView result=a.text("Проверка не запускает команды автомобилю",13,MainActivity.MUTED);
  result.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
  Button check=a.button("Проверить подключение",false);check.setEnabled(a.haConfigured());a.root.addView(check);ProgressBar progress=ConnectionProgress.add(a);a.root.addView(result);
  check.setOnClickListener(v->{String profile=VehicleProfiles.token(a.prefs);check.setEnabled(false);check.setText("Проверяем…");ConnectionProgress.set(progress,true);result.setTextColor(MainActivity.MUTED);result.setText("Получаем данные…");a.cloud.checkConnection((ok,message)->{
    if(!VehicleProfiles.current(a.prefs,profile)||!"online_settings".equals(a.page)||!result.isAttachedToWindow())return;
    result.setTextColor(ok?MainActivity.ACCENT:MainActivity.WARN);result.setText(message);ConnectionProgress.set(progress,false);check.setText("Проверить подключение");check.setEnabled(true);
  });});
  a.wrapCard(checkFrom,"Проверка связи",R.drawable.ic_signal);
  if(a.haConfigured())a.settingsEntry("Отключить онлайн-подключение","SMS и профиль сохранятся",R.drawable.ic_signal,()->new ProfileConnectionEdit(a,VehicleProfiles.active(a.prefs)).disable());
  a.root.addView(a.text("Один активный источник на автомобиль. Для другой машины добавьте отдельный профиль. SMS настраивается отдельно. Прямые подключения экспериментальны; используйте только разрешённый доступ.",13,MainActivity.MUTED));
 }
 private static void tecelTimerSettings(MainActivity a){
  if(!VehicleProfiles.allowed(a)||VehicleProfiles.drafting(a.prefs)||!"tecel".equals(source(a.prefs))||!tecelSaved(a.prefs))return;
  ProfileConnectionEdit edit=new ProfileConnectionEdit(a,VehicleProfiles.active(a.prefs));
  String device=edit.oldDevice;
  if(device.isEmpty())return;
  boolean shown=tecelMinutes(a.prefs,device);
  String details=shown?"Скрыть приблизительное время автозапуска для этого автомобиля?":
      "Включайте только если для этой машины проверили, что показание Tecel уменьшается примерно на единицу за минуту. Если сигнализация не присылает свежий таймер, приложение не рассчитывает время само.";
  new UiDialog(a).setTitle("Время автозапуска · "+VehicleProfiles.label(a.prefs,edit.id)).setMessage(details)
      .setNegativeButton("Отмена",null).setPositiveButton(shown?"Выключить":"Включить минуты",(d,k)->{
       if(!edit.current()||VehicleProfiles.drafting(a.prefs)||shown!=tecelMinutes(a.prefs,device))return;
       SharedPreferences.Editor save=a.prefs.edit();
       if(shown)save.remove(TECEL_MINUTES);else save.putString(TECEL_MINUTES,device);
       if(!save.commit()){a.notice("Не удалось сохранить настройку");return;}
       a.cloud.queue();show(a);
      }).show();
 }
 static void tecel(MainActivity a){tecel(a,VehicleProfiles.active(a.prefs));}
 static void tecel(MainActivity a,String target){if(!VehicleProfiles.editable(a.prefs,target)){VehicleProfiles.manage(a);return;}ProfileConnectionEdit edit=new ProfileConnectionEdit(a,target);a.connectionProfile=target;a.base("tecel_settings","Tecel",VehicleProfiles.label(a.prefs,target)+" · экспериментально");a.settingsBack(()->show(a));ConnectionHelp.attach(a,"tecel");a.beginConnectionForm("tecel",target,"tecel");
  int warning=a.root.getChildCount();a.root.addView(a.text("Неофициальный протокол · личное некоммерческое использование. Разрешение поставщика на сторонний API не подтверждено. Соблюдайте условия сервиса.",14,MainActivity.WARN));Button terms=a.button("Условия Tecel",false);a.root.addView(terms);terms.setOnClickListener(v->openPolicy(a,TECEL_TERMS));Button privacy=a.button("Конфиденциальность Tecel",false);a.root.addView(privacy);privacy.setOnClickListener(v->openPolicy(a,TECEL_PRIVACY));a.wrapCard(warning,"Важно",R.drawable.ic_guard_status);
  int from=a.root.getChildCount();EditText login=new EditText(a);login.setSingleLine(true);login.setSaveEnabled(false);login.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);login.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);login.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);login.setHint("Логин аккаунта Призрак");a.styleField(login);a.root.addView(login);
  SecretField passwordEntry=SecretField.themed(a,!edit.get("tecel_cipher").isEmpty()?"Пароль сохранён · пустое поле — не менять":"Пароль аккаунта Призрак",false);EditText password=passwordEntry.input;a.root.addView(passwordEntry);try{login.setText(edit.credentials(SecureStorage.Kind.TECEL).optString("login",""));}catch(Exception ignored){}a.connectionForm.attach("login",login);a.connectionForm.secret(password);
  a.root.addView(a.text("Данные шифруются на телефоне. Подключение только к services.tecel.ru по HTTPS/WSS. Неофициальный API может измениться; параллельные сессии официального приложения или HA могут конфликтовать.",13,MainActivity.MUTED));a.wrapCard(from,"Авторизация",R.drawable.ic_signal);
  if(!edit.archived&&tecelSaved(a.prefs)&&"tecel".equals(source(a.prefs))){from=a.root.getChildCount();Button forget=a.destructive("Удалить подключение");a.root.addView(forget);forget.setOnClickListener(v->new UiDialog(a).setTitle("Удалить данные Tecel?").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,k)->{if(!canSwitch(a))return;boolean selected="tecel".equals(source(a.prefs));if(selected)a.cloud.pause();SharedPreferences.Editor e=a.prefs.edit().remove("tecel_cipher").remove("tecel_iv").remove("tecel_device").remove("tecel_name").remove(TECEL_MINUTES);if(selected)e.remove("cloud_device");if(!e.commit()){a.notice("Не удалось удалить подключение");return;}SecureStorage.delete(a,SecureStorage.Kind.TECEL);DashboardSnapshot.clearSource(a,true);a.cloud.tecelAuth.clear();if(selected){a.cloud.resetSource();VehicleWidgets.clear(a);}tecel(a);}).show());a.wrapCard(from,"Управление подключением",R.drawable.ic_nav_settings);}
  from=a.root.getChildCount();
  Button save=a.button("Проверить и выбрать автомобиль",true);a.root.addView(save);ProgressBar progress=ConnectionProgress.add(a);
  TextView result=a.text("Прежнее подключение сохраняется до подтверждения нового.",13,MainActivity.MUTED);a.root.addView(result);result.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
  save.setOnClickListener(v->{if(!edit.current()||!canSwitch(a))return;try{
   JSONObject old=edit.credentials(SecureStorage.Kind.TECEL);String l=login.getText().toString().trim(),pw=password.getText().toString();
   if(l.isEmpty()){login.setError("Введите логин");return;}
   if(pw.isEmpty()&&l.equals(old.optString("login","")))pw=old.optString("password","");
   if(pw.isEmpty()){password.setError("Введите пароль");return;}
   password.setText("");new TecelSetup(a,save,result,progress,l,pw,target).start();
  }catch(Exception ex){a.notice(SecureStorage.needsAuth(ex)?SecureStorage.error(ex):"Не удалось начать проверку Tecel");}});
  Button cancel=a.button("Отменить проверку",false);cancel.setOnClickListener(v->{if(a.tecelSetup!=null)a.tecelSetup.cancel(true);});a.root.addView(cancel);
  a.wrapCard(from,"Проверка и сохранение",R.drawable.ic_signal);
 }
}
