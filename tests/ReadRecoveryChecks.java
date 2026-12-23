package ru.rak.ha;
public final class ReadRecoveryChecks {
 static void require(boolean actual,String description){if(!actual)throw new AssertionError(description);}
 public static void main(String[] args){
  ReadRecovery.Manual r=new ReadRecovery.Manual();
  require(r.request()&&!r.request(),"one manual intent; no duplicate foreground read");
  require(r.defer(45000,false)&&!r.spinning(),"manual refresh queued without spinner through the regular StarLine cooldown");
  require(!r.defer(39000,false),"a queued poll reuses the visible wait state");
  require(r.begin()&&r.spinning()&&!r.begin(),"one transport start after the wait");
  require(r.complete(true)&&r.phase==ReadRecovery.ManualPhase.IDLE,"success settles the intent");
  require(!r.begin()&&!r.complete(false),"late callbacks from a previous intent cannot revive it");
  require(r.request()&&r.defer(3600000,true)&&!r.spinning(),"rate limited intent does not show an hour-long spinner");
  r.cancel();require(!r.begin()&&!r.complete(true),"profile change clears queued request");
  require(r.request()&&r.begin()&&r.complete(false)&&!r.spinning(),"network failure once an actual read starts");
  require(ReadRecovery.minimumWait("starline",true,10000,16000,0)==54000,"existing StarLine minimum is never skipped");
  require(ReadRecovery.minimumWait("zont",false,0,1000,120000)==120000,"Retry-After takes precedence even on first read");
  require("42".equals(ReadRecovery.savedDevice("42","")),"recover only the exact saved direct binding after upgrade");
  require("42".equals(ReadRecovery.savedDevice("42","42")),"same confirmed selection on resume");
  require(ReadRecovery.savedDevice("42","84").isEmpty()&&ReadRecovery.savedDevice("","42").isEmpty(),"never fall across profiles or choose another car");
  require(ReadRecovery.coldDelay("starline",true,false)==60000&&ReadRecovery.coldDelay("starline",true,true)==0,"one cold retry at the existing minimum");
  require(ReadRecovery.coldDelay("zont",true,false)==10000&&ReadRecovery.coldDelay("pandora",true,false)==0,"keep Pandora's independent bounded wake/read path");
  require(ReadRecovery.optional(true,503,false,false)==ReadRecovery.OptionalOutcome.RENEW,"optional 503 preserves primary but renews transport");
  for(int http:new int[]{502,504}){
   require(ReadRecovery.optional(true,http,false,false)==ReadRecovery.OptionalOutcome.RENEW,"temporary upstream HTTP "+http+" preserves primary and renews read transport");
   require(ReadRecovery.optional(false,http,false,false)==ReadRecovery.OptionalOutcome.FAIL,"HTTP "+http+" cannot fabricate a primary sample");
  }
  for(int http:new int[]{401,403,429,500,501,505})require(ReadRecovery.optional(true,http,false,false)==ReadRecovery.OptionalOutcome.FAIL,"do not widen protected status "+http);
  require(ReadRecovery.optional(true,0,true,false)==ReadRecovery.OptionalOutcome.OMIT,"optional unavailable envelope doesn't close valid HA state");
  require(ReadRecovery.optional(true,429,false,false)==ReadRecovery.OptionalOutcome.FAIL,"provider HTTP 429 never ignored");
  require(ReadRecovery.optional(true,403,false,true)==ReadRecovery.OptionalOutcome.FAIL,"denial never treated as a valid partial read");
  require(ReadRecovery.optional(false,503,false,false)==ReadRecovery.OptionalOutcome.FAIL,"no fabricated primary snapshot");
 }
}
