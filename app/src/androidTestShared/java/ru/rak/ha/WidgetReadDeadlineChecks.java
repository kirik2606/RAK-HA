package ru.rak.ha;
import java.net.SocketTimeoutException;

/** Synthetic monotonic clock and cancellation tests, no network/actuator. */
final class WidgetReadDeadlineChecks {
 static final class Fake implements WidgetReadDeadline.Scheduler{
  long now;Runnable alarm;int cancelled,timers;
  public Runnable schedule(Runnable r,long delay){alarm=r;return ()->timers++;}
  WidgetReadDeadline open(long window,Runnable cancel){return new WidgetReadDeadline(window,()->now,cancel,this);}
  void expire(long t){now=t;alarm.run();}
 }
 static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);System.out.println("PASS: "+message);}
 static boolean timesOut(WidgetReadDeadline b)throws Exception{try{b.accept();return false;}catch(SocketTimeoutException expected){return true;}}
 static void run()throws Exception{
  Fake good=new Fake();try(WidgetReadDeadline b=good.open(5000,()->good.cancelled++)){good.now=4999;b.accept();good.expire(5000);check(good.cancelled==0,"completed read keeps data and is not cancelled by retired timer");}
  Fake late=new Fake();try(WidgetReadDeadline b=late.open(5000,()->late.cancelled++)){late.expire(5000);late.now=5800;check(timesOut(b)&&late.cancelled==1,"late scope cancelled once; result cannot publish after five seconds");}
  Fake delayedWatchdog=new Fake();try(WidgetReadDeadline b=delayedWatchdog.open(5000,()->delayedWatchdog.cancelled++)){delayedWatchdog.now=5800;check(timesOut(b)&&delayedWatchdog.cancelled==1,"even delayed scheduler cannot admit a late read");}
  Fake route=new Fake();VehicleReadScope scope=new VehicleReadScope();VehicleReadScope.Read a=scope.begin("A");try(WidgetReadDeadline b=route.open(5000,()->scope.cancel("A"))){a.attach(()->route.cancelled++);route.expire(5000);VehicleReadScope.Read next=scope.begin("B");check(route.cancelled==1&&!a.current()&&next.current()&&timesOut(b),"deadline cancels selected old route; another vehicle's route unaffected");a.end();check(next.current(),"old completion cannot release new owner");next.end();}
  Fake failure=new Fake();try(WidgetReadDeadline b=failure.open(5000,()->failure.cancelled++)){java.io.IOException denied=new java.io.IOException("synthetic refusal");failure.now=10;check(b.failure(denied)==denied&&failure.cancelled==0,"ordinary failure retained; no fabricated timeout");failure.expire(5000);check(b.failure(denied) instanceof SocketTimeoutException,"cancellation returned from blocked route classified as timeout");}
  Fake pinned=new Fake();try(WidgetReadDeadline b=pinned.open(90000,()->pinned.cancelled++)){pinned.now=6000;b.accept();check(pinned.cancelled==0,"other-profile widget keeps its existing remaining ticket budget, not five seconds");}
 }
 public static void main(String[] args)throws Exception{run();}
}
