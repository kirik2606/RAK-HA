package ru.rak.ha;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;

/** Pure reminder policy. No network, command, or telemetry storage. */
final class ServicePolicy {
 static final int LIMIT=5;
 static final long SNOOZE_MS=24L*60*60*1000;
 static BigDecimal kilometers(String state,String unit){
  try{BigDecimal n=new BigDecimal(state.trim().replace(',','.'));if(n.signum()<0||!Double.isFinite(n.doubleValue()))return null;String u=unit.trim().toLowerCase(Locale.ROOT);
   if("km".equals(u)||"км".equals(u)||"kilometer".equals(u)||"kilometers".equals(u)||"kilometre".equals(u)||"kilometres".equals(u))return n;
   if("mi".equals(u)||"mile".equals(u)||"miles".equals(u)||"миля".equals(u)||"мили".equals(u))return n.multiply(new BigDecimal("1.609344"));
   if("m".equals(u)||"м".equals(u))return n.movePointLeft(3);
  }catch(RuntimeException ignored){}return null;
 }
 static BigDecimal odometer(String state,String unit,boolean verifiedPrizrak){return kilometers(state,verifiedPrizrak&&(unit==null||unit.trim().isEmpty()||"null".equalsIgnoreCase(unit)||"none".equalsIgnoreCase(unit))?"km":unit);}
 static boolean sameTarget(BigDecimal a,BigDecimal b){return a==null?b==null:b!=null&&a.compareTo(b)==0;}
 static boolean validTarget(BigDecimal target,BigDecimal known){return target==null||known==null||target.compareTo(known)>=0;}
 static boolean validDate(LocalDate date,LocalDate today){return date==null||!date.isBefore(today);}
 static int reason(BigDecimal target,LocalDate date,BigDecimal odometer,LocalDate today,boolean completed,long snooze,long now){
  return reason(target,date,odometer,today,completed,snooze,now,0);
 }
 static int reason(BigDecimal target,LocalDate date,BigDecimal odometer,LocalDate today,boolean completed,long snooze,long now,int latched){
  if(completed||snooze>now)return 0;
  int result=latched&3;if(target!=null&&odometer!=null&&odometer.compareTo(target)>=0)result|=1;
  if(date!=null&&!today.isBefore(date))result|=2;return result;
 }
}
