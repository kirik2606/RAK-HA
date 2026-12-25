package ru.rak.ha;
import java.time.LocalDate;
import java.math.BigDecimal;
public final class ServiceChecks {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  BigDecimal target=new BigDecimal("60000"),km=new BigDecimal("60001");
  LocalDate today=LocalDate.of(2026,12,8),past=today.minusDays(1),future=today.plusDays(1);
  check(ServicePolicy.reason(target,future,km,today,false,0,1)==1);
  check(ServicePolicy.reason(target,past,null,today,false,0,1)==2);
  check(ServicePolicy.reason(target,past,km,today,false,0,1)==3);
  check(ServicePolicy.reason(target,past,km,today,true,0,1)==0);
  check(ServicePolicy.reason(target,past,km,today,false,ServicePolicy.SNOOZE_MS,1)==0);
  check(ServicePolicy.reason(target,past,km,today,false,ServicePolicy.SNOOZE_MS,ServicePolicy.SNOOZE_MS)==3);
  check(ServicePolicy.kilometers("1","mi").compareTo(new BigDecimal("1.609344"))==0);
  check(ServicePolicy.kilometers("1000","m").compareTo(BigDecimal.ONE)==0);
  check(ServicePolicy.kilometers("unknown","km")==null&&ServicePolicy.kilometers("42","")==null&&ServicePolicy.kilometers("-1","km")==null);
  check(ServicePolicy.reason(target,future,null,today,false,0,1,1)==1);
  check(ServicePolicy.reason(target,future,null,today,false,ServicePolicy.SNOOZE_MS,1,1)==0);
  check(ServicePolicy.reason(target,future,null,today,false,ServicePolicy.SNOOZE_MS,ServicePolicy.SNOOZE_MS,1)==1);
  check(ServicePolicy.reason(target,past,null,today,true,0,1,3)==0);
  check(ServicePolicy.sameTarget(new BigDecimal("12000"),new BigDecimal("12000.00")));
  check(ServicePolicy.sameTarget(null,null)&&!ServicePolicy.sameTarget(null,km)&&!ServicePolicy.sameTarget(km,null)&&!ServicePolicy.sameTarget(target,km));
  check(!ServicePolicy.validTarget(target,km)&&ServicePolicy.validTarget(target,target)&&ServicePolicy.validTarget(target,null));
  check(!ServicePolicy.validDate(past,today)&&ServicePolicy.validDate(today,today)&&ServicePolicy.validDate(future,today));
  check(ServicePolicy.kilometers("12,5","kilometers").compareTo(new BigDecimal("12.5"))==0);
  check(ServicePolicy.odometer("125000","",true).compareTo(new BigDecimal("125000"))==0);
  check(ServicePolicy.odometer("125000","",false)==null);
  check(ServicePolicy.odometer("10","mi",true).compareTo(new BigDecimal("16.093440"))==0);
  System.out.println("Service checks passed");
 }
}
