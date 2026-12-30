package ru.rak.ha;
import java.io.IOException;
import java.util.*;
import org.json.*;
import okhttp3.*;

/** Real provider request/response parsing + selected-vehicle/widget projection. The terminal
 * interceptor never forwards a request; DNS also fails explicitly if the fixture is miswired. */
final class SyntheticProviderRouteChecks {
 static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
 static JSONObject o(Object... kv)throws JSONException{return DirectCloudModel.obj(kv);}
 static JSONArray a(Object... els){JSONArray out=new JSONArray();for(Object e:els)out.put(e);return out;}
 static final class Wire {
  final String source;final long base=System.currentTimeMillis()/1000-20;int stage,sends;boolean denied;
  Wire(String s){source=s;}
  Object body(Request q)throws Exception{
   String path=q.url().encodedPath();
   if("starline".equals(source)){
    if(path.endsWith("/user_info")){
     JSONObject state=stage==1?o("hood",true):o("arm",stage==2);
     state.put("ts",base+stage*2);
     return o("code",200,"devices",a(o("device_id",17,"status",1,"ts_activity",base+stage*2,"functions",a("state"),"car_state",state),
         o("device_id",99,"status",1,"functions",a("state"),"car_state",o("arm",true))),"shared_devices",a());
    }
    if(path.endsWith("/17/ctrls_library"))return o("code",200,"controls",a("arm"));
    if(path.endsWith("/17/async")&&"POST".equals(q.method())){
     sends++;return denied?o("code",400):o("code",200,"device_id",17,"cmd_id","ABCDEFGHIJKLMNOPQRSTUVWXYZ123456","status",0,
         "time_start",base+1,"now",base+1,"type","arm","value",1);
    }
   }else if("pandora".equals(source)){
    if(path.endsWith("/api/devices"))return a(o("id",17,"type","alarm"),o("id",99,"type","alarm"));
    if(path.endsWith("/api/updates")){
     JSONObject f=stage==1?o("voltage",13.1):o("bit_state_1",stage==2?1:0);
     f.put("state_utc",base+stage*2).put("online",1);
     return o("stats",o("17",f),"time",o());
    }
    if(path.endsWith("/api/devices/command")&&"POST".equals(q.method())){
     sends++;return denied?o("error_text","synthetic rejection"):o("action_result",o("17","sent"));
    }
   }else{
    if(path.endsWith("/widget/v3/devices"))return o("ok",true,"devices",a(o("id",17,"online",true),o("id",99,"online",true)));
    if(path.endsWith("/api/devices")){
     JSONObject io=stage==1?o("hood",true):o("guard-state",stage==2?"enabled":"disabled");
     return o("ok",true,"devices",a(o("id",17,"devtype","ZTC-Test","io",io),
         o("id",99,"devtype","ZTC-Test","io",o("guard-state","enabled"))));
    }
    if(path.endsWith("/load_data"))return o("responses",a(o("device_id",17,"ok",true,"ztc_state",o("voltage",a()))));
    if(path.endsWith("/set_io_port")&&"POST".equals(q.method())){sends++;return o("ok",!denied);}
   }
   throw new AssertionError("Unexpected synthetic route "+path);
  }
  Call.Factory factory(){
   return new OkHttpClient.Builder().dns(host->{throw new AssertionError("No DNS in provider fixtures");}).addInterceptor(chain->{
    Request req=chain.request();String result;
    try{result=body(req).toString();}catch(Exception e){throw new IOException(e);}
    return new Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
       .body(ResponseBody.create(MediaType.parse("application/json"),result)).build();
   }).build();
  }
  JSONObject credentials()throws Exception{
   return o("provider",source,"account","1","slnet","fixture-session","slid","fixture-user","expires",System.currentTimeMillis()+3600000,
      "token","synthetic-fixture-token","client_email","example@invalid.test");
  }
  DirectCloudModel.Vehicle read(DirectCloudApi api)throws Exception{
   List<DirectCloudModel.Vehicle> list=api.read("17",false);
   check(list.size()==1&&"17".equals(list.get(0).id)&&!api.vehicles.containsKey("99"),"route leaked foreign vehicle");return list.get(0);
  }
 }
 static void run()throws Exception{
  for(String source:new String[]{"starline","pandora","zont"}){
   Wire wire=new Wire(source);
   try(DirectCloudApi api=new DirectCloudApi(source,wire.credentials(),wire.factory())){
    DirectCloudModel.Vehicle initial=wire.read(api);
    check(initial.commands.contains("guard_on")&&"off".equals(WidgetExternal.value(initial,"guard")),source+" initial");
    check("off".equals(ProfileWidgetRead.directSnapshot(initial,source).values.get("guard")),source+" pinned initial");
    boolean rejected=false,typedRefusal=false;wire.denied=true;
    try{rejected=!api.send("17","guard_on");}
    catch(DirectCloudApi.CommandRefused refused){
     check("zont".equals(source)&&"ZONT отклонил команду".equals(refused.getMessage()),source+" exact explicit refusal");
     rejected=true;typedRefusal=true;
    }catch(DirectCloudApi.Failure expected){rejected=true;}
    check(rejected&&wire.sends==1,source+" rejection/no replay");
    check(typedRefusal=="zont".equals(source),source+" refusal category");
    wire.denied=false;
    Thread.sleep(3);long sent="zont".equals(source)?System.currentTimeMillis():wire.base*1000+1000;
    boolean ack=api.send("17","guard_on");
    check(wire.sends==2&&ack=="pandora".equals(source),source+" receipt is not physical proof");
    wire.stage=1;DirectCloudModel.Vehicle partial=wire.read(api);
    check(!WidgetExternal.observedTransition(initial,partial,source,1,sent,System.currentTimeMillis()),source+" unrelated partial");
    Thread.sleep(3);wire.stage=2;DirectCloudModel.Vehicle after=wire.read(api);
    check("on".equals(ProfileWidgetRead.directSnapshot(after,source).values.get("guard")),source+" pinned final");
    check(WidgetExternal.observedTransition(initial,after,source,1,sent,System.currentTimeMillis())&&wire.sends==2,source+" actual observation, no retries");
    boolean foreign=false;try{api.send("99","guard_on");}catch(DirectCloudApi.Failure expected){foreign=true;}
    check(foreign&&wire.sends==2,source+" denied foreign dispatch/no retries");
   }
  }
 }
}
