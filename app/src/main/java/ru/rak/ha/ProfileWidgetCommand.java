package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import org.json.JSONObject;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** One foreground-confirmed command to an explicit profile. No command is queued in WorkManager. */
final class ProfileWidgetCommand {
 private static final String BARRIER="profile_widget_command_until",BARRIER_ELAPSED="profile_widget_ha_elapsed_deadline";
 private ProfileWidgetCommand(){}
 static boolean supported(ProfileWidgetRead.Route route){return route!=null&&OnlineSettings.validSource(route.source);}
 static boolean busy(Context c){SharedPreferences prefs=SecureStorage.prefs(c);
  if(prefs.contains(BARRIER_ELAPSED))return HaWidgetPollWindow.pendingReservation(prefs.getLong(BARRIER_ELAPSED,0),SystemClock.elapsedRealtime());
  return prefs.getLong(BARRIER,0)>System.currentTimeMillis();
 }
 static boolean bound(Context c,int id,ProfileWidgetRead.Route r){
  return supported(r)&&r.current(c)&&WidgetBinding.owns(c,id)&&r.id.equals(WidgetBinding.target(SecureStorage.prefs(c),id))&&!r.id.equals(VehicleProfiles.active(SecureStorage.prefs(c)));
 }
 static boolean reading(Context c,ProfileWidgetRead.Route r){return ProfileWidgetRead.inProgress(ProfileWidgetRead.cache(c,r.id),r);}
 static void dispatch(Context context,int id,ProfileWidgetRead.Route route,String action,String verifier,long expectedStart,BooleanSupplier foreground,Runnable done){
  Context c=context.getApplicationContext();SharedPreferences settings=SecureStorage.prefs(c),cache=ProfileWidgetRead.cache(c,route.id);
  int index=WidgetCommand.index(action);long expires=SystemClock.elapsedRealtime()+15000,until=System.currentTimeMillis()+60000;String ticket=UUID.randomUUID().toString();
  BooleanSupplier valid=()->foreground.getAsBoolean()&&bound(c,id,route)&&!SecureStorage.deviceLocked(c)&&verifier.equals(settings.getString("app_pin_mac",""))&&!WidgetCommand.appCommand.get()&&SystemClock.elapsedRealtime()<expires&&ticket.equals(cache.getString("command_ticket",""))&&settings.getLong(BARRIER,0)==until;
  synchronized(WidgetCommand.lock){
   if(index<0||!foreground.getAsBoolean()||!bound(c,id,route)||!verifier.equals(settings.getString("app_pin_mac",""))||SecureStorage.deviceLocked(c)||WidgetCommand.busy(c)||WidgetCommand.appCommand.get()||WidgetRead.running.get()||ProfileWidgetRead.activeReads.get()>0||reading(c,route)||!("tecel".equals(route.source)&&index==AutostartState.START)&&!route.identity.equals(cache.getString("identity",""))){WidgetCommand.ui.post(done);return;}
   if(!settings.edit().remove(BARRIER_ELAPSED).putLong(BARRIER,until).commit()){WidgetCommand.ui.post(done);return;}
   if(!cache.edit().remove(WidgetCommand.HA_PENDING_ELAPSED).putString("command_identity",route.identity).putString("command_ticket",ticket).putLong("command_until",until).putString("command_action",action).remove("command_result").remove("result_until").commit()){settings.edit().remove(BARRIER).commit();WidgetCommand.ui.post(done);return;}
   WidgetCommand.sending.set(true);
  }
  VehicleWidgets.refresh(c);
  new Thread(()->{
   String message="Команда отменена до отправки";boolean confirmed=false,attempted=false;
   try{
    if(!valid.getAsBoolean())throw new IllegalStateException();
    String key=WidgetCommand.KEYS[index];
    if("ha".equals(route.source)){
     RakApiIdentity.Profile pairing=RakApiIdentity.Profile.parse(new JSONObject(route.credentials(c)));
     if(!route.device.equals(RakApiVehicle.device(pairing)))throw new IllegalStateException();
     try(RakApiSession session=RakApiSession.connect(c,pairing)){
      JSONObject caps=readHa(c,route,session,true);String verb=RakApiVehicle.action(key);
      if(!RakApiVehicle.available(caps,"vehicle_data_available")||!RakApiVehicle.permitted(caps,"vehicle.read")){ProfileWidgetRead.invalidateTelemetry(c,route);message="Доступ к данным отозван";return;}if(!RakApiVehicle.permittedCommand(caps,verb)){ProfileWidgetRead.publish(c,route,ProfileWidgetRead.haSnapshot(RakApiVehicle.fields(readHa(c,route,session,false)),caps));message="Команда недоступна";return;}
      JSONObject fields=RakApiVehicle.fields(readHa(c,route,session,false));ProfileWidgetRead.publish(c,route,ProfileWidgetRead.haSnapshot(fields,caps));
      if(WidgetPresence.blocks(c,route,index)){message="Автомобиль не в сети";return;}
      if(index>=2&&RakApiVehicle.autostartAction(fields,caps,System.currentTimeMillis())!=index){message="Нет подтверждённого состояния автозапуска";return;}
      String field=index<2?"guard":RakApiVehicle.engineField(caps,fields),value=RakApiVehicle.commandValue(field,fields.optJSONObject(field));
      boolean explicit=RakApiVehicle.explicitManualAction(caps,verb);
     boolean manualStart=index==AutostartState.START&&RakApiVehicle.nonTecelManualStart(fields,caps,System.currentTimeMillis());
      if(!explicit&&!manualStart&&(!"on".equals(RakApiVehicle.value("connection",fields.optJSONObject("connection")))||!WidgetCommand.known(index,value))){message="Нет подтверждённого состояния HA";return;}
      if(!manualStart&&WidgetCommand.target(index,value)){message="По данным HA уже в нужном состоянии";confirmed=true;return;}
      if(!valid.getAsBoolean()||!Boolean.TRUE.equals(session.commandCheck(verb).opt("available"))){message="Команда отменена или недоступна";return;}
      RakApiSession.Offer offer=session.prepareConfirmedCommand(verb,true);
      if(!valid.getAsBoolean())return;
      try(WidgetCommand.HaAttempt attempt=new WidgetCommand.HaAttempt(session)){
       if(!settings.edit().putLong(BARRIER_ELAPSED,attempt.reservationDeadline).commit()
          ||!cache.edit().putLong("command_until",attempt.wallDeadline).putLong(WidgetCommand.HA_PENDING_ELAPSED,attempt.reservationDeadline).commit())return;
       if(!valid.getAsBoolean())return;
       if(WidgetPresence.blocks(c,route,index)){message="Автомобиль не в сети";return;}
       attempted=true;attempt.start();JSONObject response=session.executeConfirmedCommand(offer,true);String status=response.optString("status");
       if("unknown".equals(status)&&response.has("attempt_id")&&attempt.open()&&valid.getAsBoolean()){try{status=session.commandStatus(verb,response.getString("attempt_id")).optString("status");}catch(Exception ignored){}}
       if("blocked".equals(status)){message="Команда отклонена";return;}
       message="Выполнение не подтверждено";
       final JSONObject[] latest={null};
       BooleanSupplier observationCurrent=()->foreground.getAsBoolean()&&bound(c,id,route)&&!SecureStorage.deviceLocked(c)&&LegalScreen.accepted(settings)&&verifier.equals(settings.getString("app_pin_mac",""))&&ticket.equals(cache.getString("command_ticket",""))&&settings.getLong(BARRIER,0)==until;
       confirmed=WidgetCommand.observeHa(session,key,field,fields,caps,attempt.wall,attempt.deadline,observationCurrent,
         after->{latest[0]=after;ProfileWidgetRead.publish(c,route,ProfileWidgetRead.haSnapshot(after,caps));});
       if(confirmed)message=RakCommandObservation.label(key,field)+" · по данным HA";
       else{String readout=RakApiVehicle.observedEngineMessage(key,latest[0],attempt.wall,observationCurrent.getAsBoolean(),System.currentTimeMillis());if(!readout.isEmpty())message=readout;}
      }
     }
    }else if("tecel".equals(route.source)){
     ProfileTecelCommand.Outcome result=ProfileTecelCommand.run(c,route,index,expectedStart,valid);message=result.message;confirmed=result.confirmed;
    }else{
     if(ExternalCloudSession.active.get()>0||TecelClient.inUse()||DirectCloudApi.cooldown(route.source)>0){message="Источник занят · повторите позже";return;}
     try(DirectCloudApi api=new DirectCloudApi(route.source,new JSONObject(route.credentials(c)))){
      DirectCloudModel.Vehicle before=selected(api,route);String initial=WidgetExternal.observation(before,route.source,index);
      ProfileWidgetRead.publish(c,route,ProfileWidgetRead.directSnapshot(before,route.source));
      if(WidgetPresence.blocks(c,route,index)){message="Автомобиль не в сети";return;}
      if(index>=2&&DirectCloudModel.manualEngineAction(before,route.source,System.currentTimeMillis(),SystemClock.elapsedRealtime())!=index){message="Нет подтверждённого состояния автозапуска";return;}
      if(!before.commands.contains(key)||index!=AutostartState.START&&(!WidgetExternal.fresh(before,route.source)||!"on".equals(WidgetExternal.value(before,"connection"))||!WidgetExternal.known(initial))){message="Нет подтверждённого состояния или команда недоступна";return;}
      if(WidgetExternal.target(index,initial)){message="По данным облака уже в нужном состоянии";confirmed=true;return;}
      if(!valid.getAsBoolean()||ExternalCloudSession.active.get()>0||TecelClient.inUse())return;
      if(WidgetPresence.blocks(c,route,index)){message="Автомобиль не в сети";return;}
      attempted=true;message="Результат неизвестен · не повторяйте команду";
      long attemptedWall=System.currentTimeMillis(),refusalDeadline=SystemClock.elapsedRealtime()+20000;
      try{if(api.send(route.device,key)&&"starline".equals(route.source)&&index<2){message="StarLine подтвердил выполнение команды";confirmed=true;return;}}catch(PandoraNeutralNotice.Refusal refused){if(SystemClock.elapsedRealtime()<refusalDeadline)message=PandoraNeutralNotice.HTTP_DETAIL;return;}catch(DirectCloudApi.CommandRefused refused){message=refused.getMessage();return;}catch(Exception ignored){/* no replay */}
      long limit=SystemClock.elapsedRealtime()+20000;
      while(route.current(c)&&SystemClock.elapsedRealtime()+5000<limit&&DirectCloudApi.cooldown(route.source)==0&&ExternalCloudSession.active.get()==0){
       Thread.sleep(5000);if(!route.current(c)||SystemClock.elapsedRealtime()>=limit)break;
       DirectCloudModel.Vehicle detail="starline".equals(route.source)&&index>=2?api.readStarlineSelected(route.device):null;DirectCloudModel.Vehicle after=detail==null?selected(api,route):detail;ProfileWidgetRead.publish(c,route,ProfileWidgetRead.directSnapshot(after,route.source));
       if(SystemClock.elapsedRealtime()<limit&&WidgetExternal.observedTransition(before,after,route.source,index,attemptedWall,System.currentTimeMillis())){message="Состояние изменилось · по данным облака";confirmed=true;break;}
      }
     }
    }
   }catch(Exception e){if(!"ha".equals(route.source)&&ProfileWidgetRead.accessLost(e))ProfileWidgetRead.invalidateTelemetry(c,route);message=attempted?"Результат неизвестен · не повторяйте команду":"Команда не отправлена · проверьте подключение";}
   finally{
    String outcome=message;boolean success=confirmed;
    WidgetCommand.ui.post(()->{
     synchronized(WidgetCommand.lock){
      if(settings.getLong(BARRIER,0)==until){settings.edit().remove(BARRIER).remove(BARRIER_ELAPSED).commit();WidgetCommand.sending.set(false);}
      if(route.current(c)&&ticket.equals(cache.getString("command_ticket",""))){
       long end=System.currentTimeMillis()+5000;
       cache.edit().remove("command_until").remove(WidgetCommand.HA_PENDING_ELAPSED).remove("command_action").putString("command_result",outcome).putString("result_action",action).putBoolean("result_success",success).putLong("result_until",end).apply();
       WidgetCommand.ui.postDelayed(()->{if(cache.getLong("result_until",0)==end){cache.edit().remove("command_result").remove("result_until").apply();VehicleWidgets.refresh(c);}},5000);
      }
     }
     try{VehicleWidgets.refresh(c);}finally{done.run();}
    });
   }
  },"profile-widget-command").start();
 }
 static JSONObject readHa(Context c,ProfileWidgetRead.Route route,RakApiSession session,boolean caps)throws Exception{
  try{return caps?session.capabilities():session.state();}
  catch(Exception e){if(ProfileWidgetRead.accessLost(e))ProfileWidgetRead.invalidateTelemetry(c,route);throw e;}
 }
 static DirectCloudModel.Vehicle selected(DirectCloudApi api,ProfileWidgetRead.Route route)throws Exception{
  for(DirectCloudModel.Vehicle v:api.read(route.device,false))if(route.device.equals(v.id))return v;
  throw new ProfileWidgetRead.VehicleRemoved();
 }
}
