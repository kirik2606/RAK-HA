package ru.rak.ha;

import android.app.PendingIntent;
import android.content.Intent;
import android.database.ContentObserver;
import android.database.Cursor;

/** Store edition has no privileged messaging operations, irrespective of compiler dead-code elimination. */
final class SmsPlatform {
 private SmsPlatform(){}
 static boolean canRead(MainActivity a){return false;}
 static boolean canSend(MainActivity a){return false;}
 static void requestRead(MainActivity a,int code){}
 static void requestSend(MainActivity a,int code){}
 static void observe(MainActivity a,ContentObserver observer){throw new UnsupportedOperationException();}
 static Cursor inbox(MainActivity a,String[] aliases){return null;}
 static void send(String number,String body,PendingIntent sent){throw new UnsupportedOperationException();}
 static Intent contactFallback(){throw new UnsupportedOperationException();}
}
