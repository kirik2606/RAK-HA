package ru.rak.ha;
public final class WidgetWakeChecks {
 static void require(boolean x){if(!x)throw new AssertionError();}
 public static void main(String[] args){
  require(WidgetWakePolicy.capable(true,true,true,true,true));
  require(!WidgetWakePolicy.capable(false,true,true,true,true));
  require(!WidgetWakePolicy.capable(true,false,true,true,true));
  require(!WidgetWakePolicy.capable(true,true,false,true,true));
  require(!WidgetWakePolicy.capable(true,true,true,false,true));
  require(!WidgetWakePolicy.capable(true,true,true,true,false));
  require(WidgetWakePolicy.fresh(1000,31000)); require(WidgetWakePolicy.fresh(30999,31000));
  require(!WidgetWakePolicy.fresh(31000,31000)); require(!WidgetWakePolicy.fresh(1000,31001));
  WidgetWakePolicy.Automatic a=new WidgetWakePolicy.Automatic();
  require(a.claim("A",1000)); require(!a.claim("A",30999)); require(a.claim("B",30999));
  require(a.claim("A",31000)); require(!a.claim("B",31000)); require(!a.claim("",31000));
  System.out.println("Widget wake policy PASS");
 }
}
