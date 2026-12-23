package ru.rak.ha;
import android.content.*;
import android.os.*;
import androidx.annotation.NonNull;
import androidx.work.*;
import java.util.concurrent.TimeUnit;

/** Only read-only background tasks; Android may defer their execution. */
public final class WidgetRefreshWork extends Worker {
 public WidgetRefreshWork(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}
 static void enqueue(Context c){
  if(VehicleProfiles.drafting(SecureStorage.prefs(c))||DemoSession.enabled(c)||!LegalScreen.accepted(c)||OnlineSettings.direct(c))return;
  try{
   String device=SecureStorage.prefs(c).getString("cloud_device","");
   if(!device.startsWith("rak-v1:"))return;
   Data data=new Data.Builder().putString("device",device).putString("vehicle_profile",VehicleProfiles.token(c)).putLong("end",System.currentTimeMillis()+90000).build();
   WidgetRead.markQueued(c);
   WorkManager.getInstance(c).enqueueUniqueWork("rak-widget-read:"+data.getString("vehicle_profile"),ExistingWorkPolicy.KEEP,new OneTimeWorkRequest.Builder(WidgetRefreshWork.class).addTag("rak-profile-read:"+data.getString("vehicle_profile")).setInputData(data).build());
  }catch(Exception ignored){WidgetRead.clearQueued(c);WidgetRead.fail(c,VehicleProfiles.token(c),"error");VehicleWidgets.refresh(c);}
 }
 volatile WidgetTransport active;
 @Override public void onStopped(){WidgetTransport t=active;if(t!=null)t.close();super.onStopped();}
 static void burst(Context c){if(VehicleProfiles.drafting(SecureStorage.prefs(c))||DemoSession.enabled(c)||!LegalScreen.accepted(c)||OnlineSettings.direct(c))return;try{long end=System.currentTimeMillis()+135000;String device=c.getSharedPreferences("settings",0).getString("cloud_device","");if(device.isEmpty())return;for(int i=1;i<=4;i++){Data data=new Data.Builder().putString("device",device).putString("vehicle_profile",VehicleProfiles.token(c)).putLong("end",end).build();OneTimeWorkRequest request=new OneTimeWorkRequest.Builder(WidgetRefreshWork.class).addTag("rak-profile-read:"+data.getString("vehicle_profile")).setInputData(data).setInitialDelay(i*30,TimeUnit.SECONDS).build();WorkManager.getInstance(c).enqueueUniqueWork("widget-read-burst-"+i,ExistingWorkPolicy.REPLACE,request);}}catch(Exception ignored){}}
 void refresh(){new Handler(Looper.getMainLooper()).post(()->VehicleWidgets.refresh(getApplicationContext()));}
 @NonNull @Override public Result doWork(){Context c=getApplicationContext();if(VehicleProfiles.drafting(SecureStorage.prefs(c))||DemoSession.enabled(c)||!LegalScreen.accepted(c)||OnlineSettings.direct(c))return Result.success();SharedPreferences cache=c.getSharedPreferences(VehicleWidgets.CACHE,0);Data data=getInputData();long cleanup=data.getLong("cleanup",0);if(cleanup>0){if(cache.getLong("command_until",0)==cleanup){WidgetCommand.clearPending(c,cleanup);refresh();}return Result.success();}
  long deadline=data.getLong("end",0);String device=data.getString("device"),action=data.getString("action");if(device==null||!VehicleProfiles.current(SecureStorage.prefs(c),data.getString("vehicle_profile")) )return Result.success();if(deadline<System.currentTimeMillis()){WidgetRead.clearQueued(c);WidgetRead.fail(c,data.getString("vehicle_profile"),"timeout");refresh();return Result.success();}
  // Old confirmation work may survive an APK update. It is never executed as a command.
  if(action!=null)return Result.success();
  if(!device.equals(SecureStorage.prefs(c).getString("cloud_device","")))return Result.success();
  VehicleReadScope.Read read; synchronized(WidgetCommand.lock){if(!VehicleProfiles.current(SecureStorage.prefs(c),data.getString("vehicle_profile")))return Result.success();read=WidgetRead.reads.begin(data.getString("vehicle_profile"));if(read==null)return Result.success();if(WidgetCommand.busy(c)){read.end();WidgetRead.clearQueued(c);WidgetRead.fail(c,data.getString("vehicle_profile"),"busy");refresh();return Result.success();}}
  WidgetRead.clearQueued(c);
  refresh(); // Publish the running state before the read-only request.
  try{
   if(isStopped())return Result.success();
   try(WidgetTransport t=new WidgetTransport(c,device)){active=t;if(!read.attach(t::close)||isStopped())return Result.success();long remaining=Math.min(5000L,deadline-System.currentTimeMillis());if(remaining<=0)throw new java.net.SocketTimeoutException("Widget read expired");WidgetTransport.Snapshot snapshot=t.get(remaining);if(read.current()&&!isStopped())t.publish(snapshot);}
  }catch(Exception ignored){if(read.current()&&!isStopped()&&VehicleProfiles.current(SecureStorage.prefs(c),data.getString("vehicle_profile"))&&device.equals(SecureStorage.prefs(c).getString("cloud_device",""))&&!OnlineSettings.direct(c))WidgetRead.fail(c,data.getString("vehicle_profile"),ignored instanceof java.net.SocketTimeoutException?"timeout":"error");}
  finally{active=null;read.end();refresh();}
  return Result.success();
 }
}
