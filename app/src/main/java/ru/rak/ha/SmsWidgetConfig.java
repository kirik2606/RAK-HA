package ru.rak.ha;
import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.os.*;
import android.widget.*;

/** Launcher configuration only. No sending, no credential access. */
public final class SmsWidgetConfig extends Activity {
 @Override public void onCreate(Bundle b){
  AppPalette palette=AppPalette.read(this);setTheme(palette.light?android.R.style.Theme_Material_Light_NoActionBar:android.R.style.Theme_Material_NoActionBar);super.onCreate(b);
  final int id=getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,AppWidgetManager.INVALID_APPWIDGET_ID);
  Intent result=new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id);setResult(RESULT_CANCELED,result);
  if(!SmsWidget.owns(this,id)){finish();return;}
  java.util.ArrayList<String> bindings=SmsWidget.choices(this);SharedPreferences p=SecureStorage.prefs(this);
  if(bindings.isEmpty()){new AlertDialog.Builder(this).setTitle("Настройте SMS в RAK HA").setMessage("Для добавления SMS-виджета нужен настроенный SMS-канал хотя бы одного автомобиля.").setPositiveButton("Закрыть",(d,k)->finish()).setOnCancelListener(d->finish()).show();return;}
  String before=VehicleProfiles.token(p);String[] names=new String[bindings.size()];for(int i=0;i<names.length;i++)names[i]=SmsWidget.choiceLabel(p,bindings.get(i));
  new AlertDialog.Builder(this).setTitle("Автомобиль SMS-виджета").setItems(names,(d,i)->{
   if(!VehicleProfiles.current(p,before)||!SmsWidget.owns(this,id)){finish();return;}
   String binding=bindings.get(i);SmsProfile.Config cfg=SmsProfile.capture(p,binding.isEmpty()?VehicleProfiles.active(p):binding);
   if(cfg==null||!cfg.ready()){finish();return;}
   SmsProtocol.Command[] commands=SmsProtocol.commands(cfg.model);String[] labels=new String[commands.length];for(int k=0;k<labels.length;k++)labels[k]=commands[k].label;
   final int[] choice={-1};
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Команда · "+VehicleProfiles.label(p,cfg.id)).setSingleChoiceItems(labels,-1,(dd,k)->{choice[0]=k;((AlertDialog)dd).getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(true);}).setNegativeButton("Отмена",(dd,k)->finish()).setPositiveButton("Добавить",(dd,k)->{
    if(choice[0]<0||!VehicleProfiles.current(p,before)||!SmsWidget.save(this,id,binding,cfg,commands[choice[0]].code)){finish();return;}
    SmsWidget.draw(this,AppWidgetManager.getInstance(this),id);setResult(RESULT_OK,result);finish();
   }).setOnCancelListener(dd->finish()).create();dialog.show();dialog.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(false);
  }).setNegativeButton("Отмена",(d,k)->finish()).setOnCancelListener(d->finish()).show();
 }
}
