package ru.rak.ha;
import java.time.Instant;
import org.json.*;
/** A04/A05/A06/A09 and G03: exercise real model, widget, projection and proof with no transport. */
public class ProviderStateRegressions {
 static int count;static void check(boolean b,String id){if(!b)throw new AssertionError(id);count++;}
 static final long now=System.currentTimeMillis(),sec=now/1000-5;
 static String iso(long n){return Instant.ofEpochMilli(n).toString();}
 static JSONObject obj(Object... p){return DirectCloudModel.obj(p);}
 static JSONObject voltage(Object... p){
  JSONArray values=new JSONArray();for(int i=0;i<p.length;i+=2)values.put(new JSONArray().put(p[i]).put(p[i+1]));
  return obj("ok",true,"ztc_state",obj("voltage",values));
 }
 static void publish(WidgetFieldView view,DirectCloudModel.Vehicle v,String provider)throws Exception{
  view.record("guard",TecelModel.binary("guard",TecelModel.value(v.state,"guard")),
   DirectCloudModel.measuredAt(v,provider,"guard",now),now,DirectCloudModel.widgetRank(v,provider,"guard"));
 }
 static boolean proof(JSONObject row){
  return RakApiVehicle.directEvidence(row)&&RakCommandObservation.confirmed("guard_on",iso(now-10000),row.optString("last_changed",RakApiVehicle.observed(row)),RakApiVehicle.proofMeasured(row),RakApiVehicle.sourcePacket(row),now-5000,"guard","on");
 }
 static boolean directReadout(DirectCloudModel.Vehicle vehicle,String provider,long after)throws Exception{
  try{return (boolean)DirectCloudModel.class.getDeclaredMethod("observedPandoraRunningAfter",DirectCloudModel.Vehicle.class,String.class,long.class,long.class).invoke(null,vehicle,provider,after,now);}
  catch(NoSuchMethodException absent){return false;}
 }
 static DirectCloudModel.Vehicle observedVehicle(JSONObject fields){return new DirectCloudModel.Vehicle("41","test",fields,java.util.Collections.emptySet());}
 static void directObservation()throws Exception{
  long boundary=now-20_000,stamp=now-2000;
  JSONObject rpm=obj("rpm",1100,"provider_field_at",obj("engine_rpm",stamp));
  check(directReadout(observedVehicle(rpm),"pandora",boundary),"measured Pandora RPM only display");
  check(directReadout(observedVehicle(obj("engine_running",true,"provider_field_at",obj("bit_state_1",stamp))),"pandora",boundary),"measured Pandora engine flag display");
  check(!directReadout(observedVehicle(rpm),"starline",boundary)&&!directReadout(observedVehicle(rpm),"zont",boundary),"other provider evidence unchanged");
  check(!directReadout(observedVehicle(rpm),"pandora",0),"without admitted boundary no readout");
  check(!directReadout(observedVehicle(obj("rpm",1100,"provider_state_at",stamp)),"pandora",boundary),"aggregate timestamp not field evidence");
  check(!directReadout(observedVehicle(obj("rpm",1100,"provider_field_at",obj("engine_rpm",boundary))),"pandora",boundary),"equal boundary is ambiguous");
  check(!directReadout(observedVehicle(obj("rpm",1100,"provider_field_at",obj("engine_rpm",now+1))),"pandora",boundary),"future timestamp rejected");
  check(!directReadout(observedVehicle(obj("rpm",1100,"provider_field_at",obj("engine_rpm",stamp),"provider_future_on_receipt",obj("engine_rpm",true))),"pandora",boundary),"future-on-arrival cannot later become evidence");
  check(!directReadout(observedVehicle(obj("rpm",1100,"engine_running",false,"provider_field_at",obj("engine_rpm",stamp,"bit_state_1",stamp))),"pandora",boundary),"equal negative conflict rejected");
  check(!directReadout(observedVehicle(obj("rpm",1100,"engine_running",false,"provider_field_at",obj("engine_rpm",stamp,"bit_state_1",stamp+1))),"pandora",boundary),"newer negative rejected");
  check(!directReadout(observedVehicle(obj("rpm",1100,"engine_running",false,"provider_field_at",obj("engine_rpm",stamp))),"pandora",boundary),"unorderable negative rejected");
  check(directReadout(observedVehicle(obj("rpm",1100,"engine_running",false,"provider_field_at",obj("engine_rpm",stamp,"bit_state_1",stamp-1000))),"pandora",boundary),"known older negative does not veto newer positive");
 }
 public static void main(String[] args)throws Exception{
  var pandora=new PandoraStreamState(obj("id",41,"type","alarm"));pandora.seed(obj("state_utc",sec,"online",true,"bit_state_1",1),obj("online",sec));
  var w=new WidgetFieldView("A","");var seed=pandora.vehicle();publish(w,seed,"pandora");
  pandora.accept(obj("type","state","data",obj("dev_id",41,"state_utc",sec,"bit_state_1",0)).toString());publish(w,pandora.vehicle(),"pandora");
  check("off".equals(w.value("guard")),"Pandora display correction");
  w=new WidgetFieldView("A",w.encode());publish(w,seed,"pandora");check("off".equals(w.value("guard")),"HTTP cannot undo WS correction");
  var coarse=DirectCloudModel.starline(obj("device_id",42,"status",1,"ts_activity",sec,"functions",new JSONArray().put("state"),"car_state",obj("arm",true)),true);
  var precise=DirectCloudModel.starlineDetail(coarse,obj("data",obj("device_id",42,"activity_ts",sec,"state",obj("ts",sec,"arm",false))),now);
  w=new WidgetFieldView("A","");publish(w,coarse,"starline");publish(w,precise,"starline");check("off".equals(w.value("guard")),"StarLine correction");
  publish(w,coarse,"starline");w.record("guard","on",sec*1000,now);check("off".equals(w.value("guard")),"raw equal time must not promote");
  check(new WidgetFieldView("B",w.encode()).value("guard")==null,"profile isolation");
  for(Object a:new Object[]{JSONObject.NULL,12.4,14.2,"broken"})for(Object b:new Object[]{JSONObject.NULL,12.4,14.2}){
   var prior=DirectCloudModel.mergeZontVoltage(null,voltage(sec-60,11),now);
   var grouped=DirectCloudModel.mergeZontVoltage(prior,voltage(sec,a,sec,b),now);
   var split=DirectCloudModel.mergeZontVoltage(DirectCloudModel.mergeZontVoltage(prior,voltage(sec,a),now),voltage(sec,b),now);
   check(grouped.similar(split),"ZONT "+a+"/"+b);
  }
  var z=new DirectCloudModel.Vehicle("42","test",obj("provider_voltage_at",sec*1000),java.util.Collections.emptySet());
  w=new WidgetFieldView("A","");w.record("battery_voltage","14.2",sec*1000,now,1);
  z.state.put("provider_voltage_expired",true);
  w.record("battery_voltage","unknown",sec*1000,now,DirectCloudModel.widgetRank(z,"zont","battery_voltage"));
  check("14.2".equals(w.value("battery_voltage")),"age is not a same-stamp withdrawal");
  z.state.remove("provider_voltage_expired");
  w.record("battery_voltage","unknown",sec*1000,now,DirectCloudModel.widgetRank(z,"zont","battery_voltage"));
  w.record("battery_voltage","14.2",sec*1000,now,DirectCloudModel.widgetRank(z,"zont","battery_voltage"));
  check("unknown".equals(w.value("battery_voltage")),"explicit ZONT collision supersedes known; no equal-time revival");
  var caps=obj("tecel_session_independent",true);long t=now-3000;
  for(String f:new String[]{"fuel_percent","remote_start_session","hood"}){
   var row=obj("quality","valid","value",f.equals("fuel_percent")?45:true,"ha_observed_at",iso(t),"vehicle_measured_at",iso(t));
   var s=HaVehicleLinkSnapshot.read(caps,obj(f,row),now);check(s.latestAt==t&&s.coreAt==0,"display-only "+f);
   row.put("last_known",true);check(HaVehicleLinkSnapshot.read(caps,obj(f,row),now).latestAt==0,"last known "+f);
  }
  var raw=obj("quality","valid","value",true,"ha_observed_at",iso(t));
  for(Object at:new Object[]{null,JSONObject.NULL,iso(t),"invalid",7,iso(t+200),iso(now-7000)}){
   raw.put("vehicle_measured_at",at);boolean want=at==null||at==JSONObject.NULL||iso(t).equals(at);
   check(proof(raw)==want,"widget proof "+at);check(proof(RakApiVehicle.presentation("guard",raw))==want,"foreground proof "+at);
  }
  raw.put("vehicle_measured_at",iso(t).replace("Z","+00:00"));
  check(iso(t).equals(RakApiVehicle.presentation("guard",raw).getString("vehicle_measured_at")),"valid timezone offset normalized in presentation");
  check(proof(RakApiVehicle.presentation("guard",raw)),"normalized timezone offset retains command proof");
  raw.put("vehicle_measured_at",iso(t)).put("state_source","derived_from_guard");
  check(!proof(raw)&&!proof(RakApiVehicle.presentation("central_lock",raw)),"derived readout not physical evidence");
  raw.remove("state_source");raw.put("assumed_state",true);check(!proof(raw),"assumed value is not proof");
  raw.remove("assumed_state");raw.put("source_packet_at",iso(now-7000));
  check(!proof(raw)&&!proof(RakApiVehicle.presentation("guard",raw)),"C20 pre-command packet cannot confirm at new HA receipt");
  raw.put("source_packet_at",JSONObject.NULL);check(!proof(raw)&&!proof(RakApiVehicle.presentation("guard",raw)),"explicit invalid source clock");
  // X05: scoped aggregate fields are display-only; not individual doors or command/refresh evidence.
  for(String f:new String[]{"doors","siren"}){
   var row=obj("quality","valid","value",true,"ha_observed_at",iso(t),"vehicle_measured_at",iso(t));
   check("on".equals(RakApiVehicle.value(f,row)),"aggregate true "+f);
   check(("binary_sensor.rak_v1_"+f).equals(RakApiVehicle.id(f)),"read-only binary id "+f);
   check("on".equals(RakApiVehicle.presentation(f,row).getString("state")),"project "+f);
   check(f.equals(RakApiVehicle.field(RakApiVehicle.id(f)))&&RakApiVehicle.presentationOnlyId(RakApiVehicle.id(f)),"read-only field identity "+f);
   check(RakApiVehicle.presentationKeys(obj(f,row)).equals(java.util.Collections.singletonList(f)),"registered only when present "+f);
   check(RakApiVehicle.presentationKeys(obj(f,true)).isEmpty(),"malformed row not registered "+f);
   check(RakApiVehicle.presentationKeys(obj()).isEmpty(),"legacy omitted "+f);
   row.put("value",false);check("off".equals(RakApiVehicle.presentation(f,row).getString("state")),"project false "+f);
   row.put("value","true");check("unknown".equals(RakApiVehicle.value(f,row)),"reject non-boolean "+f);
   check(!java.util.Arrays.asList(RakApiVehicle.STATE).contains(f)&&!RakApiVehicle.knownField(f),"no effect on refresh/history observation set "+f);
   row.put("value",true);check(HaVehicleLinkSnapshot.read(caps,obj(f,row),now).latestAt==0,"not added to link evidence "+f);
   for(Object stamp:new Object[]{null,JSONObject.NULL,"bad",9,iso(now+86400000),iso(0)}){
    row.put("ha_observed_at",stamp);check("unknown".equals(RakApiVehicle.presentation(f,row).getString("state")),"aggregate absent/invalid receipt "+f+" "+stamp);
   }
   row.put("ha_observed_at",iso(t));
   for(Object stamp:new Object[]{"bad",9,iso(t+200),iso(0)}){
    row.put("vehicle_measured_at",stamp);check("unknown".equals(RakApiVehicle.value(f,row)),"aggregate malformed explicit sample "+f+" "+stamp);
   }
   row.remove("vehicle_measured_at");row.put("quality","unverified");check("on".equals(RakApiVehicle.value(f,row)),"legacy dated aggregate receipt "+f);
   row.put("ha_observed_at",iso(t)).put("quality","unavailable").put("value",JSONObject.NULL).put("last_known_value",true);
   check("on".equals(RakApiVehicle.presentation(f,row).getString("display_state")),"server last known aggregate "+f);
   row.remove("ha_observed_at");check("unknown".equals(RakApiVehicle.presentation(f,row).getString("display_state")),"undated last known aggregate "+f);
  }
  directObservation();
  System.out.println("Provider-state assertions passed: "+count);
 }
}
