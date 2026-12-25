package ru.rak.ha;
import java.time.Instant;
import org.json.*;
/** Ordinary value/snapshot evidence only. No transport, account, vehicle or commands. */
public final class DisplayWireRegressions {
 static final long t=Instant.parse("2026-01-16T23:58:00Z").toEpochMilli();
 static void ck(boolean ok,String name){if(!ok)throw new AssertionError(name);}
 static String at(long n){return Instant.ofEpochMilli(n).toString();}
 static JSONObject row(Object val,long received,Object source)throws Exception{return new JSONObject().put("value",val).put("quality","unverified").put("ha_observed_at",at(received)).put("vehicle_measured_at",source);}
 static JSONObject cleared()throws Exception{return new JSONObject().put("value",JSONObject.NULL).put("quality","unavailable").put("ha_observed_at",JSONObject.NULL).put("vehicle_measured_at",JSONObject.NULL);}
 public static void main(String[] args)throws Exception{
  long now=t+140000,end=t+397000;
  JSONObject fields=new JSONObject().put("connection",row(true,now,at(now))).put("remote_start_session",cleared()).put("remote_start_phase",cleared());
  JSONObject timing=row(at(end),t,at(t)).put("zont_active_deadline",true);fields.put("remote_start_until",timing);
  ck(RakApiVehicle.zontDisplayDeadline(fields,now)==end,"quiet native pair retains attested deadline only");
  timing.remove("zont_active_deadline");ck(RakApiVehicle.zontDisplayDeadline(fields,now)==0,"unattested estimate is not promoted");timing.put("zont_active_deadline",true);
  fields.put("remote_start_session",row(false,now,at(now)));ck(RakApiVehicle.zontDisplayDeadline(fields,now)==0,"explicit OFF / contradiction");
  long anchor=AutostartState.displayDeadline(end,t,5000,0,0,3,-2);
  ck(anchor==402000,"absolute at first receipt");
  ck(AutostartState.displayDeadline(end,t+396000,402100,end,anchor,3,3)==anchor,"rollback cannot resurrect expired elapsed deadline");
  ck(AutostartState.displayDeadline(end,t+390000,1000,end,anchor,4,3)==0,"new boot cannot re-anchor retained episode");
  JSONObject engine=row(JSONObject.NULL,t+15000,JSONObject.NULL).put("quality","unknown").put("measurement_conflict",true).put("measurement_conflict_at",at(t));
  JSONObject rpm=row(600,t+1000,at(t)).put("source_packet_at",at(t));fields=new JSONObject().put("engine_running",engine).put("rpm",rpm);
  AutostartState fallback=new AutostartState(null,true,null,null,AutostartState.Phase.UNKNOWN,AutostartState.Readiness.LEGACY,true,false,null,null);
  ck(RakApiVehicle.engineReadout(fallback,fields).running==null,"same provider packet contradicted");
  rpm.put("source_packet_at",at(t+10000));ck(Boolean.TRUE.equals(RakApiVehicle.engineReadout(fallback,fields).running),"new provider packet supersedes conflict despite old record's later local receipt");
  rpm.put("source_packet_at",Instant.ofEpochMilli(t).plusNanos(50_000).toString());ck(Boolean.TRUE.equals(RakApiVehicle.engineReadout(fallback,fields).running),"50 microseconds later is a distinct source packet");
  engine.remove("measurement_conflict_at");ck(RakApiVehicle.engineReadout(fallback,fields).running==null,"explicit undated conflict is not proof of ordering");
  engine.put("measurement_conflict","true");ck(Boolean.TRUE.equals(RakApiVehicle.engineReadout(fallback,fields).running),"untyped flag is not an authoritative conflict");
  fields.remove("engine_running");ck(Boolean.TRUE.equals(RakApiVehicle.engineReadout(fallback,fields).running),"ordinary missing engine allows RPM fallback");
  JSONObject odo=new JSONObject().put("last_updated",at(t)).put("quality","unverified").put("vehicle_measured_at",JSONObject.NULL);
  ck(RakApiVehicle.serviceObservation(odo,false,t+1000)==t,"legacy field with only real recent HA state observation");
  ck(RakApiVehicle.serviceObservation(odo,false,t+28800000)==0,"legacy 8h-old retained observation is not new");
  ck(RakApiVehicle.serviceObservation(odo,true,t+1000)==0,"native HA publication alone cannot cause a new threshold");
  odo.put("vehicle_measured_at",at(t-600));ck(RakApiVehicle.serviceObservation(odo,true,t+1000)==t-600,"current native odometer keeps own measurement time");
  odo.put("last_known",true);ck(RakApiVehicle.serviceObservation(odo,true,t+1000)==0,"explicit retained never latches new reminder");
  // Native Tecel has per-field packet provenance without a separate measurement clock.
  // Exercise the real readout projection, not a local dashboard refresh timestamp.
  JSONObject nativeOdo=row(625,t+500,JSONObject.NULL).put("source_packet_at",at(t-4000)).put("unit","mi").put("last_known",false);
  ck(RakApiVehicle.serviceObservation(RakApiVehicle.presentation("odometer",nativeOdo),true,t+1000)==t-4000,"new native individual odometer packet without a separate measured clock");
  nativeOdo.put("source_packet_at",at(t-28800000));ck(RakApiVehicle.serviceObservation(RakApiVehicle.presentation("odometer",nativeOdo),true,t+1000)==0,"old field packet remains old despite new HA receipt");
  nativeOdo.put("source_packet_at",at(t+1001));ck(RakApiVehicle.serviceObservation(RakApiVehicle.presentation("odometer",nativeOdo),true,t+1000)==0,"future source packet cannot count as new observation");
  nativeOdo.put("source_packet_at",at(t-4000)).put("last_known",true);ck(RakApiVehicle.serviceObservation(RakApiVehicle.presentation("odometer",nativeOdo),true,t+1000)==0,"explicit retained packet is display-only");
  nativeOdo.put("last_known",false).put("quality","stale");ck(RakApiVehicle.serviceObservation(RakApiVehicle.presentation("odometer",nativeOdo),true,t+1000)==0,"explicit stale packet cannot update reminder");
  nativeOdo.put("quality","unknown");ck(RakApiVehicle.serviceObservation(RakApiVehicle.presentation("odometer",nativeOdo),true,t+1000)==0,"unknown packet cannot update reminder");
  nativeOdo.put("quality","unverified").put("vehicle_measured_at",at(t-28800000));ck(RakApiVehicle.serviceObservation(RakApiVehicle.presentation("odometer",nativeOdo),true,t+1000)==0,"fresh packet cannot promote known old measurement");
  nativeOdo.put("vehicle_measured_at","not-a-date");ck(RakApiVehicle.serviceObservation(RakApiVehicle.presentation("odometer",nativeOdo),true,t+1000)==0,"malformed explicit measure remains invalid");
  nativeOdo.put("vehicle_measured_at",JSONObject.NULL).put("source_packet_at","not-a-date");ck(RakApiVehicle.serviceObservation(RakApiVehicle.presentation("odometer",nativeOdo),true,t+1000)==0,"malformed packet cannot substitute HA receipt");
  System.out.println("Display-only wire/clock regression checks passed");
 }
}
