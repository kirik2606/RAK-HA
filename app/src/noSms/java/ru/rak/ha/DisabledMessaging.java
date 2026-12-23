package ru.rak.ha;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.EditText;

// Compile-time facades for shared source. No telephony/contact APIs, phone-number
// parsing, command templates, preferences, content providers or implicit intents.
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
final class SmsProtocol {
 static final String TEC="tecel";
 static final String[] IDS={}, LABELS={};
 static final class Command { int icon; String label="",shortLabel="",code=""; boolean confirmOnly,engineStart; String warning(){return "";} }
 static Command[] commands(String m){return new Command[0];}
 static String name(String m){return "";}
 static boolean optionalPassword(String m){return false;}
 static boolean validPassword(String m,boolean use,String p){return false;}
 static String body(String m,boolean pwd,boolean legacy,String p,String code){return "";}
}
final class SmsProfile {
 static final String MODEL="sms_model",PASSWORD="sms_password";
 static final class Config { String id="",model="",number="",cipher="",iv="";boolean password,legacy;boolean ready(){return false;}boolean same(Config o){return false;} }
 static boolean configured(SharedPreferences p){return false;}
 static Config capture(SharedPreferences p,String id){return null;}
 static String model(SharedPreferences p){return "";}
 static boolean password(SharedPreferences p){return false;}
 static String category(SharedPreferences p,String s){return "";}
 static String format(SharedPreferences p,String s){return "";}
}
final class SmsAddress {static String normalize(String s){return "";}static String[] aliases(String s){return new String[0];}static String selection(int c){return "";}}
final class SmsDisplay { static String format(String s){return "";} }
final class SmsSenderName {static final String DEFAULT="";static boolean same(String a,String b){return false;}static String clean(String s){return "";}static String phone(String s){return "";}static String label(String a,String b,String c){return "";}}
final class SmsPhoneInput {static void attach(EditText e){}static String format(String s){return "";}static String saved(String s){return "";}static String canonical(String s){return "";}}
