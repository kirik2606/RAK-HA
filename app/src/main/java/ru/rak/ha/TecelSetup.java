package ru.rak.ha;

import android.app.Dialog;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** Read-only, RAM-only candidate authorization. Never projects a candidate into active settings. */
final class TecelSetup {
 final MainActivity a;final Button submit;final TextView status;final String profile,oldSource,oldDevice;
 String login,password;TecelClient client;Dialog dialog;boolean finished;
 TecelSetup(MainActivity a,Button submit,TextView status,String login,String password){
  this.a=a;this.submit=submit;this.status=status;this.login=login;this.password=password;
  profile=VehicleProfiles.token(a.prefs);oldSource=OnlineSettings.source(a.prefs);oldDevice=a.prefs.getString("cloud_device","");
 }
 boolean current(){return !finished&&a.tecelSetup==this&&VehicleProfiles.allowed(a)&&VehicleProfiles.current(a.prefs,profile)&&"tecel_settings".equals(a.page)&&status.isAttachedToWindow();}
 void start(){
  if(!VehicleProfiles.allowed(a)||!OnlineSettings.canSwitch(a))return;
  a.tecelSetup=this;submit.setEnabled(false);status.setTextColor(MainActivity.MUTED);status.setText("Проверяем учётную запись Tecel…");
  a.cloud.pause();
  client=new TecelClient(a,new TecelClient.AuthCache(),new TecelClient.Listener(){
   public void devices(JSONArray list){if(current())choose(list);else cancel(false);}
   public void event(String id,JSONObject state){}
   public void completion(int id,boolean ok){}
   public void failure(String reason,boolean credentials){if(current())fail(reason);else cancel(false);}
  },null,login,password);
  client.start();
 }
 void choose(JSONArray list){
  LinkedHashMap<String,String> cars=new LinkedHashMap<>();
  for(int i=0;i<list.length();i++){JSONObject d=list.optJSONObject(i);long id=d==null?-1:d.optLong("device_id",-1);if(id>0)cars.put(String.valueOf(id),d.optString("name","Автомобиль"));}
  if(cars.isEmpty()){fail("В аккаунте Tecel нет автомобилей");return;}
  ArrayList<String> ids=new ArrayList<>(cars.keySet());String[] labels=new String[ids.size()];
  for(int i=0;i<ids.size();i++)labels[i]=cars.get(ids.get(i))+" · "+ids.get(i);
  status.setText("Авторизация пройдена · выберите автомобиль");
  dialog=new UiDialog(a).setTitle("Автомобиль в аккаунте Tecel").setItems(labels,(d,i)->{if(current())confirm(ids.get(i),cars.get(ids.get(i)));else cancel(false);}).setNegativeButton("Отмена",(d,k)->cancel(true)).show();
  dialog.setOnCancelListener(d->cancel(true));
 }
 void confirm(String device,String name){
  if(!current())return;
  if("tecel".equals(oldSource)&&!oldDevice.isEmpty()&&!oldDevice.equals(device)){
   fail("Выбран другой автомобиль. Добавьте его отдельным профилем; прежнее подключение сохранено.");return;
  }
  if(!VehicleProfiles.drafting(a.prefs)&&(a.haConfigured()||a.smsConfigured())&&!"tecel".equals(oldSource)){
   dialog=new UiDialog(a).setTitle("Это тот же автомобиль?").setMessage(VehicleProfiles.label(a.prefs,VehicleProfiles.active(a.prefs))+" → "+name+"\nЗамените источник только для этой же машины. Для другой создайте отдельный профиль.").setNegativeButton("Отмена",(d,k)->cancel(true)).setPositiveButton("Это тот же автомобиль",(d,k)->commit(device,name)).show();
   dialog.setOnCancelListener(d->cancel(true));
  }else commit(device,name);
 }
 void commit(String device,String name){
  if(!current()){cancel(false);return;}
  synchronized(WidgetCommand.lock){
   if(WidgetCommand.busy(a)||WidgetCommand.appCommand.get()||WidgetCommand.sending.get()||WidgetRead.running.get()){fail("Дождитесь завершения операции. Прежнее подключение сохранено.");return;}
   try{
    SharedPreferences.Editor ed=a.prefs.edit();
    OnlineSettings.store(a,ed,login,password);
    if(!"tecel".equals(oldSource))ed.putString(OnlineSettings.deviceKey(oldSource),oldDevice);
    ed.putString("online_source","tecel").putString("direct_provider","tecel").putString("tecel_device",device).putString("cloud_device",device).putString("tecel_name",name).putBoolean("onboarding_seen",true)
      .remove("external_cipher").remove("external_iv").remove("external_device").remove("external_name");
    if(VehicleProfiles.drafting(a.prefs))ed.putBoolean(VehicleProfiles.VERIFIED,true);
    if(!ed.commit())throw new IllegalStateException();
   }catch(Exception e){fail(SecureStorage.needsAuth(e)?SecureStorage.error(e):"Не удалось сохранить подключение Tecel");return;}
   finish();
   SecureStorage.cleanup(a);DashboardSnapshot.clearSource(a,true);a.cloud.resetSource();VehicleWidgets.clear(a);
   if(VehicleProfiles.drafting(a.prefs))VehicleProfiles.finishDraft(a);
   else if(a.settingsTrail.contains("online_settings"))a.returnToSettings("online_settings");
   else a.cloud.show();
   a.startUnlocked();a.banner("Подключение сохранено","Авторизация и выбор автомобиля подтверждены",true);
  }
 }
 void finish(){finished=true;login=null;password=null;TecelClient old=client;client=null;if(old!=null)old.close();if(a.tecelSetup==this)a.tecelSetup=null;}
 void cancel(boolean resume){if(finished)return;finish();if(dialog!=null&&dialog.isShowing())dialog.dismiss();if(status.isAttachedToWindow()){submit.setEnabled(true);status.setText("Проверка отменена · прежнее подключение сохранено");}if(resume)a.startUnlocked();}
 void fail(String message){if(finished)return;finish();if(status.isAttachedToWindow()){submit.setEnabled(true);status.setTextColor(MainActivity.WARN);status.setText(message);}a.startUnlocked();}
}
