package ru.rak.ha;
import org.json.JSONObject;
final class ProviderTransportChecks {
 static void require(boolean v){if(!v)throw new AssertionError("Provider transport");}
 static void run()throws Exception{
  require("AutolaunchProlongate".equals(TecelClient.manualTarget("autolaunch_extend")));
  require("ParkingSearchOn".equals(TecelClient.manualTarget("search_on")));
  require(TecelModel.extraCapability(new org.json.JSONArray("[\"TrunkClose\"]"),"TrunkClose"));
  require(!TecelModel.extraCapability(new JSONObject("{\"TrunkClose\":{\"enabled\":true,\"allowed\":false}}"),"TrunkClose"));
  require(!TecelModel.extraCapability(new JSONObject("{\"opaque\":{}}"),"TrunkClose"));
  require(TecelModel.extraCapability(new JSONObject().put("trunkOpen",true),"TrunkOpen"));
  require(!TecelModel.extraCapability(new JSONObject().put("trunkOpen",true).put("TrunkOpen",false),"TrunkOpen"));
  require(TecelModel.extraCapability(new JSONObject(),"ParkingSearchOn"));
  require(TecelModel.extraCapability(new JSONObject(),"ParkingSearchOff"));
  require(!TecelModel.extraCapability(new JSONObject().put("parkingSearchOn",false),"ParkingSearchOn"));
  require(!TecelModel.extraCapability(new org.json.JSONArray().put("GuardOn"),"ParkingSearchOn"));
  require(ExtraVehicleActions.IDS.length==21&&ExtraVehicleActions.LABELS.length==21&&ExtraVehicleActions.ICONS.length==21);
  JSONObject payload=DirectCloudApi.starAsyncPayload(new JSONObject("{\"type\":\"arm\",\"arm\":0}"));
  require(payload.length()==2&&payload.getInt("value")==0);
  String id="ABCDEFGHIJKLMNOPQRSTUVWXYZ123456";
  JSONObject reply=new JSONObject().put("device_id","12").put("cmd_id",id).put("type","arm").put("value",0).put("status",1);
  require(id.equals(DirectCloudApi.starAsyncId(reply,"12",payload,null)));
  try{DirectCloudApi.starAsyncId(reply,"13",payload,null);throw new AssertionError("wrong device");}catch(DirectCloudApi.Failure expected){}
  try{DirectCloudApi.starAsyncId(reply,"12",payload,"123456ABCDEFGHIJKLMNOPQRSTUVWXYZ");throw new AssertionError("wrong command ID");}catch(DirectCloudApi.Failure expected){}
  reply.put("value",1);try{DirectCloudApi.starAsyncId(reply,"12",payload,null);throw new AssertionError("wrong action");}catch(DirectCloudApi.Failure expected){}
  require(DirectCloudApi.pandoraCommandAck(new JSONObject("{\"status\":\"success\"}"),"12"));
  require(!DirectCloudApi.pandoraCommandAck(new JSONObject("{\"status\":\"success\",\"error_text\":\"denied\"}"),"12"));
  PandoraStreamState v5=new PandoraStreamState(new JSONObject("{\"id\":12,\"type\":\"alarm\"}"));
  require(v5.accept("{\"type\":\"initial-state\",\"data\":{\"dev_id\":12,\"online_mode\":2,\"state\":1700000000,\"bit_state_1\":1}}"));
  require("Connected".equals(v5.vehicle().state.opt("connection_state"))&&DirectCloudModel.measuredAt(v5.vehicle(),"pandora","guard",0)==1700000000000L);
  require(DirectCloudModel.postCommandSample(v5.vehicle(),"guard",1699999999000L,1700000001000L));
  require(!DirectCloudModel.postCommandSample(v5.vehicle(),"guard",1700000001000L,1700000002000L));
  PandoraWakePolicy wake=new PandoraWakePolicy();int first=wake.pending();require(first!=0);
  require(!PandoraWakePolicy.completes(PandoraWakePolicy.Outcome.SKIPPED)&&!PandoraWakePolicy.retainCooldown(PandoraWakePolicy.Outcome.SKIPPED));
  require(PandoraWakePolicy.classify("success")==PandoraWakePolicy.Outcome.ACCEPTED&&PandoraWakePolicy.retainCooldown(PandoraWakePolicy.Outcome.ACCEPTED));
  require(PandoraWakePolicy.classify("error")==PandoraWakePolicy.Outcome.REJECTED&&!PandoraWakePolicy.retainCooldown(PandoraWakePolicy.Outcome.REJECTED));
  require(PandoraWakePolicy.classify(null)==PandoraWakePolicy.Outcome.UNCERTAIN&&PandoraWakePolicy.retainCooldown(PandoraWakePolicy.Outcome.UNCERTAIN));
  wake.request();wake.complete(first);require(wake.pending()!=0);wake.complete(wake.pending());require(wake.pending()==0);
  PandoraStreamState state=new PandoraStreamState(new JSONObject("{\"id\":12,\"type\":\"alarm\"}"));
  state.seed(new JSONObject("{\"online\":0,\"state_utc\":1000,\"bit_state_1\":1,\"speed\":9}"),null);
  require(state.accept("{\"type\":\"state\",\"data\":{\"dev_id\":12,\"online_mode\":1,\"state_utc\":1010,\"speed\":10}}"));
  DirectCloudModel.Vehicle v=state.vehicle();
  require("Connected".equals(v.state.opt("connection_state"))&&v.state.getDouble("speed")==10&&"SafeGuardOn".equals(v.state.opt("guard")));
  require(DirectCloudModel.measuredAt(v,"pandora","guard",0)==1000000&&DirectCloudModel.measuredAt(v,"pandora","speed",0)==1010000);
  require(!state.accept("{\"type\":\"state\",\"data\":{\"dev_id\":13,\"bit_state_1\":0,\"state_utc\":1020}}"));
  state.accept("{\"type\":\"state\",\"data\":{\"dev_id\":12,\"bit_state_1\":0,\"state_utc\":999}}");
  require("SafeGuardOn".equals(state.vehicle().state.opt("guard")));
  state.seed(new JSONObject("{\"online\":0,\"state_utc\":1005,\"speed\":5}"),null,0);
  require(state.vehicle().state.getDouble("speed")==10&&"Connected".equals(state.vehicle().state.opt("connection_state")));
  state.seed(new JSONObject("{\"online\":0,\"state_utc\":1005}"),null);
  require("Connected".equals(state.vehicle().state.opt("connection_state")));
  state.streamLost();state.seed(new JSONObject("{\"online\":0,\"state_utc\":1005}"),null);
  require("Disconnected".equals(state.vehicle().state.opt("connection_state")));
  state.accept("{\"type\":\"point\",\"data\":{\"dev_id\":12,\"dtime\":1020,\"speed\":20,\"bit_state_1\":0}}");
  require("SafeGuardOn".equals(state.vehicle().state.opt("guard"))&&state.vehicle().state.getDouble("speed")==20);
 }
}
