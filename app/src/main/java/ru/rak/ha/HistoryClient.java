package ru.rak.ha;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import org.json.*;

/** Scoped Recorder observations via the v1 contract, never a native HA history query. */
final class HistoryClient {
 static final class TooLarge extends IOException {TooLarge(){super("Truncated HA history");}}
 static final class Result {
  final Map<String,List<HistoryLogic.Point>> points=new LinkedHashMap<>();
  boolean limited;
 }
 interface Callback {void completed(Result result,Exception error);}
 static final class Reader implements AutoCloseable {
  final RakApiVehicle.Access access;
  final LinkedHashMap<String,String> fields=new LinkedHashMap<>();
  private final VehicleReadScope scope=new VehicleReadScope();
  private final VehicleReadScope.Read channel;
  private volatile boolean closed;
  private volatile RakApiSession session;
  private int requests;
  private long started;
  Reader(CloudScreen c,List<String> ids){
   if(c.a.demo()||OnlineSettings.direct(c.p)||!c.attached||c.a.gate.locked||!c.a.resumed||!LegalScreen.accepted(c.p)
     ||!RakApiVehicle.available(c.rakCaps,"history_available"))throw new IllegalStateException();
   access=new RakApiVehicle.Access(c.a,c.selected);channel=scope.begin(access.vehicleProfile);
   for(String id:ids){
    JSONObject entity=c.entities.get(id);
    if(entity==null||!c.dashboardSensor(entity)&&!(c.history!=null&&c.history.journal&&c.history.journalIds.containsValue(id)&&c.belongs(entity)))throw new IllegalArgumentException();
    if(RakApiVehicle.presentationOnlyId(id))throw new IllegalArgumentException();
    fields.put(id,RakApiVehicle.field(id));
   }
  }
  void read(long from,long to,boolean first,Callback callback){
   new Thread(()->{
    Result result=null;Exception error=null;
    try{result=load(from,to,first);}catch(Exception e){error=e;drop();}
    if(!closed)callback.completed(result,error);
   },"rak-history").start();
  }
  private void check()throws IOException{if(closed||!access.current())throw new IOException("History cancelled");}
  private RakApiSession connection()throws Exception{
   check();
   if(session!=null&&(requests>=48||android.os.SystemClock.elapsedRealtime()-started>180000)){session.finish();session=null;}
   if(session==null){
    RakApiSession s=access.connect(channel);session=s;
    if(closed){s.close();throw new IOException("History cancelled");}
    started=android.os.SystemClock.elapsedRealtime();requests=0;
    JSONObject caps=s.capabilities();
    if(!RakApiVehicle.available(caps,"history_available"))throw new SecurityException("No history permission");
   }
   return session;
  }
  private Result load(long from,long to,boolean first)throws Exception{
   Result result=new Result();
   Instant start=Instant.ofEpochMilli(from),end=Instant.ofEpochMilli(to);
   // Internal chunk boundaries use a 1 ms overlap, because the server range is strictly open.
   Instant lower=first?start:start.minusMillis(1);
   for(Map.Entry<String,String> item:fields.entrySet()){
    check();String key=item.getValue();ArrayList<HistoryLogic.Point> list=new ArrayList<>();
    result.points.put(item.getKey(),list);Instant cursor=lower;boolean complete=false;
    for(int page=0;page<12;page++){
     check();JSONObject reply;
     try{RakApiSession s=connection();requests++;reply=s.history(key,cursor,end);}
     catch(RakApiTransport.Refused refusal){if(refusal.forbidden)throw refusal;result.limited=true;complete=true;break;}
     if(!key.equals(reply.opt("field"))||!"ha_state_changes".equals(reply.opt("sample_type"))
       ||!(reply.opt("truncated") instanceof Boolean)||!(reply.opt("range_limited_by_ownership") instanceof Boolean))
        throw new java.security.GeneralSecurityException("Invalid history projection");
     result.limited|=reply.getBoolean("range_limited_by_ownership");
     JSONArray points=reply.getJSONArray("points");
     if(points.length()>200)throw new java.security.GeneralSecurityException("Invalid history page");
     Instant last=null;
     for(int i=0;i<points.length();i++){
      JSONObject point=points.getJSONObject(i);
      Instant at=OffsetDateTime.parse(RakApiIdentity.string(point,"ha_observed_at")).toInstant();
      if(!at.isAfter(cursor)||!at.isBefore(end)||last!=null&&at.isBefore(last))
       throw new java.security.GeneralSecurityException("Invalid history timestamps");
      last=at;
      if(!at.isBefore(start))list.add(new HistoryLogic.Point(at.toEpochMilli(),RakApiVehicle.value(key,point),RakApiVehicle.unit(point),false,RakApiVehicle.textField(key)));
     }
     if(!reply.getBoolean("truncated")){complete=true;break;}
     Object next=reply.opt("next_start");
     if(!(next instanceof String)||last==null)throw new TooLarge();
     Instant nextCursor=OffsetDateTime.parse((String)next).toInstant();
     if(!nextCursor.equals(last)||!nextCursor.isAfter(cursor)||!nextCursor.isBefore(end))throw new TooLarge();
     cursor=nextCursor;
    }
    if(!complete)throw new TooLarge();
   }
   check();return result;
  }
  private void drop(){RakApiSession s=session;session=null;if(s!=null)s.close();}
  @Override public void close(){closed=true;scope.cancel(access.vehicleProfile);drop();}
 }
 static String errorText(Exception e){
  if(e instanceof TooLarge)return "Архив HA ограничен · полный диапазон недоступен";
  if(SecureStorage.needsAuth(e))return SecureStorage.error(e);
  if(e instanceof RakApiTransport.Refused)return "История недоступна или доступ отозван";
  if(e instanceof RakApiTransport.ConnectFailure)return "Не удалось подключиться к RAK HA";
  if(e instanceof java.security.GeneralSecurityException||e instanceof SecurityException)return "Не удалось проверить доступ к истории";
  if(e instanceof IOException)return "Ошибка связи при чтении истории";
  return "Некорректный ответ истории RAK HA";
 }
 static boolean retryable(Exception e){return e instanceof RakApiTransport.ConnectFailure&&((RakApiTransport.ConnectFailure)e).kind==RakApiTransport.Failure.NETWORK;}
 static boolean splittable(Exception e){return e instanceof TooLarge;}
}
