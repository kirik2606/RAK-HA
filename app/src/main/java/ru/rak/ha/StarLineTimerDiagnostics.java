package ru.rak.ha;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Build;
import android.os.PersistableBundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Direct StarLine only. Displays data already read by the foreground session. */
final class StarLineTimerDiagnostics {
 static final String TITLE="Диагностика таймера StarLine";
 private StarLineTimerDiagnostics(){}
 static boolean visible(CloudScreen c){
  return c.attached&&!c.a.demo()&&!VehicleProfiles.drafting(c.p)
    &&"starline".equals(OnlineSettings.source(c.p))&&!c.selected.isEmpty();
 }
 private static boolean allowed(CloudScreen c,String profile,String device){
  return visible(c)&&c.active&&c.a.resumed&&"cloud".equals(c.a.page)&&c.a.gate!=null&&!c.a.gate.locked
    &&LegalScreen.accepted(c.p)&&!SecureStorage.deviceLocked(c.a)
    &&StarLineTimerSnapshot.sameBinding(profile,device,VehicleProfiles.token(c.p),c.selected);
 }
 static StarLineTimerSnapshot read(CloudScreen c,String profile,String device){
  if(!allowed(c,profile,device)||c.blocked)return null;
  ExternalCloudSession session=c.external;
  if(session==null||!session.current()||session.latest==null||!device.equals(session.latest.id))return null;
  return session.latest.starLineTimer;
 }
 static void open(CloudScreen c){
  String profile=VehicleProfiles.token(c.p),device=c.selected;
  if(!allowed(c,profile,device))return;
  c.closeStarLineTimer();
  MainActivity a=c.a;
  LinearLayout body=a.vertical();
  TextView info=a.text("Снимок штатного чтения. Единица r_start_timer не подтверждена; это не обратный отсчёт.",14,MainActivity.TEXT);
  body.addView(info);
  TextView value=a.text("",15,MainActivity.TEXT);
  value.setPadding(0,a.dp(8),0,a.dp(8));
  body.addView(value);
  TextView update=a.text("",13,MainActivity.MUTED);
  body.addView(update);
  Button copy=a.button("Копировать снимок",false);
  body.addView(copy);
  Dialog dialog=new UiDialog(a).setTitle(TITLE).setView(body).setNegativeButton("Закрыть",null).show();
  c.starLineTimerDialog=dialog;
  Runnable tick=new Runnable(){
   @Override public void run(){
    if(!dialog.isShowing()||c.starLineTimerDialog!=dialog)return;
    if(!allowed(c,profile,device)){dialog.dismiss();return;}
    long now=System.currentTimeMillis();
    StarLineTimerSnapshot sample=read(c,profile,device);
    String row=sample==null?"Снимка таймера пока нет.":sample.export(now);
    if(!row.contentEquals(value.getText()))value.setText(row);
    copy.setEnabled(sample!=null&&sample.timer!=null&&sample.active!=null&&sample.stamp!=null
      &&sample.quality(now)!=StarLineTimerSnapshot.Quality.MISSING);
    String status=c.blocked?"Подключение StarLine недоступно."
      :DirectCloudApi.cooldown(DirectCloudModel.STARLINE)>0?"StarLine ограничил запросы. Ждём окончания лимита."
      :"Снимок обновляется только при штатном чтении этого автомобиля. Этот экран не делает новых запросов.";
    if(!status.contentEquals(update.getText()))update.setText(status);
    c.ui.postDelayed(this,1000L);
   }
  };
  copy.setOnClickListener(v->{
   StarLineTimerSnapshot sample=read(c,profile,device);
   long now=System.currentTimeMillis();
   if(sample==null||sample.quality(now)==StarLineTimerSnapshot.Quality.MISSING)return;
   ClipboardManager clipboard=a.getSystemService(ClipboardManager.class);
   if(clipboard==null)return;
   ClipData clip=ClipData.newPlainText(TITLE,sample.export(now));
   if(Build.VERSION.SDK_INT>=33){
    PersistableBundle extras=new PersistableBundle();
    extras.putBoolean("android.content.extra.IS_SENSITIVE",true);
    clip.getDescription().setExtras(extras);
   }
   clipboard.setPrimaryClip(clip);
   a.notice("Снимок скопирован");
  });
  dialog.setOnDismissListener(d->{c.ui.removeCallbacks(tick);a.dialogs.remove(dialog);if(c.starLineTimerDialog==dialog)c.starLineTimerDialog=null;});
  tick.run();
 }
}
