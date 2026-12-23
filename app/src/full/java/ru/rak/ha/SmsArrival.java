package ru.rak.ha;
import android.database.Cursor;
import android.provider.Telephony;
import android.Manifest;
import java.util.ArrayList;

/** Only foreground inbox changes, from the configured sender. Never scans other senders. */
final class SmsArrival {
 final MainActivity a;long highest=-1;String sender="";
 SmsArrival(MainActivity a){this.a=a;}
 void scan(boolean baseline){
  if(a.demo()||!a.resumed||a.gate==null||a.gate.locked||!LegalScreen.accepted(a.prefs)||!a.granted(Manifest.permission.READ_SMS))return;
  String configured=a.prefs.getString("number",""),normalized=SmsAddress.normalize(configured);String[] aliases=SmsAddress.aliases(configured);if(aliases.length==0)return;
  boolean seed=baseline||highest<0||!normalized.equals(sender);long max=seed?0:highest;
  ArrayList<String> fresh=new ArrayList<>();
  try(Cursor c=a.getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI,new String[]{"_id","address","body"},SmsAddress.selection(aliases.length),aliases,"_id DESC")){
   if(c==null)return;while(c.moveToNext()){
    if(!normalized.equals(SmsAddress.normalize(c.getString(1))))continue;long id=c.getLong(0);if(!seed&&id<=highest)break;max=Math.max(max,id);
    if(seed)break;if(fresh.size()<20)fresh.add(c.getString(2));
   }
  }catch(Exception e){return;}
  highest=max;sender=normalized;for(int i=fresh.size()-1;i>=0;i--)a.smsNotice(fresh.get(i));
 }
}
