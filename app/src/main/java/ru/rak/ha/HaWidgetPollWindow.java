package ru.rak.ha;

import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** One read-only observation window starting at the actual command attempt. */
final class HaWidgetPollWindow {
 static final long WINDOW_MS=20000L,INTERVAL_MS=2000L,RESERVATION_MS=WINDOW_MS+15000L;
 interface Sleeper{void sleep(long delay)throws Exception;}
 interface Probe{boolean read()throws Exception;}
 static boolean pending(long deadline,long elapsed){
  // elapsedRealtime survives process restart, but not reboot; a reboot must not create
  // an unbounded pending marker, even if a persisted wall clock was adjusted.
  return deadline>0&&elapsed>=deadline-WINDOW_MS&&elapsed<deadline;
 }
 static boolean pendingReservation(long deadline,long elapsed){
  // A pre-send reservation is bounded by the existing 15-second confirmation grant
  // plus the 20-second observation window, and is removed immediately on settlement.
  return deadline>0&&elapsed>=deadline-RESERVATION_MS&&elapsed<deadline;
 }
 static boolean observe(long deadline,LongSupplier clock,BooleanSupplier valid,Sleeper sleeper,Probe probe)throws Exception{
  long next=clock.getAsLong();
  while(valid.getAsBoolean()){
   long now=clock.getAsLong();
   if(now>=deadline)return false;
   if(now<next){
    sleeper.sleep(Math.min(next-now,deadline-now));
    continue;
   }
   if(probe.read())return clock.getAsLong()<deadline&&valid.getAsBoolean();
   now=clock.getAsLong();
   if(now>=deadline||!valid.getAsBoolean())return false;
   next=Math.min(deadline,now+INTERVAL_MS);
  }
  return false;
 }
}
