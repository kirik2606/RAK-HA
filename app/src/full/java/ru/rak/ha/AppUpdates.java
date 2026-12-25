package ru.rak.ha;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.os.SystemClock;
import android.view.View;
import android.widget.*;
import androidx.core.content.FileProvider;
import androidx.work.*;
import androidx.annotation.NonNull;
import java.io.*;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.json.*;

/** Public release reader. No HA or GitHub credentials are sent. */
public final class AppUpdates extends Worker {
 static final String API="https://api.github.com/repos/kirik2606/RAK-HA/releases/latest";
 static final String PREFIX="https://github.com/kirik2606/RAK-HA/releases/download/";
 static final String CERT="0dc7a026cbf77b4f229e4c8c3eb811d2df7fc4e97e7e809f413b1baf6186d3ef";
 static final String DAILY="rak-update-daily",MANUAL="rak-update-manual",CHANNEL="app_updates",PROGRESS_CHANNEL="app_updates_progress";
 static final int NOTICE=9401,PROGRESS_NOTICE=9402;static final long LIMIT=100L*1024*1024;
 static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(12,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build();
 // Only workers acquire this lock; UI never waits for downloads or APK parsing.
 static final java.util.concurrent.locks.ReentrantLock LOCK=new java.util.concurrent.locks.ReentrantLock();
 // Preference ownership is independent of the worker lock and the screen lifecycle.
 static final Object STATE=new Object();
 static volatile AppUpdates active;
 volatile Call call;volatile boolean aborted;volatile Data visibleProgress=Data.EMPTY;long lastProgressWrite,lastNotificationWrite;long deadline;
 public AppUpdates(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}
 static SharedPreferences prefs(Context c){return c.getSharedPreferences("app_updates",0);}
 static PackageInfo installed(Context c)throws Exception{return c.getPackageManager().getPackageInfo(c.getPackageName(),0);}
 static long code(PackageInfo p){return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;}
 static String version(Context c){try{return installed(c).versionName;}catch(Exception e){return "—";}}
 static File folder(Context c){return new File(c.getFilesDir(),"updates");}
 static File versionFile(Context c,String v){if(!UpdatePolicy.version(v))throw new IllegalArgumentException("version");return new File(folder(c),"release-"+v+".apk");}
 static File apk(Context c,String v){File f=versionFile(c,v);if(f.isFile())return f;return v.equals(prefs(c).getString("ready_version",""))?new File(folder(c),"release.apk"):f;}
 static boolean auto(Context c){return prefs(c).getBoolean("auto_check",true);}
 static boolean download(Context c){return prefs(c).getBoolean("auto_download",true);}
 static boolean autoOpen(Context c){return prefs(c).getBoolean("auto_open_installer",false);}
 static void schedule(Context c){WorkManager wm=WorkManager.getInstance(c);if(!LegalScreen.accepted(c)||!auto(c)){wm.cancelUniqueWork(DAILY);return;}Constraints constraints=new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();wm.enqueueUniquePeriodicWork(DAILY,ExistingPeriodicWorkPolicy.KEEP,new PeriodicWorkRequest.Builder(AppUpdates.class,24,TimeUnit.HOURS).setConstraints(constraints).build());}
 static boolean pending(SharedPreferences p){return !p.getString("manual_work_id","").isEmpty()&&!UpdatePolicy.expired(p.getLong("manual_started",0),System.currentTimeMillis());}
 boolean manual(){return getInputData().getBoolean("manual",false);}
 boolean owns(SharedPreferences p){return manual()?getId().toString().equals(p.getString("manual_work_id","")):!pending(p);}
 static void check(Context c,boolean forceDownload){start(c,forceDownload,"");}
 static String install(MainActivity a){String v=prefs(a).getString("ready_version","");if(compare(v,version(a))<=0){a.notice("Нет проверенного APK. Проверьте обновления.");return "";}return start(a,false,v);}
 static String start(Context c,boolean forceDownload,String install){
  SharedPreferences p=prefs(c);OneTimeWorkRequest request;String previous;
  synchronized(STATE){
   if(pending(p))return "";previous=p.getString("manual_work_id","");
   request=new OneTimeWorkRequest.Builder(AppUpdates.class).setInputData(new Data.Builder().putBoolean("manual",true).putBoolean("download",forceDownload).putString("install",install).build()).build();
   p.edit().remove("manual_result_id").remove("manual_result_version").putString("manual_work_id",request.getId().toString()).putLong("manual_started",System.currentTimeMillis()).putString("status","Подготовка…").apply();
  }
  String id=request.getId().toString();
  clearProgress(c,previous);AppUpdates old=active;if(old!=null)old.abort();
  try{WorkManager.getInstance(c).enqueueUniqueWork(MANUAL,ExistingWorkPolicy.REPLACE,request);return id;}
  catch(RuntimeException e){settle(c,id,"error","Не удалось запустить обновление","");return "";}
 }
 // Both the worker and recovery polling may settle a terminal operation; only its
 // exact owner may clear the busy record. Installer presentation never owns it.
 static boolean settle(Context c,String id,String outcome,String message,String version){
  synchronized(STATE){
   SharedPreferences p=prefs(c);if(id.isEmpty()||!id.equals(p.getString("manual_work_id","")))return false;
   SharedPreferences.Editor edit=p.edit().remove("manual_work_id").remove("manual_started").putString("status",message);
   if("install_ready".equals(outcome)&&UpdatePolicy.version(version))edit.putString("manual_result_id",id).putString("manual_result_version",version);
   else edit.remove("manual_result_id").remove("manual_result_version");
   edit.apply();
  }
  clearProgress(c,id);return true;
 }
 static void cancel(Context c,String id,String message){
  if(!settle(c,id,"cancelled",message,""))return;
  AppUpdates running=active;if(running!=null&&running.getId().toString().equals(id))running.abort();
  try{WorkManager.getInstance(c).cancelWorkById(java.util.UUID.fromString(id));}catch(RuntimeException ignored){}
 }
 void abort(){aborted=true;Call running=call;if(running!=null)running.cancel();}
 @Override public void onStopped(){abort();if(manual())clearProgress(getApplicationContext(),getId().toString());super.onStopped();}
 void ensure()throws IOException{if(aborted||isStopped()||!owns(prefs(getApplicationContext())))throw new InterruptedIOException("cancelled");if(UpdatePolicy.remaining(deadline,SystemClock.elapsedRealtime())==0)throw new java.net.SocketTimeoutException("deadline");}
 Response execute(Request request)throws IOException{
  ensure();long remaining=UpdatePolicy.remaining(deadline,SystemClock.elapsedRealtime());Call next=HTTP.newBuilder().callTimeout(Math.max(1,remaining),TimeUnit.MILLISECONDS).build().newCall(request);call=next;
  if(aborted||isStopped())next.cancel();return next.execute();
 }
 static int compare(String a,String b){return UpdatePolicy.compare(a,b);}
 static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(java.util.Locale.US,"%02x",x&255));return s.toString();}
 static boolean signed(PackageInfo p)throws Exception{if(p==null)return false;Signature[] signers;if(Build.VERSION.SDK_INT>=28){if(p.signingInfo==null)return false;signers=p.signingInfo.getApkContentsSigners();}else signers=p.signatures;if(signers==null||signers.length!=1)return false;return CERT.equals(hex(MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray())));}
 // Android 10 may collect archive certificates only when GET_SIGNATURES is also requested.
 // The deprecated flag triggers collection; we still require SigningInfo's current signer and the pinned certificate.
 @SuppressWarnings("deprecation") static PackageInfo archiveInfo(Context c,File f){return c.getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_SIGNATURES);}
 static boolean verified(Context c,File f,String expected){try{if(!f.isFile()||f.length()<=0||f.length()>LIMIT)return false;PackageInfo p=archiveInfo(c,f);PackageInfo own=c.getPackageManager().getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);return p!=null&&c.getPackageName().equals(p.packageName)&&expected.equals(p.versionName)&&code(p)>code(own)&&signed(p)&&signed(own);}catch(Exception e){return false;}}
 static boolean allowed(HttpUrl u){if(u==null||!u.isHttps()||u.port()!=443||!u.username().isEmpty()||!u.password().isEmpty())return false;String h=u.host();return "github.com".equals(h)||"release-assets.githubusercontent.com".equals(h)||"objects.githubusercontent.com".equals(h)||"github-releases.githubusercontent.com".equals(h);}

 static final class UpdateError extends IOException {UpdateError(String message){super(message);}}
 void progress(String phase,long bytes,long total,long rate){
  if(aborted||isStopped())return;
  Data previous=visibleProgress;visibleProgress=new Data.Builder().putString("phase",phase).putLong("bytes",bytes).putLong("total",total).putLong("rate",rate).build();long now=SystemClock.elapsedRealtime();
  // Live progress is immediately visible; database writes are throttled independently.
  if(!phase.equals(previous.getString("phase"))||previous.getLong("total",0)!=total||bytes==total||now-lastProgressWrite>=300){lastProgressWrite=now;setProgressAsync(visibleProgress);}
  if(manual()&&(!phase.equals(previous.getString("phase"))||now-lastNotificationWrite>=1000)){
   lastNotificationWrite=now;Context c=getApplicationContext();
   String id=getId().toString();
   if(owns(prefs(c))&&!aborted&&!isStopped()){
    notifyProgress(c,id,phase,bytes,total);
    if(!owns(prefs(c))||aborted||isStopped())clearProgress(c,id);
   }
  }
 }
 void phase(SharedPreferences p,String message){synchronized(STATE){if(owns(p)&&!aborted)p.edit().putString("status",message).apply();}progress(message,0,0,0);}
 void fetchApk(Context c,String url,String v,String digest,long declared)throws Exception{
  File dir=folder(c);if(!dir.exists()&&!dir.mkdirs())throw new UpdateError("Не удалось создать папку обновлений.");
  if(declared<=0||declared>LIMIT)throw new UpdateError("Недопустимый размер APK.");
  if(dir.getUsableSpace()<declared+1024*1024)throw new UpdateError("Недостаточно свободного места для APK.");
  File temp=File.createTempFile("download-", ".part",dir);
  progress("Скачивание "+v+"…",0,declared,0);
  HttpUrl next=HttpUrl.parse(url);try{for(int hops=0;hops<6;hops++){ensure();if(!allowed(next))throw new UpdateError("GitHub перенаправил загрузку на недоверенный адрес.");try(Response response=execute(new Request.Builder().url(next).header("User-Agent","RAK-HA").build())){
   if(response.isRedirect()){String location=response.header("Location");next=location==null?null:next.resolve(location);continue;}
   if(!response.isSuccessful()||response.body()==null)throw new UpdateError("Ошибка скачивания APK: HTTP "+response.code()+".");
   long expected=response.body().contentLength();if(expected>LIMIT||expected>=0&&expected!=declared)throw new UpdateError("Размер APK отличается от размера релиза.");
   MessageDigest hash=MessageDigest.getInstance("SHA-256");long n=0,begin=SystemClock.elapsedRealtime(),last=0;
   try(InputStream in=response.body().byteStream();FileOutputStream out=new FileOutputStream(temp)){byte[] buf=new byte[32768];int len;
    while((len=in.read(buf))!=-1){ensure();n+=len;if(n>LIMIT||n>declared)throw new UpdateError("Превышен размер APK.");try{out.write(buf,0,len);}catch(IOException e){throw new UpdateError("Не удалось записать APK. Проверьте свободное место.");}hash.update(buf,0,len);long now=SystemClock.elapsedRealtime();if(last==0||now-last>=80||n==declared){progress("Скачивание "+v+"…",n,declared,n*1000/Math.max(1,now-begin));last=now;}}
    out.getFD().sync();
   }
   if(n!=declared||expected>=0&&n!=expected)throw new UpdateError("APK скачан не полностью.");
   long rate=n*1000/Math.max(1,SystemClock.elapsedRealtime()-begin);progress("Проверка цифровой подписи…",n,declared,rate);synchronized(STATE){if(owns(prefs(c))&&!aborted)prefs(c).edit().putString("status","Проверка цифровой подписи…").apply();}ensure();
   if(digest!=null&&!digest.isEmpty()&&!digest.equalsIgnoreCase("sha256:"+hex(hash.digest())))throw new SecurityException("digest");
   if(!verified(c,temp,v))throw new SecurityException("signature");ensure();
   // Atomic rename in the same private directory. Never delete an older verified APK before success.
   File dest=versionFile(c,v);
   try{android.system.Os.rename(temp.getAbsolutePath(),dest.getAbsolutePath());}catch(android.system.ErrnoException e){throw new UpdateError("Не удалось сохранить проверенный APK.");}
   synchronized(STATE){ensure();prefs(c).edit().putString("ready_version",v).putString("downloaded_version",v).putLong("downloaded_bytes",n).putLong("downloaded_rate",rate).apply();}progress("APK скачан и проверен",n,declared,rate);return;
  }}throw new UpdateError("Слишком много перенаправлений при скачивании.");}finally{temp.delete();}
 }
 static NotificationManager updateNotifications(Context c){
  if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return null;
  NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);if(nm==null||!nm.areNotificationsEnabled())return null;
  if(Build.VERSION.SDK_INT>=26){nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Обновления RAK HA",NotificationManager.IMPORTANCE_DEFAULT));NotificationChannel channel=nm.getNotificationChannel(CHANNEL);if(channel==null||channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return null;}
  return nm;
 }
 static Notification.Builder updateNotification(Context c,String channel){
  Intent open=new Intent(c,MainActivity.class).setAction("ru.rak.ha.OPEN_UPDATES").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
  PendingIntent pi=PendingIntent.getActivity(c,NOTICE,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(c,channel):new Notification.Builder(c);
  return b.setSmallIcon(R.drawable.ic_nav_settings).setContentIntent(pi).setOnlyAlertOnce(true);
 }
 static void notifyProgress(Context c,String id,String phase,long bytes,long total){
  if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;
  try{NotificationManager nm=updateNotifications(c);if(nm==null)return;int n=UpdatePolicy.percent(bytes,total);
   nm.createNotificationChannel(new NotificationChannel(PROGRESS_CHANNEL,"Скачивание обновлений RAK HA",NotificationManager.IMPORTANCE_LOW));
   NotificationChannel channel=nm.getNotificationChannel(PROGRESS_CHANNEL);if(channel==null||channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return;
   nm.notify(id,PROGRESS_NOTICE,updateNotification(c,PROGRESS_CHANNEL).setContentTitle("Обновление RAK HA").setContentText(phase).setProgress(100,Math.max(0,n),n<0).setOngoing(true).setTimeoutAfter(UpdatePolicy.UI_WAIT_MS).build());
  }catch(RuntimeException ignored){}
 }
 static void clearProgress(Context c,String id){if(id.isEmpty())return;try{NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);if(nm!=null)nm.cancel(id,PROGRESS_NOTICE);}catch(RuntimeException ignored){}}
 static synchronized void notifyReady(Context c,String v){
  if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;
  try{SharedPreferences p=prefs(c);if(v.equals(p.getString("last_notified_ready_version","")))return;
   NotificationManager nm=updateNotifications(c);if(nm==null)return;
   nm.notify(NOTICE,updateNotification(c,CHANNEL).setContentTitle("RAK HA "+v).setContentText("Обновление готово. Нажмите для установки.").setAutoCancel(true).build());
   p.edit().putString("last_notified_ready_version",v).apply();
  }catch(RuntimeException ignored){}
 }

 static void cleanup(Context c,String current){
  File[] files=folder(c).listFiles();if(files!=null)for(File file:files){
   String name=file.getName();
   if(name.startsWith("download-")&&(name.endsWith(".part")||name.equals("download-part.apk")))file.delete();
   else if(name.startsWith("release-")&&name.endsWith(".apk")){String v=name.substring(8,name.length()-4);if(UpdatePolicy.version(v)&&compare(v,current)<=0)file.delete();}
  }
  SharedPreferences p=prefs(c);String v=p.getString("ready_version","");
  if(UpdatePolicy.version(v)&&compare(v,current)<=0){new File(folder(c),"release.apk").delete();p.edit().remove("ready_version").apply();}
 }
 static boolean canShow(MainActivity a){return a.resumed&&a.hasWindowFocus()&&a.gate!=null&&!a.gate.locked&&!a.isFinishing()&&!a.isDestroyed()&&"updates".equals(a.page)&&a.dialogs.stream().noneMatch(Dialog::isShowing)&&LegalScreen.accepted(a.prefs);}
 // Called on UI only after a worker verified this exact immutable version file.
 static void launchInstaller(MainActivity a,String v){
  if(!canShow(a))return;SharedPreferences p=prefs(a);
  if(!UpdatePolicy.version(v)||!v.equals(p.getString("ready_version",""))||compare(v,version(a))<=0||!apk(a,v).isFile()){a.notice("APK недоступен. Проверьте обновления.");return;}
  p.edit().putBoolean("install_auto_attempted_"+v,true).apply();
  try{if(!a.getPackageManager().canRequestPackageInstalls()){
    new UiDialog(a).setTitle("Разрешение установки").setMessage("Разрешите установку из RAK HA в системных настройках. Затем вернитесь и нажмите «Установить обновление».").setNegativeButton("Отмена",null).setPositiveButton("Открыть настройки",(d,k)->{try{a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}catch(Exception e){a.notice("Откройте разрешение установки в настройках Android");}}).show();return;
   }
   Uri uri=FileProvider.getUriForFile(a,a.getPackageName()+".updates",apk(a,v));Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
   a.startActivity(i);p.edit().putBoolean("install_prompted_"+v,true).remove("install_deferred_"+v).apply();
  }catch(Exception e){a.notice("Не удалось открыть системный установщик. APK сохранён.");}
 }
 Result finish(SharedPreferences p,String outcome,String message,String version){
  if(manual()){boolean stopped=aborted||isStopped();settle(getApplicationContext(),getId().toString(),stopped?"cancelled":outcome,stopped?"Обновление отменено.":message,stopped?"":version);}
  else if(owns(p)&&!aborted&&!isStopped())p.edit().putString("status",message).apply();
  return Result.success(new Data.Builder().putString("outcome",outcome).putString("message",message).putString("version",version).putLong("bytes",visibleProgress.getLong("bytes",0)).putLong("total",visibleProgress.getLong("total",0)).putLong("rate",visibleProgress.getLong("rate",0)).build());
 }
 @NonNull @Override public Result doWork(){
  Context c=getApplicationContext();SharedPreferences p=prefs(c);if(!LegalScreen.accepted(c))return finish(p,"error","Не приняты условия использования.","");if(!manual()&&(!auto(c)||pending(p)))return Result.success();if(manual()&&UpdatePolicy.expired(p.getLong("manual_started",0),System.currentTimeMillis()))return finish(p,"error","Истекло время ожидания запуска обновления.","");
  deadline=SystemClock.elapsedRealtime()+UpdatePolicy.OPERATION_MS;boolean locked=false;
  try{
   while(!locked){ensure();if(manual()){AppUpdates old=active;if(old!=null&&!old.manual())old.abort();}locked=LOCK.tryLock(200,TimeUnit.MILLISECONDS);if(!manual()&&!locked)return Result.success();}
   active=this;ensure();String current=version(c);if(!UpdatePolicy.version(current)&&!UpdatePolicy.candidate(current))return finish(p,"error","Не удалось определить установленную версию.","");cleanup(c,current);
   String install=getInputData().getString("install");if(install!=null&&!install.isEmpty()){
    phase(p,"Проверка цифровой подписи…");if(compare(install,current)<=0||!install.equals(p.getString("ready_version",""))||!verified(c,apk(c,install),install)){if(install.equals(p.getString("ready_version","")))p.edit().remove("ready_version").apply();return finish(p,"error","Сохранённый APK не прошёл проверку. Скачайте обновление заново.","");}
    ensure();return finish(p,"install_ready","Обновление "+install+" готово",install);
   }
   phase(p,"Проверка обновлений…");JSONObject j;
   try(Response response=execute(new Request.Builder().url(API).header("Accept","application/vnd.github+json").header("User-Agent","RAK-HA").build())){
    if(response.code()==404)return finish(p,"error","Релиз GitHub пока недоступен.","");
    if(response.code()==403||response.code()==429)return finish(p,"error","GitHub ограничил число запросов. Попробуйте позже.","");
    if(!response.isSuccessful()||response.body()==null)throw new UpdateError("Ошибка проверки релиза: HTTP "+response.code()+".");
    // Bounded response; never allocate an arbitrarily large error document.
    try(InputStream in=response.body().byteStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int len;while((len=in.read(buf))!=-1){ensure();if(out.size()+len>1024*1024)throw new UpdateError("Ответ GitHub слишком велик.");out.write(buf,0,len);}j=new JSONObject(out.toString("UTF-8"));}
   }
   ensure();String tag=j.optString("tag_name",""),v=tag.startsWith("v")?tag.substring(1):tag;if(!UpdatePolicy.version(v)||j.optBoolean("draft")||j.optBoolean("prerelease"))throw new UpdateError("Не удалось определить версию релиза.");
   p.edit().putLong("last_check",System.currentTimeMillis()).apply();if(compare(v,current)<=0){p.edit().remove("available_version").apply();return finish(p,"current",UpdatePolicy.candidate(current)?"Более новой стабильной версии пока нет":"Установлена актуальная версия",current);}
   JSONArray assets=j.optJSONArray("assets");JSONObject asset=null;String name="RAK-HA-v"+v+".apk";if(assets!=null)for(int n=0;n<assets.length();n++){JSONObject item=assets.optJSONObject(n);if(item!=null&&name.equals(item.optString("name"))){asset=item;break;}}
   if(asset==null||!asset.optString("browser_download_url").equals(PREFIX+"v"+v+"/"+name)||asset.optLong("size",0)<=0||asset.optLong("size",LIMIT+1)>LIMIT)throw new UpdateError("В релизе нет подходящего APK.");
   p.edit().putString("available_version",v).apply();
   if(download(c)||getInputData().getBoolean("download",false)){
    boolean cached=verified(c,apk(c,v),v);ensure();
    if(cached){synchronized(STATE){ensure();p.edit().putString("ready_version",v).apply();}}
    if(!cached){if(v.equals(p.getString("ready_version","")))p.edit().remove("ready_version").apply();phase(p,"Скачивание "+v+"…");fetchApk(c,asset.optString("browser_download_url"),v,asset.optString("digest",""),asset.optLong("size"));}
    ensure();notifyReady(c,v);return finish(p,"ready","Обновление "+v+" готово",v);
   }
   return finish(p,"available","Доступна версия "+v,v);
  }catch(SecurityException e){return finish(p,"error","APK отклонён: подпись или контрольная сумма не совпадает.","");}
   catch(UpdateError e){return finish(p,"error",e.getMessage(),"");}
   catch(java.net.UnknownHostException e){return finish(p,"error","Не удалось найти сервер GitHub (DNS).","");}
   catch(javax.net.ssl.SSLException e){return finish(p,"error","Ошибка защищённого соединения с GitHub (TLS).","");}
   catch(org.json.JSONException e){return finish(p,"error","GitHub вернул некорректные данные релиза.","");}
   catch(Exception e){if(aborted||isStopped()||!owns(p))return finish(p,"cancelled","Обновление отменено.","");if(e instanceof InterruptedIOException||UpdatePolicy.remaining(deadline,SystemClock.elapsedRealtime())==0)return finish(p,"error","Истекло время проверки или скачивания. Попробуйте ещё раз.","");return finish(p,"error","Не удалось получить или сохранить APK. Проверьте сеть и свободное место.","");}
  finally{call=null;if(locked){active=null;LOCK.unlock();}}
 }
 static String mb(long bytes){return String.format(java.util.Locale.getDefault(),"%.1f МБ",bytes/1048576.0);}
 static void show(MainActivity a){
  a.base("updates","Обновление приложения","GitHub Releases");a.settingsBack(()->a.settings());if(UpdatePolicy.candidate(version(a)))a.root.addView(a.text("Установлен предрелиз. Здесь предлагаются только более новые стабильные выпуски. Следующие RC устанавливаются вручную.",15,MainActivity.TEXT));SharedPreferences p=prefs(a);int from=a.root.getChildCount();
  final String current=version(a);a.root.addView(a.text("Установленная версия: "+current,18,MainActivity.TEXT));TextView status=a.text("",14,MainActivity.MUTED);a.root.addView(status);
  LinearLayout loading=a.vertical();loading.setPadding(a.dp(4),a.dp(8),a.dp(4),a.dp(8));TextView stage=a.text("Проверка обновлений…",14,MainActivity.TEXT);loading.addView(stage);ProgressBar progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(MainActivity.ACCENT));progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(MainActivity.ACCENT));loading.addView(progress,new LinearLayout.LayoutParams(-1,a.dp(12)));TextView detail=a.text("",12,MainActivity.MUTED);loading.addView(detail);
  Button stop=a.button("Отменить",false),install=a.button("Установить обновление",true),check=a.button("Проверить обновления",false),load=a.button("Скачать обновление",false);loading.addView(stop);loading.setVisibility(View.GONE);a.root.addView(loading);a.root.addView(check);a.root.addView(load);a.root.addView(install);a.wrapCard(from,"Версия",R.drawable.ic_nav_settings);
  from=a.root.getChildCount();Switch daily=new StyledToggle(a);daily.setText("Проверять раз в сутки");daily.setChecked(auto(a));a.root.addView(daily);Switch autoDownload=new StyledToggle(a);autoDownload.setText("Скачивать автоматически");autoDownload.setChecked(download(a));a.root.addView(autoDownload);Switch autoInstaller=new StyledToggle(a);autoInstaller.setText("Автоматически открывать установщик");autoInstaller.setChecked(autoOpen(a));a.root.addView(autoInstaller);a.root.addView(a.text("Установка через Android требует подтверждения. Скачанное обновление можно установить позже.",13,MainActivity.MUTED));a.wrapCard(from,"Автоматическое обновление",R.drawable.ic_nav_settings);
  daily.setOnCheckedChangeListener((b,on)->{p.edit().putBoolean("auto_check",on).apply();schedule(a);});autoDownload.setOnCheckedChangeListener((b,on)->p.edit().putBoolean("auto_download",on).apply());autoInstaller.setOnCheckedChangeListener((b,on)->p.edit().putBoolean("auto_open_installer",on).apply());
  if(Build.VERSION.SDK_INT>=33&&a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){Button permission=a.button("Разрешить уведомления об обновлениях",false);a.root.addView(permission);permission.setOnClickListener(v->a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},91));}
  final Handler handler=new Handler(Looper.getMainLooper());
  final String[] installRequest={""};final boolean[] autoRequest={false};
  // Admission, not a second click before the next repaint, transfers presentation ownership.
  check.setOnClickListener(v->{if(!start(a,false,"").isEmpty())installRequest[0]="";});
  load.setOnClickListener(v->{if(!start(a,true,"").isEmpty())installRequest[0]="";});
  install.setOnClickListener(v->{String request=install(a);if(!request.isEmpty()){autoRequest[0]=false;installRequest[0]=request;}});
  stop.setOnClickListener(v->{installRequest[0]="";String ready=p.getString("ready_version","");if(UpdatePolicy.version(ready))p.edit().putBoolean("install_deferred_"+ready,true).apply();String id=p.getString("manual_work_id","");if(!id.isEmpty())cancel(a,id,"Обновление отменено.");else{AppUpdates dailyWorker=active;if(dailyWorker!=null&&!dailyWorker.manual()){dailyWorker.abort();p.edit().putString("status","Фоновое обновление отменено.").apply();}}});
  class UpdateScreen implements Runnable {
   String observed="";int missing=0;long queryAt,lastQueryAt;WorkInfo info;com.google.common.util.concurrent.ListenableFuture<WorkInfo> query;
   void reset(){if(query!=null)query.cancel(false);query=null;info=null;missing=0;lastQueryAt=0;}
   void start(){handler.removeCallbacks(this);handler.postDelayed(this,0);}
   void detach(){handler.removeCallbacks(this);reset();}
   void renderProgress(String message,long bytes,long total,long rate){stage.setText(message);int percent=UpdatePolicy.percent(bytes,total);progress.setIndeterminate(percent<0);if(percent>=0){progress.setProgress(percent);detail.setText(percent+"% · "+mb(bytes)+" из "+mb(total)+" · "+mb(rate)+"/с");}else detail.setText("");}
   public void run(){
    if(!status.isAttachedToWindow()||!"updates".equals(a.page)){detach();return;}
    String id=p.getString("manual_work_id","");
    if(!id.equals(observed)){observed=id;reset();}
    if(!id.isEmpty()){
     try{
      if(query==null&&(info==null||!info.getState().isFinished())&&SystemClock.elapsedRealtime()-lastQueryAt>=350){query=WorkManager.getInstance(a).getWorkInfoById(java.util.UUID.fromString(id));queryAt=lastQueryAt=SystemClock.elapsedRealtime();}
      if(query!=null&&query.isDone()){info=query.get();query=null;if(info==null)missing++;else missing=0;}
      else if(query!=null&&SystemClock.elapsedRealtime()-queryAt>5000){query.cancel(false);query=null;missing++;}
     }catch(Exception e){query=null;missing++;}
     if(info!=null&&info.getState().isFinished()){
      // Compatibility/recovery for a killed worker or an old persisted manual ID:
      // consume the terminal state even if the screen cannot present an installer.
      Data out=info.getOutputData();String outcome=out.getString("outcome"),message=out.getString("message"),target=out.getString("version");
      settle(a,id,outcome==null?"error":outcome,message==null?"Проверка прервана. Попробуйте ещё раз.":message,target==null?"":target);
      reset();
     }else if(missing>=12||UpdatePolicy.expired(p.getLong("manual_started",0),System.currentTimeMillis())){
      cancel(a,id,"Проверка прервана или истекло время ожидания. Попробуйте ещё раз.");reset();
     }
    }
    id=p.getString("manual_work_id","");
    if(!id.equals(observed)){observed=id;reset();}
    boolean manualBusy=!id.isEmpty();AppUpdates worker=active;boolean dailyBusy=!manualBusy&&worker!=null&&!worker.manual()&&!worker.aborted&&!worker.isStopped();boolean busy=manualBusy||dailyBusy;loading.setVisibility(busy?View.VISIBLE:View.GONE);check.setEnabled(!manualBusy);load.setEnabled(!manualBusy);install.setEnabled(!manualBusy);
    if(busy){boolean liveManual=manualBusy&&worker!=null&&worker.manual()&&!worker.aborted&&!worker.isStopped()&&worker.getId().toString().equals(id);Data d=dailyBusy||liveManual?worker.visibleProgress:info==null?Data.EMPTY:info.getProgress();String phase=d.getString("phase");renderProgress(phase==null?"Подготовка…":phase,d.getLong("bytes",0),d.getLong("total",0),d.getLong("rate",0));}
    String v=p.getString("ready_version",""),available=p.getString("available_version",""),state=p.getString("status","Обновления ещё не проверялись");long last=p.getLong("last_check",0);
    boolean has=compare(v,current)>0&&UpdatePolicy.version(v)&&apk(a,v).isFile();boolean newer=compare(available,current)>0&&(!has||compare(available,v)>0);
    status.setText((busy?"":state)+(has?"\nГотово к установке: "+v:"")+(last>0?"\nПоследняя проверка: "+new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.getDefault()).format(new java.util.Date(last)):""));
    install.setVisibility(has?View.VISIBLE:View.GONE);load.setVisibility(newer?View.VISIBLE:View.GONE);
    // Present only a freshly verified installer request from this screen. A focus
    // loss (e.g. notification shade) never consumes it. A recreated screen always
    // offers the durable READY button, independent of the optional auto-open.
    if(!busy&&!installRequest[0].isEmpty()){
     String result=p.getString("manual_result_id","");
     if(!installRequest[0].equals(result)||autoRequest[0]&&!autoOpen(a))installRequest[0]="";
     else if(canShow(a)){
      String target=p.getString("manual_result_version","");installRequest[0]="";
      synchronized(STATE){if(result.equals(p.getString("manual_result_id","")))p.edit().remove("manual_result_id").remove("manual_result_version").apply();}
      launchInstaller(a,target);
     }
    }
    if(!busy&&has&&installRequest[0].isEmpty()&&canShow(a)&&autoOpen(a)&&!p.getBoolean("install_auto_attempted_"+v,false)&&!p.getBoolean("install_prompted_"+v,false)&&!p.getBoolean("install_deferred_"+v,false)){
     p.edit().putBoolean("install_auto_attempted_"+v,true).apply();
     String request=install(a);if(!request.isEmpty()){
      installRequest[0]=request;autoRequest[0]=true;
     }
    }
    handler.postDelayed(this,100);
   }
  }
  UpdateScreen update=new UpdateScreen();
  status.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){update.start();}public void onViewDetachedFromWindow(View v){update.detach();}});
  if(status.isAttachedToWindow())update.start();
 }
}
