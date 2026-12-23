package ru.rak.ha;

import android.os.SystemClock;
import android.view.Gravity;
import android.widget.*;
import java.util.*;
import org.json.*;

/** Profile-local layout and explicit, single-attempt foreground actions. */
final class ExtraVehicleActions {
 static final String PREF="dashboard_extra_actions_v1";
 static final String[] IDS={"autolaunch_extend","trunk_open","search_on","search_off","heater_on","heater_off","trunk_close","heater_extend","preheat_on","preheat_off","fan_on","fan_off","video_on","video_off","comfort_on","comfort_off","alarm_on","alarm_off","siren_on","siren_off","autolaunch_combined"};
 static final String[] LABELS={"Продлить автозапуск","Открыть багажник","Поиск автомобиля","Остановить поиск автомобиля","Включить предпусковой подогреватель","Выключить предпусковой подогреватель","Закрыть багажник","Продлить работу отопителя","Включить предпусковой подогрев","Выключить предпусковой подогрев","Включить вентиляцию","Выключить вентиляцию","Включить видеорегистратор","Выключить видеорегистратор","Включить сезонный комфорт","Выключить сезонный комфорт","Включить тревогу","Выключить тревогу","Включить сирену","Выключить сирену","Двигатель + подогреватель"};
 static final int[] ICONS={2,7,8,9,5,6,7,2,5,6,5,6,8,9,5,6,8,9,8,9,2};
 static final ArrayList<String> demoSelection=new ArrayList<>();
 static boolean known(String key){return Arrays.asList(IDS).contains(key);}
 static int index(String key){return Arrays.asList(IDS).indexOf(key);}
 static String label(String key){return LABELS[index(key)];}
 static ArrayList<String> parse(String json){
  LinkedHashSet<String> out=new LinkedHashSet<>();
  try{JSONArray a=new JSONArray(json);for(int i=0;i<a.length();i++){String k=a.optString(i,"");if(known(k))out.add(k);}}catch(JSONException ignored){}
  return new ArrayList<>(out);
 }
 static ArrayList<String> selected(CloudScreen c){return c.a.demo()?new ArrayList<>(demoSelection):parse(c.p.getString(PREF,"[]"));}
 static boolean supported(CloudScreen c,String key){
  if(c.a.demo())return known(key)&&DemoSession.supportsExtra(key);
  return known(key)&&(!OnlineSettings.direct(c.p)&&RakApiVehicle.additionalCatalog(c.rakCaps,key,false)||"tecel".equals(OnlineSettings.source(c.p))&&c.tecel!=null&&c.tecel.supportsExtra(c.selected,key)||OnlineSettings.external(c.p)&&c.external!=null&&c.external.current()&&c.external.latest!=null&&c.external.latest.commands.contains(key));
 }
 static boolean editorAvailable(CloudScreen c){
  if(c.a.demo()||!selected(c).isEmpty())return true;
  if(!c.ready)return false;
  // Keep the editor reachable even if a provider has no additional catalog yet.
  return !c.selected.isEmpty()&&c.devices.containsKey(c.selected);
 }
 static boolean enabled(CloudScreen c,String key){
  if(!supported(c,key)||!c.attached||!c.ready||!c.active||!c.a.resumed||!"cloud".equals(c.a.page)||c.a.gate==null||c.a.gate.locked||VehicleProfiles.drafting(c.p)||!LegalScreen.accepted(c.p)||!c.waitingKey().isEmpty())return false;
  boolean tecelExtend="autolaunch_extend".equals(key)&&!c.a.demo()&&("tecel".equals(OnlineSettings.source(c.p))
      ||!OnlineSettings.direct(c.p)&&RakApiVehicle.available(c.rakCaps,"tecel_session_independent"));
  if(!tecelExtend&&!"on".equals(c.stateOf("binary_sensor","connection"))
      &&(c.a.demo()||OnlineSettings.direct(c.p)||!RakApiVehicle.haParkingWithoutVehicleSession(c.rakCaps,key)))return false;
  if(c.a.demo())return !"autolaunch_extend".equals(key)||c.engineCommand()==3;
  if(!OnlineSettings.direct(c.p))return c.rakLive!=null&&c.rakCommand==null&&!WidgetCommand.busy(c.a)&&!WidgetCommand.appCommand.get()&&RakApiVehicle.additionalCatalog(c.rakCaps,key,true)&&(!"autolaunch_extend".equals(key)||RakApiVehicle.autostartExtend(c.rakAutostartFields,c.rakCaps,System.currentTimeMillis())&&(!tecelExtend||c.autostartStatus().activeMinuteTimer()));
  if("tecel".equals(OnlineSettings.source(c.p)))return c.tecel!=null&&!WidgetCommand.busy(c.a)&&!WidgetCommand.appCommand.get()&&c.tecel.confirmedCommandAvailable(c.selected,key)&&(!tecelExtend||tecelTimer(c));
  if(c.external==null||c.external.busy||WidgetCommand.busy(c.a)||WidgetCommand.appCommand.get()||!c.tecelFresh()||DirectCloudApi.cooldown(c.external.provider)>0)return false;
  if("starline".equals(c.external.provider)&&!DirectCloudModel.starlineFresh(c.external.latest.activity,System.currentTimeMillis()))return false;
  if("zont".equals(c.external.provider)&&(key.startsWith("siren_")||"autolaunch_combined".equals(key)))return DirectCloudModel.zontExtraAllowed(c.external.latest,key);
  if("zont".equals(c.external.provider)&&key.startsWith("heater_"))return DirectCloudModel.zontHeaterAllowed(c.external.latest,key);
  if("autolaunch_extend".equals(key))return DirectCloudModel.extendCommandAllowed(c.external.latest,c.external.provider,System.currentTimeMillis(),SystemClock.elapsedRealtime());
  return true;
 }
 static boolean tecelTimer(CloudScreen c){
  AutostartState live=c.autostartStatus();
  return live.activeMinuteTimer();
 }
 static String signature(CloudScreen c){StringBuilder s=new StringBuilder("|extra:").append(editorAvailable(c)).append(':');for(String k:IDS)s.append(k).append(':').append(supported(c,k)).append(':').append(enabled(c,k)).append(';');for(String k:selected(c))s.append("selected:").append(k).append(';');return s.toString();}
 static void edit(CloudScreen c){
  MainActivity a=c.a;if(!editorAvailable(c)||!c.attached||a.gate==null||a.gate.locked||VehicleProfiles.drafting(c.p)||!a.resumed)return;
  String profile=VehicleProfiles.token(c.p),device=c.selected;boolean demo=a.demo();int generation=c.gen;
  ArrayList<String> chosen=selected(c);LinearLayout content=a.vertical();
  Runnable redraw=new Runnable(){public void run(){
   content.removeAllViews();content.addView(a.text("Основные кнопки: Автозапуск · Открыть / закрыть (закреплены)",14,MainActivity.MUTED));
   ArrayList<String> ordered=new ArrayList<>(chosen);for(String k:IDS)if(supported(c,k)&&!ordered.contains(k))ordered.add(k);
   if(ordered.isEmpty())content.addView(a.text("Нет подтверждённых дополнительных действий. Подключите автомобиль для получения возможностей.",14,MainActivity.MUTED));
   for(String k:ordered){
    LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);StyledToggle toggle=new StyledToggle(a);toggle.setText(label(k)+(supported(c,k)?"":" · недоступно"));toggle.setChecked(chosen.contains(k));row.addView(toggle,new LinearLayout.LayoutParams(0,-2,1));
    toggle.setOnCheckedChangeListener((v,on)->{if(on&&!chosen.contains(k))chosen.add(k);else if(!on)chosen.remove(k);run();});
    int pos=chosen.indexOf(k);if(pos>=0){for(int direction:new int[]{-1,1}){
     boolean canMove=pos+direction>=0&&pos+direction<chosen.size();
     Button move=a.button(direction<0?"↑":"↓",false);move.setContentDescription((direction<0?"Переместить выше: ":"Переместить ниже: ")+label(k));
     move.setTextSize(20);move.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);move.setTextColor(canMove?MainActivity.ACCENT:MainActivity.MUTED);
     android.graphics.drawable.GradientDrawable surface=a.panel(DesignTokens.tint(MainActivity.PANEL,canMove?MainActivity.ACCENT:MainActivity.MUTED,canMove?16:7),DesignTokens.BUTTON);
     surface.setStroke(a.dp(1),canMove?DesignTokens.tint(MainActivity.BORDER,MainActivity.ACCENT,65):MainActivity.BORDER);
     move.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(a.ripple()),surface,null));
     move.setMinHeight(a.dp(48));move.setPadding(a.dp(4),0,a.dp(4),0);move.setEnabled(canMove);move.setAlpha(canMove?1f:.88f);
     LinearLayout.LayoutParams orderLp=new LinearLayout.LayoutParams(a.dp(48),a.dp(48));orderLp.leftMargin=a.dp(5);row.addView(move,orderLp);
     move.setOnClickListener(v->{int at=chosen.indexOf(k),to=at+direction;if(at>=0&&to>=0&&to<chosen.size()){Collections.swap(chosen,at,to);run();}});
    }}
    content.addView(row,new LinearLayout.LayoutParams(-1,-2));
   }
  }};redraw.run();
  new UiDialog(a).setTitle("Настройка кнопок").setView(content).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,k)->{
   if(!a.resumed||a.gate.locked||demo!=a.demo()||!VehicleProfiles.current(c.p,profile)||!device.equals(c.selected)||generation!=c.gen||a.cloud!=c)return;
   if(demo){demoSelection.clear();demoSelection.addAll(chosen);}else c.p.edit().putString(PREF,new JSONArray(chosen).toString()).apply();
   c.actionSignature="";c.render();
  }).show();
 }
 static void render(CloudScreen c,LinearLayout host,boolean hold){
  ArrayList<String> chosen=selected(c);MainActivity a=c.a;
  for(int i=0;i<chosen.size();i+=2){LinearLayout row=new LinearLayout(a);row.setBaselineAligned(false);host.addView(row);
   for(int j=i;j<Math.min(i+2,chosen.size());j++){String key=chosen.get(j);HoldButton b=(HoldButton)a.tile(ICONS[index(key)]);b.setText(label(key));b.setContentDescription(label(key));boolean on=enabled(c,key);b.setEnabled(on);b.setAlpha(on?1f:.45f);
    if(!on&&"autolaunch_extend".equals(key)&&!a.demo()&&!key.equals(c.waitingKey())){
     AutostartState live=c.autostartStatus();
     String reason=!supported(c,key)?"Команда недоступна для автомобиля":!Boolean.TRUE.equals(live.active)&&!live.activeMinuteTimer()?"Нет активной сессии":
         live.minutes==null&&live.seconds==null?"Автомобиль не передал остаток времени":"Команда сейчас недоступна";
     b.setText(label(key)+"\n"+reason);b.setContentDescription(label(key)+". "+reason);b.setTooltipText(reason);
    }
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);lp.setMargins(a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.CARD_MARGIN),a.dp(DesignTokens.CARD_MARGIN));row.addView(b,lp);
    b.configure(hold,()->invoke(c,key,false),()->invoke(c,key,true));
    if(key.equals(c.waitingKey())){b.setEnabled(false);b.setAlpha(1f);b.setText("Отправка…");b.showCommandWaiting(c.waitingSince>0?c.waitingSince:SystemClock.uptimeMillis());}
   }
  }
 }
 static void invoke(CloudScreen c,String key,boolean hold){
  if(!enabled(c,key))return;MainActivity a=c.a;String profile=VehicleProfiles.token(c.p),device=c.selected;int generation=c.gen;boolean demo=a.demo();
  Runnable send=()->{
   if(a.cloud!=c||a.demo()!=demo||!VehicleProfiles.current(c.p,profile)||generation!=c.gen||!device.equals(c.selected)||!enabled(c,key))return;
   if(demo){c.startWaitingVisual();c.demoWaitingKey=key;c.render();c.demoWaitEnd=()->{if(!key.equals(c.demoWaitingKey))return;c.demoWaitEnd=null;c.demoWaitingKey="";if(!a.demo()||!a.resumed||a.gate.locked||!c.attached)return;boolean simulated=DemoSession.online(key);DemoSession.load(c);c.finishWaitingVisual(key);c.render();a.banner(simulated?"Демо · выполнено":"Демо · действие не моделируется",label(key),simulated);};c.ui.postDelayed(c.demoWaitEnd,1400);return;}
   c.checkRoute();if(!enabled(c,key)||generation!=c.gen)return;
   if(!OnlineSettings.direct(c.p)){
    RakCommandJob job;try{job=new RakCommandJob(c,key,-1);}catch(RuntimeException e){a.banner("Команда не отправлена","Проверьте подключение HA",false);return;}
    synchronized(WidgetCommand.lock){if(!enabled(c,key))return;c.rakCommand=job;c.beginAction(key);}
    job.start();
   }else{
    synchronized(WidgetCommand.lock){if(!enabled(c,key))return;c.beginAction(key);}
    if("tecel".equals(OnlineSettings.source(c.p))){try{c.pendingAction.request=c.tecel.command(device,key);}catch(Exception e){c.endAction(false,"Команда не отправлена","Действие недоступно");}}
    else c.external.additionalCommand(device,key,c.pendingAction);
   }c.queue();
  };
  String note="Команда для выбранного автомобиля. Выполнение зависит от сигнализации.";
  if("autolaunch_extend".equals(key))note="Только при активном автозапуске. Не используйте в закрытом помещении. Для некоторых моделей повторная команда запуска продлевает работу двигателя.";
  if("autolaunch_combined".equals(key))note="Запуск двигателя и подогревателя по настройкам ZONT. Не используйте в закрытом помещении.";
  if("trunk_open".equals(key)&&!demo&&"starline".equals(OnlineSettings.source(c.p)))note="Снять багажник с охраны; открытие крышки зависит от подключения.";
  if(hold)send.run();else new UiDialog(a).setTitle(label(key)+"?").setMessage(c.display(device)+" · "+note).setNegativeButton("Отмена",null).setPositiveButton("Отправить",(d,w)->send.run()).show();
 }
}
