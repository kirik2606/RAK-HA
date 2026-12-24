package ru.rak.ha;
/** Same-process recovery only: the ticket offers exactly a passive read interval and value. */
public class RecoveryChecks {
 public static void main(String[] args){
  var t=new HaObservationRecovery<String>();boolean[] binding={true};
  t.hold("A-result","A",()->binding[0],21000,1000);
  eq("A-result",t.available("A",true,9000));eq(12000L,t.readFor(2,9000));eq(0L,t.readFor(2,10000));
  eq(4000L,t.readFor(3,17000));eq(null,t.available("A",true,21000));eq(0L,t.readFor(4,21001));
  t.hold("other","A",()->true,30000,20000);eq(null,t.available("B",true,21000));eq(null,t.available("A",true,22000));
  t.hold("revoked","A",()->true,30000,20000);eq(null,t.available("A",false,21000));eq(null,t.available("A",true,22000));
  t.hold("same-id-repaired","A",()->binding[0],30000,20000);binding[0]=false;eq(null,t.available("A",true,21000));
  t.hold("expired","A",()->true,17000,20000);eq(null,t.available("A",true,23000));
  System.out.println("X01 passive binding, grant, time and generation checks passed");
 }
 static void eq(Object a,Object b){if(!java.util.Objects.equals(a,b))throw new AssertionError(a+" != "+b);}
}
