package ru.rak.ha;

import java.util.concurrent.atomic.AtomicBoolean;

/** Owns one read-only operation; a retired callback must never release the next owner's slot. */
final class VehicleReadScope {
 final AtomicBoolean running=new AtomicBoolean();
 private Read active;
 synchronized Read begin(String profile){
  if(profile==null||active!=null)return null;
  active=new Read(profile);running.set(true);return active;
 }
 void cancel(String profile){
  Runnable close;
  synchronized(this){
   if(active==null||!active.profile.equals(profile))return;
   close=active.close;active.close=null;active=null;running.set(false);
  }
  if(close!=null)close.run();
 }
 final class Read {
  final String profile;private Runnable close;
  Read(String profile){this.profile=profile;}
  boolean current(){synchronized(VehicleReadScope.this){return active==this;}}
  boolean attach(Runnable callback){
   synchronized(VehicleReadScope.this){if(active==this){close=callback;return true;}}
   callback.run();return false;
  }
  void end(){synchronized(VehicleReadScope.this){if(active==this){close=null;active=null;running.set(false);}}}
 }
}
