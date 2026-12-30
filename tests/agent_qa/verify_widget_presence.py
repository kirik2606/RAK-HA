#!/usr/bin/env python3
"""Offline replay of the exact widget confirmation entry; no Android intents or network."""
from pathlib import Path
import subprocess,tempfile
src=Path(__file__).resolve().parents[2]/'app/src/main/java/ru/rak/ha/WidgetActionActivity.java'
source=src.read_text()
method=source[source.index(' void send(){'):source.index(' /** User-confirmed foreground handoff only;')]
fixture=r'''
package ru.rak.ha;
class WidgetPresenceReplay {
 static void require(boolean x,String label){if(!x)throw new AssertionError(label);}
 public static void main(String[] args){
  Fixture oldIntent=new Fixture();oldIntent.offline=true;oldIntent.send();
  require(oldIntent.dispatches==0,"saved START intent after explicit offline must never dispatch");
  Fixture stop=new Fixture();stop.offline=true;stop.action="stop";stop.send();
  require(stop.dispatches==1,"offline veto is not a STOP veto");
  Fixture stale=new Fixture();stale.send();require(stale.dispatches==1,"unknown/stale presence is not a START veto");
  Fixture sms=new Fixture();sms.offline=true;sms.sms=true;sms.send();require(sms.dispatches==1,"SMS path is untouched by online presence");
  Fixture pinned=new Fixture();pinned.onlineRoute=new ProfileWidgetRead.Route();pinned.offline=true;pinned.send();require(pinned.dispatches==0,"pinned START intent checks its own profile");
  System.out.println("Widget confirmation entry: 5 checks PASS");
 }
}
class Fixture {
 boolean sms,submitted,resumed=true,confirmed=true,authorized=true,offline;int dispatches,widgetId=1,smsId=1;long tecelReceipt=0;
 String device="fixture",action="start",verifier="",vehicleProfile="fixture",smsCode="fixture";Object smsConfig=new Object(),dialog=null;Prefs prefs=new Prefs();ProfileWidgetRead.Route onlineRoute;
 boolean reading(){return false;}void readBusy(){}boolean sameSms(){return true;}boolean sameSource(){return true;}void finish(){}boolean isFinishing(){return false;}void cancelBio(){}void composeSmsWidget(){dispatches++;}boolean checkKey(){return true;}void overridePendingTransition(int a,int b){}
 Object getSystemService(String key){return new KeyguardManager();}static final String KEYGUARD_SERVICE="keyguard";
 void offlineNotice(){}
 boolean offlineStart(){return !sms&&"start".equals(action)&&offline;}
'''+method.replace('if(dialog!=null){dialog.dismiss();dialog=null;}','if(dialog!=null){dialog=null;}')+r'''
}
class Prefs{boolean contains(String s){return false;}String getString(String k,String d){return "cloud_device".equals(k)?"fixture":d;}}
class KeyguardManager{boolean isDeviceLocked(){return false;}}
class DemoSession{static boolean enabled(Fixture a){return false;}}
class VehicleProfiles{static boolean drafting(Prefs p){return false;}}
class LegalScreen{static boolean accepted(Prefs p){return true;}}
class VariantFeatures{static boolean COMPOSER=true;}
class SmsWidgetTransport{static boolean send(Fixture a,int id,Object config,String code,String profile){a.dispatches++;return true;}}
class Toast{static final int LENGTH_LONG=1;static Toast makeText(Fixture a,String message,int timeout){return new Toast();}void show(){}}
class ProfileWidgetRead{static class Route{String device="fixture";}}
class ProfileWidgetCommand{static void dispatch(Fixture a,int id,ProfileWidgetRead.Route route,String action,String verifier,long receipt,java.util.function.BooleanSupplier valid,Runnable done){a.dispatches++;}}
class WidgetCommand{static void dispatch(Fixture a,String action,String device,String verifier,long receipt,java.util.function.BooleanSupplier valid,Runnable done){a.dispatches++;}}
'''
with tempfile.TemporaryDirectory() as out:
 p=Path(out)/'WidgetPresenceReplay.java';p.write_text(fixture)
 subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-d',out,str(p)],check=True)
 subprocess.run(['java','-cp',out,'ru.rak.ha.WidgetPresenceReplay'],check=True)
