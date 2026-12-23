package ru.rak.ha;
import java.util.*;
import org.json.*;

/** Production ZONT selected-device batch, clock and card projection. No transport/command. */
final class ZontGpsChecks {
 static void check(boolean ok){if(!ok)throw new AssertionError("ZONT GNSS projection");}
 static JSONArray rows(String s)throws JSONException{return new JSONArray(s);}
 static JSONObject reply(Object id,JSONArray gps)throws JSONException{return DirectCloudModel.obj("device_id",id,"ok",true,"gps",gps);}
 static DirectCloudModel.Vehicle vehicle(String id)throws JSONException{return DirectCloudModel.zont(DirectCloudModel.obj("id",id,"devtype","ZTC-Test","io",new JSONObject()),DirectCloudModel.obj("online",true));}
 static void run()throws Exception{
  ExternalFieldMergeChecks.run();MalformedFieldChecks.run();
  long now=1800000000000L,t=now/1000;
  JSONArray cars=rows("[{\"id\":17},{\"id\":22}]"),voltage=rows("[{\"device_id\":17},{\"device_id\":22}]");
  ZontGps geo=new ZontGps();
  geo.select("",cars,cars,true);check(geo.append(voltage,now,true)==-1);
  geo.select("17",cars,rows("[{\"id\":17},{\"id\":17}]"),true);check(geo.append(voltage,now,true)==-1);
  geo.select("17",cars,cars,true);check(geo.append(voltage,now,false)==-1);
  int slot=geo.append(voltage,now,true);
  check(slot==2&&voltage.length()==3&&voltage.getJSONObject(2).getLong("device_id")==17);
  check(voltage.getJSONObject(2).getJSONArray("data_types").getString(0).equals("gps"));
  // Two real successive polls of the same selected source: delta -60 means +60 seconds.
  JSONArray pointA=rows("[["+(t-65)+",122,-31,0,0]]");
  JSONArray pointB=rows("[["+(t-65)+",122,-31,0,0],[-60,123,-32,0,0]]");
  ZontGps moving=new ZontGps();moving.select("17",cars,cars,true);
  for(int n=0;n<8;n++){
   JSONArray observations=n==0||n==3?pointA:n<=2?pointB:n==4?rows("[["+t+",112,-42,0,0]]"):
      n==5?new JSONArray():n==6?rows("[["+(t-700)+",122,-31,0,0]]"):rows("[["+t+",182,91,0,0]]");
   moving.accept("17",rows("[{},{}]").put(reply(n==4?22:17,observations)),2,3,now);
   DirectCloudModel.Vehicle car=vehicle("17");moving.attach(car,now+n);
   check("on".equals(TecelModel.binary("connection",TecelModel.value(car.state,"connection_state"))));
   {
    check(car.state.getJSONObject("geo").getDouble("lat")==(n==0?-31:-32));
    check(car.state.getJSONObject("geo").getDouble("lon")==(n==0?122:123));
    check(DirectCloudModel.measuredAt(car,"zont","latitude",now+n)==1000*(t-(n==0?65:5)));
   } // out-of-range data is not a provider loss-of-fix flag
  }
  JSONArray samples=rows("[["+(t-40)+",122,-31,0,0],[-10,123,-32,0,0]]");
  JSONObject good=reply(17,samples);
  JSONArray answer=rows("[{},{}]").put(good);
  geo.accept("17",answer,slot,3,now);DirectCloudModel.Vehicle v=vehicle("17");geo.attach(v,now);
  check("-32.0".equals(TecelModel.sensorValue(v.state,"latitude","geo.lat")));check("123.0".equals(TecelModel.sensorValue(v.state,"longitude","geo.lon")));
  check(!v.state.has("speed")&&!v.state.has("engine_running")&&v.commands.isEmpty());
  for(String axis:new String[]{"latitude","longitude"})check(DirectCloudModel.measuredAt(v,"zont",axis,now)==(t-30)*1000);
  DirectCloudModel.Vehicle other=vehicle("22");geo.attach(other,now);check(!other.state.has("geo"));
  geo.accept("17",answer,slot,3,now+30000);v=vehicle("17");geo.attach(v,now+30000);check(v.state.getLong("provider_gps_at")==now-30000);
  geo.accept("17",rows("[{},{}]").put(reply(22,samples)),slot,3,now);geo.accept("17",answer,slot,3,now);v=vehicle("17");geo.attach(v,now);check(v.state.has("geo"));
  for(String row:new String[]{"["+t+",122,-31,0,1]","["+t+",122,-31,0,false]","["+t+",122,-91,0,0]",
    "["+t+",181,-31,0,0]","["+(t+1)+",122,-31,0,0]","["+(t-660)+",122,-31,0,0]","[-1,122,-31,0,0]","["+t+",1,2]","["+t+",true,-31,0,0]"})
   check(ZontGps.parse(reply(17,rows("["+row+"]")),now)==null);
  for(String suffix:new String[]{",[-1,1,2,0,1]",",["+(t-50)+",1,2,0,0]",",["+(t-30)+",1,2,0,0]"})
   check(ZontGps.parse(reply(17,rows(samples.toString().substring(0,samples.toString().length()-1)+suffix+"]")),now)==null);
  JSONObject newFix=reply(17,rows("[["+t+",124,-33,0,0]]"));answer.put(slot,newFix);
  geo.accept("17",answer,slot,3,now);v=vehicle("17");geo.attach(v,now);check(v.state.has("geo"));
  DirectCloudModel.Vehicle expired=vehicle("17");geo.attach(expired,now+660000);check(!expired.state.has("geo"));
  check(!ZontGps.fresh(now,now-1));
  geo.select("22",cars,cars,true);v=vehicle("17");geo.attach(v,now);check(!v.state.has("geo"));
  geo.select("22",cars,cars,false);check(geo.append(voltage,now,true)==-1);
  geo.select("17",cars,cars,true);geo.clear();geo.accept("17",answer,slot,3,now);v=vehicle("17");geo.attach(v,now);check(!v.state.has("geo"));
 }
 public static void main(String[] args)throws Exception{run();System.out.println("PASS: ZONT GNSS selection, source, UTC, replay, expiry, card, no commands.");}
}
