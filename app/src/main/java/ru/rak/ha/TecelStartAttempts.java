package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;

/** Restrictive receipt only: no telemetry, credential, or permission to send. */
final class TecelStartAttempts {
 private TecelStartAttempts(){}
 static SharedPreferences prefs(Context c){return c.getSharedPreferences("tecel_start_attempts",Context.MODE_PRIVATE);}
 // Capture the exact outstanding receipt before the user confirms this vehicle/action.
 static long capture(Context c,String profile,String device){
  try{SharedPreferences p=prefs(c);String k=TecelRetainedStart.privateBinding(profile,device);
   long v=p.getLong(k,0);return v<=0&&p.contains(k)?-1:v;
  }catch(RuntimeException invalid){return -1;}
 }
 static boolean blocksWidgetStart(Context c,String source,String profile,String device,int action){
  if(action!=AutostartState.START||!"tecel".equals(source))return false;
  long at=capture(c,profile,device);
  return at<0||!new TecelRetainedStart(at).humanStartAvailable(System.currentTimeMillis());
 }
 static String safety(String profile,String device){
  return "interlocks:"+TecelRetainedStart.privateBinding(profile,"direct:"+device);
 }
 static void catalog(Context c,String profile,String device,org.json.JSONArray rows){
  try{long id=Long.parseLong(device);int matches=0;boolean approved=false,denied=false;
   for(int i=0;i<rows.length();i++){org.json.JSONObject row=rows.optJSONObject(i);
    if(row!=null&&row.optLong("device_id",-1)==id){matches++;
     approved|=TecelManualStart.authoritativeRow(row,id);
     denied|=new TecelManualStart.StreamRights().observe(id,row);
    }}
   String k="widget-revoked:"+safety(profile,device);
   if(matches!=1||denied)prefs(c).edit().putBoolean(k,true).apply();
   else if(approved)prefs(c).edit().remove(k).apply();
  }catch(RuntimeException malformed){ }
 }
 static void revoked(Context c,String profile,String device){
  prefs(c).edit().putBoolean("widget-revoked:"+safety(profile,device),true).apply();
 }
 static boolean veto(Context c,String profile,String device){try{
  if(prefs(c).getBoolean("widget-revoked:"+safety(profile,device),false))return true;
  return new TecelManualStart(prefs(c).getString(safety(profile,device),"")).blocked();
 }catch(RuntimeException invalid){return true;}}
 static void observe(Context c,String profile,String device,org.json.JSONObject delta,boolean ordinary){
  if(profile==null||profile.isEmpty()||device==null||device.isEmpty())return;
  synchronized(WidgetCommand.lock){
   SharedPreferences p=prefs(c);String k=safety(profile,device),old=p.getString(k,"");
   TecelManualStart s=new TecelManualStart(old);s.direct(1,delta,System.currentTimeMillis(),ordinary);
   String next=s.saved();if(!next.equals(old))p.edit().putString(k,next).apply();
  }
 }
 // The caller must hold the one shared foreground-dispatch lock. A retry is always
 // a NEW confirmed intent, bound to the exact previous receipt; never remove a receipt.
 static boolean reserve(Context c,String profile,String device,long expected){
  if(expected<0||capture(c,profile,device)!=expected||veto(c,profile,device))return false;
  SharedPreferences p=prefs(c);String k=TecelRetainedStart.privateBinding(profile,device);
  return new TecelRetainedStart(expected).reserveConfirmedHuman(expected,System.currentTimeMillis(),at->{
   if(capture(c,profile,device)!=expected)return false;
   // If commit fails no network call follows. Retain the restrictive value; never clear another writer.
   return p.edit().putLong(k,at).putLong("manual:"+k,at).remove("refused:"+k).commit();
  });
 }
}
