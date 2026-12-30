package ru.rak.ha;

import android.os.SystemClock;
import okhttp3.*;
import okhttp3.Cookie;
import org.json.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Experimental cloud API transport. One session, no redirects, no automatic command replay. */
final class DirectCloudApi implements AutoCloseable {
 static final String STAR_ID="https://id.starline.ru/apiV3/",STAR_API="https://developer.starline.ru/json/",ZONT_API="https://my.zont.online/api/",PANDORA_API="https://pro.p-on.ru/";
 static final MediaType JSON=MediaType.parse("application/json");
 static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(8,TimeUnit.SECONDS).callTimeout(10,TimeUnit.SECONDS).retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build();
 static final Map<String,Long> COOLDOWN=new HashMap<>();
 static final class Failure extends IOException {
  final boolean auth,limited;Failure(String message,boolean auth,boolean limited){super(message);this.auth=auth;this.limited=limited;}
 }
 static final class CommandRefused extends IOException {
  CommandRefused(String message){super(message);}
 }
 static final class Reply {
  final Object value;final Headers headers;
  Reply(Object value,Headers headers){this.value=value;this.headers=headers;}
  JSONObject object()throws Failure{if(!(value instanceof JSONObject))throw new Failure("Неожиданный ответ сервиса",false,false);return (JSONObject)value;}
  JSONArray array()throws Failure{if(!(value instanceof JSONArray))throw new Failure("Неожиданный список устройств",false,false);return (JSONArray)value;}
 }
 private final Call.Factory transport;
 final String provider;volatile Call active;volatile boolean closed;JSONObject credentials;final Map<String,DirectCloudModel.Vehicle> vehicles=new java.util.concurrent.ConcurrentHashMap<>();final Map<String,PandoraStreamState> pandoraStates=new HashMap<>();
 final Map<String,Object> starlineControlCatalog=new HashMap<>();final Map<String,JSONObject> zontVoltageCache=new HashMap<>();long nextZontVoltage;boolean lastStarlineDetailWasPriority;final Map<String,Long> starlineControlCatalogUntil=new HashMap<>();
 final Map<String,JSONObject> starlineObdCache=new HashMap<>();int starlineObdIndex;
 // A single conservative detail budget across local StarLine sessions. Guard, widgets and user refresh share it.
 private static long nextStarlineDetailAt;
 private static synchronized boolean takeStarlineDetail(long elapsed){
  if(elapsed<nextStarlineDetailAt||cooldown(DirectCloudModel.STARLINE)>0)return false;
  nextStarlineDetailAt=elapsed+600000L;return true;
 }
 final Map<String,AutostartState.Counter> starlineCounters=new HashMap<>();
 final ZontGps zontGps=new ZontGps();
 final Set<String> starlineObdEligible=new HashSet<>();
 static final long STARLINE_CONTROL_TTL_MS=21600000L,STARLINE_CONTROL_RETRY_MS=3600000L;
 DirectCloudApi(String provider,JSONObject credentials)throws JSONException{this(provider,credentials,HTTP);}
 // Instrumentation uses an entirely in-process transport. Production callers retain pinned hosts and HTTP policy.
 DirectCloudApi(String provider,JSONObject credentials,Call.Factory transport)throws JSONException{
  this.transport=Objects.requireNonNull(transport);
  if(!Arrays.asList(DirectCloudModel.PANDORA,DirectCloudModel.STARLINE,DirectCloudModel.ZONT).contains(provider))throw new IllegalArgumentException("Unknown provider");
  this.provider=provider;this.credentials=new JSONObject(credentials.toString());
 }
 static long cooldown(String provider){synchronized(COOLDOWN){return Math.max(0,COOLDOWN.getOrDefault(provider,0L)-SystemClock.elapsedRealtime());}}
 static long retryAfter(String header){try{long n=Long.parseLong(header);return Math.max(1000,Math.min(86400000L,Math.multiplyExact(n,1000)));}catch(Exception ignored){}
  try{return Math.max(1000,Math.min(86400000L,ZonedDateTime.parse(header,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()-System.currentTimeMillis()));}catch(Exception ignored){return 3600000L;}}
 void limit(long millis){synchronized(COOLDOWN){COOLDOWN.put(provider,Math.max(COOLDOWN.getOrDefault(provider,0L),SystemClock.elapsedRealtime()+millis));}}
 static String digest(String algorithm,String value)throws Exception{byte[] hash=MessageDigest.getInstance(algorithm).digest(value.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte b:hash)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}
 static String secret(JSONObject o,String key)throws Failure{Object v=o.opt(key);if(!(v instanceof String)||((String)v).isEmpty()||((String)v).length()>4096||((String)v).matches("(?s).*[\\p{Cntrl}].*"))throw new Failure("Отсутствуют данные авторизации",true,false);return (String)v;}
 static String numericId(Object raw)throws Failure{String id=DirectCloudModel.id(raw);if(id.isEmpty())throw new Failure("Некорректный идентификатор",false,false);return id;}
 static HttpUrl url(String base,String path,String... query)throws Failure{
  HttpUrl root=HttpUrl.parse(base+path);if(root==null||!root.isHttps())throw new Failure("Некорректный адрес сервиса",false,false);
  HttpUrl.Builder b=root.newBuilder();for(int i=0;i<query.length;i+=2)b.addQueryParameter(query[i],query[i+1]);return b.build();
 }
 static RequestBody json(JSONObject value){return RequestBody.create(JSON,value.toString());}
 static RequestBody form(String... fields){FormBody.Builder b=new FormBody.Builder();for(int i=0;i<fields.length;i+=2)b.add(fields[i],fields[i+1]);return b.build();}
 Reply request(HttpUrl url,RequestBody body,Map<String,String> headers)throws Exception{
  Request.Builder request=new Request.Builder().url(url).header("Accept","application/json");
  for(Map.Entry<String,String> h:headers.entrySet())request.header(h.getKey(),h.getValue());
  if(body!=null)request.post(body);else request.get();
  return request(request.build());
 }
 Reply request(Request request)throws Exception{return request(request,null);}
 Reply request(Request request,Runnable beforeDispatch)throws Exception{
  if(closed)throw new Failure("Подключение закрыто",false,false);
  if(cooldown(provider)>0)throw new Failure("Ограничение частоты запросов",false,true);
  Call call=transport.newCall(request);active=call;
  if(closed){call.cancel();throw new Failure("Подключение закрыто",false,false);}
  if(beforeDispatch!=null)beforeDispatch.run();
  try(Response response=call.execute()){
   int code=response.code();
   if(code==429){limit(retryAfter(response.header("Retry-After")));throw new Failure("Сервис ограничил запросы",false,true);}
   if(code==401||code==403)throw new Failure("Требуется повторная авторизация",true,false);
   if(!response.isSuccessful()||response.body()==null)throw new Failure("Сервис недоступен",false,false);
   ResponseBody preview=response.peekBody(2_000_001);byte[] bytes=preview.bytes();
   if(bytes.length>2_000_000)throw new Failure("Слишком большой ответ сервиса",false,false);
   Object value;
   try{JSONTokener tokener=new JSONTokener(new String(bytes,StandardCharsets.UTF_8));value=tokener.nextValue();if(tokener.nextClean()!=0)throw new JSONException("Trailing data");}
   catch(JSONException invalid){throw new Failure("Некорректный ответ сервиса",false,false);}
   finally{Arrays.fill(bytes,(byte)0);}
   return new Reply(value,response.headers());
  }catch(Failure e){throw e;}catch(IOException e){throw new Failure("Ошибка соединения с сервисом",false,false);}
  finally{if(active==call)active=null;}
 }
 JSONObject checkedStar(Reply reply)throws Failure{
  JSONObject o=reply.object();Object raw=o.opt("code");String code=raw instanceof Number||raw instanceof String?String.valueOf(raw):"";
  if("401".equals(code)||"403".equals(code))throw new Failure("Требуется повторная авторизация",true,false);
  if("429".equals(code)){limit(3600000);throw new Failure("Ограничение частоты запросов",false,true);}
  if(!"200".equals(code))throw new Failure("StarLine отклонил запрос",false,false);return o;
 }
 static JSONObject starDesc(JSONObject value)throws Failure{JSONObject desc=value.optJSONObject("desc");if(desc==null)throw new Failure("StarLine отклонил авторизацию",true,false);return desc;}
 static String starApplicationResult(JSONObject reply,String step,String field)throws Failure{
  if(!"1".equals(String.valueOf(reply.opt("state")))){
   JSONObject desc=reply.optJSONObject("desc");String message=desc==null?"":desc.optString("message","").trim().toLowerCase(Locale.ROOT);
   String detail="Проверьте статус приложения и пару App ID / Secret в кабинете StarLine.";
   if(message.equals("error secret")||message.equals("error secret."))detail="StarLine сообщает: неверный Secret. Проверьте исходный ключ и соответствие App ID.";
   else if(message.equals("error appid")||message.equals("error appid.")||message.equals("error app id")||message.equals("error app id."))detail="StarLine сообщает: неверный App ID.";
   throw new Failure("StarLine · "+step+": ключ приложения отклонён. "+detail,true,false);
  }
  return secret(starDesc(reply),field);
 }
 String starApplication(String appId,String appSecret)throws Exception{
  JSONObject first=request(url(STAR_ID,"application/getCode","appId",appId,"secret",digest("MD5",appSecret)),null,Collections.emptyMap()).object();
  String code=starApplicationResult(first,"получение кода (getCode)","code");
  JSONObject second=request(url(STAR_ID,"application/getToken","appId",appId,"secret",digest("MD5",appSecret+code)),null,Collections.emptyMap()).object();
  return starApplicationResult(second,"получение токена (getToken)","token");
 }
 static final class StarChallenge {
  final String type,value,url;StarChallenge(String type,String value,String url){this.type=type;this.value=value;this.url=url;}
 }
 /** Published StarLine ID UserLogin contract: token header, not a URL parameter. */
 static Request starLoginRequest(String appToken,String username,String password,String sms,String sid,String captcha)throws Exception{
  FormBody.Builder data=new FormBody.Builder().add("login",username).add("pass",digest("SHA-1",password));
  if(sms!=null&&!sms.isEmpty())data.add("smsCode",sms);
  if(sid!=null&&captcha!=null&&!captcha.isEmpty())data.add("captchaSid",sid).add("captchaCode",captcha);
  return new Request.Builder().url(url(STAR_ID,"user/login")).header("Accept","application/json").header("token",appToken).post(data.build()).build();
 }
 StarChallenge starLogin(String appToken,String username,String password,String sms,String sid,String captcha)throws Exception{
  return starLoginResponse(request(starLoginRequest(appToken,username,password,sms,sid,captcha)).object());
 }
 static StarChallenge starLoginResponse(JSONObject reply)throws Exception{
  JSONObject desc=starDesc(reply);
  if("1".equals(String.valueOf(reply.opt("state")))&&desc.opt("user_token") instanceof String&&!desc.optString("user_token").isEmpty())return new StarChallenge("complete",secret(desc,"user_token"),"");
  if(desc.opt("captchaSid") instanceof String){
   String link=secret(desc,"captchaImg");HttpUrl captchaUrl=HttpUrl.parse(link);
   if(captchaUrl==null||!"id.starline.ru".equals(captchaUrl.host())||!captchaUrl.encodedPath().startsWith("/apiV3/captcha/")||!captchaUrl.username().isEmpty()||!captchaUrl.password().isEmpty()||captchaUrl.fragment()!=null)throw new Failure("Неподдерживаемая CAPTCHA",true,false);
   return new StarChallenge("captcha",secret(desc,"captchaSid"),captchaUrl.newBuilder().scheme("https").port(443).build().toString());
  }
  if("Need confirmation".equals(desc.opt("message"))||desc.has("phone"))return new StarChallenge("mfa","","");
  throw new Failure("StarLine отклонил авторизацию",true,false);
 }
 /** Fetch only the validated identity-host CAPTCHA; do not send tokens or open another app. */
 android.graphics.Bitmap starCaptcha(String link)throws Exception{
  HttpUrl target=HttpUrl.parse(link);
  if(target==null||!target.isHttps()||!"id.starline.ru".equals(target.host())||target.port()!=443||!target.encodedPath().startsWith("/apiV3/captcha/")||!target.username().isEmpty()||!target.password().isEmpty()||target.fragment()!=null)throw new Failure("Неподдерживаемая CAPTCHA",true,false);
  if(closed)throw new Failure("Подключение закрыто",false,false);
  if(cooldown(provider)>0)throw new Failure("Ограничение частоты запросов",false,true);
  Call call=transport.newCall(new Request.Builder().url(target).header("Accept","image/*").build());active=call;
  if(closed){call.cancel();throw new Failure("Подключение закрыто",false,false);}
  try(Response response=call.execute()){
   if(response.code()==429){limit(retryAfter(response.header("Retry-After")));throw new Failure("Сервис ограничил запросы",false,true);}
   if(!response.isSuccessful()||response.body()==null)throw new Failure("Не удалось загрузить CAPTCHA",false,false);
   byte[] image=response.peekBody(262145).bytes();
   if(image.length>262144)throw new Failure("Слишком большая CAPTCHA",false,false);
   android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inJustDecodeBounds=true;
   android.graphics.BitmapFactory.decodeByteArray(image,0,image.length,options);
   if(options.outWidth<1||options.outHeight<1||options.outWidth>1024||options.outHeight>1024)throw new Failure("Некорректная CAPTCHA",false,false);
   android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeByteArray(image,0,image.length);
   if(bitmap==null)throw new Failure("Некорректная CAPTCHA",false,false);
   return bitmap;
  }catch(Failure e){throw e;}catch(IOException e){throw new Failure("Не удалось загрузить CAPTCHA",false,false);}
  finally{if(active==call)active=null;}
 }
 JSONObject starExchange(String slid)throws Exception{
  HttpUrl endpoint=url(STAR_API,"v2/auth.slid");Reply reply=request(endpoint,json(DirectCloudModel.obj("slid_token",slid)),Collections.emptyMap());JSONObject data=checkedStar(reply);
  Cookie token=null;for(Cookie cookie:Cookie.parseAll(endpoint,reply.headers))if("slnet".equals(cookie.name()))token=cookie;
  if(token==null||token.value().isEmpty())throw new Failure("StarLine не вернул сессию",true,false);
  long expiry=token.persistent()?token.expiresAt():System.currentTimeMillis()+4*3600000L;
  return DirectCloudModel.obj("provider",provider,"slid",slid,"slnet",token.value(),"account",numericId(data.opt("user_id")),"expires",expiry);
 }
 void renewStar()throws Exception{
  if(credentials.optLong("expires",0)>System.currentTimeMillis()+120000)return;
  JSONObject newer=starExchange(secret(credentials,"slid"));
  if(!secret(credentials,"account").equals(secret(newer,"account")))throw new Failure("Учётная запись изменилась",true,false);
  credentials=newer;
 }
 JSONObject star(String path,JSONObject body)throws Exception{
  renewStar();return checkedStar(request(url(STAR_API,path),body==null?null:json(body),Collections.singletonMap("Cookie","slnet="+secret(credentials,"slnet"))));
 }
 JSONObject zont(String path,JSONObject body)throws Exception{
  Map<String,String> headers=new HashMap<>();headers.put("X-ZONT-Client",secret(credentials,"client_email"));headers.put("X-ZONT-Token",secret(credentials,"token"));
  JSONObject o=request(url(ZONT_API,path),body==null?null:json(body),headers).object();
  if("load_data".equals(path)){if(o.optJSONArray("responses")==null)throw new Failure("Некорректная история ZONT",false,false);}
  else if(!Boolean.TRUE.equals(o.opt("ok"))){
   if("set_io_port".equals(path)&&Boolean.FALSE.equals(o.opt("ok")))throw new CommandRefused("ZONT отклонил команду");
   throw new Failure("ZONT отклонил запрос",false,false);
  }return o;
 }
 JSONObject zontToken(String user,String password,String contact)throws Exception{
  Map<String,String> headers=new HashMap<>();headers.put("X-ZONT-Client",contact);headers.put("Authorization",Credentials.basic(user,password,StandardCharsets.UTF_8));
  JSONObject o=request(url(ZONT_API,"get_authtoken"),json(DirectCloudModel.obj("client_name","RAK HA")),headers).object();
  if(Boolean.FALSE.equals(o.opt("ok")))throw new Failure("ZONT отклонил авторизацию",true,false);
  return DirectCloudModel.obj("provider",provider,"account",user,"client_email",contact,"token",secret(o,"token"));
 }
 /** Two-stage login using the published community client configuration, as in HA. */
 JSONObject pandoraLogin(String username,String password)throws Exception{
  return PandoraAuth.login((path,body,headers)->request(url(PANDORA_API,path),body,headers).object(),username,password);
 }
 // Alive is a session activation/token check: HTTP 200 need not have a JSON body.
 void pandoraAlive()throws Exception{
  if(closed||cooldown(provider)>0)throw new Failure("Подключение недоступно",false,cooldown(provider)>0);
  Request req=new Request.Builder().url(url(PANDORA_API,"api/iamalive")).post(form("access_token",secret(credentials,"token"))).build();
  Call call=transport.newCall(req);active=call;
  if(closed){call.cancel();throw new Failure("Подключение закрыто",false,false);}
  try(Response response=call.execute()){
   int code=response.code();
   if(code==429){limit(retryAfter(response.header("Retry-After")));throw new Failure("Сервис ограничил запросы",false,true);}
   if(code==401||code==403)throw new Failure("Требуется повторная авторизация",true,false);
   if(code!=200)throw new Failure("Pandora отклонила Alive",false,false);
  }finally{if(active==call)active=null;}
 }
 static boolean pandoraExplicitCommandError(JSONObject reply,String id,String action)throws Exception{
  if(reply==null)return false;
  JSONObject actions=reply.optJSONObject("action_result");
  boolean legacy=actions!=null&&actions.length()==1&&"rejected".equals(actions.opt(id))&&(!reply.has("status")||"error".equals(reply.opt("status")));
  boolean modern=!reply.has("action_result")&&"error".equals(reply.opt("status"))&&reply.opt("error_text") instanceof String&&!reply.optString("error_text").trim().isEmpty();
  if(!legacy&&!modern)return false;
  for(String key:new String[]{"id","dev_id","device_id"})if(reply.has(key)&&!id.equals(DirectCloudModel.id(reply.opt(key))))return false;
  if(reply.has("command")){
   Object code=reply.opt("command");if(!(code instanceof Integer||code instanceof Long)||((Number)code).longValue()!=DirectCloudModel.pandoraCommand(action))return false;
  }
  return true;
 }
 static boolean pandoraCommandAck(JSONObject reply,String id){
  if(!reply.isNull("error_text")&&!reply.optString("error_text","").isEmpty())return false;
  JSONObject actions=reply.optJSONObject("action_result");return actions!=null?"sent".equals(actions.opt(id)):"success".equals(reply.opt("status"));
 }
 JSONArray pandoraDevices()throws Exception{return request(url(PANDORA_API,"api/devices","access_token",secret(credentials,"token")),null,Collections.emptyMap()).array();}
 PandoraWakePolicy.Outcome wakePandora(String id)throws Exception{
  DirectCloudModel.Vehicle known=vehicles.get(id);
  if(closed||!DirectCloudModel.PANDORA.equals(provider)||known==null||!"Disconnected".equals(known.state.optString("connection_state")))return PandoraWakePolicy.Outcome.SKIPPED;
  JSONObject reply=request(url(PANDORA_API,"api/devices/wakeup","access_token",secret(credentials,"token")),form("id",numericId(id)),Collections.emptyMap()).object();
  return PandoraWakePolicy.classify(reply.opt("status"));
 }
 JSONObject pandoraUpdates()throws Exception{return request(url(PANDORA_API,"api/updates","ts","-1","access_token",secret(credentials,"token")),null,Collections.emptyMap()).object();}
 JSONObject withStarlineControlCatalog(JSONObject raw)throws Exception{
  if(cooldown(provider)>0)return raw;
  String id=DirectCloudModel.id(raw.opt("device_id"));
  if(id.isEmpty()||!DirectCloudModel.contains(raw.optJSONArray("functions"),"state"))return raw;
  long now=SystemClock.elapsedRealtime();Long until=starlineControlCatalogUntil.get(id);
  if(until==null||now>=until){
   try{
    JSONObject response=star("device/"+id+"/ctrls_library",null);Object controls=response.opt("controls");
    if(controls instanceof JSONObject||controls instanceof JSONArray){starlineControlCatalog.put(id,controls);starlineControlCatalogUntil.put(id,now+STARLINE_CONTROL_TTL_MS);}
    else{starlineControlCatalog.remove(id);starlineControlCatalogUntil.put(id,now+STARLINE_CONTROL_RETRY_MS);}
   }catch(Failure e){
    if(e.auth)throw e;
    if(e.limited)return raw; // user_info already succeeded; Retry-After still governs all subsequent calls.
    starlineControlCatalog.remove(id);starlineControlCatalogUntil.put(id,now+STARLINE_CONTROL_RETRY_MS);
   }catch(Exception e){
    starlineControlCatalog.remove(id);starlineControlCatalogUntil.put(id,now+STARLINE_CONTROL_RETRY_MS);
   }
  }
  Object controls=starlineControlCatalog.get(id);
  if(controls==null)return raw;
  return new JSONObject(raw.toString()).put("controls",controls);
 }
 void updateStarlineObd(Map<String,DirectCloudModel.Vehicle> result,List<String> candidates,String focused)throws Exception{
  long elapsed=SystemClock.elapsedRealtime();
  DirectCloudModel.Vehicle focus=result.get(focused);
  boolean priority=focus!=null&&Boolean.TRUE.equals(focus.state.opt("remote_start"))&&"Connected".equals(focus.state.optString("connection_state"))
   &&DirectCloudModel.starlineFresh(focus.activity,System.currentTimeMillis())&&(candidates.isEmpty()||candidates.size()==1&&candidates.contains(focused)||!lastStarlineDetailWasPriority);
  if((priority||!candidates.isEmpty())&&takeStarlineDetail(elapsed)){
   String id=priority?focus.id:candidates.get(Math.floorMod(starlineObdIndex++,candidates.size()));lastStarlineDetailWasPriority=priority;
   try{JSONObject response=star("v3/device/"+numericId(id)+"/data",null);long now=System.currentTimeMillis();
    JSONObject sample=DirectCloudModel.starlineObd(response,id,now);
    DirectCloudModel.Vehicle known=result.get(id),detail=DirectCloudModel.starlineDetail(known,response,now);
    if(detail!=null){rememberStarline(detail,now,elapsed);result.put(id,detail);}
    if(candidates.contains(id))DirectCloudModel.cacheStarlineObd(starlineObdCache,id,sample);
   }catch(Failure e){if(e.auth)throw e;}
   catch(Exception ignored){}
  }
  starlineObdCache.keySet().retainAll(candidates);
  for(DirectCloudModel.Vehicle v:result.values()){
   if(!candidates.contains(v.id)){DirectCloudModel.clearStarlineObd(v);v.state.put("starline_obd_unavailable",true);continue;}
   v.state.remove("starline_obd_unavailable");
   DirectCloudModel.attachStarlineObd(v,starlineObdCache.get(v.id));
  }
 }
 void rememberStarline(DirectCloudModel.Vehicle detail,long now,long elapsed){
  Object active=detail.state.opt("remote_start");
  if(!(active instanceof Boolean)||!DirectCloudModel.starlineFresh(detail.activity,now))return;
  AutostartState.Counter counter=starlineCounters.computeIfAbsent(detail.id,key->new AutostartState.Counter());
  long stateAt=DirectCloudModel.starlineProofAt(detail,"remote_start");
  long timerAt=DirectCloudModel.starlineProofAt(detail,"starline_timer_raw");
  if(Boolean.FALSE.equals(active))counter.record(-1,false,stateAt,now,elapsed);
  else if(detail.state.optInt("starline_timer_raw",-1)<=0&&timerAt>0)starlineCounters.remove(detail.id);
  else if(timerAt>=stateAt)counter.record(detail.state.optInt("starline_timer_raw",-1),true,timerAt,now,elapsed);
 }
 void attachStarlineTimer(DirectCloudModel.Vehicle v,long now,long elapsed)throws JSONException{
  v.state.remove("starline_timer_observed");v.state.remove("starline_timer_deadline_elapsed");
  AutostartState.Counter timer=starlineCounters.get(v.id);
  if(!Boolean.TRUE.equals(v.state.opt("remote_start"))){
   if(timer!=null&&Boolean.FALSE.equals(v.state.opt("remote_start"))&&DirectCloudModel.starlineFresh(v.activity,now))
    timer.record(-1,false,DirectCloudModel.measuredAt(v,DirectCloudModel.STARLINE,"remote_start",0),now,elapsed);
   return;
  }
  if(timer!=null&&timer.seconds(elapsed)>0){
   v.state.put("starline_timer_observed",timer.observed());v.state.put("starline_timer_deadline_elapsed",timer.deadline());
  }
 }
 DirectCloudModel.Vehicle readStarlineSelected(String id)throws Exception{
  DirectCloudModel.Vehicle before=vehicles.get(id);
  if(!DirectCloudModel.STARLINE.equals(provider)||before==null)throw new Failure("Не подтверждён автомобиль StarLine",false,false);
  if(lastStarlineDetailWasPriority&&starlineObdEligible.stream().anyMatch(device->!id.equals(device)))return null;
  if(!takeStarlineDetail(SystemClock.elapsedRealtime()))return null; // No request dispatched; caller may use its normal v2 read.
  lastStarlineDetailWasPriority=true;
  JSONObject response=star("v3/device/"+numericId(id)+"/data",null);
  long now=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
  DirectCloudModel.Vehicle detail=DirectCloudModel.starlineDetail(before,response,now);
  if(detail==null)throw new Failure("Нет более свежих данных StarLine",false,false);
  if(starlineObdEligible.contains(id)){
   JSONObject sample=DirectCloudModel.starlineObd(response,id,now);
   DirectCloudModel.cacheStarlineObd(starlineObdCache,id,sample);
   DirectCloudModel.attachStarlineObd(detail,starlineObdCache.get(id));
  }
  rememberStarline(detail,now,elapsed);attachStarlineTimer(detail,now,elapsed);
  vehicles.put(id,detail);return detail;
 }
 void updateZontVoltage(Map<String,DirectCloudModel.Vehicle> result,String focused,boolean gpsPoll)throws Exception{
  long elapsed=SystemClock.elapsedRealtime(),now=System.currentTimeMillis();
  if(!result.isEmpty()&&elapsed>=nextZontVoltage){
   nextZontVoltage=elapsed+300000;JSONArray requests=new JSONArray();
   for(String id:result.keySet())requests.put(DirectCloudModel.obj("device_id",Long.parseLong(id),"data_types",new JSONArray().put("ztc_state"),"mintime",now/1000-660,"maxtime",now/1000));
   int gpsSlot=zontGps.append(requests,now,gpsPoll&&!closed);
   try{
    JSONArray rows=zont("load_data",DirectCloudModel.obj("requests",requests)).getJSONArray("responses");
    if(!closed)zontGps.accept(focused,rows,gpsSlot,requests.length(),System.currentTimeMillis());
    for(int i=0;i<rows.length();i++){
     JSONObject row=rows.optJSONObject(i);if(row==null||(i==gpsSlot||row.has("gps"))&&!row.has("ztc_state"))continue;String id=DirectCloudModel.id(row.opt("device_id"));if(!result.containsKey(id))continue;
     JSONObject sample=DirectCloudModel.mergeZontVoltage(zontVoltageCache.get(id),row,now);if(sample!=null)zontVoltageCache.put(id,sample);
    }
   }catch(Failure e){if(e.auth)throw e;/* Preserve primary IO; cooldown remains active and stamps are not renewed. */}
   catch(Exception ignored){}
  }
  zontVoltageCache.keySet().retainAll(result.keySet());
  for(DirectCloudModel.Vehicle v:result.values()){
   if(!closed)zontGps.attach(v,System.currentTimeMillis());
   JSONObject sample=zontVoltageCache.get(v.id);if(sample==null)continue;long at=sample.optLong("at");
   if(at>0&&now>=at){v.state.put("provider_voltage_at",at);if(sample.has("value")){
    if(now-at<=660000)v.state.put("accum_voltage",sample.get("value"));
    else v.state.put("provider_voltage_expired",true); // age is not a provider withdrawal
   }}
  }
 }
 static boolean selectedRow(String focused,Object id){return focused==null||focused.isEmpty()||focused.equals(DirectCloudModel.id(id));}
 List<DirectCloudModel.Vehicle> read()throws Exception{return read("",false);}
 List<DirectCloudModel.Vehicle> read(String focused,boolean gpsPoll)throws Exception{
  if(!provider.equals(credentials.opt("provider")))throw new Failure("Подключение другого производителя",true,false);
  LinkedHashMap<String,DirectCloudModel.Vehicle> result=new LinkedHashMap<>();
  if(DirectCloudModel.STARLINE.equals(provider)){
   JSONObject data=star("v2/user/"+numericId(credentials.opt("account"))+"/user_info",null);
   JSONArray own=data.optJSONArray("devices"),shared=data.optJSONArray("shared_devices");
   if(own==null||shared==null)throw new Failure("Некорректный список StarLine",false,false);
   // A previous owner grant must not survive ownership/state-feature withdrawal and later reacquisition.
   DirectCloudModel.retainOwnedStarlineCatalog(own,starlineControlCatalog,starlineControlCatalogUntil);
   List<String> obdCandidates=new ArrayList<>();
   for(JSONArray group:new JSONArray[]{own,shared})for(int i=0;i<group.length();i++){
    JSONObject raw=group.optJSONObject(i);if(raw==null||!selectedRow(focused,raw.opt("device_id")))continue;JSONObject commandSource=group==own?withStarlineControlCatalog(raw):raw;DirectCloudModel.Vehicle v=DirectCloudModel.starline(commandSource,group==own);if(v!=null&&!result.containsKey(v.id)){result.put(v.id,DirectCloudModel.reconcileStarline(vehicles.get(v.id),v));if(DirectCloudModel.contains(raw.optJSONArray("functions"),"obd_params"))obdCandidates.add(v.id);}
   }
   starlineObdEligible.clear();starlineObdEligible.addAll(obdCandidates);
   updateStarlineObd(result,obdCandidates,focused);
   starlineCounters.keySet().retainAll(result.keySet());
   for(DirectCloudModel.Vehicle v:result.values())attachStarlineTimer(v,System.currentTimeMillis(),SystemClock.elapsedRealtime());
  }else if(DirectCloudModel.ZONT.equals(provider)){
   JSONArray modern=zont("widget/v3/devices",null).optJSONArray("devices"),legacy=zont("devices",DirectCloudModel.obj("load_io",true)).optJSONArray("devices");
   if(modern==null||legacy==null)throw new Failure("Некорректный список ZONT",false,false);
   Map<String,JSONObject> byId=new HashMap<>();for(int i=0;i<modern.length();i++){JSONObject raw=modern.optJSONObject(i);if(raw!=null)byId.put(DirectCloudModel.id(raw.opt("id")),raw);}
   for(int i=0;i<legacy.length();i++){JSONObject raw=legacy.optJSONObject(i);if(raw==null)continue;String id=DirectCloudModel.id(raw.has("id")?raw.opt("id"):raw.opt("device_id"));if(!selectedRow(focused,id))continue;DirectCloudModel.Vehicle v=DirectCloudModel.reconcileZont(vehicles.get(id),raw,byId.getOrDefault(id,new JSONObject()),System.currentTimeMillis());if(v!=null)result.put(v.id,v);}
   zontGps.select(focused,modern,legacy,!closed&&result.containsKey(focused));
   updateZontVoltage(result,focused,gpsPoll);
  }else{
   Map<String,Long> revisions=new HashMap<>();
   synchronized(this){for(Map.Entry<String,PandoraStreamState> entry:pandoraStates.entrySet())revisions.put(entry.getKey(),entry.getValue().linkRevision());}
   JSONArray devices=pandoraDevices();JSONObject updates=pandoraUpdates(),stats=DirectCloudModel.object(updates,"stats"),times=DirectCloudModel.object(updates,"time");
   for(int i=0;i<devices.length();i++){JSONObject raw=devices.optJSONObject(i);if(raw==null)continue;String id=DirectCloudModel.id(raw.opt("id"));if(!selectedRow(focused,id))continue;DirectCloudModel.Vehicle v=seedPandora(raw,stats.optJSONObject(id),times.optJSONObject(id),revisions.getOrDefault(id,0L));if(v!=null)result.put(v.id,v);}
  }
  synchronized(this){
   if(DirectCloudModel.PANDORA.equals(provider)){
    pandoraStates.keySet().retainAll(result.keySet());
    for(String id:result.keySet())result.put(id,pandoraStates.get(id).vehicle());
   }
   vehicles.keySet().retainAll(result.keySet());vehicles.putAll(result);return new ArrayList<>(result.values());
  }
 }
 synchronized DirectCloudModel.Vehicle seedPandora(JSONObject raw,JSONObject stats,JSONObject times)throws JSONException{
  PandoraStreamState state=pandoraStates.get(DirectCloudModel.id(raw.opt("id")));return seedPandora(raw,stats,times,state==null?0:state.linkRevision());
 }
 synchronized DirectCloudModel.Vehicle seedPandora(JSONObject raw,JSONObject stats,JSONObject times,long revision)throws JSONException{
  String id=DirectCloudModel.id(raw.opt("id"));
  if(id.isEmpty()||!"alarm".equals(raw.opt("type")))return null;
  PandoraStreamState state=pandoraStates.get(id);
  if(state==null){state=new PandoraStreamState(raw);pandoraStates.put(id,state);}
  else state.updateDevice(raw);
  state.seed(stats,times,revision);return state.vehicle();
 }
 synchronized void pandoraStreamLost(String selected){PandoraStreamState state=pandoraStates.get(selected);if(state!=null)state.streamLost();}
 synchronized DirectCloudModel.Vehicle pushPandora(String selected,String message)throws JSONException{
  PandoraStreamState state=pandoraStates.get(selected);if(closed||state==null)return null;
  if(!state.accept(message))return null;
  DirectCloudModel.Vehicle v=state.vehicle();if(v!=null)vehicles.put(selected,v);return v;
 }
 static JSONObject starAsyncPayload(JSONObject legacy)throws JSONException{
  String type=legacy.getString("type");return DirectCloudModel.obj("type",type,"value",legacy.getInt(type));
 }
 static String starAsyncId(JSONObject reply,String device,JSONObject payload,String expected)throws Failure{
  Object value=reply.opt("value");String id=reply.optString("cmd_id","");
  if(!device.equals(DirectCloudModel.id(reply.opt("device_id")))||!payload.optString("type").equals(reply.opt("type"))||!(value instanceof Number)||((Number)value).doubleValue()!=payload.optInt("value",-1)||!id.matches("[A-Za-z0-9]{32}")||(expected!=null&&!expected.equals(id)))throw new Failure("StarLine: другая команда или неизвестный результат",false,false);
  return id;
 }
 boolean starAsync(String device,JSONObject payload)throws Exception{
  String path="v2/device/"+numericId(device)+"/async";long deadline=SystemClock.elapsedRealtime()+15000;
  JSONObject reply=star(path,payload);String id=starAsyncId(reply,device,payload,null);
  // A pre-existing command may be returned instead of a new dispatch.
  long started=reply.optLong("time_start",0),serverNow=reply.optLong("now",0);
  if(started<=0||serverNow<=0||serverNow-started>2||started-serverNow>2)return false;
  for(int n=0;n<4;n++){
   int status=reply.optInt("status",-1);
   if(status==2)return true;
   if(status!=1||n==3||closed||SystemClock.elapsedRealtime()+2500>=deadline||cooldown(provider)>0)return false;
   Thread.sleep(2500);if(closed||SystemClock.elapsedRealtime()>=deadline)return false;
   reply=star(path+"/"+id,null);starAsyncId(reply,device,payload,id);
  }
  return false;
 }
 // A new StarLine credential proves an account, not its continued permission on this car.
 // Revalidate ownership and command catalogue only on session renewal, before the single send.
 DirectCloudModel.Vehicle renewedStarlineStart(String id,DirectCloudModel.Vehicle prior)throws Exception{
  JSONObject account=star("v2/user/"+numericId(credentials.opt("account"))+"/user_info",null);
  JSONArray owned=account.optJSONArray("devices");JSONObject row=null;
  for(int i=0;owned!=null&&i<owned.length();i++){
   JSONObject candidate=owned.optJSONObject(i);
   if(candidate!=null&&id.equals(DirectCloudModel.id(candidate.opt("device_id")))){
    if(row!=null)throw new Failure("Неоднозначный автомобиль StarLine",false,false);row=candidate;
   }
  }
  if(row==null||!DirectCloudModel.contains(row.optJSONArray("functions"),"state"))throw new Failure("Нет доступа к автомобилю StarLine",false,false);
  Object controls=star("device/"+id+"/ctrls_library",null).opt("controls");
  if(!(controls instanceof JSONObject||controls instanceof JSONArray))throw new Failure("Нет списка команд StarLine",false,false);
  DirectCloudModel.Vehicle current=DirectCloudModel.reconcileStarline(prior,DirectCloudModel.starline(new JSONObject(row.toString()).put("controls",controls),true));
  if(!id.equals(current.id)||DirectCloudModel.manualEngineAction(current,provider,System.currentTimeMillis(),SystemClock.elapsedRealtime())!=AutostartState.START)
   throw new Failure("Команда StarLine недоступна",false,false);
  return current;
 }
 /** The selected device must have been observed in this session. Acknowledgement isn't execution. */
 boolean send(String id,String action)throws Exception{return send(id,action,null);}
 boolean send(String id,String action,java.util.function.LongConsumer pandoraStartDispatch)throws Exception{
  DirectCloudModel.Vehicle v=vehicles.get(id);
  boolean explicitStart="autolaunch_on".equals(action);
  if(v==null||!v.commands.contains(action)||!explicitStart&&!"Connected".equals(v.state.opt("connection_state")))throw new Failure("Команда недоступна",false,false);
  numericId(id);
  if(!explicitStart&&!DirectCloudModel.commandFresh(v,provider,System.currentTimeMillis()))throw new Failure("Данные автомобиля устарели",false,false);
  if("autolaunch_on".equals(action)||"autolaunch_off".equals(action)){
   int expected="autolaunch_on".equals(action)?AutostartState.START:AutostartState.STOP;
   if(DirectCloudModel.manualEngineAction(v,provider,System.currentTimeMillis(),SystemClock.elapsedRealtime())!=expected)
    throw new Failure("Состояние автозапуска изменилось",false,false);
  }
  if("autolaunch_extend".equals(action)&&!DirectCloudModel.extendCommandAllowed(v,provider,System.currentTimeMillis(),SystemClock.elapsedRealtime()))throw new Failure("Нет подтверждённого времени для продления",false,false);
  if(DirectCloudModel.STARLINE.equals(provider)){
   JSONObject previousAuth=credentials;renewStar();
   if(explicitStart&&credentials!=previousAuth)v=renewedStarlineStart(id,v);
   if(!explicitStart&&!DirectCloudModel.starlineFresh(v.activity,System.currentTimeMillis()))throw new Failure("Данные StarLine устарели",false,false);
   if("autolaunch_extend".equals(action)&&!DirectCloudModel.extendCommandAllowed(v,provider,System.currentTimeMillis(),SystemClock.elapsedRealtime()))throw new Failure("Истекло время для продления",false,false);
   return starAsync(id,starAsyncPayload(DirectCloudModel.starlineCommand(v,action)));
  }
  if(DirectCloudModel.ZONT.equals(provider)){zont("set_io_port","autolaunch_extend".equals(action)?DirectCloudModel.zontExtension(v,System.currentTimeMillis()):action.startsWith("heater_")?DirectCloudModel.zontHeaterCommand(v,action):action.startsWith("siren_")||"autolaunch_combined".equals(action)?DirectCloudModel.zontExtraCommand(v,action):DirectCloudModel.zontCommand(id,action));return false; }
  HttpUrl route=url(PANDORA_API,"api/devices/command");
  RequestBody body=form("id",id,"command",String.valueOf(DirectCloudModel.pandoraCommand(action)),"access_token",secret(credentials,"token"));
  JSONObject reply=pandoraStartDispatch!=null&&explicitStart
      ?request(new Request.Builder().url(route).header("Accept","application/json").post(body).build(),()->pandoraStartDispatch.accept(SystemClock.elapsedRealtime())).object()
      :request(route,body,Collections.emptyMap()).object();
  if(PandoraNeutralNotice.explicitPostRefusal(reply,id,action))throw new PandoraNeutralNotice.Refusal();
  if(pandoraExplicitCommandError(reply,id,action))throw new CommandRefused("Pandora отклонила команду");
  return pandoraCommandAck(reply,id);
 }
 @Override public void close(){closed=true;zontGps.clear();Call call=active;if(call!=null)call.cancel();}
}
