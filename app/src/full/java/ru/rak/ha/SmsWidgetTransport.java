package ru.rak.ha;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.security.keystore.*;
import android.telephony.SmsManager;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Shared encrypted GSM credential; widget sends exactly once only after the existing auth flow. */
final class SmsWidgetTransport {
 private SmsWidgetTransport(){}
 static boolean send(Context c,int widgetId,SmsProfile.Config expected,String code,String profile)throws Exception{
  if(DemoSession.enabled(c)||!LegalScreen.accepted(c)||SecureStorage.deviceLocked(c)||c.checkSelfPermission(Manifest.permission.SEND_SMS)!=PackageManager.PERMISSION_GRANTED)return false;
  SharedPreferences p=SecureStorage.prefs(c);
  synchronized(WidgetCommand.lock){
   if(expected==null||!VehicleProfiles.current(p,profile)||VehicleProfiles.drafting(p)||!SmsWidget.owns(c,widgetId)||!expected.ready()||!expected.same(SmsWidget.config(c,widgetId)))return false;
   int index=SmsWidget.index(c,widgetId);if(index<0||!SmsProtocol.commands(expected.model)[index].code.equals(code))return false;
   String pin=SecureStorage.readProfileText(c,SecureStorage.Kind.SMS,expected.id,expected.cipher,expected.iv);
   String body=SmsProtocol.body(expected.model,expected.password,expected.legacy,pin,code);
   if(!expected.same(SmsWidget.config(c,widgetId))||SecureStorage.deviceLocked(c))return false;
   Intent sent=new Intent(c,SmsWidgetResult.class).setAction("ru.rak.ha.SMS_WIDGET_SENT");PendingIntent pi=PendingIntent.getBroadcast(c,(int)(System.nanoTime()&0x7fffffff),sent,PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_IMMUTABLE);
   SmsManager.getDefault().sendTextMessage(expected.number,null,body,pi,null);return true;
  }
 }
}
