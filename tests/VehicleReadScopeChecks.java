package ru.rak.ha;
/** No network: cancellation before/after attachment and A -> B -> A isolation. */
public final class VehicleReadScopeChecks {
 static void check(boolean value){if(!value)throw new AssertionError();}
 public static void main(String[] args){
  VehicleReadScope s=new VehicleReadScope();int[] closed={0};
  VehicleReadScope.Read a=s.begin("A:1");check(a!=null&&s.begin("A:1")==null);
  check(a.attach(()->closed[0]++));s.cancel("B:2");check(a.current());
  s.cancel("A:1");check(closed[0]==1&&!a.current());
  VehicleReadScope.Read b=s.begin("B:2");a.end();check(b.current());
  s.cancel("B:2");check(!b.attach(()->closed[0]++));check(closed[0]==2);
  VehicleReadScope.Read again=s.begin("A:3");a.end();b.end();check(again.current());
  again.end();check(!s.running.get());System.out.println("VehicleReadScope: cancellation, late attachment and A-B-A passed");
 }
}
