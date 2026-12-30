package ru.rak.ha;
import org.json.*;
import okhttp3.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Agent-only exact direct Pandora HTTP transport, no DNS, account or vehicle. */
final class PandoraNoticeChecks {
 static final String NEUTRAL="Невозможно запустить двигатель. Не установлена нейтраль/ программная нейтраль";
 static final String ENGLISH="Cannot start engine. Programmable neutral/P position was not set up.";
 static final String MESSAGE="Pandora отклонила автозапуск: нейтраль не подготовлена";
 static int checks;
 static void check(boolean yes,String name){checks++;if(!yes)throw new AssertionError(name);}
 static DirectCloudApi api(JSONObject response,AtomicInteger count,boolean active)throws Exception{
  OkHttpClient transport=new OkHttpClient.Builder().dns(host->{throw new AssertionError("Unexpected DNS");}).addInterceptor(chain->{
   Request req=chain.request();
   if(!"POST".equals(req.method())||!req.url().encodedPath().equals("/api/devices/command"))throw new AssertionError("Unexpected route");
   count.incrementAndGet();
   return new Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("Fixture").body(ResponseBody.create(MediaType.parse("application/json"),response.toString())).build();
  }).build();
  DirectCloudApi api=new DirectCloudApi("pandora",new JSONObject().put("token","synthetic"),transport);
  long s=System.currentTimeMillis()/1000;
  JSONObject meta=new JSONObject().put("id",77).put("type","alarm").put("features",new JSONObject().put("autostart",1));
  DirectCloudModel.Vehicle v=DirectCloudModel.pandora(meta,new JSONObject().put("online",1).put("state_utc",s).put("bit_state_1",active?21:1).put("engine_remains",10));
  api.vehicles.put(v.id,v);
  return api;
 }
 static JSONObject error(String message)throws JSONException{return new JSONObject().put("status","error").put("error_text",message);}
 static void test(JSONObject reply,boolean exact,String name)throws Exception{
  AtomicInteger n=new AtomicInteger();
  try(DirectCloudApi api=api(reply,n,false)){
   boolean refused=false;
   try{api.send("77","autolaunch_on");}catch(Exception e){refused=MESSAGE.equals(e.getMessage());}
   check(refused==exact,name);
   check(n.get()==1,name+" single POST");
   check(DirectCloudModel.manualEngineAction(api.vehicles.get("77"),"pandora",System.currentTimeMillis(),0)==2,name+" no retained veto");
  }
 }
 static JSONObject command(int id,int command,int result)throws JSONException{return new JSONObject().put("type","command").put("data",new JSONObject().put("dev_id",id).put("command",command).put("result",result));}
 static boolean window(String action,String selected,int gen,long sent,long received,long now){return PandoraNeutralNotice.withinStart(action,"77",selected,3,gen,sent,received,now,21000);}
 static void streamChecks()throws Exception{
  JSONObject refusal=command(77,4,4);
  check(PandoraNeutralNotice.streamReport(refusal,"77"),"exact WS report");
  check(!PandoraNeutralNotice.streamReport(refusal,"78"),"foreign vehicle");
  check(!PandoraNeutralNotice.streamReport(command(77,8,4),"77"),"STOP response");
  check(!PandoraNeutralNotice.streamReport(command(77,4,0),"77"),"ACK");
  check(!PandoraNeutralNotice.streamReport(command(77,4,7),"77"),"other refusal");
  check(!PandoraNeutralNotice.streamReport(new JSONObject(),"77"),"missing frame");
  check(!PandoraNeutralNotice.streamReport(new JSONObject(refusal.toString()).put("type","state"),"77"),"state frame");
  check(!PandoraNeutralNotice.streamReport(new JSONObject().put("type","command").put("data",new JSONObject().put("dev_id",77).put("command",4).put("result","4")),"77"),"unverified code format");
  check(window("autolaunch_on","77",3,1000,1001,1002),"current START post-dispatch advice");
  check(!window("autolaunch_on","77",3,0,1001,1002),"not sent");
  check(!window("autolaunch_on","77",3,1001,1000,1002),"received before new Start");
  check(!window("autolaunch_on","77",3,1001,1001,1002),"same tick uncertain");
  check(!window("autolaunch_on","77",3,1000,21000,21000),"deadline");
  check(!window("autolaunch_on","77",3,1000,20000,21001),"queued past deadline");
  check(!window("autolaunch_on","77",4,1000,1001,1002),"retired generation");
  check(!window("autolaunch_on","78",3,1000,1001,1002),"switched vehicle");
  check(!window("autolaunch_extend","77",3,1000,1001,1002),"same wire ID but extension");
  check(!window("autolaunch_off","77",3,1000,1001,1002),"not Start");
  check(!window("guard_off","77",3,1000,1001,1002),"not engine");
  long s=System.currentTimeMillis()/1000;
  PandoraStreamState state=new PandoraStreamState(new JSONObject().put("id",77).put("type","alarm").put("features",new JSONObject().put("autostart",1)));
  state.seed(new JSONObject().put("online",1).put("state_utc",s-1).put("bit_state_1",1),null);
  check(!state.accept(refusal.toString()),"command report must not modify telemetry");
  check(DirectCloudModel.manualEngineAction(state.vehicle(),"pandora",System.currentTimeMillis(),0)==2,"no derived veto");
  state.accept(new JSONObject().put("type","state").put("data",new JSONObject().put("dev_id",77).put("online_mode",1).put("state",s).put("bit_state_1",21)).toString());
  check(DirectCloudModel.manualEngineAction(state.vehicle(),"pandora",System.currentTimeMillis(),0)==3,"new measured state still STOP");
 }
 static void otherAction(String action)throws Exception{
  AtomicInteger n=new AtomicInteger();
  try(DirectCloudApi api=api(error(NEUTRAL),n,true)){
   boolean refused=false;
   try{api.send("77",action);}catch(Exception e){refused=MESSAGE.equals(e.getMessage());}
   check(n.get()==1,action+" reaches synthetic transport");
   check(!refused,action+" not mislabeled as Start");
  }
 }
 public static void main(String[] args)throws Exception{
  test(error(NEUTRAL),true,"Direct POST exact neutral refusal");
  test(error(ENGLISH),true,"English exact neutral refusal");
  test(error("service denied"),false,"generic denial is not neutral refusal");
  test(new JSONObject().put("status","error").put("result",4),false,"HTTP result number is not verified");
  test(new JSONObject().put("status","success"),false,"ACK distinct from refusal");
  test(new JSONObject().put("status","success").put("error_text",NEUTRAL),false,"contradictory status is not exact refusal");
  test(error(NEUTRAL).put("dev_id",78),false,"foreign HTTP response");
  test(error(NEUTRAL).put("command",8),false,"foreign HTTP action");
  test(error(NEUTRAL).put("action_result",new JSONObject().put("77","sent")),false,"contradictory HTTP action response");
  otherAction("autolaunch_off");otherAction("autolaunch_extend");
  AtomicInteger n=new AtomicInteger();
  try(DirectCloudApi api=api(error("private-provider-message"),n,false)){
   boolean rejection=false;try{api.send("77","autolaunch_on");}catch(java.io.IOException e){rejection="Pandora отклонила команду".equals(e.getMessage())&&!e.getMessage().contains("private-provider-message");}
   check(rejection&&n.get()==1,"attributable status:error is refusal, not ACK/timeout, no raw provider text or retry");
  }
  n.set(0);
  try(DirectCloudApi api=api(new JSONObject().put("action_result",new JSONObject().put("77","rejected")),n,false)){
   boolean rejection=false;try{api.send("77","autolaunch_on");}catch(java.io.IOException e){rejection="Pandora отклонила команду".equals(e.getMessage());}
   check(rejection&&n.get()==1,"exact matching legacy rejected literal is explicit refusal");
  }
  streamChecks();
  System.out.println("Pandora neutral direct HTTP/WS checks: "+checks+" PASS");
 }
}
