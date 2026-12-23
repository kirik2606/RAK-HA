package ru.rak.ha;

import android.content.Context;
import android.content.Intent;

// Compile-time facades for shared source. No telephony/contact APIs, phone-number
// parsing, content providers, recipient lookup or sending. Templates are ordinary shared, pure code.
final class SmsArrival {
 long highest=-1; String sender="";
 SmsArrival(MainActivity unused) {}
 void scan(boolean unused) {}
}
final class SmsContactPicker {
 static final class Result { String number="",name=""; }
 static Intent intent(){throw new UnsupportedOperationException();}
 static Result read(Context unused,Intent intent){return null;}
}
final class SmsWidget {
 static final String EXTRA="";
 static boolean owns(Context c,int id){return false;}
 static boolean configured(Context c,int id){return false;}
 static boolean configured(Context c){return false;}
 static int index(Context c,int id){return -1;}
 static SmsProfile.Config config(Context c,int id){return null;}
 static void chooseInApp(MainActivity a,int id) {}
 static void refresh(Context c) {}
}
final class SmsWidgetTransport {
 static boolean send(Context c,int id,SmsProfile.Config cfg,String code,String profile){return false;}
}
