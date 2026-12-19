package ru.rak.ha;

/** A diagnostic sample only. The StarLine OpenAPI does not specify the timer's unit. */
final class StarLineTimerSnapshot {
 static final long MAX_SAMPLE_AGE_MS=120000L;
 private static final long MAX_FUTURE_MS=30000L;
 enum Quality { OBSERVED, EXPIRED, MISSING }
 final Long timer,stamp;
 final Boolean active;
 private StarLineTimerSnapshot(Long timer,Boolean active,Long stamp){this.timer=timer;this.active=active;this.stamp=stamp;}
 private static Long integer(Object raw){
  return raw instanceof Integer||raw instanceof Long?((Number)raw).longValue():null;
 }
 static StarLineTimerSnapshot of(Object timer,Object active,Object stamp){
  Long value=integer(timer), ts=integer(stamp);
  return new StarLineTimerSnapshot(value!=null&&value>=0?value:null,active instanceof Boolean?(Boolean)active:null,
    ts!=null&&ts>0&&ts<4102444800L?ts:null);
 }
 static boolean sameBinding(String profile,String device,String currentProfile,String currentDevice){
  return profile!=null&&device!=null&&!device.isEmpty()&&profile.equals(currentProfile)&&device.equals(currentDevice);
 }
 Quality quality(long now){
  if(timer==null||active==null||stamp==null||stamp*1000L-now>MAX_FUTURE_MS)return Quality.MISSING;
  return now-stamp*1000L>MAX_SAMPLE_AGE_MS?Quality.EXPIRED:Quality.OBSERVED;
 }
 private static String value(Object field){return field==null?"нет данных":field.toString();}
 String export(long now){
  String status;
  switch(quality(now)){
   case OBSERVED:status="получено";break;
   case EXPIRED:status="устарело";break;
   default:status="нет данных или неполный снимок";
  }
  return "StarLine · исходные поля\nr_start_timer: "+value(timer)+"\nr_start: "+value(active)
   +"\nstate.ts: "+value(stamp)+"\nСтатус: "+status;
 }
}
