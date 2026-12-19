package ru.rak.ha;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.Button;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/** Real dialog on an isolated emulator. Nothing starts or refreshes the synthetic session. */
final class StarLineDiagnosticUiProbe {
 static void run(Instrumentation instrumentation,Context context)throws Exception{
  RakOfflineVisualProbe page=new RakOfflineVisualProbe(instrumentation,context);
  SharedPreferences p=SecureStorage.prefs(context);
  if(!p.edit().putInt("legal_revision",LegalScreen.REVISION).commit())throw new AssertionError("diagnostic fixture consent");
  MainActivity a=page.launch();
  instrumentation.waitForIdleSync();
  page.ui("starline-diagnostic-dialog",()->{
   try{
    CloudScreen c=a.cloud;
    c.pause();
    SharedPreferences.Editor e=p.edit();
    SecureStorage.write(a,e,SecureStorage.Kind.EXTERNAL,"{\"provider\":\"starline\"}".getBytes(StandardCharsets.UTF_8));
    RakOfflineVisualProbe.require(e.putString("online_source","starline").putString("direct_provider","starline")
      .putString("external_device","12").putString("cloud_device","12").commit());
    c.selected="12";
    c.show();
    c.active=true;c.blocked=false;
    ExternalCloudSession session=new ExternalCloudSession(c);
    c.external=session;
    long now=System.currentTimeMillis();
    DirectCloudModel.Vehicle v=new DirectCloudModel.Vehicle("12","synthetic",new JSONObject(),Collections.emptySet());
    v.starLineTimer=StarLineTimerSnapshot.of(45,true,now/1000);
    session.latest=v;
    c.render();
    RakOfflineVisualProbe.require(c.starLineTimerHelp.getVisibility()==View.VISIBLE&&c.starLineTimerHelp.performClick());
    View view=c.starLineTimerDialog.getWindow().getDecorView();
    RakOfflineVisualProbe.require(RakOfflineVisualProbe.textView(view,v.starLineTimer.export(now))!=null);
    Button copy=(Button)RakOfflineVisualProbe.textView(view,"Копировать снимок");
    RakOfflineVisualProbe.require(copy!=null&&copy.isEnabled());
    RakOfflineVisualProbe.require(StarLineTimerDiagnostics.read(c,VehicleProfiles.token(p),"34")==null);
    c.closeStarLineTimer();
    v.starLineTimer=null;
    RakOfflineVisualProbe.require(c.starLineTimerHelp.performClick());
    view=c.starLineTimerDialog.getWindow().getDecorView();
    RakOfflineVisualProbe.require(RakOfflineVisualProbe.textView(view,"Снимка таймера пока нет.")!=null);
    RakOfflineVisualProbe.require(!RakOfflineVisualProbe.textView(view,"Копировать снимок").isEnabled());
    c.closeStarLineTimer();
    session.api.limit(60000);
    RakOfflineVisualProbe.require(c.starLineTimerHelp.performClick());
    view=c.starLineTimerDialog.getWindow().getDecorView();
    RakOfflineVisualProbe.require(RakOfflineVisualProbe.textView(view,"StarLine ограничил запросы. Ждём окончания лимита.")!=null);
    v.starLineTimer=StarLineTimerSnapshot.of(45,true,now/1000);
    String binding=VehicleProfiles.token(p);
    c.blocked=true;
    RakOfflineVisualProbe.require(StarLineTimerDiagnostics.read(c,binding,"12")==null);
    c.blocked=false;
    p.edit().remove("external_cipher").remove("external_iv").commit();
    RakOfflineVisualProbe.require(StarLineTimerDiagnostics.read(c,binding,"12")==null);
    c.disconnect("Исчезла синтетическая привязка");
    RakOfflineVisualProbe.require(c.starLineTimerDialog==null||!c.starLineTimerDialog.isShowing());
    p.edit().putString("online_source","ha").commit();
    c.render();
    RakOfflineVisualProbe.require(c.starLineTimerHelp.getVisibility()==View.GONE);
    c.pause();
    a.finish();
   }catch(Exception e){throw new AssertionError("StarLine diagnostic UI fixture",e);}
  });
 }
}
