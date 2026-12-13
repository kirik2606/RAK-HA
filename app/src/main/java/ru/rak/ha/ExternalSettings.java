package ru.rak.ha;
import android.content.*;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.nio.charset.StandardCharsets;

/** Authorize a chosen account, enumerate vehicles, then atomically replace only this profile's direct provider. */
final class ExternalSettings {
 static final AtomicBoolean busy=new AtomicBoolean();
 final MainActivity a;final String provider,profile;final View screen;final EditText login,password,appId,appSecret;final Button submit;final ProviderConfig config;final ProgressBar progress;final TextView feedback;
 DirectCloudApi api;String appToken="",user="",pass="";int challenges;
 static void show(MainActivity a,String provider){if(!OnlineSettings.external(provider)||!VehicleProfiles.allowed(a)||!OnlineSettings.canSwitch(a))return;new ExternalSettings(a,provider);}
 ExternalSettings(MainActivity a,String provider){
  this.a=a;this.provider=provider;profile=VehicleProfiles.token(a.prefs);config=ProviderConfig.load(a);
  a.settingsProvider=provider;a.base("external_settings",OnlineSettings.label(provider),VehicleProfiles.label(a.prefs,VehicleProfiles.active(a.prefs))+" · экспериментально");screen=a.root;a.settingsBack(()->OnlineSettings.show(a));ConnectionHelp.attach(a,provider);
  a.root.addView(a.text("Неофициальный независимый клиент. Используйте только свою учётную запись и разрешённые ключи. Команды могут не выполняться; проверяйте состояние автомобиля. При успешном сохранении другое прямое подключение этого профиля будет заменено. HA и SMS не меняются.",14,MainActivity.WARN));
  int from=a.root.getChildCount();login=field("Логин",false);password=field("Пароль",true);
  boolean star="starline".equals(provider),zont="zont".equals(provider);
  appId=star?field("Свой App ID",false):null;appSecret=star?field("Свой App Secret",true):null;
  a.root.addView(a.text(star?"Введите App ID и App Secret своего приложения StarLine Open API, а также логин и пароль той же учётной записи. При необходимости сервис запросит CAPTCHA или SMS-код.":zont?"Введите логин и пароль ZONT. Токен запрашивается автоматически.":"Введите логин и пароль Pandora. Токен получается автоматически через экспериментальное подключение, как в HA.",13,MainActivity.MUTED));
  a.wrapCard(from,"Авторизация",R.drawable.ic_signal);
  if(!config.configured(provider))a.root.addView(a.text("В этой сборке отсутствуют данные приложения RAK для производителя. Установите настроенный предрелиз.",13,MainActivity.WARN));
  if(star){Button help=a.button("Как получить App ID и App Secret?",false);a.root.addView(help);help.setOnClickListener(v->ConnectionHelp.show(a,provider));}
  submit=a.button("Проверить и выбрать автомобиль",true);a.root.addView(submit);submit.setEnabled(config.configured(provider));submit.setOnClickListener(v->start());
  progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(MainActivity.ACCENT));progress.setVisibility(View.GONE);a.root.addView(progress,new LinearLayout.LayoutParams(-1,a.dp(4)));
  feedback=a.text("",14,MainActivity.MUTED);feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);feedback.setVisibility(View.GONE);a.root.addView(feedback);
  if(OnlineSettings.externalSaved(a.prefs)&&provider.equals(OnlineSettings.directProvider(a.prefs))){
   Button forget=a.destructive("Удалить подключение");a.root.addView(forget);forget.setOnClickListener(v->new UiDialog(a).setTitle("Удалить прямое подключение?").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,k)->forget()).show());
  }
 }
 EditText field(String hint,boolean secret){a.root.addView(a.text(hint,14,MainActivity.TEXT));if(secret){SecretField entry=SecretField.themed(a,"Введите "+hint,false);a.root.addView(entry);return entry.input;}EditText e=new EditText(a);e.setSingleLine(true);e.setHint(hint);e.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_VARIATION_NORMAL));e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);a.styleField(e);a.root.addView(e);return e;}
 boolean current(){return VehicleProfiles.allowed(a)&&VehicleProfiles.current(a.prefs,profile)&&"external_settings".equals(a.page)&&screen==a.root&&!a.isFinishing();}
 void clear(){if(api!=null){api.close();api=null;}pass="";user="";appToken="";challenges=0;}
 void waiting(String message){submit.setText("Проверяем…");submit.setEnabled(false);progress.setVisibility(View.VISIBLE);feedback.setTextColor(MainActivity.MUTED);feedback.setText(message);feedback.setVisibility(View.VISIBLE);}
 void stopWaiting(String message,boolean error,boolean enable){submit.setText("Проверить и выбрать автомобиль");progress.setVisibility(View.GONE);feedback.setTextColor(error?MainActivity.WARN:MainActivity.MUTED);feedback.setText(message);feedback.setVisibility(message.isEmpty()?View.GONE:View.VISIBLE);submit.setEnabled(enable&&config.configured(provider));}
 void stage(String message){a.runOnUiThread(()->{if(current())waiting(message);});}
 static boolean validKey(String value){return value!=null&&!value.isEmpty()&&value.length()<=1024&&value.matches("[!-~]+");}
 void start(){if(!current()||!OnlineSettings.canSwitch(a)||!config.configured(provider)||!busy.compareAndSet(false,true))return;
  user=login.getText().toString().trim();pass=password.getText().toString();
  final String id=appId==null?"":appId.getText().toString().trim(), secret=appSecret==null?"":appSecret.getText().toString();
  if(appId!=null&&(!validKey(id)||!validKey(secret))){clear();busy.set(false);stopWaiting("Введите корректные App ID и App Secret своего приложения StarLine",true,true);return;}
  password.setText("");if(appSecret!=null)appSecret.setText("");
  if(user.isEmpty()||pass.isEmpty()){clear();busy.set(false);stopWaiting("Введите логин и пароль",true,true);return;}
  waiting("Проверяем подключение…");
  new Thread(()->{try{
   api=new DirectCloudApi(provider,new JSONObject());
   if("starline".equals(provider)){stage("StarLine · проверяем ключ приложения…");appToken=api.starApplication(id,secret);star(null,null,null);return;}
   if("zont".equals(provider)){api.credentials=api.zontToken(user,pass,config.value("ZONT_CLIENT_EMAIL"));}
   else api.credentials=api.pandoraLogin(user,pass);
   choose();
  }catch(Exception e){failure(e);}},"external-auth").start();
 }
 void star(String sms,String sid,String captcha)throws Exception{
  stage("StarLine · проверяем авторизацию…");
  DirectCloudApi.StarChallenge response=api.starLogin(appToken,user,pass,sms,sid,captcha);
  if("complete".equals(response.type)){api.credentials=api.starExchange(response.value);choose();return;}
  if(++challenges>3)throw new DirectCloudApi.Failure("Слишком много попыток. Начните вход заново.",true,false);
  boolean isCaptcha="captcha".equals(response.type);
  android.graphics.Bitmap image=isCaptcha?api.starCaptcha(response.url):null;
  a.runOnUiThread(()->{
   busy.set(false);if(!current()){clear();return;}stopWaiting("StarLine · требуется подтверждение",false,false);
   EditText code=new EditText(a);code.setSingleLine(true);code.setSaveEnabled(false);code.setHint("Код");code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);code.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);a.styleField(code);LinearLayout form=a.vertical();
   if(image!=null){ImageView picture=new ImageView(a);picture.setImageBitmap(image);picture.setAdjustViewBounds(true);picture.setScaleType(ImageView.ScaleType.FIT_CENTER);form.addView(picture,new LinearLayout.LayoutParams(-1,a.dp(120)));}
   form.addView(code);
   android.app.Dialog challenge=new UiDialog(a).setTitle(isCaptcha?"StarLine · CAPTCHA":"StarLine · SMS-код").setView(form).setNegativeButton("Отмена",(d,k)->{clear();stopWaiting("Вход отменён",false,true);}).setPositiveValidator(()->!code.getText().toString().trim().isEmpty()).setPositiveButton("Продолжить",(d,k)->{
    if(!current()||!busy.compareAndSet(false,true)){clear();stopWaiting("Вход отменён",false,true);return;}String value=code.getText().toString().trim();code.setText("");waiting("StarLine · проверяем код…");
    new Thread(()->{try{star(isCaptcha?sms:value,isCaptcha?response.value:sid,isCaptcha?value:captcha);}catch(Exception e){failure(e);}},"starline-challenge").start();
   }).show();
   challenge.setOnCancelListener(d->{clear();stopWaiting("Вход отменён",false,true);});
  });
 }
 void choose()throws Exception{
  stage("Получаем список автомобилей…");List<DirectCloudModel.Vehicle> cars=api.read();JSONObject credentials=new JSONObject(api.credentials.toString());clear();
  a.runOnUiThread(()->{busy.set(false);if(!current())return;stopWaiting(cars.isEmpty()?"Автомобили не найдены":"Подключение проверено · выберите автомобиль",cars.isEmpty(),true);if(cars.isEmpty())return;
   String[] names=new String[cars.size()];for(int i=0;i<names.length;i++)names[i]=cars.get(i).name+" · "+cars.get(i).id;
   new UiDialog(a).setTitle("Выберите автомобиль").setItems(names,(d,i)->save(credentials,cars.get(i))).setNegativeButton("Отмена",null).show();
  });
 }
 void failure(Exception e){String msg=e instanceof DirectCloudApi.Failure?e.getMessage():"Не удалось авторизоваться. Проверьте данные подключения.";clear();a.runOnUiThread(()->{busy.set(false);if(current()){stopWaiting(msg,true,true);a.notice(msg);}});}
 void save(JSONObject credentials,DirectCloudModel.Vehicle car){if(!current()||!OnlineSettings.canSwitch(a))return;try{
  a.cloud.pause();String old=OnlineSettings.source(a.prefs);SharedPreferences.Editor ed=a.prefs.edit();if("ha".equals(old))ed.putString("ha_device",a.prefs.getString("cloud_device",""));
  SecureStorage.write(a,ed,SecureStorage.Kind.EXTERNAL,credentials.toString().getBytes(StandardCharsets.UTF_8));
  ed.putString("direct_provider",provider).putString("online_source",provider).putString("external_device",car.id).putString("external_name",car.name).putString("cloud_device",car.id).putBoolean("onboarding_seen",true).remove("tecel_cipher").remove("tecel_iv").remove("tecel_device").remove("tecel_name");
  if(!ed.commit())throw new IllegalStateException();SecureStorage.delete(a,SecureStorage.Kind.TECEL);a.cloud.resetSource();VehicleWidgets.clear(a);if(VehicleProfiles.drafting(a.prefs))VehicleProfiles.finishDraft(a);else{if(a.settingsTrail.contains("online_settings"))a.returnToSettings("online_settings");else a.cloud.show();a.cloud.resume();}a.banner("Настройки сохранены","",true);
 }catch(Exception e){a.notice(SecureStorage.error(e));a.cloud.resume();}}
 void forget(){if(!current()||!OnlineSettings.canSwitch(a))return;a.cloud.pause();SharedPreferences.Editor ed=a.prefs.edit().remove("external_cipher").remove("external_iv").remove("external_device").remove("external_name").remove("direct_provider");if(OnlineSettings.external(a.prefs))ed.putString("online_source","ha").putString("cloud_device",a.prefs.getString("ha_device",""));if(!ed.commit()){a.notice("Не удалось удалить подключение");a.cloud.resume();return;}SecureStorage.delete(a,SecureStorage.Kind.EXTERNAL);a.cloud.resetSource();VehicleWidgets.clear(a);a.returnToSettings("online_settings");a.cloud.resume();}
}
