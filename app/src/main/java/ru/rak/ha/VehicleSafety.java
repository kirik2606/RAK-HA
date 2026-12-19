package ru.rak.ha;

/** Known observations persist within the source session; receipt times are not physical freshness. */
final class VehicleSafety {
 static String guard(String value){return "SafeGuardOn".equals(value)?"on":"SafeGuardOff".equals(value)?"off":"unknown";}
 // An observed explicit engine state is distinct from ignition-on and from numerical RPM.
 static String tecelEngine(String value){return "EngineStarted".equals(value)?"on":"EngineOffNoKey".equals(value)||"EngineOff".equals(value)?"off":"unknown";}
 static String engineField(long rpmAt,long engineAt,String engineValue){
  return engineAt>0&&(engineAt>rpmAt||engineAt==rpmAt&&knownEngine(engineValue))?"engine_running":"rpm";
 }
 static long observedMillis(String stamp){try{return java.time.Instant.parse(stamp).toEpochMilli();}catch(RuntimeException invalid){return 0;}}
 static String engineField(String rpmAt,String engineAt,String engineValue){
  java.time.Instant engine;
  try{engine=java.time.Instant.parse(engineAt);}catch(RuntimeException missing){return "rpm";}
  try{
   int order=engine.compareTo(java.time.Instant.parse(rpmAt));
   return order>0||order==0&&knownEngine(engineValue)?"engine_running":"rpm";
  }catch(RuntimeException missing){return "engine_running";}
 }
 static String haEngineField(boolean remoteStart,String rpmAt,String engineAt,String engineValue){
  return remoteStart?"remote_start":engineField(rpmAt,engineAt,engineValue);
 }
 private static boolean knownEngine(String value){return "on".equals(value)||"off".equals(value);}
 static String engineState(String commandValue){int v=rpm(commandValue);return v<0?"unknown":v>0?"on":"off";}
 // Only for the existing command-state comparator. Never publish these as RPM.
 static String commandValue(String field,String value){return !"engine_running".equals(field)&&!"remote_start".equals(field)&&!"remote_start_session".equals(field)?value:"on".equals(value)?"1":"off".equals(value)?"0":"unknown";}
 static boolean critical(String key){return "guard".equals(key)||"rpm".equals(key)||"connection".equals(key);}
 static boolean fresh(long at,long now){return at>0&&now>=at;}
 static long wallTime(long at,long elapsed,long wall){return fresh(at,elapsed)&&wall>elapsed-at?wall-(elapsed-at):0;}
 static int rpm(String value){try{double v=Double.parseDouble(value);return Double.isNaN(v)||Double.isInfinite(v)||v<0?-1:v>0?1:0;}catch(Exception e){return -1;}}
 static void observe(java.util.Map<String,Long> times,String key,boolean included,long now){if(critical(key)&&included&&now>0)times.put(key,now);}
 static String field(String key){return "connection".equals(key)?"connection_state":key;}
}
