#!/usr/bin/env python3
"""Synthetic display-only timeout replay using the exact CloudScreen method; no transport."""
import argparse
import subprocess
import tempfile
from pathlib import Path

parser=argparse.ArgumentParser()
parser.add_argument('json_jar',type=Path)
parser.add_argument('--baseline',action='store_true')
args=parser.parse_args()
root=Path(__file__).resolve().parents[2]
src=root/'app/src/main/java/ru/rak/ha'
code=(subprocess.check_output(['git','show','96ecc4a0dd7409ed49de6e5e46abb8d78e36a823:app/src/main/java/ru/rak/ha/CloudScreen.java'],cwd=root,text=True)
      if args.baseline else (src/'CloudScreen.java').read_text())
start=code.index(' void expireAction(long now)')
end=code.index(' boolean starlineDirect()',start)
method=code[start:end]
with tempfile.TemporaryDirectory() as folder:
    out=Path(folder)
    projection=(src/'RakApiVehicle.java').read_text().split('    static final class Access')[0]
    projection=projection.replace('import android.content.Context;','').replace('import android.content.SharedPreferences;','')
    projection=projection.replace('    static String device(RakApiIdentity.Profile p) { return "rak-v1:" + p.clientId; }','')
    (out/'RakApiVehicle.java').write_text(projection+'}')
    extra=(src/'ExtraVehicleActions.java').read_text().splitlines()
    (out/'ExtraVehicleActions.java').write_text('package ru.rak.ha; import java.util.Arrays; final class ExtraVehicleActions { '+next(x for x in extra if 'static final String[] IDS' in x)+next(x for x in extra if 'static boolean known(' in x)+' }')
    (out/'BannerReplay.java').write_text('''package ru.rak.ha;
import java.time.Instant;
import java.util.function.BooleanSupplier;
import org.json.*;
final class BannerReplay {
 static final class Gate { boolean locked; }
 static final class Screen { boolean resumed=true;Gate gate=new Gate();String title,detail;boolean positive;boolean demo(){return false;}void banner(String t,String d,boolean p){title=t;detail=d;positive=p;} }
 static final class UI {int delays;void removeCallbacks(Runnable x){}void postDelayed(Runnable x,long delay){delays++;}}
 static final class Close {int closed;void close(){closed++;}}
 static final class Direct {DirectCloudModel.Vehicle latest;boolean current(){return true;}}
 static final class OnlineSettings {static boolean direct(boolean p){return p;}static String source(boolean p){return p?"pandora":"ha";}}
 static final class PandoraNeutralNotice {static final String WAIT_DETAIL="neutral";}
 static final class CloudScreen {
   static final class PendingAction extends ActionPlaceholder {}
   PendingAction pendingAction=new PendingAction(); Screen a=new Screen();UI ui=new UI();Close rakCommand=new Close();Direct external;
   boolean p,blocked,ready=true,active=true,allowed=true;int gen=1,clears;String selected="A";JSONObject rakAutostartFields=new JSONObject();Runnable actionTimeout=()->{};
   boolean haObserveAllowed(PendingAction p){return allowed;}
   void clearAction(){clears++;pendingAction=null;}
''' + method + '''\n }
 static class ActionPlaceholder { long deadline=100,sentWall,pandoraDispatch; boolean haCommand=true,accepted=true,pandoraNeutralReported;String key="autolaunch_on",device="A";int session=1;BooleanSupplier sameHaBinding=()->true; }
 static CloudScreen fixture(){CloudScreen c=new CloudScreen();long now=System.currentTimeMillis();c.pendingAction.sentWall=now-20_000;c.rakAutostartFields.put("rpm",new JSONObject().put("value",1100).put("quality","unverified").put("ha_observed_at",Instant.ofEpochMilli(now-1000).toString()).put("vehicle_measured_at",Instant.ofEpochMilli(now-2000).toString()));return c;}
 static void require(boolean good,String label){if(!good)throw new AssertionError(label);System.out.println("PASS "+label);}
 public static void main(String[] args){
   CloudScreen c=fixture();c.expireAction(99);require(c.clears==0&&c.rakCommand.closed==0&&c.ui.delays==1&&c.a.title==null,"no early unlock or banner");
   c.expireAction(100);require(c.clears==1&&c.rakCommand.closed==1&&"Двигатель работает".equals(c.a.title)&&c.a.detail.contains("сеанс автозапуска не подтверждён"),"physical readout after original timeout, without command success assertion");
   c=fixture();c.pendingAction.accepted=false;c.expireAction(100);require(!c.a.positive&&c.clears==1,"no admitted observation boundary");
   c=fixture();c.selected="B";c.expireAction(100);require(!c.a.positive,"different vehicle");
   c=fixture();c.pendingAction.sameHaBinding=()->false;c.expireAction(100);require(!c.a.positive,"binding changed");
   c=fixture();c.allowed=false;c.expireAction(100);require(!c.a.positive,"access revoked");
   c=fixture();c.pendingAction.key="autolaunch_off";c.expireAction(100);require(!c.a.positive,"STOP unchanged");
   c=fixture();c.a.gate.locked=true;c.expireAction(100);require(c.a.title==null,"no locked screen disclosure");
   c=fixture();c.rakAutostartFields=new JSONObject();c.expireAction(100);require(!c.a.positive,"no fresh evidence preserves uncertainty");
   c=fixture();c.p=true;c.pendingAction.haCommand=false;c.external=new Direct();long clock=System.currentTimeMillis();c.pendingAction.pandoraDispatch=clock-15_000;c.external.latest=new DirectCloudModel.Vehicle("A","test",new JSONObject().put("rpm",1100).put("provider_field_at",new JSONObject().put("engine_rpm",clock-2000)),java.util.Collections.emptySet());c.expireAction(100);require(c.a.positive&&"Двигатель работает".equals(c.a.title)&&c.a.detail.contains("Pandora"),"Pandora bound physical readout after original timeout");
   c=fixture();c.p=true;c.pendingAction.haCommand=false;c.external=new Direct();c.external.latest=new DirectCloudModel.Vehicle("A","test",new JSONObject().put("rpm",1100).put("provider_field_at",new JSONObject().put("engine_rpm",clock-2000)),java.util.Collections.emptySet());c.expireAction(100);require(!c.a.positive,"Pandora before actual dispatch remains unconfirmed");
 }
}
''')
    classes='AutostartState VehicleSafety HaVehicleLinkSnapshot HaVehicleLink HaVehicleRefresh RakCommandObservation DirectCloudModel PandoraStreamState ZontGps TecelModel TecelTelemetry WidgetFieldView'.split()
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-cp',str(args.json_jar.resolve()),'-d',str(out),str(out/'RakApiVehicle.java'),str(out/'ExtraVehicleActions.java'),str(out/'BannerReplay.java'),*[str(src/(n+'.java')) for n in classes]],check=True)
    subprocess.run(['java','-cp',str(out)+':'+str(args.json_jar.resolve()),'ru.rak.ha.BannerReplay'],check=True)
