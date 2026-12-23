package ru.rak.ha;

import java.net.SocketTimeoutException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/** A bounded read-only transaction, including route selection and authentication. */
final class WidgetReadDeadline implements AutoCloseable {
 private static final ScheduledExecutorService WATCHDOG=Executors.newScheduledThreadPool(2,r->{Thread t=new Thread(r,"rak-widget-read-deadline");t.setDaemon(true);return t;});
 interface Scheduler { Runnable schedule(Runnable expiration,long delay); }
 private final AtomicInteger state=new AtomicInteger(); // pending, accepted, expired, closed
 private final LongSupplier clock;
 private final long started,timeout;
 private final Runnable cancelRead,cancelTimer;
 WidgetReadDeadline(long timeout,LongSupplier clock,Runnable cancelRead){this(timeout,clock,cancelRead,(expiration,delay)->{ScheduledFuture<?> f=WATCHDOG.schedule(expiration,delay,TimeUnit.MILLISECONDS);return ()->f.cancel(false);});}
 WidgetReadDeadline(long timeout,LongSupplier clock,Runnable cancelRead,Scheduler schedule){
  if(timeout<=0)throw new IllegalArgumentException("Invalid read timeout");
  this.timeout=timeout;this.clock=clock;this.cancelRead=cancelRead;started=clock.getAsLong();cancelTimer=schedule.schedule(this::expire,timeout);
 }
 private boolean elapsed(){return clock.getAsLong()-started>=timeout;}
 private void expire(){if(state.compareAndSet(0,2))cancelRead.run();}
 // The read may return despite cancellation (e.g. a decoder completing). Never publish after deadline.
 void accept()throws SocketTimeoutException{
  if(elapsed())expire();
  if(!state.compareAndSet(0,1))throw timeout();
  if(elapsed()){if(state.compareAndSet(1,2))cancelRead.run();throw timeout();}
 }
 Exception failure(Exception cause){if(elapsed())expire();if(state.get()==2){SocketTimeoutException e=timeout();e.initCause(cause);return e;}return cause;}
 private static SocketTimeoutException timeout(){return new SocketTimeoutException("Widget read timed out");}
 @Override public void close(){state.compareAndSet(0,3);cancelTimer.run();}
}
