package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;

/** Restrictive receipt only: no telemetry, credential, or permission to send. */
final class TecelStartAttempts {
 private TecelStartAttempts(){}
 static SharedPreferences prefs(Context c){return c.getSharedPreferences("tecel_start_attempts",Context.MODE_PRIVATE);}
 static boolean blocksWidgetStart(Context c,String source,String profile,String device,int action){
  if(action!=AutostartState.START||!"tecel".equals(source))return false;
  try{return prefs(c).getLong(TecelRetainedStart.privateBinding(profile,device),0)>0;}
  catch(RuntimeException unreadable){return true;}
 }
}
