package ru.rak.ha;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Intent;
import android.database.ContentObserver;
import android.database.Cursor;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.telephony.SmsManager;

/** Only the regular distribution may touch privileged platform messaging. */
final class SmsPlatform {
 private SmsPlatform(){}
 static boolean canRead(MainActivity a){return a.granted(Manifest.permission.READ_SMS);}
 static boolean canSend(MainActivity a){return a.granted(Manifest.permission.SEND_SMS);}
 static void requestRead(MainActivity a,int code){a.requestPermissions(new String[]{Manifest.permission.READ_SMS},code);}
 static void requestSend(MainActivity a,int code){a.requestPermissions(new String[]{Manifest.permission.SEND_SMS},code);}
 static void observe(MainActivity a,ContentObserver observer){a.getContentResolver().registerContentObserver(Telephony.Sms.CONTENT_URI,true,observer);}
 static Cursor inbox(MainActivity a,String[] aliases){return a.getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI,new String[]{"address","body","date"},SmsAddress.selection(aliases.length),aliases,"date DESC");}
 static void send(String number,String body,PendingIntent sent){SmsManager.getDefault().sendTextMessage(number,null,body,sent,null);}
 static Intent contactFallback(){return new Intent(Intent.ACTION_GET_CONTENT).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);}
}
