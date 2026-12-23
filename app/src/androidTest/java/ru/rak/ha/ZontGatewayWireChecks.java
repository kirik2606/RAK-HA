package ru.rak.ha;
import org.json.*;
import java.time.Instant;
import java.util.function.BiFunction;

/** Consumes actual Car -> native HA -> Gateway fixture bytes and the map decoder used by the app. */
final class ZontGatewayWireChecks {
 static void check(boolean ok){if(!ok)throw new AssertionError("ZONT gateway map projection");}
 static void run(String raw,BiFunction<String,String,double[]> map)throws Exception{
  JSONObject f=new JSONObject(raw);long at=f.getLong("base_utc");JSONArray stages=f.getJSONArray("stages");
  String[] names={"A","B","repeat_B","older_A","other_device","empty","expired","invalid"};
  // 2.0.14 preserves the latest still-fresh fix on an older replay; legacy
  // fixtures omit this test-only marker and retain their previous expectation.
  boolean retains=Boolean.TRUE.equals(f.opt("retains_newer_fix"));
  String received=null,receivedLon=null;check(stages.length()==names.length);
  for(int i=0;i<names.length;i++){
   JSONObject stage=stages.getJSONObject(i),fields=RakApiVehicle.fields(stage);check(names[i].equals(stage.getString("stage")));
   JSONObject lat=RakApiVehicle.presentation("latitude",fields.getJSONObject("latitude")),lon=RakApiVehicle.presentation("longitude",fields.getJSONObject("longitude"));
   check("on".equals(RakApiVehicle.presentation("connection",fields.getJSONObject("connection")).getString("state")));
   double[] point=map.apply(lat.getString("state"),lon.getString("state"));
   if(i<3||i==3&&retains){
    check(point!=null&&point[0]==(i==0?-31:-32)&&point[1]==(i==0?122:123));
    String expected=Instant.ofEpochSecond(at+(i==0?0:60)).toString();
    check(expected.equals(lat.getString("vehicle_measured_at"))&&expected.equals(lon.getString("vehicle_measured_at")));
    if(i==1){received=lat.getString("last_updated");receivedLon=lon.getString("last_updated");}
    if(i==2||i==3)check(received!=null&&received.equals(lat.getString("last_updated")));
    if(retains&&(i==2||i==3))check(receivedLon!=null&&receivedLon.equals(lon.getString("last_updated")));
   }else check(point==null&&"unknown".equals(lat.getString("state"))&&"unknown".equals(lon.getString("state")));
  }
 }
}
