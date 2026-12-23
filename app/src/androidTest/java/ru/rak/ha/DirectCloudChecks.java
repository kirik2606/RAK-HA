package ru.rak.ha;
import org.json.JSONObject;
import org.json.JSONArray;
final class DirectCloudChecks {
 static void require(boolean value){if(!value)throw new AssertionError("Direct cloud projection");}
 static void pandoraAuthChecks()throws Exception{
  final int[] requests={0};
  JSONObject session=PandoraAuth.login((path,body,headers)->{
   requests[0]++;
   if(requests[0]==1){require("oauth/token".equals(path));require(headers.size()==1&&headers.getOrDefault("Authorization","").startsWith("Basic "));return new JSONObject().put("access_token","synthetic-access");}
   require(requests[0]==2&&"api/users/login".equals(path)&&headers.isEmpty());
   require(body instanceof okhttp3.FormBody);okhttp3.FormBody form=(okhttp3.FormBody)body;
   java.util.Map<String,String> fields=new java.util.HashMap<>();for(int i=0;i<form.size();i++)fields.put(form.name(i),form.value(i));
   require("synthetic-user".equals(fields.get("login"))&&"synthetic-pass".equals(fields.get("password"))&&"synthetic-access".equals(fields.get("access_token")));
   return new JSONObject().put("user_id",123);
  },"synthetic-user","synthetic-pass");
  require(requests[0]==2&&"123".equals(session.optString("account"))&&"synthetic-access".equals(session.optString("token"))&&!session.has("password")&&!session.has("client_secret"));
  try{PandoraAuth.login((path,body,headers)->{throw new AssertionError("request without user credentials");},"user","");throw new AssertionError("missing password accepted");}catch(DirectCloudApi.Failure expected){}
  final int[] failed={0};try{PandoraAuth.login((path,body,headers)->{failed[0]++;return new JSONObject();},"user","pass");throw new AssertionError("missing token accepted");}catch(DirectCloudApi.Failure expected){require(failed[0]==1);}
  final int[] denied={0};try{PandoraAuth.login((path,body,headers)->{denied[0]++;throw new DirectCloudApi.Failure("synthetic rejection",true,false);},"user","pass");throw new AssertionError("denial accepted");}catch(DirectCloudApi.Failure expected){require(denied[0]==1);}
 }
 static void starlineAuthChecks()throws Exception{
  require("fixture-code".equals(DirectCloudApi.starApplicationResult(new JSONObject().put("state",1).put("desc",new JSONObject().put("code","fixture-code")),"getCode","code")));
  try{DirectCloudApi.starApplicationResult(new JSONObject().put("state",0).put("desc",new JSONObject().put("message","Error secret.")),"getCode","code");throw new AssertionError("invalid application key accepted");}catch(DirectCloudApi.Failure expected){require(expected.getMessage().contains("getCode")&&expected.getMessage().contains("Secret"));}
  try{DirectCloudApi.starApplicationResult(new JSONObject().put("state",0).put("desc",new JSONObject().put("message","fixture-private-response")),"getToken","token");throw new AssertionError("invalid application token accepted");}catch(DirectCloudApi.Failure expected){require(expected.getMessage().contains("getToken")&&!expected.getMessage().contains("fixture-private-response"));}
  okhttp3.Request request=DirectCloudApi.starLoginRequest("synthetic-app-token","user","password","1234","fixture-sid","abc");
  require("POST".equals(request.method())&&"https://id.starline.ru/apiV3/user/login".equals(request.url().toString())&&"synthetic-app-token".equals(request.header("token"))&&request.url().query()==null);
  okhttp3.FormBody body=(okhttp3.FormBody)request.body();java.util.Map<String,String> fields=new java.util.HashMap<>();
  for(int i=0;i<body.size();i++)fields.put(body.name(i),body.value(i));
  require("user".equals(fields.get("login"))&&"5baa61e4c9b93f3f0682250b6cf8331b7ee68fd8".equals(fields.get("pass"))&&"1234".equals(fields.get("smsCode"))&&"fixture-sid".equals(fields.get("captchaSid"))&&"abc".equals(fields.get("captchaCode"))&&!fields.containsKey("token"));
  require("mfa".equals(DirectCloudApi.starLoginResponse(new JSONObject("{\"state\":0,\"desc\":{\"message\":\"Need confirmation\"}}")).type));
  require("complete".equals(DirectCloudApi.starLoginResponse(new JSONObject("{\"state\":1,\"desc\":{\"user_token\":\"synthetic-slid\"}}")).type));
  require("captcha".equals(DirectCloudApi.starLoginResponse(new JSONObject("{\"state\":0,\"desc\":{\"captchaSid\":\"fixture\",\"captchaImg\":\"http://id.starline.ru/apiV3/captcha/fixture\"}}")).type));
  try{DirectCloudApi.starLoginResponse(new JSONObject("{\"state\":0,\"desc\":{\"captchaSid\":\"fixture\",\"captchaImg\":\"https://example.invalid/apiV3/captcha/fixture\"}}"));throw new AssertionError("foreign CAPTCHA accepted");}catch(DirectCloudApi.Failure expected){}
 }
 static JSONObject haSample(Object value,String unit,String quality,long at)throws Exception{
  return new JSONObject().put("value",value).put("unit",unit==null?JSONObject.NULL:unit).put("quality",quality)
    .put("ha_observed_at",java.time.Instant.ofEpochMilli(at).toString()).put("vehicle_measured_at",JSONObject.NULL);
 }
 static void haTecelPhaseChecks()throws Exception{
  long now=1797760000000L;
  JSONObject nativeCaps=new JSONObject().put("vehicle_data_available",true).put("tecel_session_independent",true);
  JSONObject observedOff=haSample(false,null,"unverified",now-1000);
  JSONObject observedOn=haSample(true,null,"unverified",now-1000);
  JSONObject transition=haSample(JSONObject.NULL,null,"unknown",now-1000);
  JSONObject fields=new JSONObject().put("connection",observedOff).put("engine_running",observedOff)
    .put("remote_start_session",observedOff).put("remote_start_phase",haSample("off",null,"unverified",now-1000));
  AutostartState stopped=RakApiVehicle.autostart(fields,nativeCaps,now);
  require(stopped.connected&&stopped.phase==AutostartState.Phase.OFF&&stopped.action(true)==AutostartState.START);
  require(RakApiVehicle.autostart(fields,nativeCaps,now).active==Boolean.FALSE);
  fields.put("remote_start_readiness",haSample("blocked",null,"unverified",now-1000));
  require(RakApiVehicle.autostart(fields,nativeCaps,now).action(true)==AutostartState.NONE);
  fields.put("remote_start_readiness",haSample("ready",null,"unverified",now-1000));
  fields.put("remote_start_phase",haSample("starting",null,"unverified",now-1000)).put("remote_start_session",transition);
  fields.put("remote_start_remaining_minutes",haSample(19,"min","unverified",now-2000));
  AutostartState pending=RakApiVehicle.autostart(fields,nativeCaps,now);
  require(pending.phase==AutostartState.Phase.STARTING&&pending.active==null&&pending.minutes==null&&pending.action(true)==AutostartState.NONE);
  require(!RakApiVehicle.phaseMatchesCommand(fields,"autolaunch_on",now));
  fields.put("remote_start_phase",haSample("on",null,"unverified",now-1000)).put("remote_start_session",observedOn);
  fields.put("remote_start_remaining_seconds",haSample(520,"s","unverified",now-1000));
  fields.put("remote_start_until",haSample(java.time.Instant.ofEpochMilli(now+520000).toString(),null,"unverified",now-1000));
  AutostartState active=RakApiVehicle.autostart(fields,nativeCaps,now);
  require(active.phase==AutostartState.Phase.ON&&Boolean.TRUE.equals(active.active)&&active.action(true)==AutostartState.STOP);
  require(active.seconds==null&&Integer.valueOf(19).equals(active.minutes)&&!RakApiVehicle.autostartExtend(fields,now));
  require(RakApiVehicle.phaseMatchesCommand(fields,"autolaunch_on",now)&&!RakApiVehicle.phaseMatchesCommand(fields,"autolaunch_off",now));
  JSONObject granted=new JSONObject(nativeCaps.toString()).put("commands_available",true)
    .put("permissions",new JSONArray().put("vehicle.read").put("command.autolaunch_extend"))
    .put("additional_action_catalog_version",1).put("additional_actions",new JSONArray().put(new JSONObject()
        .put("id","autolaunch_extend").put("available",true)));
  require(RakApiVehicle.autostartExtend(fields,granted,now));
  JSONObject none=new JSONObject().put("value",JSONObject.NULL).put("quality","unavailable")
    .put("ha_observed_at",JSONObject.NULL).put("vehicle_measured_at",JSONObject.NULL);
  JSONObject quiet=new JSONObject(fields.toString()).put("remote_start_phase",none).put("remote_start_session",none);
  quiet.put("remote_start_remaining_minutes",haSample(1,"min","unverified",now-1000).put("tecel_active_timer",true));
  require(RakApiVehicle.autostart(quiet,granted,now).activeMinuteTimer()&&RakApiVehicle.autostartExtend(quiet,granted,now)
    &&RakApiVehicle.autostart(quiet,granted,now).action(true)!=AutostartState.STOP);
  quiet.put("remote_start_remaining_minutes",haSample(16,"min","stale",now-180000).put("tecel_active_timer",true));
  require(Integer.valueOf(13).equals(RakApiVehicle.autostart(quiet,granted,now).minutes)&&RakApiVehicle.autostartExtend(quiet,granted,now));
  quiet.getJSONObject("remote_start_remaining_minutes").remove("tecel_active_timer");
  require(!RakApiVehicle.autostartExtend(quiet,granted,now));
  fields.put("remote_start_remaining_minutes",haSample(19,"min","unverified",now-121000));
  require(RakApiVehicle.autostart(fields,nativeCaps,now).minutes==null);
  fields.put("remote_start_session",haSample(true,null,"unverified",now-999));
  require(RakApiVehicle.autostart(fields,nativeCaps,now).phase==AutostartState.Phase.UNKNOWN);
  fields.put("remote_start_session",observedOff);
  AutostartState contradiction=RakApiVehicle.autostart(fields,nativeCaps,now);
  require(contradiction.phase==AutostartState.Phase.UNKNOWN&&contradiction.action(true)==AutostartState.NONE);
  fields.put("remote_start_phase",haSample("starting",null,"unverified",now-1000)).put("remote_start_session",observedOn);
  require(RakApiVehicle.autostart(fields,nativeCaps,now).phase==AutostartState.Phase.UNKNOWN);
  fields.put("remote_start_phase",haSample("on",null,"unverified",now-1000)).put("remote_start_session",observedOn);
  fields.getJSONObject("remote_start_phase").put("vehicle_measured_at",java.time.Instant.ofEpochMilli(now-121000).toString());
  require(RakApiVehicle.autostart(fields,nativeCaps,now).phase==AutostartState.Phase.UNKNOWN);
  fields.put("remote_start_phase",haSample("on",null,"unverified",now+1))
    .put("remote_start_session",haSample(true,null,"unverified",now+1));
  require(RakApiVehicle.autostart(fields,nativeCaps,now).phase==AutostartState.Phase.UNKNOWN);
  fields.put("remote_start_phase",haSample("on",null,"unverified",now-121000))
    .put("remote_start_session",haSample(true,null,"unverified",now-121000));
  require(RakApiVehicle.autostart(fields,nativeCaps,now).phase==AutostartState.Phase.UNKNOWN);
  fields.put("remote_start_phase",haSample("on_extra",null,"unverified",now-1000)).put("remote_start_session",observedOn);
  require(!RakApiVehicle.phaseMatchesCommand(fields,"autolaunch_on",now));
  JSONObject adapterCaps=new JSONObject().put("vehicle_data_available",true).put("commands_available",true)
    .put("tecel_session_independent",true).put("permissions",new org.json.JSONArray().put("command.start"))
    .put("manual_command_actions",new org.json.JSONArray().put("start"));
  JSONObject cleared=new JSONObject().put("value",JSONObject.NULL).put("quality","unavailable").put("ha_observed_at",JSONObject.NULL)
    .put("vehicle_measured_at",JSONObject.NULL);
  JSONObject sleeping=new JSONObject().put("engine_running",observedOff).put("connection",observedOff)
    .put("remote_start_phase",cleared).put("remote_start_session",cleared);
  AutostartState manual=RakApiVehicle.autostart(sleeping,adapterCaps,now);
  require(manual.phase==AutostartState.Phase.UNKNOWN&&manual.active==null&&manual.seconds==null
    &&manual.minutes==null&&manual.action(true)==AutostartState.START&&!RakApiVehicle.autostartExtend(sleeping,adapterCaps,now));
  adapterCaps.put("vehicle_data_available",false);
  require(RakApiVehicle.autostart(sleeping,adapterCaps,now).action(true)==AutostartState.NONE);
  adapterCaps.put("vehicle_data_available",true).put("tecel_session_independent",false);
  require(RakApiVehicle.autostart(sleeping,adapterCaps,now).action(true)==AutostartState.NONE);
  adapterCaps.put("tecel_session_independent",true);
  sleeping.put("engine_running",haSample(false,null,"unverified",now-121000));
  require(RakApiVehicle.autostart(sleeping,adapterCaps,now).action(true)==AutostartState.NONE);
  sleeping.put("engine_running",observedOff).put("remote_start_phase",haSample("on",null,"unverified",now-1000))
    .put("remote_start_session",observedOff);
  require(RakApiVehicle.autostart(sleeping,adapterCaps,now).action(true)==AutostartState.NONE);
  sleeping.put("remote_start_phase",haSample("starting",null,"unverified",now-1000))
    .put("remote_start_session",transition);
  require(RakApiVehicle.autostart(sleeping,adapterCaps,now).action(true)==AutostartState.NONE);
  JSONObject zontCaps=new JSONObject().put("vehicle_data_available",true);
  fields.put("connection",observedOn).put("remote_start_phase",haSample("on",null,"unverified",now-1000)).put("remote_start_session",observedOn);
  AutostartState zont=RakApiVehicle.autostart(fields,zontCaps,now);
  require(zont.phase==AutostartState.Phase.ON&&Integer.valueOf(520).equals(zont.seconds)&&zont.minutes==null
    &&RakApiVehicle.autostartExtend(fields,zontCaps,now));
  fields.put("connection",observedOff);
  require(!RakApiVehicle.autostart(fields,zontCaps,now).connected&&!RakApiVehicle.autostartExtend(fields,zontCaps,now));
  fields.put("connection",observedOn).put("remote_start_phase",haSample("starting",null,"unverified",now-1000))
    .put("remote_start_session",transition);
  require(RakApiVehicle.autostart(fields,zontCaps,now).phase==AutostartState.Phase.STARTING
    &&!RakApiVehicle.autostartExtend(fields,zontCaps,now));
  fields.put("remote_start_phase",haSample("off",null,"unverified",now-1000)).put("remote_start_session",observedOff)
    .put("remote_start_readiness",haSample("blocked",null,"unverified",now-1000));
  require(RakApiVehicle.autostart(fields,zontCaps,now).action()==AutostartState.NONE);
  fields.put("remote_start_readiness",haSample(JSONObject.NULL,null,"unknown",now-1000));
  require(RakApiVehicle.autostart(fields,zontCaps,now).action()==AutostartState.START
    &&RakApiVehicle.autostart(fields,zontCaps,now).readiness==AutostartState.Readiness.LEGACY);
  fields.remove("remote_start_readiness");
  fields.put("remote_start_session",observedOn);
  fields.remove("remote_start_phase");
  fields.put("connection",observedOn);
  require(RakApiVehicle.autostart(fields,nativeCaps,now).phase==AutostartState.Phase.ON
    &&Integer.valueOf(520).equals(RakApiVehicle.autostart(fields,nativeCaps,now).seconds));
 }
 static void run()throws Exception{
  JSONArray listed=new JSONArray().put(new JSONObject().put("device_id",17)).put(new JSONObject().put("device_id",29)).put(new JSONObject().put("device_id",29));
  require(TecelClient.watchTarget(listed,"").length()==0&&TecelClient.watchTarget(listed,"999").length()==0);
  require(TecelClient.watchTarget(listed,"29").length()==1&&TecelClient.watchTarget(listed,"29").getLong(0)==29);
  require(DirectCloudApi.selectedRow("",17)&&DirectCloudApi.selectedRow("17",17)&&!DirectCloudApi.selectedRow("17",29));

  JSONObject oldCache=new JSONObject("{\"rpm\":900,\"geo\":{\"lat\":1,\"lon\":2},\"guard\":\"SafeGuardOn\"}");
  require(TecelModel.changedCacheFields(oldCache,new JSONObject("{\"rpm\":900.0,\"geo\":{\"lon\":2}}")).length()==0);
  JSONObject delta=TecelModel.changedCacheFields(oldCache,new JSONObject("{\"rpm\":null,\"geo\":{\"lat\":1,\"lon\":3}}"));
  require(delta.has("rpm")&&delta.isNull("rpm")&&delta.getJSONObject("geo").length()==1&&delta.getJSONObject("geo").getInt("lon")==3);
  SyntheticProviderRouteChecks.run();
  WidgetFieldViewChecks.run();
  TecelFieldOrderChecks.run();
  StarlineFieldMergeTest.run();
  ExternalCommandClockChecks.run();
  HaWidgetPollWindowChecks.run();WidgetReadDeadlineChecks.run();
  ZontGpsChecks.run();
  TecelRetainedStartChecks.run();
   haTecelPhaseChecks();
  pandoraAuthChecks();starlineAuthChecks();ProviderTransportChecks.run();
  ProviderConfig empty=ProviderConfig.parse("{}");require(empty.configured("starline")&&!empty.configured("zont")&&empty.configured("pandora"));
  ProviderConfig identity=ProviderConfig.parse("{\"STARLINE_APP_ID\":\"fixture-id\",\"STARLINE_APP_SECRET\":\"fixture-secret\",\"ZONT_CLIENT_EMAIL\":\"dev@example.invalid\"}");
  require(identity.configured("starline")&&identity.configured("zont")&&identity.value("STARLINE_APP_ID").isEmpty()&&identity.value("STARLINE_APP_SECRET").isEmpty());
  require(ExternalSettings.validKey("fixture-id")&&ExternalSettings.validKey("fixture-secret")&&!ExternalSettings.validKey("")&&!ExternalSettings.validKey("bad key"));
  require(!ProviderConfig.parse("{\"ZONT_CLIENT_EMAIL\":\"not-an-email\"}").configured("zont"));
  DirectCloudModel.Vehicle star=DirectCloudModel.starline(new JSONObject("{\"device_id\":12,\"status\":1,\"functions\":[\"state\"],\"controls\":[{\"type\":\"arm\"},{\"type\":\"ign_start\"},{\"type\":\"ign_stop\"}],\"car_state\":{\"arm\":true,\"ign\":false,\"r_start\":false},\"battery\":12.6}"),true);
  require("Close".equals(star.state.opt("central_lock"))&&"derived_from_guard".equals(star.state.opt("central_lock_source")));
  require(star.commands.contains("guard_off")&&!star.state.has("rpm")&&Boolean.FALSE.equals(star.state.opt("engine_running")));
  DirectCloudModel.Vehicle separate=DirectCloudModel.starline(new JSONObject().put("device_id",12).put("status",1)
   .put("car_state",new JSONObject().put("run",true).put("ign",true).put("neutral",2)),true);
  require("EngineOn".equals(separate.state.optString("ignition_switch"))&&Boolean.TRUE.equals(separate.state.opt("engine_running"))
   &&!separate.state.has("remote_start")&&!separate.state.has("program_neutral"));
  JSONObject detail=new JSONObject().put("data",new JSONObject().put("device_id","12").put("status",1).put("activity_ts",1797675689L)
   .put("state",new JSONObject().put("run",true).put("ign",true).put("r_start",true).put("neutral",false)
    .put("r_start_timer",520).put("ts",1797675689L)));
  DirectCloudModel.Vehicle projected=DirectCloudModel.starlineDetail(star,detail,1797675690000L);
  require(projected!=null&&Boolean.TRUE.equals(projected.state.opt("remote_start"))
   &&Boolean.FALSE.equals(projected.state.opt("program_neutral"))&&projected.state.optInt("starline_timer_raw",-1)==520
   &&projected.commands.equals(star.commands));
  DirectCloudModel.Vehicle delayed=DirectCloudModel.starline(new JSONObject().put("device_id",12).put("status",1)
   .put("ts_activity",1797675688L).put("car_state",new JSONObject().put("r_start",false)),false);
  DirectCloudModel.Vehicle reconciled=DirectCloudModel.reconcileStarline(projected,delayed);
  require(Boolean.TRUE.equals(reconciled.state.opt("remote_start"))&&reconciled.commands.isEmpty());
  detail.getJSONObject("data").put("device_id","13");
  require(DirectCloudModel.starlineDetail(star,detail,1797675690000L)==null);
  require(DirectCloudModel.starline(new JSONObject("{\"device_id\":12,\"status\":1,\"functions\":[\"state\"],\"car_state\":{\"arm\":true}}"),false).commands.isEmpty());
  DirectCloudModel.Vehicle starCatalog=DirectCloudModel.starline(new JSONObject("{\"device_id\":12,\"status\":1,\"functions\":[\"state\",\"controls\"],\"controls\":{\"disarm_trunk\":{\"title\":\"Trunk\"},\"poke\":{\"title\":\"Search\"}},\"car_state\":{\"arm\":false}}"),true);
  require(starCatalog.commands.contains("trunk_open")&&starCatalog.commands.contains("search_on"));
  DirectCloudModel.Vehicle starStringCatalog=DirectCloudModel.starline(new JSONObject("{\"device_id\":12,\"status\":1,\"functions\":[\"state\",\"controls\"],\"controls\":[\"disarm_trunk\",\"poke\"],\"car_state\":{\"arm\":false}}"),true);
  require(starStringCatalog.commands.contains("trunk_open")&&starStringCatalog.commands.contains("search_on"));
  DirectCloudModel.Vehicle zont=DirectCloudModel.zont(new JSONObject("{\"id\":12,\"devtype\":\"ZTC-700\",\"io\":{\"guard-state\":\"disabled\",\"engine-state\":false,\"auto-ignition\":{\"available\":true}}}"),new JSONObject("{\"online\":true}"));
  require("Open".equals(zont.state.opt("central_lock"))&&Boolean.FALSE.equals(zont.state.opt("engine_running"))&&zont.commands.contains("autolaunch_on")&&!zont.state.has("remote_start"));
  require(DirectCloudModel.zont(new JSONObject("{\"id\":12,\"widget_type\":\"heating\"}"),new JSONObject())==null);
  DirectCloudModel.Vehicle pandora=DirectCloudModel.pandora(new JSONObject("{\"id\":12,\"type\":\"alarm\",\"features\":{\"autostart\":1}}"),new JSONObject("{\"online\":1,\"bit_state_1\":\"2097157\",\"engine_rpm\":\"800\"}"));
  require("Close".equals(pandora.state.opt("central_lock"))&&"Open".equals(pandora.state.opt("driver_door"))&&pandora.state.getDouble("rpm")==800);
  require(pandora.commands.contains("autolaunch_off")&&!pandora.state.has("hood")==false);
  require(!DirectCloudModel.pandora(new JSONObject("{\"id\":12,\"type\":\"alarm\"}"),new JSONObject("{\"online\":1}")).state.has("guard"));
  DirectCloudModel.Vehicle timed=DirectCloudModel.pandora(new JSONObject().put("id",12).put("type","alarm"),new JSONObject().put("online",1).put("state_utc",1000).put("engine_rpm",800).put("can",new JSONObject().put("engine_rpm",900)),new JSONObject().put("online",1100).put("command",1050));
  require(timed.state.getDouble("rpm")==900&&timed.state.getLong("provider_state_at")==1000000&&timed.state.getLong("provider_online_at")==1100000);
  require(DirectCloudModel.pandoraFresh(timed,1100000)&&!DirectCloudModel.pandoraFresh(timed,1300000)&&!DirectCloudModel.pandoraFresh(pandora,1100000));
  require(DirectCloudModel.measuredAt(timed,"pandora","speed",1100000)==1000000&&DirectCloudModel.measuredAt(timed,"pandora","connection",1100000)==1100000);
  JSONObject history=new JSONObject("{\"ok\":true,\"ztc_state\":{\"voltage\":[[1000,12.1],[-60,12.6]]}}");
  require(DirectCloudModel.zontVoltage(history,1100000).getDouble("value")==12.6&&DirectCloudModel.zontVoltage(history,1100000).getLong("at")==1060000);
  require(DirectCloudModel.zontVoltage(history,1800000)==null); // both dated samples have expired
  JSONObject currentVoltage=DirectCloudModel.zontVoltage(history,1000000);
  require(currentVoltage!=null&&currentVoltage.getDouble("value")==12.1&&currentVoltage.getLong("at")==1000000); // future row cannot erase valid earlier
  require(DirectCloudModel.zontVoltage(new JSONObject("{\"ok\":true,\"ztc_state\":{\"voltage\":[[1060,12.6]]}}"),1000000)==null);
  require(DirectCloudModel.zontVoltage(new JSONObject("{\"ok\":true,\"ztc_state\":{\"voltage\":[[-60,12.6]]}}"),1100000)==null);
  JSONObject obd=DirectCloudModel.starlineObd(new JSONObject("{\"data\":{\"device_id\":12,\"obd\":{\"fuel_litres\":23,\"fuel_percent\":45,\"mileage\":12345,\"ts\":1000}}}"),"12",1100000);
  require(obd.getDouble("fuel_level")==23&&obd.getDouble("fuel_percent")==45&&obd.getLong("starline_obd_at")==1000000);
  require(DirectCloudModel.starlineObd(new JSONObject("{\"data\":{\"device_id\":13,\"obd\":{\"ts\":1000}}}"),"12",1100000)==null);
  DirectCloudModel.Vehicle dvr=DirectCloudModel.starline(new JSONObject("{\"device_id\":12,\"status\":1,\"functions\":[\"state\"],\"controls\":[\"dvr\"],\"car_state\":{}}"),true);
  require(DirectCloudModel.starlineCommand(dvr,"video_on").getInt("dvr")==1&&DirectCloudModel.starlineCommand(dvr,"video_off").getInt("dvr")==0);
  require(DirectCloudModel.starlineCommand(star,"guard_off").getInt("arm")==0);
  require(DirectCloudModel.starlineCommand(star,"autolaunch_on").getInt("ign_start")==1&&DirectCloudModel.starlineCommand(star,"autolaunch_off").getInt("ign_stop")==1);
  require(Boolean.FALSE.equals(star.state.opt("remote_start"))&&Boolean.FALSE.equals(star.state.opt("engine_running")));
  require(DirectCloudModel.starlineFresh(1000000,1100000)&&!DirectCloudModel.starlineFresh(1000000,1800000)&&!DirectCloudModel.starlineFresh(0,1100000));
  JSONObject raw=new JSONObject("{\"functions\":[\"state\"],\"car_state\":{\"arm\":false},\"controls\":{\"arm_stop\":{\"title\":\"fixture\"}}}");require(DirectCloudModel.starlineControls(raw,true).size()==1&&"arm_stop".equals(DirectCloudModel.starlineControls(raw,true).get("guard_off"))&&DirectCloudModel.starlineControls(raw,false).isEmpty());raw.remove("controls");require(DirectCloudModel.starlineControls(raw,true).isEmpty());
  require("enabled".equals(DirectCloudModel.zontCommand("12","guard_on").getString("value")));
  require(DirectCloudModel.pandoraCommand("autolaunch_off")==8);
  require(star.commands.contains("autolaunch_extend")&&!DirectCloudModel.extendAllowed(star,1000000));
  DirectCloudModel.Vehicle active=DirectCloudModel.starline(new JSONObject("{\"device_id\":12,\"status\":1,\"functions\":[\"state\"],\"controls\":[{\"type\":\"ign_start\"},{\"type\":\"disarm_trunk\"},{\"type\":\"poke\"},{\"type\":\"webasto\"}],\"car_state\":{\"r_start\":true}}"),true);
  require(DirectCloudModel.extendAllowed(active,1000000)&&!active.commands.contains("search_off"));
  active.state.put("starline_state_at",1000000L);
  active.state.getJSONObject("starline_field_at").put("remote_start",1000000L);
  DirectCloudModel.Vehicle extend=new DirectCloudModel.Vehicle(active.id,active.name,active.state,active.commands,active.starControls,1000000L);
  require(!DirectCloudModel.extendCommandAllowed(extend,DirectCloudModel.STARLINE,1001000L,1000L));
  extend.state.put("starline_timer_observed",1000L).put("starline_timer_deadline_elapsed",22000L);
  require(DirectCloudModel.extendCommandAllowed(extend,DirectCloudModel.STARLINE,1001000L,1000L));
  require(!DirectCloudModel.extendCommandAllowed(extend,DirectCloudModel.STARLINE,1002000L,2000L));
  require(!DirectCloudModel.extendCommandAllowed(extend,DirectCloudModel.STARLINE,1013000L,13000L));
  require(DirectCloudModel.starlineCommand(active,"autolaunch_extend").getInt("ign_start")==1);
  require(DirectCloudModel.starlineCommand(active,"trunk_open").getInt("disarm_trunk")==1);
  require(DirectCloudModel.starlineCommand(active,"search_on").getInt("poke")==1);
  require(DirectCloudModel.starlineCommand(active,"heater_off").getInt("webasto")==0);
  DirectCloudModel.Vehicle timer=DirectCloudModel.zont(new JSONObject("{\"id\":12,\"devtype\":\"ZTC-700\",\"firmware_version\":[1,236],\"io\":{\"engine-state\":true,\"auto-ignition\":{\"available\":true,\"state\":\"enabled\",\"current_mode\":{\"engine\":true},\"until\":1250},\"webasto\":false}}"),new JSONObject("{\"online\":true}"));
  require(DirectCloudModel.zontExtension(timer,1000000).getJSONObject("value").getInt("time")==300);
  require(!DirectCloudModel.extendAllowed(timer,1300000)&&!timer.commands.contains("search_off"));
  JSONObject modernHeaterRaw=new JSONObject("{\"id\":12,\"devtype\":\"ZTC-700\",\"io\":{\"engine-state\":false,\"auto-ignition\":{\"available\":true,\"state\":\"disabled\",\"configuration\":{\"engine\":true,\"webasto\":true},\"current_mode\":{\"engine\":false,\"webasto\":false}}}}");
  require(!DirectCloudModel.extendAllowed(timer,950000));
  DirectCloudModel.Vehicle combined=DirectCloudModel.zont(new JSONObject("{\"id\":12,\"devtype\":\"ZTC-700\",\"firmware_version\":[1,241],\"io\":{\"siren\":false,\"engine-state\":false,\"auto-ignition\":{\"available\":true,\"state\":\"disabled\",\"configuration\":{\"engine\":true,\"webasto\":true}}}}"),new JSONObject("{\"online\":true}"));
  require(DirectCloudModel.zontExtraAllowed(combined,"autolaunch_combined")&&"enabled".equals(DirectCloudModel.zontExtraCommand(combined,"autolaunch_combined").getJSONObject("value").getString("state")));
  require(DirectCloudModel.zontExtraCommand(combined,"siren_on").getBoolean("value")&&!DirectCloudModel.zontExtraCommand(combined,"siren_off").getBoolean("value"));
  JSONObject modernOnline=new JSONObject("{\"online\":true}");
  DirectCloudModel.Vehicle heater=DirectCloudModel.zont(modernHeaterRaw,modernOnline);
  require(DirectCloudModel.zontHeaterAllowed(heater,"heater_on")&&!DirectCloudModel.zontHeaterAllowed(heater,"heater_off"));
  require("webasto".equals(DirectCloudModel.zontHeaterCommand(heater,"heater_on").getJSONObject("value").getString("state")));
  JSONObject heaterIo=modernHeaterRaw.getJSONObject("io"),heaterAuto=heaterIo.getJSONObject("auto-ignition");
  heaterAuto.put("state","webasto");heaterAuto.getJSONObject("current_mode").put("webasto",true);
  heater=DirectCloudModel.zont(modernHeaterRaw,modernOnline);
  require(DirectCloudModel.zontHeaterAllowed(heater,"heater_off")&&"disabled".equals(DirectCloudModel.zontHeaterCommand(heater,"heater_off").getJSONObject("value").getString("state")));
  heaterAuto.getJSONObject("current_mode").put("engine",true);
  heater=DirectCloudModel.zont(modernHeaterRaw,modernOnline);
  require(!DirectCloudModel.zontHeaterAllowed(heater,"heater_on")&&!DirectCloudModel.zontHeaterAllowed(heater,"heater_off"));
  DirectCloudModel.Vehicle legacyHeater=DirectCloudModel.zont(new JSONObject("{\"id\":12,\"devtype\":\"ZTC-100\",\"io\":{\"webasto\":true}}"),modernOnline);
  require(!DirectCloudModel.zontHeaterCommand(legacyHeater,"heater_off").getBoolean("value"));
  require(DirectCloudModel.pandoraCommand("autolaunch_extend")==4&&DirectCloudModel.pandoraCommand("trunk_open")==35&&DirectCloudModel.pandoraCommand("search_on")==23&&DirectCloudModel.pandoraCommand("heater_on")==21&&DirectCloudModel.pandoraCommand("heater_off")==22);
  require(ExtraVehicleActions.parse("[\"heater_off\",\"bad\",\"trunk_open\",\"heater_off\"]").equals(java.util.Arrays.asList("heater_off","trunk_open")));
  JSONObject caps=new JSONObject("{\"additional_action_catalog_version\":1,\"commands_available\":true,\"permissions\":[\"vehicle.read\",\"command.autolaunch_extend\"],\"additional_actions\":[{\"id\":\"autolaunch_extend\",\"available\":false},{\"id\":\"trunk_open\",\"available\":true}]}");
  require(RakApiVehicle.additionalCatalog(caps,"autolaunch_extend",false)&&!RakApiVehicle.additionalCatalog(caps,"autolaunch_extend",true)&&!RakApiVehicle.additionalCatalog(caps,"trunk_open",false));
  caps.getJSONArray("additional_actions").getJSONObject(0).put("available",true);
  require(RakApiVehicle.additionalCatalog(caps,"autolaunch_extend",true));
  caps.getJSONArray("additional_actions").put(new JSONObject().put("id","autolaunch_extend").put("available",true));
  require(!RakApiVehicle.additionalCatalog(caps,"autolaunch_extend",true));
  haTelemetryChecks();
 }
 static void haTelemetryChecks()throws Exception{
  JSONObject online=new JSONObject().put("online",true);
  JSONObject auto=new JSONObject().put("available",true).put("state","enabled").put("current_mode",new JSONObject().put("engine",true));
  JSONObject zontRaw=new JSONObject().put("id",12).put("devtype","ZTC-700").put("io",new JSONObject().put("auto-ignition",auto).put("engine-state",false));
  DirectCloudModel.Vehicle zontQueued=DirectCloudModel.zont(zontRaw,online);
  require(Boolean.TRUE.equals(zontQueued.state.opt("remote_start"))&&Boolean.FALSE.equals(zontQueued.state.opt("engine_running")));
  String zont=DirectCloudModel.ZONT,pandora=DirectCloudModel.PANDORA,starline=DirectCloudModel.STARLINE;
  if(!"on".equals(WidgetExternal.observation(zontQueued,zont,2)))throw new AssertionError("ZONT session mode is distinct from physical engine");
  auto.put("state","disabled");
  // The actual ZONT IO read attaches local receipt clocks independently. A raw
  // normalization without these clocks is display-only, not command evidence.
  DirectCloudModel.Vehicle zontIdle=DirectCloudModel.reconcileZont(null,zontRaw,online,900);
  auto.put("state","enabled");
  zontQueued=DirectCloudModel.reconcileZont(zontIdle,zontRaw,online,1500);
  zontRaw.getJSONObject("io").put("engine-state",true);
  DirectCloudModel.Vehicle zontUndated=DirectCloudModel.zont(zontRaw,online);
  DirectCloudModel.Vehicle zontBeforeDispatch=DirectCloudModel.reconcileZont(zontIdle,zontRaw,online,999);
  DirectCloudModel.Vehicle zontRunning=DirectCloudModel.reconcileZont(zontQueued,zontRaw,online,1800);
  require(!WidgetExternal.observedTransition(zontIdle,zontQueued,zont,2,1000,2000));
  require(!WidgetExternal.observedTransition(zontIdle,zontUndated,zont,2,1000,2000));
  require(!WidgetExternal.observedTransition(zontIdle,zontBeforeDispatch,zont,2,1000,2000));
  require(WidgetExternal.observedTransition(zontIdle,zontRunning,zont,2,1000,2000));
  require(!WidgetExternal.observedTransition(zontIdle,zontRunning,zont,2,1000,1000));
  require(!WidgetExternal.observedTransition(zontIdle,DirectCloudModel.reconcileZont(zontRunning,zontRaw,new JSONObject().put("online",false),1900),zont,2,1000,2000));
  // These two normalized fields carry different facts under StarLine.
  JSONObject rawStar=new JSONObject().put("device_id",12).put("status",1)
      .put("functions",new org.json.JSONArray().put("state")).put("car_state",new JSONObject().put("r_start",true));
  DirectCloudModel.Vehicle starStarted=DirectCloudModel.starline(rawStar,true);
  require("on".equals(WidgetExternal.observation(starStarted,starline,2))&&"unknown".equals(WidgetExternal.engine(starStarted)));

  JSONObject pRaw=new JSONObject().put("id",12).put("type","alarm");
  JSONObject pOld=new JSONObject().put("online",1).put("bit_state_1","0").put("state_utc",1000);
  DirectCloudModel.Vehicle pBefore=DirectCloudModel.pandora(pRaw,pOld);
  DirectCloudModel.Vehicle pMixed=DirectCloudModel.pandora(pRaw,new JSONObject().put("online",1).put("bit_state_1","20").put("state_utc",1100));
  pMixed.state.put("provider_field_at",new JSONObject().put("bit_state_1",1000000));
  require(!WidgetExternal.observedTransition(pBefore,pMixed,pandora,2,1050000,1101000));
  pMixed.state.getJSONObject("provider_field_at").put("bit_state_1",1100000);
  require(WidgetExternal.observedTransition(pBefore,pMixed,pandora,2,1050000,1101000));
  JSONObject plain=new JSONObject();
  JSONObject rpm=new JSONObject().put("value",0).put("quality","unverified").put("ha_observed_at",java.time.Instant.now().minusSeconds(10).toString());
  JSONObject engine=new JSONObject().put("value",true).put("quality","unverified").put("ha_observed_at",java.time.Instant.now().minusSeconds(8).toString());
  JSONObject zontHa=new JSONObject().put("rpm",rpm).put("engine_running",engine);
  require("engine_running".equals(RakApiVehicle.engineField(plain,zontHa)));
  require("on".equals(ProfileWidgetRead.haSnapshot(zontHa,plain).engine));
  engine.put("vehicle_measured_at","2026-01-01T09:00:00Z");
  require("rpm".equals(RakApiVehicle.engineField(plain,zontHa)));
  require("off".equals(ProfileWidgetRead.haSnapshot(zontHa,plain).engine));
  require("2026-01-01T09:00:00Z".equals(RakApiVehicle.presentation("engine_running",engine).getString("vehicle_measured_at")));
  require(!RakApiVehicle.presentation("engine_running",engine).has("source_packet_at"));
  engine.put("source_packet_at",JSONObject.NULL);
  require("invalid".equals(RakApiVehicle.sourcePacket(RakApiVehicle.presentation("engine_running",engine))));
  engine.put("source_packet_at","2026-01-01T08:59:59Z");
  require("2026-01-01T08:59:59Z".equals(RakApiVehicle.sourcePacket(RakApiVehicle.presentation("engine_running",engine))));
  engine.remove("source_packet_at");engine.remove("vehicle_measured_at");
  JSONObject starHa=new JSONObject().put("rpm",rpm).put("remote_start",engine);
  require("remote_start".equals(RakApiVehicle.engineField(plain,starHa)));
  require("off".equals(ProfileWidgetRead.haSnapshot(starHa,plain).engine)&&"on".equals(ProfileWidgetRead.haSnapshot(starHa,plain).remote));
  starHa.put("remote_start",new JSONObject().put("value",JSONObject.NULL).put("quality","unavailable"));
  require("remote_start".equals(RakApiVehicle.engineField(plain,starHa))&&"unknown".equals(ProfileWidgetRead.haSnapshot(starHa,plain).remote));
  JSONObject next=new JSONObject().put("connection",engine).put("engine_running",engine).put("remote_start_session",engine)
   .put("remote_start_remaining_seconds",new JSONObject().put("value",500).put("unit","s").put("quality","unverified").put("ha_observed_at",java.time.Instant.now().toString()));
  AutostartState session=RakApiVehicle.autostart(next,System.currentTimeMillis());
  require(Boolean.TRUE.equals(session.running)&&Boolean.TRUE.equals(session.active)&&session.seconds!=null&&session.seconds>490&&session.action()==AutostartState.STOP);
  require(RakApiVehicle.autostartExtend(next,System.currentTimeMillis()));
  JSONObject verifiedTimer=next.optJSONObject("remote_start_remaining_seconds");
  next.remove("remote_start_remaining_seconds");
  require(!RakApiVehicle.autostartExtend(next,System.currentTimeMillis()));
  next.put("remote_start_remaining_seconds",verifiedTimer);
  next.put("remote_start_session",new JSONObject().put("value",JSONObject.NULL).put("quality","unavailable")).put("remote_start",engine);
  session=RakApiVehicle.autostart(next,System.currentTimeMillis());
  require(Boolean.TRUE.equals(session.running)&&session.active==null&&session.seconds==null&&session.action()==AutostartState.NONE);
 }
}
