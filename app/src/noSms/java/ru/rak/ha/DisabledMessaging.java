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
final class SmsWidgetTransport {
 static boolean send(Context c,int id,SmsProfile.Config cfg,String code,String profile){return false;}
}
