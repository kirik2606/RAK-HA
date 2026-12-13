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
 static final java.util.concurrent.atomic.AtomicBoolean running=new java.util.concurrent.atomic.AtomicBoolean();
 // A queued HA read is not yet a running network request. Scope the UI-only marker to the active profile.
 static volatile String queuedProfile="";
 static volatile long queuedUntil;
 static boolean queued(Context c){return queuedUntil>SystemClock.elapsedRealtime()&&VehicleProfiles.current(SecureStorage.prefs(c),queuedProfile);}
 static void markQueued(Context c){
  if(running.get()||queued(c))return;
  queuedProfile=VehicleProfiles.token(c);long expiry=SystemClock.elapsedRealtime()+90000;queuedUntil=expiry;
  VehicleWidgets.refresh(c);
  new Handler(Looper.getMainLooper()).postDelayed(()->{if(queuedUntil==expiry){queuedUntil=0;VehicleWidgets.refresh(c);}},90000);
 }
 static void clearQueued(Context c){if(VehicleProfiles.current(SecureStorage.prefs(c),queuedProfile))queuedUntil=0;}
 static final OkHttpClient client=new OkHttpClient.Builder().callTimeout(7,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
 static void request(Context context,BroadcastReceiver.PendingResult result){Context c=context.getApplicationContext();if(VehicleProfiles.drafting(SecureStorage.prefs(c))||DemoSession.enabled(c)||!LegalScreen.accepted(c)){VehicleWidgets.refresh(c);result.finish();return;}if(!OnlineSettings.direct(c)){try{WidgetRefreshWork.enqueue(c);}finally{result.finish();}return;}if(OnlineSettings.direct(c)&&(ExternalCloudSession.active.get()>0||TecelClient.inUse()||WidgetCommand.busy(c)||WidgetCommand.appCommand.get())){result.finish();return;}if(!running.compareAndSet(false,true)){result.finish();return;}
  try{VehicleWidgets.refresh(c);}catch(Exception ignored){}if(OnlineSettings.external(SecureStorage.prefs(c))){String profile=VehicleProfiles.token(c);WidgetExternal.read(c,ok->{try{running.set(false);if(!ok&&VehicleProfiles.current(SecureStorage.prefs(c),profile))c.getSharedPreferences(VehicleWidgets.CACHE,0).edit().putBoolean("read_failed",true).apply();VehicleWidgets.refresh(c);}finally{result.finish();}});return;}if(OnlineSettings.direct(c)){WidgetTecel.read(c,ok->{try{running.set(false);if(!ok&&OnlineSettings.direct(c))c.getSharedPreferences(VehicleWidgets.CACHE,0).edit().putBoolean("read_failed",true).apply();VehicleWidgets.refresh(c);}finally{result.finish();}});return;}running.set(false);result.finish();}
 static boolean read(Context c)throws Exception{String device=c.getSharedPreferences("settings",0).getString("cloud_device","");WidgetTransport t=new WidgetTransport(c,device);if(t.ids.isEmpty())return false;WidgetTransport.Snapshot s=t.get(6000);t.publish(s);return true;}
}
