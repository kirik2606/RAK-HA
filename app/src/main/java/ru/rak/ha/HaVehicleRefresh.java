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
  String noObservation(){return this==REUSED?"Обновление уже выполняется · новых данных пока нет":"Запрос принят · новых данных пока нет";}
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
  boolean manual;
  Wait(Map<String,Sample> before,long requested,long mono,boolean manual){
   this.before=before;this.requested=requested;this.deadline=mono+WAIT_MS;this.manual=manual;
  }
  void joinManual(){manual=true;}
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
