package ru.rak.ha;
import android.os.*;
import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import okio.ByteString;
import org.json.*;

/** Experimental SignalR client. Protocol adapted from dsultanr/prizrak-ha-integration (MIT). */
final class TecelClient {
 static final String BASE="https://services.tecel.ru",PASSPORT=BASE+"/prod/passport",HUB=BASE+"/prod/das",SEP="\u001e";
 static final long CLIENT_TYPE=2695318341L;
 static final MediaType JSON=MediaType.parse("application/json");
 static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS).callTimeout(15,TimeUnit.SECONDS).retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build();
 static final OkHttpClient SOCKET=HTTP.newBuilder().callTimeout(0,TimeUnit.SECONDS).readTimeout(0,TimeUnit.SECONDS).pingInterval(20,TimeUnit.SECONDS).build();
 static final class AuthCache{private String token="",identity="";private long at,generation;private final Handler timer=new Handler(Looper.getMainLooper());private final Runnable expire=this::clear; synchronized long generation(){return generation;}synchronized String get(String id){if(!identity.equals(id)||SystemClock.elapsedRealtime()-at>=43200000L){clear();return "";}return token;}synchronized void set(String t,String id,long expected){if(expected!=generation)return;timer.removeCallbacks(expire);token=t;identity=id;at=SystemClock.elapsedRealtime();timer.postDelayed(expire,43200000L);}synchronized void clear(){generation++;timer.removeCallbacks(expire);token="";identity="";at=0;}}
 static final AuthCache SHARED_AUTH=new AuthCache();
 interface Listener{void devices(JSONArray list);void event(String device,JSONObject state);void completion(int id,boolean ok);void failure(String reason,boolean credentials);}
 private static TecelClient owner;
 static synchronized boolean inUse(){return owner!=null;}
 private static synchronized boolean acquire(TecelClient client){if(owner!=null)return false;owner=client;return true;}
 private static synchronized void release(TecelClient client){if(owner==client)owner=null;}
 final Handler ui=new Handler(Looper.getMainLooper());final Listener listener;final AuthCache auth;final String selectedOnly;final Context context;final String userAgent,signalRAgent,appVersion,osVersion;
 volatile boolean closed;volatile Call currentCall;volatile WebSocket ws;
 final boolean validationOnly,explicitReadOnly,explicitCredentials;final java.util.function.BooleanSupplier explicitCommandGrant;volatile String candidateLogin,candidatePassword;
 boolean handshake,listed;int seq,devicesRequest,watchRequest=-1;long started,lastMessage,lastEvent,watchStarted;JSONArray watched=new JSONArray();final HashSet<Integer> commands=new HashSet<>();
 interface HistoryReply{void done(List<VehicleJournal.Event> events,String error);}
 int historyRequest=-1;HistoryReply historyReply;long historyBegin,historyEnd;Runnable historyTimeout;
 boolean historyBusy(){return historyRequest>=0;}
 void clearHistory(){historyRequest=-1;historyReply=null;if(historyTimeout!=null)ui.removeCallbacks(historyTimeout);historyTimeout=null;}
 void cancelHistory(HistoryReply reply){if(historyReply==reply)historyReply=null;}
 void history(String device,long begin,long end,HistoryReply reply)throws Exception{
  if(explicitCredentials||closed||!listed||!handshake||historyBusy()||!restriction(context).isEmpty()||end<=begin||end-begin>7*86400000L+7200000L)throw new IllegalStateException();
  long id=Long.parseLong(device);boolean found=false;for(int i=0;i<watched.length();i++)if(watched.optLong(i)==id)found=true;if(!found||id<=0||!device.equals(SecureStorage.prefs(context).getString("cloud_device",""))||!OnlineSettings.direct(context))throw new IllegalArgumentException();
  SecureStorage.checkAccess(context,SecureStorage.Kind.TECEL);
  java.time.ZoneId zone=java.time.ZoneId.systemDefault();String from=java.time.Instant.ofEpochMilli(begin).atZone(zone).toOffsetDateTime().toString(),to=java.time.Instant.ofEpochMilli(end-1).atZone(zone).toOffsetDateTime().toString();
  historyBegin=begin;historyEnd=end;historyReply=reply;try{historyRequest=invoke("GetEvents2",json("device_id",id,"search_date_begin",from,"search_date_end",to,"forward",true));}catch(Exception e){clearHistory();throw e;}
  historyTimeout=()->{HistoryReply cb=historyReply;clearHistory();if(cb!=null)cb.done(null,"Tecel не ответил на запрос журнала");};ui.postDelayed(historyTimeout,45000);
 }
 void historyResult(JSONObject frame){
  HistoryReply cb=historyReply;long begin=historyBegin,end=historyEnd;clearHistory();if(cb==null)return;
  try{JSONObject result=frame.optJSONObject("result"),data=result==null?null:result.optJSONObject("data");JSONArray rows=data==null?null:data.optJSONArray("events");
   if(frame.has("error")||result==null||result.has("success")&&!result.optBoolean("success")||rows==null)throw new JSONException("History");
   if(rows.length()>20000)throw new IllegalStateException();List<VehicleJournal.Event> events=new ArrayList<>();Set<String> ids=new HashSet<>();
   for(int i=0;i<rows.length();i++){JSONObject e=rows.optJSONObject(i);if(e==null)throw new JSONException("Event");String kind=e.optString("event_type",""),id=e.optString("event_id",""),label=e.optString("text","");if(kind.isEmpty()||label.isEmpty())throw new JSONException("Event");if(VehicleJournal.excluded(kind))continue;
    long time=java.time.OffsetDateTime.parse(e.getString("event_date_time")).toInstant().toEpochMilli();if(time<begin||time>=end)continue;if(id.isEmpty())id=time+"|"+kind+"|"+label;if(!ids.add(id))continue;
    events.add(new VehicleJournal.Event(time,VehicleJournal.category(kind),label,VehicleJournal.positive(kind,label)));
   }events.sort((x,y)->Long.compare(y.time,x.time));cb.done(events,null);
  }catch(Exception e){cb.done(null,"Некорректный или слишком большой ответ журнала Tecel");}
 }
 final Runnable watchdog=new Runnable(){public void run(){if(closed)return;long now=SystemClock.elapsedRealtime();if(!listed){if(now-started>60000){fail("Tecel не ответил при подключении",false);return;}}else if(now-lastMessage>60000||watchRequest>=0&&now-watchStarted>15000){fail("Tecel: облачное соединение не отвечает",false);return;}else try{send(json("type",6));}catch(Exception e){fail("Связь с Tecel потеряна",false);return;}ui.postDelayed(this,15000);}};
 TecelClient(Context c,AuthCache cache,Listener l){this(c,cache,l,null);}
 TecelClient(Context c,AuthCache cache,Listener l,String device){this(c,cache,l,device,null,null);}
 TecelClient(Context c,AuthCache cache,Listener l,String device,String login,String password){this(c,cache,l,device,login,password,false);}
 TecelClient(Context c,AuthCache cache,Listener l,String device,String login,String password,boolean observe){this(c,cache,l,device,login,password,observe,null);}
 TecelClient(Context c,AuthCache cache,Listener l,String device,String login,String password,boolean observe,java.util.function.BooleanSupplier grant){
  context=c.getApplicationContext();auth=cache;listener=l;selectedOnly=device;
  explicitCredentials=login!=null&&password!=null;explicitCommandGrant=grant;explicitReadOnly=explicitCredentials&&grant==null;validationOnly=explicitCredentials&&!observe;candidateLogin=login;candidatePassword=password;
  String version="unknown";try{version=context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName;}catch(Exception ignored){}
  appVersion=version;osVersion="Android "+Build.VERSION.RELEASE;
  String app="RAK-HA/"+headerPart(version),android="Android "+headerPart(Build.VERSION.RELEASE);
  userAgent=app+" ("+android+"; OkHttp/4.12.0)";
  signalRAgent=app+" (SignalR JSON protocol/1; "+android+")";
 }
 static String headerPart(String value){return value==null||value.isEmpty()?"unknown":value.replaceAll("[^A-Za-z0-9._+-]","_");}
 static SharedPreferences transportPrefs(Context c){return c.getSharedPreferences("tecel_transport",Context.MODE_PRIVATE);}
 // Installation-scoped random identifier; never regenerate it in response to a server error.
 static synchronized String fingerprint(Context c)throws Exception{
  SharedPreferences p=transportPrefs(c);String id=p.getString("installation_id","");
  if(id.isEmpty()){id=UUID.randomUUID().toString().replace("-","");if(!p.edit().putString("installation_id",id).commit())throw new java.io.IOException();}
  if(!id.matches("[0-9a-f]{32}"))throw new java.io.IOException();
  return id;
 }
 static String restriction(Context c){
  SharedPreferences p=transportPrefs(c);
  if(p.getBoolean("access_denied",false))return "Tecel: доступ запрещён (HTTP 403). Обратитесь к поставщику сервиса.";
  if(p.getLong("retry_after",0)>System.currentTimeMillis())return "Tecel: ограничение частоты запросов (HTTP 429). Повторите вручную позднее.";
  return "";
 }
 static boolean rateLimited(Context c){return transportPrefs(c).getLong("retry_after",0)>System.currentTimeMillis();}
 static long retryAfter(String header,long now){
  long until=now+60000L;
  if(header!=null)try{
   long seconds=Long.parseLong(header.trim());if(seconds>=0)until=Math.max(until,seconds>(Long.MAX_VALUE-now)/1000L?Long.MAX_VALUE:now+seconds*1000L);
  }catch(NumberFormatException e){try{SimpleDateFormat format=new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz",Locale.US);format.setLenient(false);Date date=format.parse(header);if(date!=null)until=Math.max(until,date.getTime());}catch(Exception ignored){}}
  return until;
 }
 static synchronized void rememberRestriction(Context c,int code,String header){
  SharedPreferences p=transportPrefs(c);
  if(code==403)p.edit().putBoolean("access_denied",true).commit();
  else if(code==429)p.edit().putLong("retry_after",Math.max(p.getLong("retry_after",0),retryAfter(header,System.currentTimeMillis()))).commit();
 }
 void httpFailure(int code){
  if(code==401||code==403)auth.clear();
  String reason=restriction(context);
  fail(!reason.isEmpty()?reason:code==409?"Tecel: конфликт сессий":"Tecel: ошибка HTTP "+code,code==401||code==403||code==429);
 }
 static JSONObject json(Object... pairs)throws JSONException{JSONObject j=new JSONObject();for(int i=0;i<pairs.length;i+=2)j.put((String)pairs[i],pairs[i+1]);return j;}
 static final class Rejected extends Exception{}
 static final class HttpError extends Exception{final int code;HttpError(int c){code=c;}}
 static final class Reply{final JSONObject body;final String token;Reply(JSONObject b,String t){body=b;token=t;}}
 Reply request(Request r)throws Exception{if(closed)throw new java.io.IOException();Call call=HTTP.newCall(r);currentCall=call;if(closed){call.cancel();throw new java.io.IOException();}try(Response response=call.execute()){if(!response.isSuccessful()){rememberRestriction(context,response.code(),response.header("Retry-After"));throw new HttpError(response.code());}ResponseBody body=response.body();if(body==null)throw new java.io.IOException();return new Reply(new JSONObject(body.string()),response.header("x-atoken",""));}finally{if(currentCall==call)currentCall=null;}}
 Request rpc(String method,JSONObject params,String vtoken)throws Exception{return new Request.Builder().url(PASSPORT+"/api").header("User-Agent",userAgent).header("x-vtoken",vtoken).post(RequestBody.create(json("jsonrpc","2.0","id",System.currentTimeMillis(),"method",method,"params",params).toString(),JSON)).build();}
 String login(String login,String password)throws Exception{
  String version="296.0.0.0";try{version=request(new Request.Builder().url(PASSPORT+"/version_data").header("User-Agent",userAgent).get().build()).body.optString("app_version",version);}catch(HttpError e){if(e.code==401||e.code==403||e.code==429)throw e;if(closed)throw new java.io.IOException();}catch(Exception ignored){if(closed)throw new java.io.IOException();}
  String vtoken=Base64.encodeToString(json("VTokenKey","x-vtoken","FingerPrint",fingerprint(context),"UniqId","mit9hov5mit9hov6mit9hov7mit9hov8","AppVersion",version,"Service","").toString().getBytes(StandardCharsets.UTF_8),Base64.NO_WRAP);
  Reply check=request(rpc("CheckLogin",json("login",login,"language_code","EN"),vtoken));if(!check.body.isNull("error"))throw new Rejected();
  Reply reply=request(rpc("Authorization",json("login",login,"password",password,"forever",true,"language_code","EN"),vtoken));if(!reply.body.isNull("error"))throw new Rejected();String token=reply.token;JSONObject result=reply.body.optJSONObject("result");
  if(token.isEmpty()&&result!=null){token=result.optString("atoken","");if(token.isEmpty())token=result.optString("session_id","");}if(token.isEmpty()||"null".equals(token))throw new Rejected();return token;
 }
 void start(){String restriction=restriction(context);if(!restriction.isEmpty()){fail(restriction,true);return;}if(!acquire(this)){fail("Другая сессия Tecel активна",false);return;}started=lastMessage=lastEvent=SystemClock.elapsedRealtime();ui.postDelayed(watchdog,15000);new Thread(()->{try{
  if(closed)return;String token;if(explicitCredentials){String user=candidateLogin,password=candidatePassword;candidateLogin=null;candidatePassword=null;if(user==null||password==null||closed)throw new java.io.IOException();token=login(user,password);}else{SharedPreferences settings=SecureStorage.prefs(context);String profile=VehicleProfiles.token(settings);String identity=settings.getString("tecel_cipher","")+":"+settings.getString("tecel_iv","");SecureStorage.checkAccess(context,SecureStorage.Kind.TECEL);
  token=auth.get(identity);long authGeneration=auth.generation();if(token.isEmpty()){JSONObject credentials=OnlineSettings.credentials(context);String user=credentials.optString("login",""),password=credentials.optString("password","");try{if(closed||!VehicleProfiles.current(settings,profile)||!identity.equals(settings.getString("tecel_cipher","")+":"+settings.getString("tecel_iv","")))throw new java.io.IOException();if(user.isEmpty()||password.isEmpty())throw new Rejected();token=login(user,password);}finally{credentials.remove("login");credentials.remove("password");user=null;password=null;}if(closed)return;if(!identity.equals(settings.getString("tecel_cipher","")+":"+settings.getString("tecel_iv",""))||authGeneration!=auth.generation())throw new java.io.IOException();auth.set(token,identity,authGeneration);}}
  if(closed)return;
  JSONObject payload=json("Type",CLIENT_TYPE,"Atoken",token,"ClientData",json("AppName","RAK HA","AppVersion",appVersion,"UniqueId",fingerprint(context),"OsVersion",osVersion),"Lang","ru");
  String connection=request(new Request.Builder().url(HUB+"/negotiate?negotiateVersion=1").header("Authorization","Bearer "+payload.toString()).header("User-Agent",userAgent).header("X-SignalR-User-Agent",signalRAgent).post(RequestBody.create(new byte[0],null)).build()).body.optString("connectionToken","");
  if(connection.isEmpty())throw new java.io.IOException();if(closed)return;
  HttpUrl url=HttpUrl.parse(HUB).newBuilder().addQueryParameter("id",connection).addQueryParameter("access_token",payload.toString()).build();
  WebSocket socket=SOCKET.newWebSocket(new Request.Builder().url(url).header("User-Agent",userAgent).header("Origin",BASE).build(),new WebSocketListener(){
   @Override public void onOpen(WebSocket socket,Response response){ui.post(()->{if(closed){socket.cancel();return;}try{ws=socket;send(json("protocol","json","version",1));}catch(Exception e){fail("Не удалось начать SignalR",false);}});}
   @Override public void onMessage(WebSocket socket,String message){ui.post(()->receive(message));}
   @Override public void onMessage(WebSocket socket,ByteString bytes){ui.post(()->receive(bytes.utf8()));}
   @Override public void onFailure(WebSocket socket,Throwable error,Response response){int code=response==null?0:response.code();if(code!=0)rememberRestriction(context,code,response.header("Retry-After"));ui.post(()->{if(closed)return;if(code==0)fail("Нет связи с Tecel",false);else httpFailure(code);});}
   @Override public void onClosing(WebSocket socket,int code,String reason){ui.post(()->fail("Tecel завершил сессию",code==1008));}
   @Override public void onClosed(WebSocket socket,int code,String reason){ui.post(()->fail("Соединение Tecel закрыто",code==1008));}
  });synchronized(this){if(closed)socket.cancel();else ws=socket;}
 }catch(Rejected e){ui.post(()->fail("Tecel отклонил логин или пароль",true));}catch(HttpError e){ui.post(()->{if(!closed)httpFailure(e.code);});}catch(Exception e){String reason=SecureStorage.needsAuth(e)||e instanceof SecureStorage.MigrationRequired?SecureStorage.error(e):"Не удалось подключиться к Tecel";ui.post(()->fail(reason,SecureStorage.needsAuth(e)||e instanceof SecureStorage.MigrationRequired));}},"tecel-login").start();}
 void send(JSONObject j){WebSocket socket=ws;if(closed||socket==null||!socket.send(j.toString()+SEP))throw new IllegalStateException();}
 int invoke(String target,JSONObject arg)throws Exception{int id=++seq;send(json("type",1,"invocationId",String.valueOf(id),"target",target,"arguments",new JSONArray().put(arg)));return id;}
 void refresh()throws Exception{if(!listed||watched.length()==0)throw new IllegalStateException();if(watchRequest>=0)return;watchRequest=invoke("WatchDevice",json("device_ids",watched));watchStarted=SystemClock.elapsedRealtime();}
 void receive(String raw){if(closed)return;lastMessage=SystemClock.elapsedRealtime();try{for(String part:raw.split(SEP)){if(part.trim().isEmpty())continue;JSONObject j=new JSONObject(part);
  if(!handshake){if(j.has("error")||j.has("type")){fail("Tecel отклонил SignalR",true);return;}handshake=true;devicesRequest=invoke("GetDevices",json("registrations",true,"custom_fields",true,"possible_commands",true));continue;}
  int type=j.optInt("type",-1);if(type==6){send(json("type",6));continue;}if(type==7){fail("Tecel завершил сессию",true);return;}
  if(type==3){int id=j.optInt("invocationId",-1);if(id==devicesRequest){JSONObject result=j.optJSONObject("result"),data=result==null?null:result.optJSONObject("data");JSONArray list=data==null?null:data.optJSONArray("devices");if(j.has("error")||list==null){fail("Tecel не вернул список автомобилей",false);return;}listed=true;lastEvent=SystemClock.elapsedRealtime();if(validationOnly){close();listener.devices(list);return;}listener.devices(list);watched=new JSONArray();for(int i=0;i<list.length();i++){JSONObject d=list.optJSONObject(i);if(d!=null&&d.optLong("device_id",-1)>0&&(selectedOnly==null||selectedOnly.equals(String.valueOf(d.optLong("device_id")))))watched.put(d.optLong("device_id"));}if(watched.length()>0)refresh();}
   else if(id>=0&&id==watchRequest){watchRequest=-1;JSONObject result=j.optJSONObject("result");if(j.has("error")||result!=null&&Boolean.FALSE.equals(result.opt("success"))){fail("Tecel отклонил подписку на автомобиль",false);return;}}
   else if(id==historyRequest){historyResult(j);}
   else if(commands.remove(id)){listener.completion(id,!TecelModel.commandRejected(j));}continue;}
  if(type==1&&"EventObject".equals(j.optString("target"))){JSONArray args=j.optJSONArray("arguments");JSONObject e=args==null?null:args.optJSONObject(0),state=e==null?null:e.optJSONObject("device_state");long id=e==null?-1:e.optLong("device_id",-1);if(state!=null&&id>0&&watchedDevice(id)){lastEvent=SystemClock.elapsedRealtime();listener.event(String.valueOf(id),state);}}
 }}catch(Exception e){fail("Ошибка обмена с Tecel",false);}}
 boolean watchedDevice(long id){for(int i=0;i<watched.length();i++)if(watched.optLong(i,-1)==id)return true;return false;}
 int command(String device,String key)throws Exception{if(explicitReadOnly||closed||!listed||!handshake||explicitCredentials&&(explicitCommandGrant==null||!explicitCommandGrant.getAsBoolean()||!device.equals(selectedOnly)))throw new IllegalStateException();String target;switch(key){case "guard_on":target="GuardOn";break;case "guard_off":target="GuardOff";break;case "autolaunch_on":target="AutolaunchOn";break;case "autolaunch_off":target="AutolaunchOff";break;default:throw new IllegalArgumentException();}long id=Long.parseLong(device);boolean found=false;for(int i=0;i<watched.length();i++)if(watched.optLong(i)==id)found=true;if(!found||id<=0)throw new IllegalArgumentException();int request=invoke(target,json("device_id",id));commands.add(request);ui.postDelayed(()->commands.remove(request),20000);return request;}
 void fail(String reason,boolean credentials){if(closed)return;close();listener.failure(reason,credentials);}
 synchronized void close(){closed=true;candidateLogin=null;candidatePassword=null;clearHistory();ui.removeCallbacks(watchdog);Call call=currentCall;if(call!=null)call.cancel();WebSocket socket=ws;ws=null;if(socket!=null)socket.cancel();release(this);}
}
