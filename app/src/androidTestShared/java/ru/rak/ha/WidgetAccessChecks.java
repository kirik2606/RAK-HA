package ru.rak.ha;
import android.content.Context;
import android.content.SharedPreferences;
/** Runs on Android with an isolated fictitious preference file, never against a vehicle. */
final class WidgetAccessChecks {
 static void check(boolean yes){if(!yes)throw new AssertionError("widget permission vs ordinary network");}
 static void run(Context c){
  check(ProfileWidgetRead.accessLost(new RakApiTransport.Refused(true)));
  check(ProfileWidgetRead.accessLost(new DirectCloudApi.Failure("denied",true,false)));
  check(ProfileWidgetRead.accessLost(new ProfileWidgetRead.VehicleRemoved()));
  check(!ProfileWidgetRead.accessLost(new RakApiTransport.Refused(false)));
  check(!ProfileWidgetRead.accessLost(new DirectCloudApi.Failure("limited",false,true)));
  check(!ProfileWidgetRead.accessLost(new java.net.SocketTimeoutException()));
  SharedPreferences p=c.getSharedPreferences("synthetic_field_merge_widget_acl",0);
  try{
   p.edit().clear().putString("identity","synthetic").putLong("received",123L)
    .putString("battery_voltage","12.5").putString("unit_battery_voltage","V").putString("guard","on")
    .putString("cmd_guard_on","guard_on").putString(WidgetViewStore.KEY,"synthetic").putLong("command_until",54321L)
    .putString("read_ticket","synthetic-2").commit();
   ProfileWidgetRead.forgetValues(p);
   check(!p.contains("identity")&&!p.contains("received")&&!p.contains("battery_voltage")&&!p.contains("unit_battery_voltage")
     &&!p.contains("guard")&&!p.contains("cmd_guard_on")&&!p.contains(WidgetViewStore.KEY)&&p.getBoolean("stale",false));
   check(p.getLong("command_until",0)==54321L&&"synthetic-2".equals(p.getString("read_ticket","")));
  }finally{p.edit().clear().commit();}
 }
}
