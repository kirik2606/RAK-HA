package ru.rak.ha;

import java.util.*;
import org.json.*;

/** Synthetic account capabilities, not live vehicles or actual commands. */
public final class ExternalManualStartChecks {
 static final long NOW=1798100000000L;
 static int checks;
 static JSONObject obj(Object... pairs)throws Exception{return DirectCloudModel.obj(pairs);}
 static void eq(String id,int expected,int actual){checks++;if(expected!=actual)throw new AssertionError(id+": "+actual+" != "+expected);}
 static DirectCloudModel.Vehicle vehicle(JSONObject sample,long age,boolean grants)throws Exception{
  long at=NOW-age;sample.put("provider_state_at",at).put("starline_state_at",at)
   .put("provider_io_field_at",obj("engine_running",at,"remote_start",at,"rpm",at));
  return new DirectCloudModel.Vehicle("777","Synthetic",sample,
   grants?new HashSet<>(Arrays.asList("autolaunch_on","autolaunch_off")):Collections.emptySet(),Collections.emptyMap(),at);
 }
 static int offer(DirectCloudModel.Vehicle v,String p){return DirectCloudModel.manualEngineAction(v,p,NOW,9900);}
 static void scenario(String p,String id,JSONObject row,long age,boolean grants,int expected)throws Exception{eq(p+" "+id,expected,offer(vehicle(row,age,grants),p));}
 public static void main(String[] args)throws Exception{
  for(String p:new String[]{"starline","pandora","zont"}){
   JSONObject idle=obj("connection_state","Connected","engine_running",false,"remote_start",false);
   scenario(p,"first/start",idle,0,true,2);
   scenario(p,"cold login/missing all",obj(),0,true,2);
   scenario(p,"refresh only voltage",obj("accum_voltage",12.6),0,true,2);
   scenario(p,"old OFF",idle,900000,true,2);
   scenario(p,"post-stop one field: engine off",obj("engine_running",false),0,true,2);
   scenario(p,"post-stop one field: session off",obj("remote_start",false),0,true,2);
   scenario(p,"old reported running veto",obj("engine_running",true),900000,true,-1);
   scenario(p,"old positive rpm veto",obj("rpm",800),900000,true,-1);
   scenario(p,"old active preserved/no stale STOP",obj("remote_start",true),900000,true,-1);
   scenario(p,"current remote run",obj("connection_state","Connected","remote_start",true,"engine_running",true),0,true,3);
   scenario(p,"declared blocked",obj("remote_start_readiness","blocked"),900000,true,-1);
   scenario(p,"starting",obj("remote_start_phase","starting"),900000,true,-1);
   scenario(p,"permission withdrawn",idle,0,false,-1);
   scenario(p,"no observed support",obj(),0,false,-1);
  }
  for(String p:new String[]{"starline","pandora"}){
   scenario(p,"retained explicit open hood",obj("hood","Open"),900000,true,-1);
   scenario(p,"no observed hood",obj("engine_running",false),900000,true,2);
  }
  JSONObject meta=obj("id",77,"type","alarm","features",obj("autostart",1));
  eq("Pandora declared without any status",2,offer(DirectCloudModel.pandora(meta,null),"pandora"));
  meta.getJSONObject("features").put("no_autorun",1);
  eq("Pandora explicit no_autorun",-1,offer(DirectCloudModel.pandora(meta,null),"pandora"));
  JSONObject star=obj("device_id",77,"functions",new JSONArray().put("state"),"controls",new JSONArray().put("ign_start"));
  eq("owned StarLine catalogue",2,offer(DirectCloudModel.starline(star,true),"starline"));
  eq("readonly StarLine catalogue",-1,offer(DirectCloudModel.starline(star,false),"starline"));
  JSONObject modern=obj("device_info",obj("model","ZTC-777"));
  JSONObject auto=obj("available",true,"configuration",obj("engine",false));
  JSONObject z=obj("id",77,"io",obj("auto-ignition",auto));
  DirectCloudModel.Vehicle v=DirectCloudModel.reconcileZont(null,z,modern,NOW);
  eq("ZONT engine disabled",-1,offer(v,"zont"));auto.remove("configuration");
  v=DirectCloudModel.reconcileZont(v,z,modern,NOW+1);eq("partial ZONT config retains veto",-1,offer(v,"zont"));
  auto.put("configuration",obj("engine",true));v=DirectCloudModel.reconcileZont(v,z,modern,NOW+2);
  eq("ZONT engine explicitly reenabled",2,offer(v,"zont"));
  auto.put("available",false);eq("ZONT grant revoked",-1,offer(DirectCloudModel.reconcileZont(v,z,modern,NOW+3),"zont"));
  auto.remove("available");auto.put("state","disabled");
  eq("ZONT same port partial, prior grant",2,offer(DirectCloudModel.reconcileZont(v,z,modern,NOW+4),"zont"));
  eq("ZONT new session no prior permission",-1,offer(DirectCloudModel.reconcileZont(null,z,modern,NOW+4),"zont"));
  JSONObject foreign=new JSONObject(z.toString()).put("id",78);
  eq("ZONT different car cannot reuse permission",-1,offer(DirectCloudModel.reconcileZont(v,foreign,modern,NOW+4),"zont"));
  eq("ZONT full snapshot removed port",-1,offer(DirectCloudModel.reconcileZont(v,obj("id",77,"io",obj("engine-state",false)),modern,NOW+4),"zont"));
  auto.put("available",JSONObject.NULL);
  DirectCloudModel.Vehicle revoked=DirectCloudModel.reconcileZont(v,z,modern,NOW+5);
  eq("ZONT explicit null revocation",-1,offer(revoked,"zont"));
  auto.remove("available");
  eq("ZONT delta cannot restore revoked grant",-1,offer(DirectCloudModel.reconcileZont(revoked,z,modern,NOW+6),"zont"));
  System.out.println("External manual Start: "+checks+" projections and provider-wire checks PASS");
 }
}
