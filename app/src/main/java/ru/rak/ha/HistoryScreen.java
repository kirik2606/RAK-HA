package ru.rak.ha;

import android.app.Dialog;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/** Modal read-only history scoped to the vehicle, source and current HA generation. */
final class HistoryScreen {
 final CloudScreen c;final MainActivity a;final List<String> ids;final boolean journal,demo;final String scope;final int generation;
 final LinearLayout body;final ListView records;final ArrayList<Row> rows=new ArrayList<>();final BaseAdapter adapter;final Button[] periods=new Button[3];Dialog dialog;HistoryClient.Reader reader;boolean reading;int request,days=1,filter,periodMode;long start,end;Map<String,List<HistoryLogic.Point>> data;final Map<String,HistoryLogic.Batch> cache=new LinkedHashMap<>();final Map<String,String> journalIds=new LinkedHashMap<>();final Map<String,List<VehicleJournal.Event>> eventCache=new LinkedHashMap<>();List<VehicleJournal.Event> tecelEvents;final boolean direct;TecelClient historyClient;TecelClient.HistoryReply historyReply;HistoryRange range;java.time.LocalDate customFirst,customLast;Dialog calendar;TextView rangeLabel;HistoryLogic.Batch batch;TextView progressLabel;ProgressBar progress;Button retry;long selectedBucket=Long.MIN_VALUE;
 static boolean allowed(CloudScreen c){return c.attached&&c.a.resumed&&!c.a.gate.locked&&"cloud".equals(c.a.page)&&!c.selected.isEmpty()&&LegalScreen.accepted(c.p);}
 static boolean sensorAllowed(CloudScreen c){return allowed(c)&&(c.a.demo()||!OnlineSettings.direct(c.p)&&c.ready&&RakApiVehicle.available(c.rakCaps,"history_available"));}
 static boolean sensorField(CloudScreen c,String id){
  if(id==null||id.isEmpty()||RakSensorCatalog.extra(id)||CustomSensors.custom(id)||RakApiVehicle.presentationOnlyId(id))return false;
  return c.a.demo()||RakApiVehicle.historyId(id);
 }
 static void sensor(CloudScreen c,String id){if(!sensorAllowed(c)||!sensorField(c,id))return;JSONObject e=c.entities.get(id);if(e==null||!c.dashboardSensor(e))return;JSONObject s=c.states.get(id);String[] m=c.metric(e);String label=m==null?c.label(e,s):m[1];new HistoryScreen(c,Collections.singletonList(id),false,label,s==null?"—":c.dashboardValue(e,s,m)).show();}
 static void journal(CloudScreen c){if(!allowed(c))return;if(OnlineSettings.external(c.p)){c.a.notice("История этого облака пока не поддерживается");return;}if(!c.a.demo()&&!OnlineSettings.direct(c.p)&&!sensorAllowed(c)){c.a.notice("История RAK HA недоступна · проверьте разрешение в HA");return;}Map<String,String> keys=new LinkedHashMap<>();if(c.a.demo()||!OnlineSettings.direct(c.p)){
  String[] names={"guard","rpm","speed","gnss","gps","ignition","connection","exchange","update","launch","stop"};String[] sensors={c.historyEntity("binary_sensor","guard"),c.exactSensor("rpm"),c.exactSensor("speed"),c.exactSensor("gnss_speed"),c.historyEntity("binary_sensor","gps"),c.historyEntity("binary_sensor","ignition"),c.historyEntity("binary_sensor","connection"),c.exactSensor("last_device_exchange_time"),c.exactSensor("last_update"),c.command("autolaunch_on"),c.command("autolaunch_off")};
  for(int i=0;i<names.length;i++)if(sensors[i]!=null&&!sensors[i].isEmpty()&&(c.a.demo()||!sensors[i].startsWith("button.")))keys.put(names[i],sensors[i]);if(keys.isEmpty()){c.a.notice("Нет датчиков для журнала автомобиля");return;}
 }else if(c.tecel==null||!c.ready){c.a.notice("Дождитесь подключения к Tecel");return;}
 HistoryScreen screen=new HistoryScreen(c,new ArrayList<>(new LinkedHashSet<>(keys.values())),true,"Журнал автомобиля","");screen.journalIds.putAll(keys);screen.show();}
 final LinearLayout content;final String title,current;
 HistoryScreen(CloudScreen c,List<String> ids,boolean journal,String title,String current){this.c=c;a=c.a;this.ids=ids;this.journal=journal;this.title=title;this.current=current;demo=a.demo();direct=!demo&&OnlineSettings.direct(c.p);scope=c.metricScope();generation=c.gen;content=a.vertical();body=a.vertical();records=new ListView(a);records.setDivider(null);records.setCacheColorHint(android.graphics.Color.TRANSPARENT);adapter=new BaseAdapter(){public int getCount(){return rows.size();}public Object getItem(int i){return rows.get(i);}public long getItemId(int i){return i;}public boolean isEnabled(int i){return false;}public View getView(int i,View old,android.view.ViewGroup parent){return rowView(rows.get(i),old);}};records.setAdapter(adapter);}
 boolean valid(){return allowed(c)&&(direct?journal:sensorAllowed(c))&&scope.equals(c.metricScope())&&generation==c.gen&&c.history==this;}
 void show(){c.closeHistory();c.history=this;if(demo)content.addView(a.text("Деморежим · имитация данных",12,MainActivity.MUTED));
  LinearLayout row=new LinearLayout(a);content.addView(row);String[] names={"24 ч","7 дней","Период"};for(int i=0;i<3;i++){final int k=i;periods[i]=a.button(names[i],i==0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(i>0)lp.leftMargin=a.dp(DesignTokens.GAP);row.addView(periods[i],lp);periods[i].setOnClickListener(v->{if(k==2){openCalendar();return;}if(periodMode!=k){periodMode=k;range=null;}load();});}
  rangeLabel=a.text("",12,MainActivity.MUTED);rangeLabel.setGravity(Gravity.CENTER);content.addView(rangeLabel);
  if(journal){String[] labels={"Все","Охрана","Двигатель","Поездки"};int[] icons={R.drawable.ic_list,R.drawable.ic_guard_status,R.drawable.ic_engine,R.drawable.ic_nav_car};Button[] filters=new Button[4];boolean narrow=a.getResources().getConfiguration().screenWidthDp<400;int perRow=narrow?2:4;LinearLayout line=null;
   for(int i=0;i<labels.length;i++){if(i%perRow==0){line=new LinearLayout(a);LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(-1,-2);fp.topMargin=a.dp(DesignTokens.GAP);content.addView(line,fp);}final int k=i;Button b=a.button(labels[i],i==0);filters[i]=b;b.setTextSize(12);b.setPadding(a.dp(4),a.dp(4),a.dp(4),a.dp(4));b.setTag(icons[i]);b.setGravity(Gravity.CENTER);filterStyle(b,i==0);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(i%perRow>0)lp.leftMargin=a.dp(DesignTokens.GAP);line.addView(b,lp);b.setOnClickListener(v->{filter=k;for(int j=0;j<filters.length;j++)filterStyle(filters[j],j==k);render();});}
  }
  progressLabel=a.text("",12,MainActivity.MUTED);content.addView(progressLabel);progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(MainActivity.ACCENT));content.addView(progress,new LinearLayout.LayoutParams(-1,a.dp(4)));retry=a.button("Повторить загрузку",false);content.addView(retry);progressLabel.setVisibility(View.GONE);progress.setVisibility(View.GONE);retry.setVisibility(View.GONE);
  content.addView(body,new LinearLayout.LayoutParams(-1,-2));content.addView(records,new LinearLayout.LayoutParams(-1,0,1));dialog=new UiDialog(a).setTitle(title).setFixedView(content).setNegativeButton("Закрыть",null).show();dialog.setOnDismissListener(d->{a.dialogs.remove(dialog);cancel();cache.clear();eventCache.clear();tecelEvents=null;data=null;batch=null;if(calendar!=null)calendar.dismiss();if(c.history==this)c.history=null;});load();
 }
 void style(Button b,boolean selected){b.setTextColor(selected?MainActivity.onAccent(MainActivity.ACCENT):MainActivity.TEXT);android.graphics.drawable.GradientDrawable bg=a.panel(selected?MainActivity.ACCENT:MainActivity.PANEL,DesignTokens.BUTTON);if(!selected)bg.setStroke(a.dp(1),MainActivity.BORDER);b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(a.ripple()),bg,null));}
 void filterStyle(Button b,boolean selected){style(b,selected);int tint=selected?MainActivity.onAccent(MainActivity.ACCENT):MainActivity.MUTED;android.graphics.drawable.Drawable icon=a.getDrawable((Integer)b.getTag()).mutate();icon.setTint(tint);icon.setBounds(0,0,a.dp(16),a.dp(16));b.setCompoundDrawables(null,icon,null,null);b.setCompoundDrawablePadding(a.dp(2));b.setSelected(selected);}
 void cancel(){request++;if(reader!=null)reader.close();reader=null;reading=false;if(historyClient!=null&&historyReply!=null)historyClient.cancelHistory(historyReply);historyClient=null;historyReply=null;}
 void close(){cancel();cache.clear();eventCache.clear();if(calendar!=null)calendar.dismiss();if(dialog!=null)dialog.dismiss();}
 void openCalendar(){if(!valid()||calendar!=null&&calendar.isShowing())return;HistoryCalendar picker=new HistoryCalendar(a,customFirst,customLast,(first,last)->{if(!valid())return;try{range=HistoryRange.calendar(first,last,System.currentTimeMillis(),java.time.ZoneId.systemDefault());customFirst=first;customLast=last;periodMode=2;load();}catch(IllegalArgumentException ignored){a.notice("Выберите период не более 7 дней");}});picker.show();calendar=picker.dialog;}
 void trimCache(){while(cache.size()>2)cache.remove(cache.keySet().iterator().next());while(eventCache.size()>3)eventCache.remove(eventCache.keySet().iterator().next());}
 void message(String s){rows.clear();adapter.notifyDataSetChanged();body.removeAllViews();body.addView(a.text(s,14,MainActivity.MUTED));}
 void load(){cancel();records.setSelection(0);data=null;batch=null;tecelEvents=null;selectedBucket=Long.MIN_VALUE;retry.setVisibility(View.GONE);progress.setVisibility(View.GONE);progressLabel.setVisibility(View.GONE);for(int i=0;i<3;i++)style(periods[i],periodMode==i);if(!valid())return;
  long now=System.currentTimeMillis();if(range==null)range=periodMode==0?HistoryRange.rolling(now):HistoryRange.week(now,java.time.ZoneId.systemDefault());days=range.days;start=range.start;end=range.end;
  rangeLabel.setText(date(start,"dd.MM.yyyy HH:mm")+" — "+date(Math.max(start,end-1),"dd.MM.yyyy HH:mm"));message("Загрузка истории…");int seq=request;
  if(end<=start){message("Нет данных за выбранный период");return;}
  if(direct){tecelEvents=eventCache.get(range.key());if(tecelEvents!=null){render();return;}loadTecel(seq);return;}
  if(demo){data=new HashMap<>();for(String id:ids){List<HistoryLogic.Point> list=new ArrayList<>();boolean binary=id.startsWith("binary_sensor.");String unit=c.states.get(id)==null?"":c.states.get(id).optJSONObject("attributes")==null?"":c.states.get(id).optJSONObject("attributes").optString("unit_of_measurement","");String raw=c.states.get(id)==null?"":c.states.get(id).optString("state","");for(int i=0;i<8;i++){String value=id.equals(journalIds.get("connection"))||id.equals(journalIds.get("gps"))?"on":id.equals(journalIds.get("speed"))||id.equals(journalIds.get("gnss"))?(i%4<2?"0":"35"):binary?(i%4<2?"off":"on"):id.contains("rpm")?(i%4<2?"0":"800"):id.contains("battery_voltage")?(i<2?"12.0":i<6?"12.1":"12.3"):raw;list.add(new HistoryLogic.Point(start+(end-start)*i/7,value,unit));}data.put(id,list);}render();return;}
  batch=cache.get(range.key());if(batch==null){batch=new HistoryLogic.Batch(start,end,days,ids);cache.put(range.key(),batch);trimCache();}start=batch.start;end=batch.end;data=batch.data;render();if(batch.complete()){historyComplete();return;}showProgress("Загрузка истории · "+batch.percent()+"%",true);fetchNext(seq,0);
 }
 void loadTecel(int seq){
  if(!valid()||seq!=request)return;TecelClient client=c.tecel;
  if(client==null||!c.ready){tecelError(seq,"Нет связи с Tecel");return;}
  if(client.historyBusy()){tecelError(seq,"Предыдущий запрос журнала ещё выполняется");return;}
  showProgress("Получение журнала Tecel…",true);progress.setIndeterminate(true);
  TecelClient.HistoryReply reply=(events,error)->{if(!valid()||seq!=request)return;historyClient=null;historyReply=null;progress.setIndeterminate(false);if(error!=null){tecelError(seq,error);return;}tecelEvents=events;eventCache.put(range.key(),events);trimCache();showProgress("",false);render();};
  historyClient=client;historyReply=reply;try{client.history(c.selected,start,end,reply);}catch(Exception e){historyClient=null;historyReply=null;String reason=TecelClient.restriction(a);tecelError(seq,SecureStorage.needsAuth(e)?SecureStorage.error(e):!reason.isEmpty()?reason:"Не удалось запросить журнал Tecel");}
 }
 void tecelError(int seq,String error){if(!valid()||seq!=request)return;progress.setIndeterminate(false);showProgress(error,false);message("Журнал не загружен");retry.setVisibility(View.VISIBLE);retry.setOnClickListener(v->loadTecel(seq));}
 void showProgress(String text,boolean loading){progressLabel.setText(text);progressLabel.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);progress.setVisibility(loading?View.VISIBLE:View.GONE);progress.setProgress(batch==null?0:batch.percent());retry.setVisibility(View.GONE);}
 void historyComplete(){if(reader!=null)reader.close();reader=null;reading=false;showProgress(batch!=null&&batch.limited?"Часть архива недоступна или ограничена привязкой автомобиля.":"",false);}
 void fetchNext(int seq,int attempt){
  if(seq!=request||!valid()||batch==null||batch.complete()||reading)return;final long from=batch.cursor,to=batch.next();
  try{
   if(reader==null)reader=new HistoryClient.Reader(c,ids);
   reading=true;
   reader.read(from,to,batch.anchors(),(result,error)->a.runOnUiThread(()->{
    if(seq!=request||!valid())return;reading=false;
    if(error!=null){chunkFailed(seq,attempt,error);return;}
    batch.limited|=result.limited;
    if(!batch.accept(result.points,from,to,result.matchedAnchors)){stopLoading(seq,"Достигнут лимит истории в памяти");return;}
    render();if(batch.complete()){historyComplete();return;}
    showProgress("Загрузка истории · "+batch.percent()+"%",true);fetchNext(seq,0);
   }));
  }catch(Exception e){reading=false;stopLoading(seq,HistoryClient.errorText(e));}
 }
 void chunkFailed(int seq,int attempt,Exception error){
  if(seq!=request||!valid()||batch==null)return;reading=false;
  if(HistoryClient.retryable(error)&&attempt<2){showProgress(HistoryClient.errorText(error)+" · повтор "+(attempt+1)+"/2",true);c.ui.postDelayed(()->fetchNext(seq,attempt+1),1000L*(attempt+1));return;}
  if(HistoryClient.splittable(error)&&batch.split()){showProgress("Уменьшаем интервал · "+batch.percent()+"%",true);fetchNext(seq,0);return;}
  stopLoading(seq,HistoryClient.errorText(error));
 }
 void stopLoading(int seq,String text){if(seq!=request||!valid())return;showProgress(text+(batch!=null&&batch.cursor>batch.start?" · загружено "+batch.percent()+"%":""),false);retry.setVisibility(View.VISIBLE);retry.setOnClickListener(v->{if(!valid()||seq!=request||batch==null||reading)return;showProgress("Загрузка истории · "+batch.percent()+"%",true);fetchNext(seq,0);});}
 String date(long time,String pattern){return new SimpleDateFormat(pattern,Locale.getDefault()).format(new Date(time));}
 static final class Row {final String label,when;final int icon,tint;Row(String label,String when,int icon,int tint){this.label=label;this.when=when;this.icon=icon;this.tint=tint;}}
 void entry(String label,long time,String[] day,int icon,int tint){if(time<start||time>=end)return;String key=date(time,"dd.MM.yyyy");if(!key.equals(day[0])){day[0]=key;rows.add(new Row(key,"",0,MainActivity.ACCENT));}rows.add(new Row(label,date(time,journal?"HH:mm":"HH:mm:ss"),icon,tint));}
 View rowView(Row item,View old){LinearLayout row=old instanceof LinearLayout?(LinearLayout)old:new LinearLayout(a);row.removeAllViews();row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(a.dp(36));if(item.when.isEmpty()){row.addView(a.text(item.label,14,MainActivity.ACCENT));return row;}row.addView(a.text(item.when,12,MainActivity.MUTED),new LinearLayout.LayoutParams(a.dp(journal?52:72),-2));if(item.icon!=0){ImageView im=new ImageView(a);im.setImageResource(item.icon);im.setColorFilter(item.tint);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(20),a.dp(20));lp.rightMargin=a.dp(8);row.addView(im,lp);}row.addView(a.text(item.label,14,MainActivity.TEXT),new LinearLayout.LayoutParams(0,-2,1));return row;}
 void finishRows(){adapter.notifyDataSetChanged();}
 void render(){if(!valid()||data==null&&tecelEvents==null)return;body.removeAllViews();rows.clear();String[] day={""};if(journal){List<VehicleJournal.Event> events=direct?tecelEvents:VehicleJournal.derive(data,journalIds,start,batch==null?end:batch.cursor);if(!direct&&!demo)body.addView(a.text("Наблюдения HA · поездки определяются по датчикам. Это не полный архив автомобиля.",12,MainActivity.MUTED));for(VehicleJournal.Event e:events){if(filter!=0&&e.category!=filter)continue;int icon=e.category==VehicleJournal.GUARD?(e.positive?R.drawable.ic_guard_status:R.drawable.ic_guard_status_off):e.category==VehicleJournal.ENGINE?R.drawable.ic_engine:e.category==VehicleJournal.TRIPS?R.drawable.ic_nav_car:R.drawable.ic_list;entry(!direct&&!demo?"HA: "+e.text:e.text,e.time,day,icon,e.positive?VehicleDiagram.SYMBOL_GOOD:MainActivity.MUTED);}
   if(rows.isEmpty()){message(batch!=null&&!batch.complete()?"Ожидание событий…":"Нет событий за выбранный период");return;}finishRows();return;}

  List<HistoryLogic.Point> original=data.getOrDefault(ids.get(0),Collections.emptyList());List<HistoryLogic.Point> list=original;if(list.isEmpty()||list.stream().noneMatch(point->point.known()&&point.time<end)){message(batch!=null&&!batch.complete()?"Ожидание показаний…":"Нет данных за выбранный период");return;}
  JSONObject entity=c.entities.get(ids.get(0));String[] spec=entity==null?null:c.metric(entity);String fallback=spec!=null&&entity!=null&&"prizrak".equals(entity.optString("platform"))&&entity.optString("unique_id").startsWith("prizrak_")?HistoryLogic.nativeUnit(spec[0]):"";if(!fallback.isEmpty()){list=new ArrayList<>(original.size());for(HistoryLogic.Point point:original)list.add(point.unit.isEmpty()?new HistoryLogic.Point(point.time,point.state,fallback,point.synthetic,point.textual):point);}
  boolean numeric=false,nonNumeric=false;Set<String> units=new HashSet<>();for(HistoryLogic.Point point:list)if(point.known()){if(point.number()!=null){numeric=true;units.add(point.unit);}else nonNumeric=true;}
  if(numeric&&!nonNumeric&&units.size()==1&&ids.get(0).startsWith("sensor.")&&(spec==null||!RakApiVehicle.textField(spec[0]))){
   String unit=units.iterator().next();if(!direct&&!demo)body.addView(a.text("Между записями показано последнее состояние в HA, а не новые измерения. Непрерывная связь с автомобилем не подтверждается.",12,MainActivity.MUTED));
   TextView stats=a.text("",12,MainActivity.TEXT);stats.setGravity(Gravity.CENTER);stats.setSingleLine(true);stats.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);stats.setBackground(a.panel(DesignTokens.tint(MainActivity.PANEL,MainActivity.ACCENT,8),DesignTokens.CARD));body.addView(stats,new LinearLayout.LayoutParams(-1,a.dp(32)));
   body.addView(new HistoryChart(a,list,start,end,batch==null?end:batch.cursor,days,spec==null?ids.get(0):spec[0],unit,stats,selectedBucket,t->selectedBucket=t),new LinearLayout.LayoutParams(-1,a.dp(Math.max(72,Math.min(220,a.getResources().getConfiguration().screenHeightDp/4)))));
  }else if(numeric&&units.size()>1)body.addView(a.text("Единица измерения менялась · показан список значений",12,MainActivity.MUTED));
  body.addView(a.text(!direct&&!demo?"История наблюдений HA · не физическое время измерения":"История показаний",16,MainActivity.TEXT));appendHistory(list,list.size()-1,day,entity,spec);finishRows();
 }
 void appendHistory(List<HistoryLogic.Point> list,int from,String[] day,JSONObject e,String[] spec){
  String previous=null,previousUnit=null;for(int i=from;i>=0;i--){
   HistoryLogic.Point point=list.get(i);if(point.time<start||point.synthetic)continue;if(point.number()==null&&point.state.equals(previous)&&point.unit.equals(previousUnit))continue;previous=point.state;previousUnit=point.unit;String label=point.state;
   if(point.number()!=null){String u=point.unit;label=SensorPrecisionSettings.withUnit(c.p,c.metricScope(),spec==null?ids.get(0):spec[0],point.state,u);}
   else try{JSONObject s=new JSONObject().put("state",point.state).put("attributes",new JSONObject().put("unit_of_measurement",point.unit));if(e!=null)label=c.dashboardValue(e,s,spec);}catch(Exception ignored){}
   int icon=0,tint=MainActivity.MUTED;if(e!=null){icon=c.metricIcon(spec);if(spec!=null&&"guard".equals(spec[0])){icon="on".equals(point.state)?R.drawable.ic_guard_status:R.drawable.ic_guard_status_off;if("on".equals(point.state))label="Под охраной";else if("off".equals(point.state))label="Снят с охраны";tint="on".equals(point.state)?VehicleDiagram.SYMBOL_GOOD:"off".equals(point.state)?VehicleDiagram.SYMBOL_WARN:MainActivity.MUTED;}}
   entry(label,point.time,day,icon,tint);
  }
  }
}
