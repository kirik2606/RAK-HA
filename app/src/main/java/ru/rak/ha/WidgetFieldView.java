package ru.rak.ha;
import org.json.*;
/** Last-known display data only. Never read by command availability, dispatch or proof. */
final class WidgetFieldView {
 private final String scope;private final JSONObject rows;
 WidgetFieldView(String scope,String stored){
  this.scope=scope;JSONObject found=null;
  try{if(stored!=null&&stored.length()<32768){JSONObject root=new JSONObject(stored);
   if(scope!=null&&!scope.isEmpty()&&scope.equals(root.optString("scope")))found=root.optJSONObject("fields");}}
  catch(JSONException ignored){}
  rows=found==null?new JSONObject():found;
 }
 void record(String key,String value,long measured,long received)throws JSONException{
  record(key,value,measured,received,0);
 }
 void record(String key,String value,long measured,long received,int rank)throws JSONException{
  if(key==null||key.length()>48||scope==null||scope.isEmpty()||received<=0||measured<0||measured>received+30000)return;
  String incoming=value==null||value.isEmpty()||value.length()>128?"unknown":value;
  JSONObject old=rows.optJSONObject(key);long high=old==null?0:old.optLong("measured");
  if(old!=null){
   if(measured>0&&high>0){
    int oldRank=old.optInt("rank",0);
    if(measured<high||measured==high&&(rank==0||rank<oldRank||rank==oldRank&&
        (!"unknown".equals(incoming)||"unknown".equals(old.optString("value")))))return;
   }
   if(measured==0&&(high>0||incoming.equals(old.optString("value"))||received<old.optLong("at")))return;
  }
  rows.put(key,new JSONObject().put("value",incoming).put("at",measured>0?measured:received).put("measured",measured).put("rank",rank));
 }
 String value(String key){JSONObject row=rows.optJSONObject(key);return row==null?null:row.optString("value","unknown");}
 long at(String key){JSONObject row=rows.optJSONObject(key);return row==null?0:row.optLong("at");}
 String encode()throws JSONException{return new JSONObject().put("scope",scope).put("fields",rows).toString();}
}
