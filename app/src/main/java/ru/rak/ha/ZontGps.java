package ru.rak.ha;

import org.json.*;

/** One foreground ZTC, one genuine provider GNSS fix. Never a route, speed or command input. */
final class ZontGps {
 static final long WINDOW_MS=660000L;
 private String selected="";
 private long watermark;
 private Fix latest;
 static final class Fix {
  final long at; final double lon,lat;
  Fix(long at,double lon,double lat){this.at=at;this.lon=lon;this.lat=lat;}
 }
 static boolean fresh(long at,long now){return at>0&&now>=at&&now-at<WINDOW_MS;}
 static boolean field(String key){return "latitude".equals(key)||"longitude".equals(key);}
 static boolean exactlyOnce(String id,JSONArray rows){
  int count=0;
  for(int n=0;n<rows.length();n++){JSONObject item=rows.optJSONObject(n);if(item!=null&&id.equals(DirectCloudModel.id(item.has("id")?item.opt("id"):item.opt("device_id"))))count++;}
  return count==1;
 }
 synchronized void select(String id,JSONArray modern,JSONArray legacy,boolean supported){
  String next=supported&&id!=null&&!id.isEmpty()&&id.equals(DirectCloudModel.id(id))&&exactlyOnce(id,modern)&&exactlyOnce(id,legacy)?id:"";
  if(!selected.equals(next)){clear();selected=next;}
 }
 synchronized void clear(){selected="";watermark=0;latest=null;}
 synchronized int append(JSONArray batch,long now,boolean foregroundPoll)throws JSONException{
  if(!foregroundPoll||selected.isEmpty())return -1;
  int index=batch.length();
  batch.put(DirectCloudModel.obj("device_id",Long.parseLong(selected),"data_types",new JSONArray().put("gps"),
   "mintime",now/1000-WINDOW_MS/1000,"maxtime",now/1000));
  return index;
 }
 private static boolean integer(Object x){return x instanceof Integer||x instanceof Long;}
 static final class Observation {
  final long at;final Fix fix;
  Observation(long at,Fix fix){this.at=at;this.fix=fix;}
 }
 static Fix parse(JSONObject response,long now){
  Observation o=observation(response,now);return o!=null&&fresh(o.at,now)?o.fix:null;
 }
 private static Observation observation(JSONObject response,long now){
  if(response==null||!Boolean.TRUE.equals(response.opt("ok")))return null;
  JSONArray rows=response.optJSONArray("gps");
  if(rows==null||rows.length()==0||rows.length()>4096)return null;
  long stamp=0,accepted=0;Fix latest=null;
  for(int n=0;n<rows.length();n++){
   JSONArray row=rows.optJSONArray(n);if(row==null||row.length()<5||!integer(row.opt(0)))return null;
   long clock=((Number)row.opt(0)).longValue();
   if(clock==0||clock<0&&(stamp==0||clock< -now/1000))return null;
   long at=clock>0?clock:stamp-clock;
   if(at<=stamp||at>now/1000)return null;stamp=at;
   Double x=DirectCloudModel.numeric(row.opt(1),false),y=DirectCloudModel.numeric(row.opt(2),false);
   Object flag=row.opt(4);
   if(!integer(flag))continue;
   long status=((Number)flag).longValue();
   if(status==1||status==0&&(TecelModel.unavailable(row.opt(1))||TecelModel.unavailable(row.opt(2)))){accepted=stamp;latest=null;}
   else if(status==0&&x!=null&&x>=-180&&x<=180&&y!=null&&y>=-90&&y<=90){accepted=stamp;latest=new Fix(stamp*1000,x,y);}
  }
  return accepted>0?new Observation(accepted*1000,latest):null;
 }
 synchronized void accept(String id,JSONArray responses,int slot,int expected,long now){
  if(slot<0||!selected.equals(id)||selected.isEmpty())return;
  JSONObject row=responses!=null&&responses.length()==expected?responses.optJSONObject(slot):null;
  Observation o=row!=null&&integer(row.opt("device_id"))&&selected.equals(String.valueOf(row.opt("device_id")))?observation(row,now):null;
  // No sample, malformed, foreign, or older history is not proof of invalid GNSS.
  if(o==null||o.at<watermark)return;
  Fix next=o.fix;
  if(o.at==watermark){
   if(next==null||latest!=null&&(latest.lat!=next.lat||latest.lon!=next.lon))latest=null;
   return; // conflicting equal-time data cannot resurrect an invalidated fix
  }
  watermark=o.at;latest=fresh(o.at,now)?next:null;
 }
 synchronized void attach(DirectCloudModel.Vehicle v,long now)throws JSONException{
  if(!selected.equals(v.id))return;
  if(watermark>0)v.state.put("provider_gps_at",watermark);
  if(latest==null)return;
  if(!fresh(latest.at,now)){latest=null;return;}
  v.state.put("geo",DirectCloudModel.obj("lat",latest.lat,"lon",latest.lon));
  v.state.put("provider_gps_at",latest.at);
 }
}
