package ru.rak.ha;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Local admission and observation only; the gateway owns the provider budget. */
final class HaVehicleRefresh {
 static final long WAIT_MS=12_000;
 enum Status {
  ACCEPTED,REUSED,DEFERRED,UNAVAILABLE;
  boolean observes(){return this==ACCEPTED||this==REUSED;}
  Outcome missing(){return this==ACCEPTED?Outcome.ACCEPTED_NO_DATA:this==REUSED?Outcome.REUSED_NO_DATA:
          this==DEFERRED?Outcome.DEFERRED:Outcome.UNAVAILABLE;}
 }
 enum Outcome {
  OBSERVED,ACCEPTED_NO_DATA,REUSED_NO_DATA,DEFERRED,UNAVAILABLE,NO_READ,LEGACY;
  boolean inline(){return this==ACCEPTED_NO_DATA||this==REUSED_NO_DATA;}
  String message(){
   if(inline())return "Новых данных нет";
   switch(this){
    case DEFERRED:return null; // Gateway/Car admission, not evidence that the provider refused a request.
    case UNAVAILABLE:return "Запрос новых данных недоступен · показаны последние данные";
    case NO_READ:return "Нет разрешения на чтение автомобиля";
    default:return null;
   }
  }
 }
 // UI-owned. A gesture token is local, scoped, and never sent to HA.
 static final class ManualFeedback {
  static final long SHOW_MS=4_000;
  private long sequence,waiting,visible,visibleUntil;
  private String scope="";
  private Status admitted;
  private Outcome hint;
  long begin(String key){
   clear();scope=key==null?"":key;
   if(scope.isEmpty())return 0;
   return waiting=++sequence;
  }
  boolean waiting(long ticket,String key){return ticket>0&&ticket==waiting&&scope.equals(key);}
  long ticket(String key){return waiting(waiting,key)?waiting:0;}
  void admitted(long ticket,String key,Status status){if(waiting(ticket,key)&&status.observes())admitted=status;}
  Outcome timeout(long ticket,String key){return waiting(ticket,key)&&admitted!=null?admitted.missing():null;}
  boolean show(long ticket,String key,Outcome outcome,long elapsed){
   if(!waiting(ticket,key)||!outcome.inline())return false;
   visible=ticket;visibleUntil=elapsed+SHOW_MS;hint=outcome;return true;
  }
  void end(){waiting=0;admitted=null;}
  void hide(){visible=visibleUntil=0;hint=null;}
  void clear(){end();hide();scope="";}
  boolean observed(long ticket,String key){
   if(ticket==0||ticket!=visible||!scope.equals(key))return false;
   hide();return true;
  }
  String label(String key,long elapsed){return visible>0&&scope.equals(key)&&elapsed<visibleUntil?hint.message():"";}
 }
 static Status status(String raw){
  if(raw==null)return null;
  switch(raw){case "accepted":return Status.ACCEPTED;case "reused":return Status.REUSED;
   case "deferred":return Status.DEFERRED;case "unavailable":return Status.UNAVAILABLE;default:return null;}
 }
 /** One opening spans authentication, transport/route renewal and Activity recreation. */
 static final class Foreground {
  private boolean open;
  private long epoch;
  private final Set<String> attempted=new HashSet<>();
  synchronized void open(){if(!open){open=true;epoch++;attempted.clear();}}
  synchronized void close(){open=false;}
  synchronized long ticket(){return open?epoch:0;}
  synchronized boolean current(long t){return open&&t!=0&&t==epoch;}
  synchronized boolean claimCold(long t,String scope,boolean supported,boolean bound){
   return supported&&bound&&current(t)&&scope!=null&&!scope.isEmpty()&&attempted.add(scope);
  }
 }
 /**
  * At most one extra read for a cold, native Tecel admission deferral.
  * Owned by the current authenticated dashboard, never by commands or a timer service.
  */
 static final class DeferredTecel {
  private long deferredAt=-1;
  private boolean finished;
  void deferred(long now){if(!finished&&deferredAt<0)deferredAt=now;}
  boolean retry(long now,boolean eligible,boolean fresh,boolean manual){
   if(finished||deferredAt<0)return false;
   long age=now-deferredAt;
   if(!eligible||fresh||manual||age<0||age>=30_000){finished=true;return false;}
   if(age<11_000)return false; // Gateway and Car both have a 10 s admission budget.
   finished=true;
   return true;
  }
 }
 static final class Sample {
  final long received,measured;
  Sample(long received,long measured){this.received=received;this.measured=measured;}
 }
 static final class Wait {
  private final Map<String,Sample> before;
  private final long requested,deadline;
  private int polls;
  long manual;
  Wait(Map<String,Sample> before,long requested,long mono,long manual){
   this.before=before;this.requested=requested;this.deadline=mono+WAIT_MS;this.manual=manual;
  }
  void joinManual(long ticket){if(ticket>0)manual=ticket;}
  boolean observe(Map<String,Sample> readings){
   for(Map.Entry<String,Sample> entry:readings.entrySet()){
    Sample sample=entry.getValue(),old=before.get(entry.getKey());
    if(sample.received<=0)continue;
    if(old==null){if(sample.received>=requested&&(sample.measured<=0||sample.measured>=requested))return true;}
    else if(sample.received>old.received&&(old.measured<=0||sample.measured>old.measured))return true;
   }
   return false;
  }
  boolean expired(long now){return now>=deadline;}
  boolean pollLimitReached(){return ++polls>=2;}
 }
}
