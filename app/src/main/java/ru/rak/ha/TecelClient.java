package ru.rak.ha;

import android.os.*;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.microsoft.signalr.*;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import okhttp3.*;
import org.json.*;

/** Tecel client. Passport uses HTTPS; the resource hub uses Microsoft's official SignalR Java client. */
class TecelClient {
 static final String BASE="https://services.tecel.ru",PASSPORT=BASE+"/prod/passport",HUB=BASE+"/prod/das/Control";
 static final long CLIENT_TYPE=2695318341L;
 static final MediaType JSON=MediaType.parse("application/json");
 static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS).callTimeout(15,TimeUnit.SECONDS).retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build();
 static final class AuthCache{private String token="",identity="";private long at,generation;private final Handler timer=new Handler(Looper.getMainLooper());private final Runnable expire=this::clear; synchronized long generation(){return generation;}synchronized String get(String id){if(!identity.equals(id)||SystemClock.elapsedRealtime()-at>=43200000L){clear();return "";}return token;}synchronized void set(String t,String id,long expected){if(expected!=generation)return;timer.removeCallbacks(expire);token=t;identity=id;at=SystemClock.elapsedRealtime();timer.postDelayed(expire,43200000L);}synchronized void clear(){generation++;timer.removeCallbacks(expire);token="";identity="";at=0;}}
 static final AuthCache SHARED_AUTH=new AuthCache();
 interface Listener{void devices(JSONArray list);default String selectedDevice(){return "";}void event(String device,JSONObject state);void completion(int id,boolean ok);void failure(String reason,boolean credentials);default boolean postReadCurrent(String device){return false;}default void confirmedRefusal(int request){}default void manualStartRevoked(String device){}default void accessRevoked(){}default void subscriptionConfirmed(){}default void watchRequested(){}default void cacheRequested(String device){}default void cacheUnavailable(String device){}}
 private static TecelClient owner;
 static synchronized boolean inUse(){return owner!=null;}
 private static synchronized boolean acquire(TecelClient client){if(owner!=null)return false;owner=client;return true;}
 private static synchronized void release(TecelClient client){if(owner==client)owner=null;}

 final Handler ui=new Handler(Looper.getMainLooper());
 final Listener listener;final AuthCache auth;final String selectedOnly;final Context context;
 final String userAgent,signalRAgent,appVersion,osVersion;
 volatile boolean closed;volatile Call currentCall;volatile HubConnection hub;
 volatile Subscription eventSubscription;
 final boolean validationOnly,explicitReadOnly,explicitCredentials;
 final java.util.function.BooleanSupplier explicitCommandGrant;
 volatile String candidateLogin,candidatePassword;
 boolean handshake,listed,watchConfirmed;int seq,devicesRequest,watchRequest=-1;
 private final TecelManualStart.StreamRights streamStartRights=new TecelManualStart.StreamRights();
 final Map<Long,Object> manualCapabilities=new HashMap<>();final Set<Long> extendRevoked=new HashSet<>(),controlDenied=new HashSet<>(),serverDecidedStartDevices=new HashSet<>(),explicitHumanStartDevices=new HashSet<>();final Map<Long,String> manualSessionStates=new HashMap<>();
 JSONArray watched=new JSONArray();final HashSet<Integer> commands=new HashSet<>();

 interface HistoryReply{void done(List<VehicleJournal.Event> events,String error);}
 int historyRequest=-1;HistoryReply historyReply;long historyBegin,historyEnd;Runnable historyTimeout;
 boolean historyBusy(){return historyRequest>=0;}
 void clearHistory(){boolean occupied=historyBusy();historyRequest=-1;historyReply=null;if(historyTimeout!=null)ui.removeCallbacks(historyTimeout);historyTimeout=null;if(occupied&&!closed&&post!=null&&nextRead==null)armPost(post);}
 void cancelHistory(HistoryReply reply){if(historyReply==reply)historyReply=null;}

 void history(String device,long begin,long end,HistoryReply reply)throws Exception{
  HubConnection connection=hub;
  if(explicitCredentials||closed||!listed||!handshake||historyBusy()||connection==null||connection.getConnectionState()!=HubConnectionState.CONNECTED||!restriction(context).isEmpty()||end<=begin||end-begin>7*86400000L+7200000L)throw new IllegalStateException();
  long id=Long.parseLong(device);boolean found=false;for(int i=0;i<watched.length();i++)if(watched.optLong(i)==id)found=true;
  if(!found||id<=0||!device.equals(SecureStorage.prefs(context).getString("cloud_device",""))||!OnlineSettings.direct(context))throw new IllegalArgumentException();
  SecureStorage.checkAccess(context,SecureStorage.Kind.TECEL);
  java.time.ZoneId zone=java.time.ZoneId.systemDefault();
  String from=java.time.Instant.ofEpochMilli(begin).atZone(zone).toOffsetDateTime().toString(),to=java.time.Instant.ofEpochMilli(end-1).atZone(zone).toOffsetDateTime().toString();
  historyBegin=begin;historyEnd=end;historyReply=reply;int request=++seq;historyRequest=request;
  historyTimeout=()->{if(historyRequest!=request)return;HistoryReply cb=historyReply;clearHistory();if(cb!=null)cb.done(null,"Tecel не ответил на запрос журнала");};
  ui.postDelayed(historyTimeout,45000);
  invokeAsync("GetEvents2",json("device_id",id,"search_date_begin",from,"search_date_end",to,"forward",true),result->{
   if(historyRequest!=request)return;
   try{historyResult(new JSONObject().put("result",result));}
   catch(Exception e){HistoryReply cb=historyReply;clearHistory();if(cb!=null)cb.done(null,"Некорректный ответ журнала Tecel");}
  },error->{
   if(historyRequest!=request)return;
   HistoryReply cb=historyReply;clearHistory();if(cb!=null)cb.done(null,"Не удалось получить журнал Tecel");
  });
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
  signalRAgent=app+" (Microsoft SignalR Java; "+android+")";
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
  if(code==401||code==403){auth.clear();listener.accessRevoked();}
  String reason=restriction(context);
  fail(!reason.isEmpty()?reason:code==409?"Tecel: конфликт сессий":"Tecel: ошибка HTTP "+code,code==401||code==403||code==429);
 }
 static JSONObject json(Object... pairs)throws JSONException{JSONObject j=new JSONObject();for(int i=0;i<pairs.length;i+=2)j.put((String)pairs[i],pairs[i+1]);return j;}
 static final class Rejected extends Exception{}
 static final class HttpError extends Exception{final int code;HttpError(int c){code=c;}}
 static final class Reply{final JSONObject body;final String token;Reply(JSONObject b,String t){body=b;token=t;}}
 Reply request(Request r)throws Exception{
  if(closed)throw new java.io.IOException();Call call=HTTP.newCall(r);currentCall=call;if(closed){call.cancel();throw new java.io.IOException();}
  try(Response response=call.execute()){
   if(!response.isSuccessful()){rememberRestriction(context,response.code(),response.header("Retry-After"));throw new HttpError(response.code());}
   ResponseBody body=response.body();if(body==null)throw new java.io.IOException();return new Reply(new JSONObject(body.string()),response.header("x-atoken",""));
  }finally{if(currentCall==call)currentCall=null;}
 }
 Request rpc(String method,JSONObject params,String vtoken)throws Exception{return new Request.Builder().url(PASSPORT+"/api").header("User-Agent",userAgent).header("x-vtoken",vtoken).post(RequestBody.create(json("jsonrpc","2.0","id",System.currentTimeMillis(),"method",method,"params",params).toString(),JSON)).build();}
 String login(String login,String password)throws Exception{
  String version="296.0.0.0";
  try{version=request(new Request.Builder().url(PASSPORT+"/version_data").header("User-Agent",userAgent).get().build()).body.optString("app_version",version);}
  catch(HttpError e){if(e.code==401||e.code==403||e.code==429||e.code>=300&&e.code<400)throw e;if(closed)throw new java.io.IOException();}
  catch(Exception ignored){if(closed)throw new java.io.IOException();}
  String vtoken=Base64.encodeToString(json("VTokenKey","x-vtoken","FingerPrint",fingerprint(context),"UniqId","mit9hov5mit9hov6mit9hov7mit9hov8","AppVersion",version,"Service","").toString().getBytes(StandardCharsets.UTF_8),Base64.NO_WRAP);
  Reply check=request(rpc("CheckLogin",json("login",login,"language_code","EN"),vtoken));if(!check.body.isNull("error"))throw new Rejected();
  Reply reply=request(rpc("Authorization",json("login",login,"password",password,"forever",true,"language_code","EN"),vtoken));if(!reply.body.isNull("error"))throw new Rejected();String token=reply.token;JSONObject result=reply.body.optJSONObject("result");
  if(token.isEmpty()&&result!=null){token=result.optString("atoken","");if(token.isEmpty())token=result.optString("session_id","");}if(token.isEmpty()||"null".equals(token))throw new Rejected();return token;
 }

 void start(){
  String restricted=restriction(context);if(!restricted.isEmpty()){if(transportPrefs(context).getBoolean("access_denied",false))listener.accessRevoked();fail(restricted,true);return;}
  if(!acquire(this)){fail("Другая сессия Tecel активна",false);return;}
  new Thread(()->{
   try{
    if(closed)return;String token;
    if(explicitCredentials){
     String user=candidateLogin,password=candidatePassword;candidateLogin=null;candidatePassword=null;
     if(user==null||password==null||closed)throw new java.io.IOException();token=login(user,password);
    }else{
     SharedPreferences settings=SecureStorage.prefs(context);String profile=VehicleProfiles.token(settings);
     String identity=settings.getString("tecel_cipher","")+":"+settings.getString("tecel_iv","");
     SecureStorage.checkAccess(context,SecureStorage.Kind.TECEL);
     token=auth.get(identity);long authGeneration=auth.generation();
     if(token.isEmpty()){
      JSONObject credentials=OnlineSettings.credentials(context);String user=credentials.optString("login",""),password=credentials.optString("password","");
      try{
       if(closed||!VehicleProfiles.current(settings,profile)||!identity.equals(settings.getString("tecel_cipher","")+":"+settings.getString("tecel_iv","")))throw new java.io.IOException();
       if(user.isEmpty()||password.isEmpty())throw new Rejected();token=login(user,password);
      }finally{credentials.remove("login");credentials.remove("password");user=null;password=null;}
      if(closed)return;
      if(!identity.equals(settings.getString("tecel_cipher","")+":"+settings.getString("tecel_iv",""))||authGeneration!=auth.generation())throw new java.io.IOException();
      auth.set(token,identity,authGeneration);
     }
    }
    if(closed)return;
    JSONObject payload=json("Type",CLIENT_TYPE,"Atoken",token,"ClientData",json("AppName","RAK HA","AppVersion",appVersion,"UniqueId",fingerprint(context),"OsVersion",osVersion),"Lang","ru");
    Map<String,String> headers=new HashMap<>();
    headers.put("Authorization","Bearer "+payload.toString());
    headers.put("User-Agent",userAgent);
    headers.put("X-SignalR-User-Agent",signalRAgent);
    headers.put("Origin",BASE);
    HubConnection connection=HubConnectionBuilder.create(HUB)
      .withTransport(TransportEnum.WEBSOCKETS)
      .withHeaders(headers)
      .withHandshakeResponseTimeout(15000)
      .withServerTimeout(90000)
      .withKeepAliveInterval(30000)
      .setHttpClientBuilderCallback(builder->{
       builder.connectTimeout(10,TimeUnit.SECONDS)
        .callTimeout(15,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(chain->{
         HttpUrl url=chain.request().url();
         String path=url.encodedPath();
         if(!"services.tecel.ru".equals(url.host())||!"https".equals(url.scheme())||!("/prod/das/Control".equals(path)||"/prod/das/Control/negotiate".equals(path)))
          throw new java.io.IOException("Tecel SignalR endpoint rejected by client policy");
         return chain.proceed(chain.request());
        });
      }).build();
    hub=connection;
    eventSubscription=connection.on("EventObject",(JsonObject value)->{
     try{JSONObject event=new JSONObject(value.toString());ui.post(()->eventObject(event));}
     catch(Exception ignored){}
    },JsonObject.class);
    connection.onClosed(error->ui.post(()->{if(!closed)handleHubFailure(error);}));
    if(closed){connection.close();return;}
    connection.start().blockingAwait();
    if(closed)return;
    handshake=true;
    requestDevices();
   }catch(Rejected e){ui.post(()->{if(!closed){listener.accessRevoked();fail("Tecel отклонил логин или пароль",true);}});}
    catch(HttpError e){ui.post(()->{if(!closed)httpFailure(e.code);});}
    catch(Throwable e){ui.post(()->{if(!closed)handleHubFailure(e);});}
  },"tecel-signalr-start").start();
 }

 void handleHubFailure(Throwable error){
  if(closed)return;
  for(Throwable cause=error;cause!=null;cause=cause.getCause()){
   if(cause instanceof HttpRequestException){
    int code=((HttpRequestException)cause).getStatusCode();rememberRestriction(context,code,null);httpFailure(code);return;
   }
  }
  fail("Соединение с Tecel прервано",false);
 }

 void invokeAsync(String target,JSONObject arg,Consumer<JSONObject> success,Consumer<Throwable> failure){
  HubConnection connection=hub;
  if(closed||connection==null||connection.getConnectionState()!=HubConnectionState.CONNECTED){
   ui.post(()->{if(!closed)failure.accept(new IllegalStateException("Tecel SignalR is not connected"));});return;
  }
  try{
   JsonObject payload=JsonParser.parseString(arg.toString()).getAsJsonObject();
   connection.invoke(JsonObject.class,target,payload).subscribe(result->{
    JSONObject value;
    try{value=result==null?new JSONObject():new JSONObject(result.toString());}
    catch(Exception e){ui.post(()->{if(!closed)failure.accept(e);});return;}
    ui.post(()->{if(!closed)success.accept(value);});
   },error->ui.post(()->{if(!closed)failure.accept(error);}));
  }catch(Throwable error){ui.post(()->{if(!closed)failure.accept(error);});}
 }

 // Discovery may list the account, but telemetry is subscribed to exactly one chosen device.
 static JSONArray watchTarget(JSONArray list,String target){
  JSONArray result=new JSONArray();if(target==null||target.isEmpty())return result;
  for(int i=0;i<list.length();i++){JSONObject row=list.optJSONObject(i);long id=row==null?-1:row.optLong("device_id",-1);if(id>0&&target.equals(String.valueOf(id))){result.put(id);break;}}
  return result;
 }
 void requestDevices()throws JSONException{
  int request=++seq;devicesRequest=request;
  ui.postDelayed(()->{if(!closed&&!listed&&devicesRequest==request)fail("Tecel не ответил на запрос списка автомобилей",false);},60000);
  invokeAsync("GetDevices",json("registrations",true,"custom_fields",true,"possible_commands",true),result->{
   if(closed||devicesRequest!=request)return;
   JSONObject data=result.optJSONObject("data");JSONArray list=data==null?null:data.optJSONArray("devices");
   if(list==null){fail("Tecel не вернул список автомобилей",false);return;}
   listed=true;
   manualCapabilities.clear();manualSessionStates.clear();controlDenied.clear();extendRevoked.clear();serverDecidedStartDevices.clear();explicitHumanStartDevices.clear();streamStartRights.freshDiscovery();
   for(int i=0;i<list.length();i++){JSONObject row=list.optJSONObject(i);if(row==null)continue;long id=row.optLong("device_id",-1);if(id>0){manualCapabilities.put(id,row.opt("possible_commands"));if(TecelManualStart.authoritativeRow(row,id))explicitHumanStartDevices.add(id);if(TecelModel.serverDecidedStartRow(row,id))serverDecidedStartDevices.add(id);JSONObject permissions=row.optJSONObject("permissions");if(permissions!=null&&Boolean.FALSE.equals(permissions.opt("Control")))controlDenied.add(id);}}
   if(validationOnly){close();listener.devices(list);return;}
   listener.devices(list);if(closed)return;
   watched=watchTarget(list,selectedOnly!=null?selectedOnly:listener.selectedDevice());
   if(watched.length()>0)try{refresh();}catch(Exception e){fail("Не удалось подписаться на автомобиль Tecel",false);}
  },error->fail("Tecel не вернул список автомобилей",false));
 }

 // One selected vehicle, one immutable command identity. Timers never capture an actuator.
 static final class Post {
  final int id; final String device,key,field,before; final long wall,baselineSource; final TecelAfterCommand window;
  boolean ack,proof,disabled;
  Post(int id,String device,String key,String field,String before,long started,long wall,long source){
   this.id=id;this.device=device;this.key=key;this.field=field;this.before=before;this.wall=wall;
   baselineSource=source;window=new TecelAfterCommand(started);
  }
 }
 final LinkStatus.InitialObservation initialObservation=new LinkStatus.InitialObservation();
 final Map<String,Long> observedSource=new HashMap<>();
 Post post;Runnable nextRead;
 final Map<String,String> postValues=new HashMap<>();
 final Map<String,Long> postSources=new HashMap<>();
 String postField(String key){return key.startsWith("guard_")?"guard":
     "autolaunch_extend".equals(key)?"autolaunch_remaining_time":key.startsWith("autolaunch_")?"autolaunch":"";}
 long postNow(){return SystemClock.elapsedRealtime();}
 long postWall(){return System.currentTimeMillis();}
 boolean hubConnected(){HubConnection c=hub;return c!=null&&c.getConnectionState()==HubConnectionState.CONNECTED;}
 void postLater(Runnable action,long ms){ui.postDelayed(action,ms);}
 void clearNext(){if(nextRead!=null){ui.removeCallbacks(nextRead);nextRead=null;}}
 void cancelPost(){clearNext();post=null;}
 boolean postConfirmed(int request){return post!=null&&post.id==request&&post.ack&&post.proof;}
 JSONObject postFrame(String device,JSONObject state)throws JSONException{
  long now=postNow(),wall=postWall();
  long source=VehicleSafety.observedMillis(TecelModel.value(state,"last_device_exchange_time"));
  Post p=post;boolean replay=watchReplayWindow(device,now),modified=false;
  state=TecelModel.orderedCacheFields(state,observedSource,source,wall,replay);
  for(String field:new String[]{"guard","autolaunch","autolaunch_remaining_time","ignition_switch","rpm"}){
   if(!state.has(field))continue;
   long high=postSources.getOrDefault(field,0L);
   boolean target=p!=null&&p.device.equals(device)&&p.field.equals(field);
   // Late/undated cache frames have no authority over a newer confirmed push.
   boolean protectedTarget=target&&p.proof&&replay&&now<p.window.started+20000;
   if((source>0&&high>0&&source<high)||(protectedTarget&&(source<=0||source<=high))){
    if(!modified){state=new JSONObject(state.toString());modified=true;}state.remove(field);continue;
   }
   String value=TecelModel.value(state,field);
   boolean normalPush=!replay&&initialWatchElapsed>=0&&now>=initialWatchElapsed+10000;
   if(target&&!p.proof&&!p.disabled&&now<p.window.started+20000&&
       TecelAfterCommand.target(p.key,p.before,value,postValues.get("autolaunch"),state.optString("autolaunch",""))
       &&((source>p.wall&&source<=wall&&source>p.baselineSource)||
          (source<=0&&normalPush&&p.window.count==0&&TecelAfterCommand.transition(p.key,p.before,value)))){
    p.proof=true;clearNext();
   }
   if(source>0&&source<=wall){postSources.put(field,Math.max(source,high));}
   postValues.put(field,value);
  }
  return state;
 }
 boolean postAllowed(Post p){
  if(post!=p||p.disabled||!p.ack||p.proof||!listener.postReadCurrent(p.device)||closed)return false;
  HubConnection h=hub;
  if(explicitCredentials&&(explicitCommandGrant==null||!explicitCommandGrant.getAsBoolean()||!p.device.equals(selectedOnly)))return false;
  long id;try{id=Long.parseLong(p.device);}catch(RuntimeException e){return false;}
  return id>0&&watchedDevice(id)&&!controlDenied.contains(id)&&
     (!"autolaunch_on".equals(p.key)||!streamStartRights.denied(id))&&
     (!"autolaunch_extend".equals(p.key)||!extendRevoked.contains(id))&&
     !explicitReadOnly&&listed&&handshake&&watchConfirmed&&watchRequest<0&&commands.isEmpty()&&
     !historyBusy()&&hubConnected()&&restriction(context).isEmpty();
 }
 void armPost(Post p){
  clearNext();if(!postAllowed(p))return;
  long now=postNow(),due=p.window.due(now,cacheReads.nextAllowed(p.device));
  if(due<0)return;
  nextRead=()->{
   nextRead=null;if(!postAllowed(p))return;
   long t=postNow(),when=p.window.due(t,cacheReads.nextAllowed(p.device));
   if(when<0)return;if(when>t){armPost(p);return;}
   p.window.readAt(t);
   if(!readSnapshot(p.device,p)){p.disabled=true;return;}
   armPost(p);
  };
  postLater(nextRead,Math.max(0,due-now));
 }

 void eventObject(JSONObject event){
  if(closed)return;
  JSONObject state=event.optJSONObject("device_state");long id=event.optLong("device_id",-1);
  if(id>0&&watchedDevice(id)&&(TecelModel.extendRevoked(event)||TecelModel.extendRevoked(state)))extendRevoked.add(id);
  if(id>0&&watchedDevice(id)&&(streamStartRights.observe(id,event)|streamStartRights.observe(id,state)))
   listener.manualStartRevoked(String.valueOf(id)); // no forged observation or state timestamp for an ACL-only update
  Post p=post;if(p!=null&&String.valueOf(id).equals(p.device)){
   for(JSONObject record:new JSONObject[]{event,state}){if(record==null)continue;JSONObject rights=record.optJSONObject("permissions");
    Object caps=record.opt("possible_commands");String target=manualTarget(p.key);
    boolean denied=caps!=null&&caps!=JSONObject.NULL&&!(ExtraVehicleActions.known(p.key)?TecelModel.extraCapability(caps,target):TecelModel.manualCapability(caps,target));
    if((rights!=null&&rights.has("Control")&&!Boolean.TRUE.equals(rights.opt("Control")))||denied){p.disabled=true;clearNext();}
   }
  }
  if(state!=null&&id>0&&watchedDevice(id)){
   try{state=postFrame(String.valueOf(id),state);}catch(JSONException invalid){return;}
   if(state.length()==0)return;
   if(initialWatchElapsed>=0)initialObservation.dashboardFields(
       state.has("guard")?!TecelModel.unknown(TecelModel.binary("guard",TecelModel.value(state,"guard"))):null,
       state.has("ignition_switch")?!TecelModel.unknown(TecelModel.binary("engine_running",TecelModel.value(state,"ignition_switch"))):null);
   if(!initialObservation.telemetrySeen&&TecelModel.vehicleTelemetry(state))initialObservation.telemetry();
   if(state.has("connection_state"))initialObservation.observe(TecelModel.value(state,"connection_state"));
   if(state.has("connection_state"))manualSessionStates.put(id,TecelModel.value(state,"connection_state"));listener.event(String.valueOf(id),state);}
 }

 void refresh()throws Exception{
  if(!listed||watched.length()==0||!hubConnected())throw new IllegalStateException();
  if(watchRequest>=0||watchConfirmed)return;
  int request=++seq;watchRequest=request;
  ui.postDelayed(()->{if(!closed&&watchRequest==request){watchRequest=-1;fail("Tecel не подтвердил подписку на автомобиль",false);}},15000);
  initialWatchElapsed=postNow();
  final String watchCar=String.valueOf(watched.optLong(0,-1));
  // Watch itself replays snapshots even before ACK. Do not mix this evidence fence
  // with either manual-cache quotas or permission for an optional fallback.
  cacheReads.watchReplay(watchCar,initialWatchElapsed,postWall());
  listener.watchRequested();
  invokeAsync("WatchDevice",json("device_ids",watched),result->{
   if(watchRequest!=request)return;watchRequest=-1;
   if(Boolean.FALSE.equals(result.opt("success"))){watchConfirmed=false;fail("Tecel отклонил подписку на автомобиль",false);}
   else {watchConfirmed=true;cacheReads.watchReplay(watchCar,postNow(),postWall());initialObservation.acknowledge(postNow());listener.subscriptionConfirmed();}
  },error->{if(watchRequest==request){watchRequest=-1;fail("Tecel отклонил подписку на автомобиль",false);}});
 }

 private long initialWatchElapsed=-1;
 long timerReplayFloor(String device,long elapsed){return ordinaryManualStream(device,elapsed)?-1:cacheReads.floor(device);}
 boolean ordinaryManualStream(String device,long elapsed){
  return watchConfirmed&&initialWatchElapsed>=0&&elapsed-initialWatchElapsed>=10000&&splitTelemetryAllowed(device,elapsed);
 }
 boolean watchReplayWindow(String device,long elapsed){
  return (watchRequest>=0&&watched.length()==1&&device.equals(String.valueOf(watched.optLong(0,-1))))
      ||cacheReads.replayWindow(device,elapsed);
 }
 boolean splitTelemetryAllowed(String device,long elapsed){return watchRequest<0&&!cacheReads.replayWindow(device,elapsed);}
 final TecelCacheReads cacheReads=new TecelCacheReads();
 // The optional read addresses one device, never re-subscribes or wakes the car.
 // Its completion (whatever its payload) is not evidence; real fields arrive separately.
 boolean refreshSnapshot(String device){return readSnapshot(device,null);}
 // Invoked only by the active foreground subscription ACK, never by widget reads.
 Runnable initialRecovery;
 void scheduleInitial(Runnable task){ui.postDelayed(task,LinkStatus.InitialObservation.PUSH_GRACE_MS);}
 void cancelInitial(){if(initialRecovery!=null){ui.removeCallbacks(initialRecovery);initialRecovery=null;}}
 boolean initialSnapshot(String device,java.util.function.BooleanSupplier eligible){
  boolean admitted=eligible.getAsBoolean()&&listener.postReadCurrent(device);
  if(!initialObservation.reserveFallback(admitted))return false;
  initialRecovery=()->{
   initialRecovery=null;
   if(!closed&&initialObservation.lacksDashboardState()&&eligible.getAsBoolean()&&listener.postReadCurrent(device)
      &&!cacheReads.requested(device)&&post==null)refreshSnapshot(device);
  };
  scheduleInitial(initialRecovery);
  return true;
 }
 boolean readSnapshot(String device,Post owner){
  long now=postNow();
  if(owner==null&&post!=null&&post.device.equals(device)&&!post.proof&&!post.disabled&&now<post.window.started+20000)
   return !cacheReads.inWindow(device,now)||cacheReads.joinable(device,now); // share the bounded command observation; never add a third
  if(cacheReads.inWindow(device,now))return cacheReads.joinable(device,now);
  if(owner==null?!startupRefreshEligible(device):!postAllowed(owner))return false;
  long id;try{id=Long.parseLong(device);}catch(RuntimeException invalid){return false;}
  cacheReads.request(device,now,postWall());
  listener.cacheRequested(device);
  return invokeCache(device,id,now,owner);
 }
 boolean invokeCache(String device,long id,long now,Post owner){
  try{
   JsonObject payload=new JsonObject();payload.addProperty("device_id",id);
   // No-result RPC: only EventObject carries telemetry. A transport refusal stops the plan.
   HubConnection h=hub;
   h.invoke("RequestCachedState",payload).subscribe(
    ()->ui.post(()->{if(!closed)cacheReads.complete(device,now,true);}),
    err->ui.post(()->{if(!closed&&cacheReads.complete(device,now,false)){
     if(owner!=null&&post==owner){owner.disabled=true;clearNext();}
     for(Throwable cause=err;cause!=null;cause=cause.getCause())if(cause instanceof HttpRequestException){
      rememberRestriction(context,((HttpRequestException)cause).getStatusCode(),null);break;
     }
     listener.cacheUnavailable(device);
    }}));
   ui.postDelayed(()->{if(!closed&&cacheReads.complete(device,now,false))listener.cacheUnavailable(device);},TecelCacheReads.WINDOW_MS);
   return true;
  }catch(RuntimeException failed){cacheReads.complete(device,now,false);return false;}
 }
 boolean startupRefreshEligible(String device){
  long id;try{id=Long.parseLong(device);}catch(RuntimeException invalid){return false;}
  return !explicitCredentials&&!closed&&listed&&handshake&&watchConfirmed&&watchRequest<0&&commands.isEmpty()&&!historyBusy()&&hubConnected()&&restriction(context).isEmpty()&&id>0&&watchedDevice(id);
 }
 boolean watchedDevice(long id){for(int i=0;i<watched.length();i++)if(watched.optLong(i,-1)==id)return true;return false;}

 static String manualTarget(String key){switch(key){case "guard_on":return "GuardOn";case "guard_off":return "GuardOff";case "autolaunch_on":return "AutolaunchOn";case "autolaunch_off":return "AutolaunchOff";case "autolaunch_extend":return "AutolaunchProlongate";case "trunk_open":return "TrunkOpen";case "search_on":return "ParkingSearchOn";case "search_off":return "ParkingSearchOff";case "heater_on":return "HeaterOn";case "heater_off":return "HeaterOff";case "trunk_close":return "TrunkClose";case "heater_extend":return "HeaterProlongate";case "preheat_on":return "PreHeatOn";case "preheat_off":return "PreHeatOff";case "fan_on":return "FanOn";case "fan_off":return "FanOff";case "video_on":return "VideoRecorderOn";case "video_off":return "VideoRecorderOff";case "comfort_on":return "SeasonalComfortOn";case "comfort_off":return "SeasonalComfortOff";case "alarm_on":return "AlarmOn";case "alarm_off":return "AlarmOff";default:return "";}}
 boolean supportsExtra(String device,String key){
  if(!ExtraVehicleActions.known(key))return false;
  try{long id=Long.parseLong(device);return watchedDevice(id)&&!controlDenied.contains(id)&&(!"autolaunch_extend".equals(key)||!extendRevoked.contains(id)&&TecelModel.uniqueWatchedDevice(watched,id))&&TecelModel.extraCapability(manualCapabilities.get(id),manualTarget(key));}catch(RuntimeException invalid){return false;}
 }
 boolean manualSessionAvailable(String device,String key){return !explicitCredentials&&confirmedCommandAvailable(device,key);}
 boolean explicitHumanStartSupported(String device){
  return !explicitCredentials&&boundHumanStartSupported(device);
 }
 boolean boundHumanStartSupported(String device){
  if(!confirmedCommandAvailable(device,"autolaunch_on"))return false;
  long id=Long.parseLong(device);return TecelModel.uniqueWatchedDevice(watched,id)&&explicitHumanStartDevices.contains(id);
 }
 boolean retainedStartSupported(String device){
  if(!manualSessionAvailable(device,"autolaunch_on"))return false;
  long id=Long.parseLong(device);
  // The watch array is made from the same raw catalog rows, before any map deduplication.
  return TecelModel.uniqueWatchedDevice(watched,id)
      &&(TecelModel.affirmativeStart(manualCapabilities.get(id))||serverDecidedStartDevices.contains(id));
 }
 String commandBlockReason(String device,String key){
  long id;try{id=Long.parseLong(device);}catch(RuntimeException invalid){return "Автомобиль не выбран";}
  if(explicitReadOnly||explicitCredentials&&(explicitCommandGrant==null||!explicitCommandGrant.getAsBoolean()||!device.equals(selectedOnly)))return "Нет разрешения на управление";
  if(closed||!listed||!handshake||!watchConfirmed||watchRequest>=0||!hubConnected())return "Подключение к Tecel не завершено";
  if(!commands.isEmpty())return "Выполняется предыдущая команда";
  String limit=restriction(context);if(!limit.isEmpty())return limit;
  if(id<=0||!watchedDevice(id))return "Автомобиль не подтверждён Tecel";
  if(controlDenied.contains(id))return "Tecel запретил управление";
  if("autolaunch_on".equals(key)&&streamStartRights.denied(id))return "Tecel отозвал право на автозапуск";
  if(!(ExtraVehicleActions.known(key)?supportsExtra(device,key):TecelModel.manualCapability(manualCapabilities.get(id),manualTarget(key))))
   return "Команда не разрешена Tecel";
  return "";
 }
 boolean confirmedCommandAvailable(String device,String key){return commandBlockReason(device,key).isEmpty();}
 int manualSessionCommand(String device,String key)throws Exception{
  if(!manualSessionAvailable(device,key))throw new IllegalStateException("Manual command unavailable");
  return command(device,key);
 }

 int command(String device,String key)throws Exception{
  if(!confirmedCommandAvailable(device,key))throw new IllegalStateException("Command unavailable");
  String target=manualTarget(key);if(target.isEmpty())throw new IllegalArgumentException();
  long id=Long.parseLong(device);boolean found=false;for(int i=0;i<watched.length();i++)if(watched.optLong(i)==id)found=true;if(!found||id<=0||controlDenied.contains(id))throw new IllegalArgumentException();
  cancelInitial();cancelPost();int request=++seq;commands.add(request);String field=postField(key);
  Post attempt=new Post(request,device,key,field,postValues.get(field),postNow(),postWall(),postSources.getOrDefault(field,0L));post=attempt;
  invokeAsync(target,json("device_id",id),result->{
   if(!commands.remove(request))return;
   try{if(Boolean.FALSE.equals(result.opt("success")))listener.confirmedRefusal(request);
    boolean ok=!TecelModel.commandRejected(new JSONObject().put("result",result));
    if(post==attempt){attempt.ack=ok;if(!ok)attempt.disabled=true;}
    listener.completion(request,ok);
    if(post==attempt&&ok&&!closed)armPost(attempt);}
   catch(Exception e){listener.completion(request,false);}
  },error->{if(commands.remove(request))listener.completion(request,false);});
  ui.postDelayed(()->commands.remove(request),20000);
  return request;
 }

 void fail(String reason,boolean credentials){if(closed)return;close();listener.failure(reason,credentials);}

 synchronized void close(){
  if(closed)return;
  cancelInitial();cancelPost();postValues.clear();postSources.clear();observedSource.clear();closed=true;watchConfirmed=false;manualCapabilities.clear();manualSessionStates.clear();controlDenied.clear();extendRevoked.clear();serverDecidedStartDevices.clear();explicitHumanStartDevices.clear();streamStartRights.freshDiscovery();candidateLogin=null;candidatePassword=null;clearHistory();commands.clear();
  Call call=currentCall;if(call!=null)call.cancel();
  Subscription subscription=eventSubscription;eventSubscription=null;if(subscription!=null)subscription.unsubscribe();
  HubConnection connection=hub;hub=null;
  if(connection!=null)new Thread(()->{try{connection.close();}catch(Exception ignored){}},"tecel-signalr-stop").start();
  release(this);
 }
}
