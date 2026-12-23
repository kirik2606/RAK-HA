package ru.rak.ha;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/** Handoff a user-selected template. Never use a SIM, read messages, log a draft or send in the background. */
final class StoreSmsComposer {
 private StoreSmsComposer(){}
 static Intent buildIntent(String rawNumber,String body){
  String number=SmsSenderName.phone(rawNumber);
  if(number.isEmpty() || body==null || body.isEmpty())return null;
  return new Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:"+number)).putExtra("sms_body",body);
 }
 private static void notice(Activity a,String msg){
  if(a instanceof MainActivity)((MainActivity)a).notice(msg);
  else Toast.makeText(a,msg,Toast.LENGTH_LONG).show();
 }
 static boolean open(Context c,String number,String body){
  if(!(c instanceof Activity))return false;
  Activity a=(Activity)c;
  if(a.isFinishing()||a.isDestroyed())return false;
  Intent draft=buildIntent(number,body);
  if(draft==null){notice(a,"Проверьте номер автомобиля и шаблон сообщения");return false;}
  try { a.startActivity(draft); return true; }
  catch(ActivityNotFoundException | SecurityException unavailable){
   // Do not copy secret-bearing templates to the system clipboard or offer other recipients/apps.
   notice(a,"Не удалось открыть приложение для SMS. Установите или выберите его в настройках Android. Сообщение не отправлено.");
   return false;
  }
 }
}
