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
 static int index(Context c,int id){String code=c.getSharedPreferences(STORE,0).getString("cmd_"+id,"");String model=SmsProfile.model(SecureStorage.prefs(c));String stored=c.getSharedPreferences(STORE,0).getString("model_"+id,SmsProtocol.TEC);return stored.equals(model)?SmsProtocol.index(model,code):-1;}
 static boolean configured(Context c){SharedPreferences p=c.getSharedPreferences("settings",0);return !VehicleProfiles.drafting(p)&&!DemoSession.enabled(c)&&LegalScreen.accepted(p)&&SmsProfile.configured(p);}
 static boolean owns(Context c,int id){return id!=AppWidgetManager.INVALID_APPWIDGET_ID&&new ComponentName(c,SmsWidget.class).equals(AppWidgetManager.getInstance(c).getAppWidgetInfo(id)==null?null:AppWidgetManager.getInstance(c).getAppWidgetInfo(id).provider);}
 static void refresh(Context c){AppWidgetManager m=AppWidgetManager.getInstance(c);for(int id:m.getAppWidgetIds(new ComponentName(c,SmsWidget.class)))draw(c,m,id);}
 static void draw(Context c,AppWidgetManager m,int id){
  int i=index(c,id);SmsProtocol.Command entry=i<0?null:SmsProtocol.commands(SmsProfile.model(SecureStorage.prefs(c)))[i];boolean bindingAllowed=WidgetBinding.permitted(SecureStorage.prefs(c),id);boolean ok=bindingAllowed&&configured(c)&&i>=0;AppPalette palette=AppPalette.read(c);Bundle size=m.getAppWidgetOptions(id);
  int width=size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),height=size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT);
  int layout=width>=145&&height<100?R.layout.widget_button_wide:height>0&&height<66?R.layout.widget_button_icon:R.layout.widget_button;
  RemoteViews v=new RemoteViews(c.getPackageName(),layout);
  v.setInt(R.id.widget_button_root,"setBackgroundResource",palette.light?R.drawable.widget_panel_light:palette.amoled?R.drawable.widget_panel_amoled:R.drawable.widget_panel);
  v.setViewVisibility(R.id.widget_refresh_overlay,android.view.View.GONE);v.setViewVisibility(R.id.widget_button_loading,android.view.View.GONE);v.setViewVisibility(R.id.widget_button_icon,android.view.View.VISIBLE);v.setImageViewResource(R.id.widget_button_icon,i<0?R.drawable.ic_nav_sms:MainActivity.ICONS[entry.icon]);v.setInt(R.id.widget_button_icon,"setColorFilter",ok?palette.accent:palette.muted);
  String label=!bindingAllowed?"Выберите авто":i<0?"Выбрать SMS":entry.shortLabel;if(layout!=R.layout.widget_button_icon){v.setTextViewText(R.id.widget_button,label+" · "+WidgetBinding.label(SecureStorage.prefs(c),id));v.setTextColor(R.id.widget_button,ok?palette.text:palette.muted);}
  v.setContentDescription(R.id.widget_button_root,label+" · "+WidgetBinding.label(SecureStorage.prefs(c),id)+" · SMS"+(ok?"":" · недоступно"));
  Intent intent=new Intent(c,WidgetActionActivity.class).setAction("ru.rak.ha.SMS_WIDGET").setData(android.net.Uri.parse("rak-sms-widget://"+id+"/"+VehicleProfiles.token(c))).putExtra(EXTRA,id).putExtra("vehicle_profile",VehicleProfiles.token(c)).putExtra("sms_model",SmsProfile.model(SecureStorage.prefs(c))).putExtra("sms_code",i<0?"":entry.code).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS|Intent.FLAG_ACTIVITY_NO_ANIMATION);
  if(!bindingAllowed){v.setOnClickPendingIntent(R.id.widget_button_root,VehicleWidgets.openVehicle(c,id));m.updateAppWidget(id,v);return;}
  v.setOnClickPendingIntent(R.id.widget_button_root,PendingIntent.getActivity(c,id,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));m.updateAppWidget(id,v);
 }
 @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){for(int id:ids)draw(c,m,id);}
 @Override public void onAppWidgetOptionsChanged(Context c,AppWidgetManager m,int id,Bundle options){draw(c,m,id);}
 @Override public void onDeleted(Context c,int[] ids){SharedPreferences.Editor e=c.getSharedPreferences(STORE,0).edit();for(int id:ids)e.remove("cmd_"+id).remove("model_"+id);e.apply();WidgetBinding.forget(c,ids);}
}
