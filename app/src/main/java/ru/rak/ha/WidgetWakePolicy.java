package ru.rak.ha;
import java.util.HashMap;
import java.util.Map;
/** Only an actual widget refresh request may renew the selected provider lease. */
final class WidgetWakePolicy {
 static final long LIMIT_MS=30_000;
 static boolean capable(boolean data,boolean read,boolean refresh,boolean tecel,boolean renew){return data&&read&&refresh&&tecel&&renew;}
 static boolean fresh(long now,long until){return until>now&&until-now<=LIMIT_MS;}
 static final class Automatic {
  private final Map<String,Long> sent=new HashMap<>();
  synchronized void release(String scope,long claim){sent.remove(scope,claim);}
  synchronized boolean claim(String identity,long elapsed){
   if(identity==null||identity.isEmpty()||elapsed<0)return false;
   sent.entrySet().removeIf(e->elapsed<e.getValue()||elapsed-e.getValue()>=LIMIT_MS);
   if(sent.containsKey(identity))return false;
   sent.put(identity,elapsed);return true;
  }
 }
}
