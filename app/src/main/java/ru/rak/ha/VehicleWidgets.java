package ru.rak.ha;
import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

public abstract class VehicleWidgets extends AppWidgetProvider {
 static final String CACHE="vehicle_widget_snapshot",REFRESH=VariantFeatures.WIDGET_REFRESH;
 static final String[] KEYS={"driver_door","front_pass_door","rear_left_door","rear_right_door","hood","trunk","central_lock","guard","rpm","connection","last_device_exchange_time","battery_voltage","speed","temperature"};
 static final Class<?>[] PROVIDERS={Large.class,Car.class,Open.class,Start.class};
 static final String[] ACTIONS={"open","close","start","stop"}, LABELS={"Открыть","Закрыть","Автозапуск","Отменить запуск"};
 static final int[] ICONS={R.drawable.ic_unlock,R.drawable.ic_lock,R.drawable.ic_engine,R.drawable.ic_stop};
 static final int[] BUTTONS={R.id.widget_guard_action,R.id.widget_engine_action}, BUTTON_ICONS={R.id.widget_guard_icon,R.id.widget_engine_icon}, BUTTON_LABELS={R.id.widget_guard_label,R.id.widget_engine_label};
 public static final class Large extends VehicleWidgets{int kind(){return 0;}}
 public static final class Car extends VehicleWidgets{int kind(){return 1;}}
 public static final class Open extends VehicleWidgets{int kind(){return 2;}}
 // Retain the Open and Start component names so installed widgets of these types upgrade in place.
 public static final class Start extends VehicleWidgets{int kind(){return 3;}}
 abstract int kind();
 @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){
  SharedPreferences p=SecureStorage.prefs(c);int owner=0;
  for(int id:ids){draw(c,m,id,kind());refreshPinned(c,id,true);if(WidgetBinding.owns(c,id)&&WidgetBinding.permitted(p,id)&&!((VariantFeatures.SMS||VariantFeatures.COMPOSER)&&SmsWidget.owns(c,id)))owner=id;}
  if(owner>0&&(WidgetRead.running.get()||WidgetRead.queued(c))){enqueueActiveWake(c,owner,false);owner=0;}
  WidgetRead.request(c,goAsync(),owner,false);
 }
 static void enqueueActiveWake(Context c,int id,boolean manual){SharedPreferences settings=SecureStorage.prefs(c);if(!WidgetBinding.owns(c,id)||!WidgetBinding.permitted(settings,id)||WidgetCommand.busy(c)||WidgetCommand.appCommand.get())return;ProfileWidgetRead.enqueueWake(c,id,ProfileWidgetRead.Route.capture(settings,VehicleProfiles.active(settings)),VehicleProfiles.token(settings),manual);}
 static void refreshPinned(Context c,int id){refreshPinned(c,id,false);}
 static void refreshPinned(Context c,int id,boolean scheduled){if(!WidgetBinding.owns(c,id)||(VariantFeatures.SMS||VariantFeatures.COMPOSER)&&SmsWidget.owns(c,id))return;SharedPreferences p=SecureStorage.prefs(c);String target=WidgetBinding.target(p,id);if(!target.isEmpty()&&!target.equals(VehicleProfiles.active(p))){ProfileWidgetRead.Route route=ProfileWidgetRead.Route.capture(p,target);if(route!=null)ProfileWidgetRead.enqueue(c,id,route,scheduled,false);}}
 @Override public void onReceive(Context c,Intent i){if(Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())){refresh(c);WidgetRead.request(c,goAsync());return;}if(REFRESH.equals(i.getAction())){int id=i.getIntExtra("rak_widget_id",0);SharedPreferences settings=SecureStorage.prefs(c);if(!WidgetBinding.owns(c,id))return;String pinned=WidgetBinding.target(settings,id);if(!pinned.isEmpty()&&!pinned.equals(VehicleProfiles.active(settings))){ProfileWidgetRead.Route route=ProfileWidgetRead.Route.capture(settings,pinned);if(route!=null&&route.identity.equals(i.getStringExtra("read_identity")))ProfileWidgetRead.enqueue(c,id,route,true,true);return;}if(!WidgetBinding.permitted(settings,id)||!VehicleProfiles.current(settings,i.getStringExtra("vehicle_profile"))||WidgetCommand.busy(c)||WidgetCommand.appCommand.get())return;if(WidgetRead.running.get()||WidgetRead.queued(c)){enqueueActiveWake(c,id,true);return;}WidgetRead.request(c,goAsync(),id,true);WidgetRefreshWork.burst(c);return;}super.onReceive(c,i);}
 @Override public void onDeleted(Context c,int[] ids){WidgetBinding.forget(c,ids);super.onDeleted(c,ids);}
 @Override public void onAppWidgetOptionsChanged(Context c,AppWidgetManager m,int id,Bundle options){draw(c,m,id,kind());}
 static void refresh(Context c){if((VariantFeatures.SMS||VariantFeatures.COMPOSER))SmsWidget.refresh(c);AppWidgetManager manager=AppWidgetManager.getInstance(c);for(int k=0;k<PROVIDERS.length;k++)for(int id:manager.getAppWidgetIds(new ComponentName(c,PROVIDERS[k])))draw(c,manager,id,k);}
 static void clear(Context c){c.getSharedPreferences(CACHE,0).edit().clear().commit();refresh(c);}
 static void publish(Context c,String device,String[] values,boolean stale,long received,Map<String,String> ids){publish(c,device,values,stale,received,ids,null);}
 static void publish(Context c,String device,String[] values,boolean stale,long received,Map<String,String> ids,long[] criticalTimes){publish(c,device,values,stale,received,ids,criticalTimes,null);}
 static void publish(Context c,String device,String[] values,boolean stale,long received,Map<String,String> ids,long[] criticalTimes,String engine){publish(c,device,values,stale,received,ids,criticalTimes,engine,null);}
 static void publish(Context c,String device,String[] values,boolean stale,long received,Map<String,String> ids,long[] criticalTimes,String engine,String remote){if(VehicleProfiles.drafting(SecureStorage.prefs(c))||DemoSession.enabled(c)||device==null||device.isEmpty()||received<=0)return;SharedPreferences p=c.getSharedPreferences(CACHE,0);if(device.equals(p.getString("device",""))&&received<p.getLong("received",0))return;String source=OnlineSettings.source(SecureStorage.prefs(c));StringBuilder sig=new StringBuilder(source).append('|').append(device).append('|').append(stale).append('|').append(received/1000);for(String s:values)sig.append('|').append(s);for(String key:KEYS)sig.append('|').append(ids.get(key));if(criticalTimes!=null)for(long t:criticalTimes)sig.append('|').append(t/1000);
  if(engine!=null)sig.append('|').append(engine);if(remote!=null)sig.append('|').append(remote);String signature=sig.toString();if(signature.equals(p.getString("sig",""))&&!p.getBoolean("read_failed",false))return;SharedPreferences.Editor ed=p.edit().putBoolean("read_failed",false).remove("read_error").putString("sig",signature).putString("source",source).putString("device",device).putBoolean("stale",stale).putLong("received",received);for(int i=0;i<KEYS.length;i++)ed.putString(KEYS[i],values[i]).putString("id_"+KEYS[i],ids.get(KEYS[i])==null?"":ids.get(KEYS[i]));if(criticalTimes!=null){ed.putLong("field_guard_at",criticalTimes[0]).putLong("field_rpm_at",criticalTimes[1]).putLong("field_connection_at",criticalTimes[2]);}else{ed.remove("field_guard_at").remove("field_rpm_at").remove("field_connection_at");}if(engine!=null)ed.putString("engine_running",engine);if(remote!=null)ed.putString("remote_start",remote);ed.apply();ProfileWidgetRead.mirrorActive(c,device,received);refresh(c);}
 static PendingIntent openVehicle(Context c,int id){String target=WidgetBinding.target(SecureStorage.prefs(c),id);Intent i=new Intent(c,MainActivity.class).setAction(VariantFeatures.OPEN_VEHICLE).setData(android.net.Uri.parse("rak-widget://"+id+"/vehicle")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("open_widget_id",id).putExtra("open_widget_target",target);return PendingIntent.getActivity(c,id,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
 static PendingIntent launch(Context c,int id,String action,String device){SharedPreferences settings=SecureStorage.prefs(c);String pinned=WidgetBinding.target(settings,id);ProfileWidgetRead.Route route=pinned.isEmpty()?null:ProfileWidgetRead.Route.capture(settings,pinned);boolean archived=route!=null&&!pinned.equals(VehicleProfiles.active(settings));if(archived&&!ProfileWidgetCommand.supported(route))return openVehicle(c,id);String source=archived?route.source:OnlineSettings.source(settings);Intent i=new Intent(c,WidgetActionActivity.class).setAction("ru.rak.ha.DIRECT_WIDGET."+action).setData(android.net.Uri.parse("rak-widget://"+id+"/"+source+"/"+action+"/"+VehicleProfiles.token(c)+(archived?"/"+route.identity:""))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS).putExtra("rak_widget_id",id).putExtra("widget_action",action).putExtra("widget_device",device).putExtra("widget_source",source).putExtra("vehicle_profile",VehicleProfiles.token(c));if(archived)i.putExtra("online_profile_id",route.id).putExtra("online_identity",route.identity);return PendingIntent.getActivity(c,id,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
 static PendingIntent read(Context c,int id,int kind){SharedPreferences settings=SecureStorage.prefs(c);String pinned=WidgetBinding.target(settings,id);ProfileWidgetRead.Route route=pinned.isEmpty()?null:ProfileWidgetRead.Route.capture(settings,pinned);boolean archived=route!=null&&!pinned.equals(VehicleProfiles.active(settings));if(!LegalScreen.accepted(c)||!WidgetBinding.permitted(settings,id)&&!archived)return openVehicle(c,id);Intent i=new Intent(c,PROVIDERS[kind]).setAction(REFRESH).setData(android.net.Uri.parse("rak-widget://"+id+"/refresh/"+(archived?route.identity:VehicleProfiles.token(c)))).putExtra("rak_widget_id",id).putExtra("vehicle_profile",VehicleProfiles.token(c));if(archived)i.putExtra("read_identity",route.identity);return PendingIntent.getBroadcast(c,id,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
 static String[] telemetry(SharedPreferences p,boolean valid){return telemetry(p,valid,null,"");}
 static String[] telemetry(SharedPreferences p,boolean valid,SharedPreferences settings,String scope){String[] keys={"battery_voltage","rpm","speed","temperature"},units={"В","об/мин","км/ч","°C"};String[] out=new String[4];for(int i=0;i<4;i++)out[i]=valid&&(!"rpm".equals(keys[i])||!"tecel".equals(p.getString("source","ha"))||VehicleSafety.fresh(p.getLong("field_rpm_at",0),System.currentTimeMillis()))?formatMetric(p.getString(keys[i],""),p.getString("unit_"+keys[i],units[i]),i,settings,scope):"";return out;}
 static String formatMetric(String raw,String unit,int index){return formatMetric(raw,unit,index,null,"");}
 static String formatMetric(String raw,String unit,int index,SharedPreferences settings,String scope){try{double x=Double.parseDouble(raw);if(Double.isNaN(x)||Double.isInfinite(x))return "";String key=index==0?"battery_voltage":index==1?"rpm":index==2?"speed":"temperature";return SensorPrecisionSettings.withUnit(settings,scope,key,raw,unit);}catch(Exception e){return "";}}
 static Bitmap image(Context c,String[] doors,boolean stale,String lock,String guard,int engine,String[] telemetry,boolean small){VehicleDiagram view=new VehicleDiagram(c);view.update(doors,stale,lock,guard,engine,"");view.metrics(telemetry,small);int width=small?240:480,height=small?252:330;view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));view.layout(0,0,width,height);Bitmap b=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);view.draw(new Canvas(b));return b;}
 static void draw(Context c,AppWidgetManager m,int id,int kind){
  Bundle options=m.getAppWidgetOptions(id);
  if(Build.VERSION.SDK_INT>=31){try{ArrayList<android.util.SizeF> sizes=options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);if(sizes!=null&&!sizes.isEmpty()&&sizes.size()<=16){Map<android.util.SizeF,RemoteViews> layouts=new LinkedHashMap<>();for(android.util.SizeF size:sizes)if(size!=null&&size.getWidth()>0&&size.getHeight()>0)layouts.put(size,layout(c,id,kind,size.getWidth(),size.getHeight()));if(!layouts.isEmpty()){m.updateAppWidget(id,new RemoteViews(layouts));return;}}}catch(Exception ignored){}}
  int minW=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),minH=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT),maxW=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH),maxH=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT);
  int fallback=kind==0?220:kind==1?110:76;
  if(minW>0&&minH>0&&maxW>=minW&&maxH>=minH&&(maxW!=minW||maxH!=minH)){m.updateAppWidget(id,new RemoteViews(layout(c,id,kind,maxW,minH),layout(c,id,kind,minW,maxH)));return;}
  m.updateAppWidget(id,layout(c,id,kind,minW>0?minW:fallback,minH>0?minH:fallback));
 }
 static String formatExchange(String value){try{String normalized=value.replaceFirst("(\\.\\d+)(?=Z|[+-]\\d{2}:?\\d{2}$)","").replace("Z","+0000").replaceFirst("([+-]\\d{2}):(\\d{2})$","$1$2");SimpleDateFormat parser=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ",Locale.US);parser.setLenient(false);Date date=parser.parse(normalized);return date==null?"":new SimpleDateFormat("dd.MM HH:mm:ss",Locale.getDefault()).format(date);}catch(Exception e){return "";}}
 static int desiredAction(int group,boolean stale,String guard,int engine){if(stale)return -1;if(group==0)return "on".equals(guard)?0:"off".equals(guard)?1:-1;return engine==1?3:engine==0?2:-1;}
 static int allowedAction(SharedPreferences p,boolean direct,int index){return index<0||direct||!p.getString("cmd_"+WidgetCommand.KEYS[index],"").isEmpty()?index:-1;}
 static RemoteViews layout(Context c,int id,int kind,float width,float height){
  SharedPreferences settings=SecureStorage.prefs(c);String pinned=WidgetBinding.target(settings,id);ProfileWidgetRead.Route route=pinned.isEmpty()?null:ProfileWidgetRead.Route.capture(settings,pinned);boolean archived=route!=null&&!pinned.equals(VehicleProfiles.active(settings));
  SharedPreferences p=archived?ProfileWidgetRead.cache(c,pinned):c.getSharedPreferences(CACHE,0);String device=p.getString("device","");long time=p.getLong("received",0);String selected=archived?route.device:settings.getString("cloud_device","");String source=archived?route.source:OnlineSettings.source(settings);
  boolean bindingAllowed=(archived?route.current(c):WidgetBinding.permitted(settings,id))&&!DemoSession.enabled(c);String boundName=WidgetBinding.label(settings,id);String readState=archived?ProfileWidgetRead.state(p,route):p.getString("read_error","");
  boolean direct=!"ha".equals(source),external=OnlineSettings.external(source);boolean valid=bindingAllowed&&!VehicleProfiles.drafting(settings)&&LegalScreen.accepted(c)&&(archived?route.identity.equals(p.getString("identity","")):direct||RakApiProfiles.configured(settings)&&device.startsWith("rak-v1:"))&&!device.isEmpty()&&device.equals(selected)&&time>0&&p.getString("source","ha").equals(source);boolean commandContext=bindingAllowed&&(!archived||route.identity.equals(p.getString("command_identity","")));boolean commandBusy=commandContext&&(archived?p.getLong("command_until",0)>System.currentTimeMillis():!ProfileWidgetCommand.busy(c)&&WidgetCommand.busy(c));String commandAction=commandContext?p.getString("command_action",""):"",commandResult=commandContext&&p.getLong("result_until",0)>System.currentTimeMillis()?p.getString("command_result",""):"";String resultAction=p.getString("result_action","");boolean resultSuccess=p.getBoolean("result_success",false);boolean resultObservation="start".equals(resultAction)&&RakApiVehicle.OBSERVED_ENGINE_MESSAGE.equals(commandResult);boolean reading=bindingAllowed&&(archived?"reading".equals(readState):WidgetRead.running.get()),queued=bindingAllowed&&(archived?"queued".equals(readState):WidgetRead.queued(c)),busy=reading||queued||commandBusy,failed=bindingAllowed&&(archived?Arrays.asList("error","timeout","busy").contains(readState):p.getBoolean("read_failed",false));boolean stale=!valid||failed||p.getBoolean("stale",true)||System.currentTimeMillis()<time;long now=System.currentTimeMillis();boolean connectionFresh=!direct||VehicleSafety.fresh(p.getLong("field_connection_at",0),now),guardFresh=!direct||("tecel".equals(source)?LinkStatus.observationRecent(p.getLong("field_guard_at",0),now):VehicleSafety.fresh(p.getLong("field_guard_at",0),now)),rpmFresh=!direct||("tecel".equals(source)?LinkStatus.observationRecent(p.getLong("field_rpm_at",0),now):VehicleSafety.fresh(p.getLong("field_rpm_at",0),now));if("pandora".equals(source)){guardFresh=guardFresh&&now-p.getLong("field_guard_at",0)<=180000;rpmFresh=rpmFresh&&now-p.getLong("field_rpm_at",0)<=180000;stale=stale||!guardFresh||!rpmFresh;}boolean independent="tecel".equals(source)||"ha".equals(source)&&p.getBoolean("tecel_session_independent",false);stale=stale||!independent&&!connectionFresh||external&&now-time>360000||independent&&now-time>=120000L;String guard=valid&&guardFresh?p.getString("guard",""):"",lock=valid?p.getString("central_lock",""):"";
  String[] doors=new String[6];for(int i=0;i<6;i++)doors[i]=valid?p.getString(KEYS[i],""):"";int engine=valid&&rpmFresh?VehicleSafety.rpm(p.getString("rpm","")):-1;if(valid&&(external||independent||!direct)){String evidence=p.getString("engine_running","");if("on".equals(evidence))engine=1;else if("off".equals(evidence))engine=0;else if((independent||!direct)&&"unknown".equals(evidence))engine=-1;}
  boolean starline="starline".equals(source);if(starline&&!DirectCloudModel.starlineFresh(p.getLong("starline_activity",0),now))stale=true;int commandEngine=LinkStatus.observationRecent(p.getLong("autostart_checked",0),now)?p.getInt("autostart_action",-1):-1;
  boolean actionStale=independent?!valid||failed:stale;
  boolean retainedProviderStart=(external||!direct&&!independent)&&valid&&!failed&&p.getInt("autostart_action",-1)==AutostartState.START;
  int shownEngine=retainedProviderStart?AutostartState.START:actionStale?-1:commandEngine;
  // A widget prepares a foreground confirmation, never a command. An uncertain
  // measurement or failed refresh is not a negative capability. Keep real vetoes,
  // identity binding and every live catalog/dispatch check.
  if("tecel".equals(source)&&bindingAllowed&&!VehicleProfiles.drafting(settings)&&LegalScreen.accepted(c)
     &&!selected.isEmpty()){
   String scope=archived?pinned:VehicleProfiles.active(settings);
   if(shownEngine!=AutostartState.STOP){
    boolean knownRunning=valid&&("on".equals(p.getString("engine_running",""))||"on".equals(p.getString("remote_start","")));
    shownEngine=!knownRunning&&!TecelStartAttempts.veto(c,scope,selected)
      &&!TecelStartAttempts.blocksWidgetStart(c,source,scope,selected,AutostartState.START)?AutostartState.START:AutostartState.NONE;
   }
  }
  ProfileWidgetRead.Route presenceRoute=route==null?WidgetPresence.active(c,selected):route;
  HaVehicleLink.View presence=valid?WidgetPresence.view(c,presenceRoute,now):new HaVehicleLink.View(HaVehicleLink.Phase.UNCONFIRMED,0);
  boolean vehicleOffline=presence.phase==HaVehicleLink.Phase.OFFLINE;
  // Only the renderer may restore the separately stored, previously vetoed START after expiry.
  // Legacy NONE without that explicit separate presentation value stays NONE.
  int displayStart=valid&&!failed&&!independent&&WidgetPresence.hasScopedLoss(c,presenceRoute)&&p.getInt("autostart_action",AutostartState.NONE)==AutostartState.NONE?p.getInt(WidgetPresence.PRESENTATION_AUTOSTART,AutostartState.NONE):AutostartState.NONE;
  shownEngine=HaVehicleLink.WidgetCacheAction.render(shownEngine,displayStart,presence);
  int resource;boolean hasCar=false,hasTime=false,hasControls=false;
  if(kind==0){
   hasControls=true;
   if(width>=248&&height>=108&&width>=height*1.50f){resource=R.layout.widget_adaptive_wide;hasCar=true;hasTime=true;}
   else if(width>=144&&height>=164){resource=R.layout.widget_large;hasCar=true;hasTime=true;}
   else if(height<100){resource=R.layout.widget_adaptive_strip;}
   else resource=R.layout.widget_adaptive_compact;
  }else if(kind==1){resource=R.layout.widget_car;hasCar=true;hasTime=true;}
  else if(width>=115&&height<100){resource=R.layout.widget_button_wide;}
  else if(width<76||height<68){resource=R.layout.widget_button_icon;}
  else resource=R.layout.widget_button;
  AppPalette colors=AppPalette.read(c);RemoteViews v=new RemoteViews(c.getPackageName(),resource);
  int panel=colors.light?R.drawable.widget_panel_light:colors.amoled?R.drawable.widget_panel_amoled:R.drawable.widget_panel;
  int normal=colors.light?R.drawable.widget_button_light:colors.amoled?R.drawable.widget_button_amoled:R.drawable.widget_button_bg;
  int waiting=colors.light?R.drawable.widget_pending_light:R.drawable.widget_command_pending;
  int success=normal;
  if(kind<2)v.setInt(R.id.widget_panel_root,"setBackgroundResource",panel);
  if(hasTime){v.setTextColor(R.id.widget_time,colors.muted);v.setTextColor(R.id.widget_exchange,colors.muted);v.setInt(R.id.widget_refresh,"setColorFilter",colors.accent);}
  if(hasCar){
   String scope=SensorPrecisionSettings.scope(archived?pinned:VehicleProfiles.active(settings),source,device);
   String[] meters=telemetry(p,valid,settings,scope);
   // Deliberately separate display inputs from the local variables used for actions.
   WidgetFieldView sight=valid&&direct?WidgetViewStore.read(c,archived?route:WidgetViewStore.active(c,device)):null;
   boolean displayStale=stale;
   if(sight!=null){
    for(int i=0;i<doors.length;i++){doors[i]=WidgetViewStore.paint(sight,KEYS[i],doors[i]);displayStale|=WidgetViewStore.stale(sight,KEYS[i],now);}
    String[] metricKeys={"battery_voltage","rpm","speed","temperature"},defaultUnits={"В","об/мин","км/ч","°C"};
    for(int i=0;i<metricKeys.length;i++){String key=metricKeys[i],x=sight.value(key);if(x!=null){meters[i]=formatMetric(x,p.getString("unit_"+key,defaultUnits[i]),i,settings,scope);displayStale|=WidgetViewStore.stale(sight,key,now);}}
   }
   String ln=WidgetViewStore.paint(sight,"central_lock",lock),gn=WidgetViewStore.paint(sight,"guard",guard);
   displayStale|=WidgetViewStore.stale(sight,"guard",now)||WidgetViewStore.stale(sight,"central_lock",now);
   v.setImageViewBitmap(R.id.widget_car,image(c,doors,displayStale,ln,gn,engine,meters,width<215||height<150||resource==R.layout.widget_adaptive_wide));v.setOnClickPendingIntent(R.id.widget_car,read(c,id,kind));}
  float shortSide=Math.min(width,height),headerSize=Math.max(10,Math.min(19,shortSide*.048f));
  if(Build.VERSION.SDK_INT>=31&&hasTime){int unit=android.util.TypedValue.COMPLEX_UNIT_DIP;float refresh=Math.max(28,Math.min(48,shortSide*.14f));v.setViewLayoutWidth(R.id.widget_refresh_area,refresh,unit);v.setViewLayoutHeight(R.id.widget_refresh_area,refresh,unit);float glyph=refresh*.65f;for(int glyphId:new int[]{R.id.widget_refresh,R.id.widget_loading}){v.setViewLayoutWidth(glyphId,glyph,unit);v.setViewLayoutHeight(glyphId,glyph,unit);}v.setTextViewTextSize(R.id.widget_status,android.util.TypedValue.COMPLEX_UNIT_SP,headerSize);v.setTextViewTextSize(R.id.widget_time,android.util.TypedValue.COMPLEX_UNIT_SP,headerSize);v.setTextViewTextSize(R.id.widget_exchange,android.util.TypedValue.COMPLEX_UNIT_SP,Math.max(10,headerSize-1));}
  if(hasTime){String status=!bindingAllowed?WidgetBinding.status(settings,id):!LegalScreen.accepted(c)?"Примите условия":failed?("busy".equals(readState)?"Источник занят · повторите позже":"timeout".equals(readState)?"Время ожидания истекло":"Не удалось обновить"):!valid?"Нет данных":vehicleOffline?"Автомобиль не в сети":presence.phase==HaVehicleLink.Phase.LIVE?(presence.report?"Авто в сети (поставщик)":"Автомобиль на связи"):presence.phase==HaVehicleLink.Phase.QUIET?"Последние данные":"Связь с авто не подтверждена";String timestamp=valid&&presence.at>0?new SimpleDateFormat("HH:mm:ss",Locale.getDefault()).format(new Date(presence.at)):"—";
   v.setTextViewText(R.id.widget_status,commandBusy?"Команда…":reading?"Обновление…":queued?"Ожидание обновления":!commandResult.isEmpty()?commandResult:status);v.setTextColor(R.id.widget_status,busy?colors.accent:!commandResult.isEmpty()&&!resultSuccess&&!resultObservation?colors.warn:stale?colors.muted:colors.accent);
   v.setTextViewText(R.id.widget_time,boundName+" · "+timestamp);v.setContentDescription(R.id.widget_time,valid&&presence.at>0?"Последнее подтверждённое наблюдение автомобиля: "+new SimpleDateFormat("dd.MM.yyyy HH:mm:ss",Locale.getDefault()).format(new Date(presence.at)):"Нет подтверждённых данных");
   boolean animate=commandBusy&&MotionUi.enabled();v.setViewVisibility(R.id.widget_refresh,animate?View.GONE:View.VISIBLE);v.setViewVisibility(R.id.widget_loading,animate?View.VISIBLE:View.GONE);v.setContentDescription(R.id.widget_refresh_area,reading?"Обновление данных":queued?"Ожидание обновления":failed?"Не удалось обновить · повторить":"Обновить статус");v.setOnClickPendingIntent(R.id.widget_refresh_area,read(c,id,kind));v.setOnClickPendingIntent(R.id.widget_status,read(c,id,kind));v.setOnClickPendingIntent(R.id.widget_time,read(c,id,kind));
   boolean narrow=width<155;if(narrow){v.setViewVisibility(R.id.widget_time,View.GONE);v.setTextViewText(R.id.widget_status,commandBusy?"Команда…":reading?"Обновление…":queued?"Ожидание обновления":!commandResult.isEmpty()?commandResult:status);v.setContentDescription(R.id.widget_status,status+" · "+(direct?OnlineSettings.label(source)+" ":"HA ")+timestamp);}else v.setViewVisibility(R.id.widget_time,View.VISIBLE);
   String exchange=formatExchange(p.getString("last_device_exchange_time",""));v.setTextViewText(R.id.widget_exchange,"Авто "+exchange);v.setViewVisibility(R.id.widget_exchange,valid&&!exchange.isEmpty()&&width>=180&&height>=240?View.VISIBLE:View.GONE);
   if(kind==1&&height<74)v.setViewVisibility(R.id.widget_header,busy||failed?View.VISIBLE:View.GONE);
  }
  if(hasControls){boolean horizontal=resource==R.layout.widget_adaptive_wide;float availableWidth=Math.max(1,width-24),availableHeight=Math.max(1,height-12);
   float bw,bh;
   if(horizontal){float controlsWidth=availableWidth*.55f,bodyHeight=Math.max(48,availableHeight-Math.max(28,Math.min(48,shortSide*.14f))-6);bh=Math.max(32,Math.min((bodyHeight-12)/2,controlsWidth*.65f));bw=Math.max(40,Math.min(controlsWidth-8,bh*2.35f));}
   else if(resource==R.layout.widget_large){bh=Math.max(44,Math.min(availableWidth*.36f,availableHeight*.28f));bw=Math.max(40,Math.min((availableWidth-8)/2,bh*1.85f));}
   else{bh=Math.max(32,Math.min(availableHeight-8,(availableWidth-8)/2*.85f));bw=Math.max(40,Math.min((availableWidth-8)/2,bh*1.85f));}
   if(Build.VERSION.SDK_INT>=31){int unit=android.util.TypedValue.COMPLEX_UNIT_DIP;float font=Math.max(10,Math.min(22,Math.min(bh*.21f,bw*.14f)));float icon=Math.max(18,Math.min(56,Math.min(bh*(horizontal?.46f:.42f),bw*.38f)));for(int group=0;group<2;group++){v.setViewLayoutWidth(BUTTONS[group],bw,unit);v.setViewLayoutHeight(BUTTONS[group],bh,unit);v.setViewLayoutWidth(BUTTON_ICONS[group],icon,unit);v.setViewLayoutHeight(BUTTON_ICONS[group],icon,unit);v.setTextViewTextSize(BUTTON_LABELS[group],android.util.TypedValue.COMPLEX_UNIT_SP,font);}}
   int[] spinners={R.id.widget_guard_loading,R.id.widget_engine_loading};
   int guardIndex=archived&&!ProfileWidgetCommand.supported(route)?-1:allowedAction(p,direct&&!external,desiredAction(0,actionStale,guard,engine)),engineIndex=archived&&!ProfileWidgetCommand.supported(route)?-1:allowedAction(p,direct&&!external,shownEngine);
   for(int group=0;group<2;group++){int i=group==0?guardIndex:engineIndex;int resultIndex=WidgetCommand.index(resultAction),pendingIndex=WidgetCommand.index(commandAction);boolean pending=commandBusy&&pendingIndex>=0&&(group==0?pendingIndex<2:pendingIndex>=2);boolean result=!commandResult.isEmpty()&&resultIndex>=0&&(group==0?resultIndex<2:resultIndex>=2);
    String label=!bindingAllowed?"Выберите авто":queued?"Ожидание":i>=0?LABELS[i]:group==1&&vehicleOffline?"Автомобиль не в сети":failed?"Нет связи":"Обновить";
    int icon=i<0?(group==0?R.drawable.ic_lock:R.drawable.ic_engine):ICONS[i];if(pending)icon=ICONS[pendingIndex];else if(queued||failed&&i<0)icon=R.drawable.ic_widget_refresh;
    boolean spin=pending&&MotionUi.enabled();v.setViewVisibility(BUTTON_ICONS[group],spin?View.GONE:View.VISIBLE);v.setViewVisibility(spinners[group],spin?View.VISIBLE:View.GONE);if(Build.VERSION.SDK_INT>=31){float glyph=Math.max(18,Math.min(56,Math.min(bh*(horizontal?.46f:.42f),bw*.38f)));v.setViewLayoutWidth(spinners[group],glyph,android.util.TypedValue.COMPLEX_UNIT_DIP);v.setViewLayoutHeight(spinners[group],glyph,android.util.TypedValue.COMPLEX_UNIT_DIP);}
    v.setImageViewResource(BUTTON_ICONS[group],icon);v.setInt(BUTTON_ICONS[group],"setColorFilter",pending?colors.accent:result?(resultSuccess||resultObservation?colors.accent:colors.warn):failed&&i<0?colors.warn:reading?colors.accent:i<0?colors.muted:colors.accent);
    v.setTextColor(BUTTON_LABELS[group],colors.text);v.setTextViewText(BUTTON_LABELS[group],pending?"Ожидание…":label);
    v.setViewVisibility(BUTTON_LABELS[group],height<62||bh<42?View.GONE:View.VISIBLE);
    v.setContentDescription(BUTTONS[group],pending?"Ожидание выполнения":i<0?label+" · обновить состояние":label);
    v.setInt(BUTTONS[group],"setBackgroundResource",pending?waiting:result?(resultObservation?normal:resultSuccess?success:waiting):normal);
    v.setOnClickPendingIntent(BUTTONS[group],busy||i<0?read(c,id,kind):launch(c,id,ACTIONS[i],selected));
   }}
  if(kind>=2){int group=kind-2,i=archived&&!ProfileWidgetCommand.supported(route)?-1:allowedAction(p,direct&&!external,group==0?desiredAction(0,actionStale,guard,engine):shownEngine),pendingIndex=WidgetCommand.index(commandAction),resultIndex=WidgetCommand.index(resultAction);
   boolean pending=commandBusy&&pendingIndex>=0&&(group==0?pendingIndex<2:pendingIndex>=2),result=!commandResult.isEmpty()&&resultIndex>=0&&(group==0?resultIndex<2:resultIndex>=2);
   String label=!bindingAllowed?"Выберите авто":queued?"Ожидание":i>=0?LABELS[i]:group==1&&vehicleOffline?"Автомобиль не в сети":failed?"Нет связи":"Обновить";
   int icon=i<0||queued?R.drawable.ic_widget_refresh:ICONS[i];if(pending){label="Ожидание…";icon=ICONS[pendingIndex];}
   if(Build.VERSION.SDK_INT>=31){float glyph=Math.max(24,Math.min(76,shortSide*(resource==R.layout.widget_button_icon?.58f:.40f)));v.setViewLayoutWidth(R.id.widget_button_icon,glyph,android.util.TypedValue.COMPLEX_UNIT_DIP);v.setViewLayoutHeight(R.id.widget_button_icon,glyph,android.util.TypedValue.COMPLEX_UNIT_DIP);}
   boolean spin=pending&&MotionUi.enabled();v.setViewVisibility(R.id.widget_button_icon,spin?View.GONE:View.VISIBLE);v.setViewVisibility(R.id.widget_button_loading,spin?View.VISIBLE:View.GONE);if(Build.VERSION.SDK_INT>=31){float glyph=Math.max(24,Math.min(76,shortSide*(resource==R.layout.widget_button_icon?.58f:.40f)));v.setViewLayoutWidth(R.id.widget_button_loading,glyph,android.util.TypedValue.COMPLEX_UNIT_DIP);v.setViewLayoutHeight(R.id.widget_button_loading,glyph,android.util.TypedValue.COMPLEX_UNIT_DIP);}v.setImageViewResource(R.id.widget_button_icon,icon);v.setInt(R.id.widget_button_icon,"setColorFilter",pending?colors.accent:result?(resultSuccess||resultObservation?colors.accent:colors.warn):failed&&i<0?colors.warn:reading?colors.accent:i<0?colors.muted:colors.accent);
   v.setContentDescription(R.id.widget_button_root,(group==0?"Замок · ":"Двигатель · ")+label+" · "+boundName+(result?" · "+commandResult:""));
   if(resource==R.layout.widget_button_icon){v.setViewVisibility(R.id.widget_button,result||group==1&&vehicleOffline&&i<0?View.VISIBLE:View.GONE);if(!result&&group==1&&vehicleOffline&&i<0)v.setTextViewText(R.id.widget_button,"Авто не в сети");if(result){v.setViewVisibility(R.id.widget_button_icon,View.GONE);v.setViewVisibility(R.id.widget_button_loading,View.GONE);v.setTextColor(R.id.widget_button,resultSuccess||resultObservation?colors.accent:colors.warn);v.setTextViewText(R.id.widget_button,resultObservation?"Двигатель работает":resultSuccess?"Подтверждено":"Проверьте авто");}}
    else{v.setTextColor(R.id.widget_button,result?(resultSuccess||resultObservation?colors.accent:colors.warn):colors.text);v.setTextViewText(R.id.widget_button,result?(resultObservation?"Двигатель работает":resultSuccess?"Подтверждено":"Проверьте авто"):label+" · "+boundName);v.setTextViewTextSize(R.id.widget_button,android.util.TypedValue.COMPLEX_UNIT_SP,Math.max(11,Math.min(24,shortSide*.16f)));}
   v.setInt(R.id.widget_button_root,"setBackgroundResource",pending?waiting:result?(resultSuccess||resultObservation?panel:waiting):panel);
   // A pending intent freezes the displayed action; the authorized transport rechecks its state before sending.
   v.setOnClickPendingIntent(R.id.widget_button_root,busy||i<0?read(c,id,kind):launch(c,id,ACTIONS[i],selected));
  }
  // Overlay is a native RemoteViews child: cached values stay visible underneath.
  v.setViewVisibility(R.id.widget_refresh_overlay,reading?View.VISIBLE:View.GONE);
  v.setInt(R.id.widget_refresh_overlay,"setBackgroundResource",colors.light?R.drawable.widget_refresh_scrim_light:colors.amoled?R.drawable.widget_refresh_scrim_amoled:R.drawable.widget_refresh_scrim);
  boolean animated=reading&&MotionUi.enabled();
  v.setViewVisibility(R.id.widget_refresh_spinner,animated?View.VISIBLE:View.GONE);
  v.setViewVisibility(R.id.widget_refresh_static,reading&&!animated?View.VISIBLE:View.GONE);
  v.setInt(R.id.widget_refresh_static,"setColorFilter",colors.accent);
  v.setTextColor(R.id.widget_refresh_caption,colors.text);
  v.setTextViewText(R.id.widget_refresh_caption,"Обновление…");
  v.setViewVisibility(R.id.widget_refresh_caption,shortSide>=64?View.VISIBLE:View.GONE);
  v.setContentDescription(R.id.widget_refresh_overlay,boundName+" · получение данных");
  v.setOnClickPendingIntent(R.id.widget_refresh_overlay,read(c,id,kind));
  return v;
 }
}
