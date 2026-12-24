package ru.rak.ha;
import android.content.*;
import android.os.*;
import android.net.Uri;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.util.*;
import java.util.concurrent.*;
import okhttp3.*;
import org.json.*;

/** Read-only widget refresh. Never calls a service or sends commands. */
final class WidgetRead {
 static final VehicleReadScope reads=new VehicleReadScope();
 static final java.util.concurrent.atomic.AtomicBoolean running=reads.running;
 static void cancelProfile(Context c,String profile){
  reads.cancel(profile);if(profile.equals(queuedProfile))queuedUntil=0;
  try{androidx.work.WorkManager.getInstance(c).cancelAllWorkByTag("rak-profile-read:"+profile);}catch(IllegalStateException ignored){}
 }
 // A queued HA read is not yet a running network request. Scope the UI-only marker to the active profile.
 static volatile String queuedProfile="";
 static volatile long queuedUntil;
 static boolean queued(Context c){return queuedUntil>SystemClock.elapsedRealtime()&&VehicleProfiles.current(SecureStorage.prefs(c),queuedProfile);}
 static void fail(Context c,String profile,String reason){if(VehicleProfiles.current(SecureStorage.prefs(c),profile))c.getSharedPreferences(VehicleWidgets.CACHE,0).edit().putBoolean("read_failed",true).putString("read_error",reason).apply();}
 static void markQueued(Context c){
  if(running.get()||queued(c))return;
  String profile=VehicleProfiles.token(c);queuedProfile=profile;long expiry=SystemClock.elapsedRealtime()+90000;queuedUntil=expiry;
  VehicleWidgets.refresh(c);
  new Handler(Looper.getMainLooper()).postDelayed(()->{if(queuedUntil==expiry){queuedUntil=0;fail(c,profile,"timeout");VehicleWidgets.refresh(c);}},90000);
 }
 static void clearQueued(Context c){if(VehicleProfiles.current(SecureStorage.prefs(c),queuedProfile))queuedUntil=0;}
 static final OkHttpClient client=new OkHttpClient.Builder().callTimeout(7,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
 static void request(Context context,BroadcastReceiver.PendingResult result){request(context,result,0,false);}
 static void request(Context context,BroadcastReceiver.PendingResult result,int wakeWidget,boolean manual){Context c=context.getApplicationContext();if(VehicleProfiles.drafting(SecureStorage.prefs(c))||DemoSession.enabled(c)||!LegalScreen.accepted(c)){VehicleWidgets.refresh(c);result.finish();return;}if(!OnlineSettings.direct(c)){try{WidgetRefreshWork.enqueue(c,wakeWidget,manual);}finally{result.finish();}return;}if(OnlineSettings.direct(c)&&(ExternalCloudSession.active.get()>0||TecelClient.inUse()||WidgetCommand.busy(c)||WidgetCommand.appCommand.get())){fail(c,VehicleProfiles.token(c),"busy");VehicleWidgets.refresh(c);result.finish();return;}final String profile=VehicleProfiles.token(c);VehicleReadScope.Read read=reads.begin(profile);if(read==null){result.finish();return;}
  try{VehicleWidgets.refresh(c);}catch(Exception ignored){}if(OnlineSettings.external(SecureStorage.prefs(c))){WidgetExternal.read(c,read,ok->{try{boolean owner=read.current();read.end();if(owner&&!ok)fail(c,profile,"error");VehicleWidgets.refresh(c);}finally{result.finish();}});return;}if(OnlineSettings.direct(c)){WidgetTecel.read(c,read,ok->{try{boolean owner=read.current();read.end();if(owner&&!ok)fail(c,profile,"error");VehicleWidgets.refresh(c);}finally{result.finish();}});return;}read.end();result.finish();}
 static boolean read(Context c)throws Exception{String device=c.getSharedPreferences("settings",0).getString("cloud_device","");WidgetTransport t=new WidgetTransport(c,device);if(t.ids.isEmpty())return false;WidgetTransport.Snapshot s=t.get(6000);t.publish(s);return true;}
}
