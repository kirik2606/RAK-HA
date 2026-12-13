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
 final MainActivity a;final Button submit;final TextView status;final android.widget.ProgressBar progress;final String profile,oldSource,oldDevice;final ProfileConnectionEdit edit;
 String login,password;TecelClient client;Dialog dialog;boolean finished;
 TecelSetup(MainActivity a,Button submit,TextView status,android.widget.ProgressBar progress,String login,String password,String target){
  this.a=a;this.submit=submit;this.status=status;this.progress=progress;this.login=login;this.password=password;
  profile=VehicleProfiles.token(a.prefs);edit=new ProfileConnectionEdit(a,target);oldSource=edit.oldSource;oldDevice=edit.oldDevice;
 }
 boolean current(){return !finished&&a.tecelSetup==this&&edit.current()&&VehicleProfiles.current(a.prefs,profile)&&"tecel_settings".equals(a.page)&&status.isAttachedToWindow();}
 void start(){
  if(!VehicleProfiles.allowed(a)||!OnlineSettings.canSwitch(a))return;
  a.tecelSetup=this;submit.setEnabled(false);submit.setText("Проверяем…");ConnectionProgress.set(progress,true);status.setTextColor(MainActivity.MUTED);status.setText("Проверяем учётную запись Tecel…");
  if(edit.archived&&(TecelClient.inUse()||ExternalCloudSession.active.get()>0)){fail("Источник занят · повторите позже");return;}
  if(!edit.archived)a.cloud.pause();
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
  ConnectionProgress.set(progress,false);submit.setText("Выберите автомобиль");status.setText("Авторизация пройдена · выберите автомобиль");
  dialog=new UiDialog(a).setTitle("Автомобиль в аккаунте Tecel").setItems(labels,(d,i)->{if(current())confirm(ids.get(i),cars.get(ids.get(i)));else cancel(false);}).setNegativeButton("Отмена",(d,k)->cancel(true)).show();
  dialog.setOnCancelListener(d->cancel(true));
 }
 void confirm(String device,String name){
  if(!current())return;
  if("tecel".equals(oldSource)&&!oldDevice.isEmpty()&&!oldDevice.equals(device)){fail("Выбран другой автомобиль. Добавьте его отдельным профилем; прежнее подключение сохранено.");return;}
  if(!VehicleProfiles.drafting(a.prefs)&&edit.configured()&&!"tecel".equals(oldSource)){
   dialog=new UiDialog(a).setTitle("Это тот же автомобиль?").setMessage(VehicleProfiles.label(a.prefs,edit.id)+" → "+name+"\nДля другой машины создайте отдельный профиль.").setNegativeButton("Отмена",(d,k)->cancel(true)).setPositiveButton("Это тот же автомобиль",(d,k)->commit(device,name)).show();dialog.setOnCancelListener(d->cancel(true));
  }else commit(device,name);
 }
 void commit(String device,String name){
  if(!current()){cancel(false);return;}
  try{edit.commitDirect("tecel",device,name,new JSONObject().put("login",login).put("password",password));}
  catch(Exception e){fail(SecureStorage.needsAuth(e)?SecureStorage.error(e):"Не удалось сохранить подключение Tecel");return;}
  finish();edit.completed();
 }
 void finish(){ConnectionProgress.set(progress,false);submit.setText("Проверить и выбрать автомобиль");finished=true;login=null;password=null;TecelClient old=client;client=null;if(old!=null)old.close();if(a.tecelSetup==this)a.tecelSetup=null;}
 void cancel(boolean resume){if(finished)return;finish();if(dialog!=null&&dialog.isShowing())dialog.dismiss();if(status.isAttachedToWindow()){submit.setEnabled(true);status.setText("Проверка отменена · прежнее подключение сохранено");}if(resume)a.startUnlocked();}
 void fail(String message){if(finished)return;finish();if(status.isAttachedToWindow()){submit.setEnabled(true);status.setTextColor(MainActivity.WARN);status.setText(message);}a.startUnlocked();}
}
