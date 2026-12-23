package ru.rak.ha;
import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.widget.RemoteViews;

/** Each widget stores its own explicit command, never credentials. */
public final class SmsWidget extends AppWidgetProvider {
 static final String STORE="sms_widget_commands",EXTRA="sms_widget_id";
 static final String CMD="sms_widget_cmd:",MODEL="sms_widget_model:";
 static SmsProfile.Config config(Context c,int id){SharedPreferences p=SecureStorage.prefs(c);return SmsProfile.capture(p,WidgetBinding.smsTarget(p,id));}
 static int index(Context c,int id){return index(c,id,config(c,id));}
 static int index(Context c,int id,SmsProfile.Config cfg){if(cfg==null)return -1;SharedPreferences p=SecureStorage.prefs(c),old=c.getSharedPreferences(STORE,0);String code=p.getString(CMD+id,old.getString("cmd_"+id,""));String stored=p.getString(MODEL+id,old.getString("model_"+id,SmsProtocol.TEC));return stored.equals(cfg.model)?SmsProtocol.index(cfg.model,code):-1;}
 static boolean configured(Context c,int id){SmsProfile.Config cfg=config(c,id);return !DemoSession.enabled(c)&&LegalScreen.accepted(c)&&cfg!=null&&cfg.ready();}
 static boolean save(Context c,int id,String binding,SmsProfile.Config cfg,String code){
  synchronized(WidgetCommand.lock){
   SharedPreferences p=SecureStorage.prefs(c);String selected=binding.isEmpty()?VehicleProfiles.active(p):binding;
   if(!owns(c,id)||DemoSession.enabled(c)||!LegalScreen.accepted(c)||VehicleProfiles.drafting(p)||!selected.equals(cfg.id)||!cfg.ready()||!cfg.same(SmsProfile.capture(p,selected))||SmsProtocol.index(cfg.model,code)<0)return false;
   return p.edit().putString(WidgetBinding.PREFIX+id,binding).putString(CMD+id,code).putString(MODEL+id,cfg.model).commit();
  }
 }
 static java.util.ArrayList<String> choices(Context c){
  SharedPreferences p=SecureStorage.prefs(c);java.util.ArrayList<String> out=new java.util.ArrayList<>();
  if(DemoSession.enabled(c)||!LegalScreen.accepted(c)||VehicleProfiles.drafting(p))return out;
  SmsProfile.Config active=SmsProfile.capture(p,VehicleProfiles.active(p));if(active!=null&&active.ready())out.add("");
  for(String id:VehicleProfiles.ids(p)){SmsProfile.Config cfg=SmsProfile.capture(p,id);if(cfg!=null&&cfg.ready())out.add(id);}return out;
 }
 static String choiceLabel(SharedPreferences p,String binding){return binding.isEmpty()?"Следовать активному автомобилю":VehicleProfiles.label(p,binding);}
 static void chooseInApp(MainActivity a,int id){
  java.util.ArrayList<String> bindings=choices(a);if(bindings.isEmpty()){a.notice("Сначала настройте SMS для автомобиля");return;}
  String[] labels=new String[bindings.size()];for(int i=0;i<labels.length;i++)labels[i]=choiceLabel(a.prefs,bindings.get(i));
  String before=VehicleProfiles.token(a.prefs);
  new UiDialog(a).setTitle("Автомобиль SMS-виджета").setItems(labels,(d,i)->{
   if(!VehicleProfiles.allowed(a)||!VehicleProfiles.current(a.prefs,before)||!owns(a,id))return;
   String binding=bindings.get(i);SmsProfile.Config cfg=SmsProfile.capture(a.prefs,binding.isEmpty()?VehicleProfiles.active(a.prefs):binding);if(cfg==null||!cfg.ready())return;
   SmsProtocol.Command[] commands=SmsProtocol.commands(cfg.model);String[] names=new String[commands.length];for(int k=0;k<names.length;k++)names[k]=commands[k].label;
   new UiDialog(a).setTitle("Команда · "+VehicleProfiles.label(a.prefs,cfg.id)).setItems(names,(dd,k)->{
    if(!VehicleProfiles.allowed(a)||!VehicleProfiles.current(a.prefs,before)||!save(a,id,binding,cfg,commands[k].code)){a.notice("Привязка изменена · повторите настройку");return;}
    draw(a,AppWidgetManager.getInstance(a),id);a.widgetsHelp();
   }).setNegativeButton("Отмена",null).show();
  }).setNegativeButton("Отмена",null).show();
 }
 static boolean configured(Context c){SharedPreferences p=c.getSharedPreferences("settings",0);return !VehicleProfiles.drafting(p)&&!DemoSession.enabled(c)&&LegalScreen.accepted(p)&&SmsProfile.configured(p);}
 static boolean owns(Context c,int id){return id!=AppWidgetManager.INVALID_APPWIDGET_ID&&new ComponentName(c,SmsWidget.class).equals(AppWidgetManager.getInstance(c).getAppWidgetInfo(id)==null?null:AppWidgetManager.getInstance(c).getAppWidgetInfo(id).provider);}
 static void refresh(Context c){AppWidgetManager m=AppWidgetManager.getInstance(c);for(int id:m.getAppWidgetIds(new ComponentName(c,SmsWidget.class)))draw(c,m,id);}
 static void draw(Context c,AppWidgetManager m,int id){
  SmsProfile.Config cfg=config(c,id);int i=index(c,id,cfg);SmsProtocol.Command entry=i<0||cfg==null?null:SmsProtocol.commands(cfg.model)[i];boolean bindingAllowed=cfg!=null;boolean ok=bindingAllowed&&configured(c,id)&&entry!=null;AppPalette palette=AppPalette.read(c);Bundle size=m.getAppWidgetOptions(id);
  int width=size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),height=size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT);
  int layout=width>=145&&height<100?R.layout.widget_button_wide:height>0&&height<66?R.layout.widget_button_icon:R.layout.widget_button;
  RemoteViews v=new RemoteViews(c.getPackageName(),layout);
  v.setInt(R.id.widget_button_root,"setBackgroundResource",palette.light?R.drawable.widget_panel_light:palette.amoled?R.drawable.widget_panel_amoled:R.drawable.widget_panel);
  v.setViewVisibility(R.id.widget_refresh_overlay,android.view.View.GONE);v.setViewVisibility(R.id.widget_button_loading,android.view.View.GONE);v.setViewVisibility(R.id.widget_button_icon,android.view.View.VISIBLE);v.setImageViewResource(R.id.widget_button_icon,entry==null?R.drawable.ic_nav_sms:MainActivity.ICONS[entry.icon]);v.setInt(R.id.widget_button_icon,"setColorFilter",ok?palette.accent:palette.muted);
  String label=!bindingAllowed?"Выберите авто":entry==null?"Выбрать SMS":entry.shortLabel;if(layout!=R.layout.widget_button_icon){v.setTextViewText(R.id.widget_button,label+" · "+WidgetBinding.label(SecureStorage.prefs(c),id));v.setTextColor(R.id.widget_button,ok?palette.text:palette.muted);}
  v.setContentDescription(R.id.widget_button_root,label+" · "+WidgetBinding.label(SecureStorage.prefs(c),id)+(VariantFeatures.COMPOSER?" · открыть SMS-приложение":" · SMS")+(ok?"":" · недоступно"));
  if(!ok){v.setOnClickPendingIntent(R.id.widget_button_root,VehicleWidgets.openVehicle(c,id));m.updateAppWidget(id,v);return;}
  v.setOnClickPendingIntent(R.id.widget_button_root,actionPendingIntent(c,id,cfg,entry));m.updateAppWidget(id,v);
 }
 static Intent actionIntent(Context c,int id,SmsProfile.Config cfg,SmsProtocol.Command entry){
  return new Intent(c,WidgetActionActivity.class).setAction(VariantFeatures.SMS_WIDGET).setData(android.net.Uri.parse("rak-sms-widget://"+id+"/"+VehicleProfiles.token(c))).putExtra(EXTRA,id).putExtra("vehicle_profile",VehicleProfiles.token(c)).putExtra("sms_profile_id",cfg.id).putExtra("sms_model",cfg.model).putExtra("sms_code",entry.code).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS|Intent.FLAG_ACTIVITY_NO_ANIMATION);
 }
 static PendingIntent actionPendingIntent(Context c,int id,SmsProfile.Config cfg,SmsProtocol.Command entry){
  return PendingIntent.getActivity(c,id,actionIntent(c,id,cfg,entry),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
 }
 @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){for(int id:ids)draw(c,m,id);}
 @Override public void onAppWidgetOptionsChanged(Context c,AppWidgetManager m,int id,Bundle options){draw(c,m,id);}
 @Override public void onDeleted(Context c,int[] ids){SharedPreferences.Editor e=c.getSharedPreferences(STORE,0).edit();for(int id:ids)e.remove("cmd_"+id).remove("model_"+id);e.apply();SharedPreferences.Editor settings=SecureStorage.prefs(c).edit();for(int id:ids)settings.remove(CMD+id).remove(MODEL+id);settings.apply();WidgetBinding.forget(c,ids);}
}
