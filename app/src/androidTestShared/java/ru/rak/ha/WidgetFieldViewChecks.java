package ru.rak.ha;
import org.json.*;
/** End-to-end transfer is also covered by the pinned/active widget instrumentation. */
final class WidgetFieldViewChecks {
 static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
 static void run() throws Exception{
  WidgetFieldView s=new WidgetFieldView("A","");s.record("battery_voltage","14.1",100,110);s.record("rpm","700",99,112);
  s.record("battery_voltage","12.0",98,113);
  check("14.1".equals(s.value("battery_voltage"))&&s.at("battery_voltage")==100,"older packet overwrote voltage");
  s.record("rpm","700",0,250);check(s.at("rpm")==99,"undated replay freshened RPM");
  s.record("rpm","unknown",120,251);check("unknown".equals(s.value("rpm")),"explicit invalid not recorded");
  s.record("speed","44",0,260);s.record("speed","44",0,300);check(s.at("speed")==260,"duplicate undated reading refreshed speed");
  org.json.JSONObject older=new org.json.JSONObject().put("last_updated","2026-01-01T10:00:00Z");
  org.json.JSONObject newer=new org.json.JSONObject().put("last_updated","2026-01-01T10:00:01Z");
  check(DisplayFieldOrder.older(older,newer)&&!DisplayFieldOrder.older(newer,older),"dashboard older replay after reconnect");
  newer.put("state","unknown").put("invalidated",true);
  check(DisplayFieldOrder.older(older,newer),"dashboard old cached state cannot resurrect newer explicit invalidation");
  String saved=s.encode();check(new WidgetFieldView("B",saved).value("rpm")==null,"different vehicle/account context reused");
  WidgetFieldView next=new WidgetFieldView("A",saved);check(next.at("battery_voltage")==100&&"14.1".equals(next.value("battery_voltage")),"partial session lost independent field");
 }
 public static void main(String[] args)throws Exception{run();System.out.println("Widget display-only field checks passed");}
}
