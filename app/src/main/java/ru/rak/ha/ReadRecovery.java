package ru.rak.ha;

/** Scheduling and feedback never allow a new request to bypass a route's existing cadence. */
final class ReadRecovery {
 enum ManualPhase { IDLE, REQUESTED, DEFERRED, LIMITED, READING }
 static final class Manual {
  ManualPhase phase=ManualPhase.IDLE;
  boolean request(){if(phase!=ManualPhase.IDLE)return false;phase=ManualPhase.REQUESTED;return true;}
  boolean defer(long delay,boolean limited){
   if(phase==ManualPhase.IDLE||phase==ManualPhase.READING||delay<0)return false;
   ManualPhase next=limited?ManualPhase.LIMITED:ManualPhase.DEFERRED;
   boolean changed=phase!=next;phase=next;return changed;
  }
  boolean begin(){if(phase==ManualPhase.IDLE||phase==ManualPhase.READING)return false;phase=ManualPhase.READING;return true;}
  boolean spinning(){return phase==ManualPhase.READING;}
  boolean complete(boolean success){if(phase==ManualPhase.IDLE)return false;cancel();return true;}
  void cancel(){phase=ManualPhase.IDLE;}
 }
 static long minimumWait(String provider,boolean started,long before,long now,long cooldown){
  long delay=!started?0:("starline".equals(provider)?60000L:10000L)-Math.max(0,now-before);
  return Math.max(Math.max(0,cooldown),delay);
 }
 /** Recover only the validated explicit direct-provider binding; never select by discovery order. */
 static String savedDevice(String persistedBinding,String selection){
  if(persistedBinding==null||!persistedBinding.matches("[1-9][0-9]{0,17}")||selection==null)return "";
  return selection.isEmpty()||persistedBinding.equals(selection)?persistedBinding:"";
 }
 static long coldDelay(String provider,boolean unavailable,boolean consumed){
  if(!unavailable||consumed)return 0;
  return "starline".equals(provider)?60000L:"zont".equals(provider)?10000L:0;
 }
 // Only known temporary upstream responses in a read-only flow.
 static boolean temporaryHttp(int status){return status==502||status==503||status==504;}
 enum OptionalOutcome { FAIL, OMIT, RENEW }
 static OptionalOutcome optional(boolean primaryAccepted,int http,boolean authenticatedUnavailable,boolean protectedFailure){
  if(!primaryAccepted||protectedFailure||http==401||http==403||http==429)return OptionalOutcome.FAIL;
  if(authenticatedUnavailable)return OptionalOutcome.OMIT;
  return http==0||temporaryHttp(http)?OptionalOutcome.RENEW:OptionalOutcome.FAIL;
 }
}
