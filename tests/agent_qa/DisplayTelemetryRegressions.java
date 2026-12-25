package ru.rak.ha;
import org.json.*;
/** Run offline with DirectCloudModel, PandoraStreamState, TecelModel and their model dependencies. */
public final class DisplayTelemetryRegressions {
 static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
 static JSONObject j(Object...p)throws Exception{JSONObject o=new JSONObject();for(int i=0;i<p.length;i+=2)o.put((String)p[i],p[i+1]);return o;}
 static void bits()throws Exception{
  JSONObject s=new JSONObject();DirectCloudModel.starlineStateProjection(s,j("arm","1","ign","0","run","1"),123,true);
  check("SafeGuardOn".equals(s.opt("guard"))&&Boolean.FALSE.equals(s.opt("engine_running"))&&"EngineOn".equals(s.opt("ignition_switch")),"documented string bits");
  JSONObject invalid=new JSONObject();DirectCloudModel.starlineStateProjection(invalid,j("arm","yes","ign","2","run",2),124,true);
  check(!invalid.has("guard")&&!invalid.has("engine_running")&&!invalid.has("ignition_switch"),"do not invent unsupported enum coercion");
  check("on".equals(TecelModel.binary("guard","SafeGuardOnWithEngine")),"known guarded variant");
  for(String missing:new String[]{"NotSupported","NotInstalled","NotAvailable","Unsupported","unknown_future_code"})check("unknown".equals(TecelModel.binary("alarm",missing)),"unsupported alarm is not active");
  check("on".equals(TecelModel.binary("alarm","On")),"explicit on");
  check("off".equals(TecelModel.binary("alarm","Off")),"explicit off");
 }
 static void nested()throws Exception{
  JSONObject old=j("geo",j("lat",45.0,"lon",13.0),"starline_field_at",j("geo",10));
  JSONObject next=j("geo",j("lon",13.0,"lat",45),"starline_field_at",j("geo",20));
  JSONObject both=DirectCloudModel.mergeStarlineFields(old,next);
  check(both.getJSONObject("starline_field_at").getLong("geo")==10,"proxy account clock must not renew equal structured field");
  next.getJSONObject("geo").put("lat",45.01);
  check(DirectCloudModel.mergeStarlineFields(both,next).getJSONObject("starline_field_at").getLong("geo")==20,"true coordinate change");
 }
 static void patch(PandoraStreamState s,long when,Object...fields)throws Exception{s.accept(j("type","state","data",j(fields).put("dev_id",41).put("state_utc",when)).toString());}
 static void episode()throws Exception{
  long t=System.currentTimeMillis()/1000-60;var s=new PandoraStreamState(j("id",41,"type","alarm"));
  s.seed(j("state_utc",t,"online",true,"bit_state_1",20,"engine_remains",9),j("online",t));
  check(s.vehicle().state.optInt("remote_start_remaining_minutes")==9,"initial timer");
  patch(s,t+8,"bit_state_1",0);patch(s,t+16,"bit_state_1",20);patch(s,t+5,"engine_remains",8);
  check(!s.vehicle().state.has("remote_start_remaining_minutes"),"an expired session cannot lend a timer to the next start");
  patch(s,t+20,"engine_remains",7);check(s.vehicle().state.optInt("remote_start_remaining_minutes")==7,"new session observation");
  patch(s,t+21,"bit_state_1",0);patch(s,t+23,"engine_remains",5);patch(s,t+24,"bit_state_1",20);
  check(s.vehicle().state.optInt("remote_start_remaining_minutes")==5,"new timer may precede the ON observation");
 }
 public static void main(String[] args)throws Exception{
  int failures=0;for(int i=0;i<3;i++){try{if(i==0)bits();if(i==1)nested();if(i==2)episode();}catch(AssertionError e){System.err.println(e.getMessage());failures++;}}if(failures!=0)throw new AssertionError("failed families: "+failures);
  System.out.println("Ordinary provider display regression checks passed");
 }
}
