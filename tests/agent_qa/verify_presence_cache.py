#!/usr/bin/env python3
"""Run exact scoped WidgetPresence cache plus real reducer; fake only Android storage/route boundary."""
from pathlib import Path
import subprocess,tempfile
src=Path(__file__).resolve().parents[2]/'app/src/main/java/ru/rak/ha'
with tempfile.TemporaryDirectory() as output:
 out=Path(output)
 (out/'Context.java').write_text('package android.content; public class Context {}')
 (out/'SharedPreferences.java').write_text('''package android.content;
 public interface SharedPreferences {String getString(String k,String d);long getLong(String k,long d);Editor edit();
 interface Editor {Editor putString(String k,String v);Editor putLong(String k,long v);Editor remove(String k);void apply();}}''')
 (out/'CacheReplay.java').write_text('''package ru.rak.ha;
 import android.content.*; import java.util.*;
 public class CacheReplay {
 static final long W=1800000000000L; static final Context C=new Context();
 static void check(boolean x,String label){if(!x)throw new AssertionError(label);}
 static ProfileWidgetRead.Route A=new ProfileWidgetRead.Route("A","first"),B=new ProfileWidgetRead.Route("B","second");
 static void record(ProfileWidgetRead.Route r,long physical,long off,long on,long oa,long pa){WidgetPresence.record(C,r,new HaVehicleLink.Snapshot(true,physical,physical,off,0,on,oa,pa));}
 static HaVehicleLink.View read(ProfileWidgetRead.Route r,long now){return WidgetPresence.view(C,r,now);}
 public static void main(String[] args){
  record(A,W-150000,W-1000,0,W-10000,0);
  check(read(A,W).phase==HaVehicleLink.Phase.OFFLINE,"current loss");
  record(A,0,W-500,0,W-10000,0);check(read(A,W).at==W-1000,"repeat not renewed");
  record(A,0,0,W-100,W-10000,W-10000);check(read(A,W).phase==HaVehicleLink.Phase.OFFLINE,"same activity positive cannot clear loss");
  check(read(B,W).phase==HaVehicleLink.Phase.UNCONFIRMED,"different profile no evidence");
  check(WidgetPresence.hasScopedLoss(C,A)&&!WidgetPresence.hasScopedLoss(C,B),"only original loss scope supports presentation restoration");
  record(A,0,0,W-50,0,W-5000);check(read(A,W).phase==HaVehicleLink.Phase.LIVE,"newer explicit scope report restores presence");
  record(A,0,W,0,W-8000,0);check(read(A,W).phase==HaVehicleLink.Phase.LIVE,"older activity offline cannot replace newer positive");
  record(A,0,W,0,W-5000,0);check(read(A,W).phase==HaVehicleLink.Phase.OFFLINE,"equal activity explicit false wins");
  check(!read(A,W+120001).blocksStart(AutostartState.START),"loss expires to unknown/stale, not a forever gate");
  ProfileWidgetRead.Route changed=new ProfileWidgetRead.Route("A","new-credential-scope");check(read(changed,W).phase==HaVehicleLink.Phase.UNCONFIRMED,"credential scope replacement cannot inherit previous status");
  WidgetPresence.clear(C,A);check(read(A,W).phase==HaVehicleLink.Phase.UNCONFIRMED&&!WidgetPresence.hasScopedLoss(C,A),"access loss clears scoped proof and restoration");
  System.out.println("WidgetPresence persistent scope, ordering, expiry and clear: 11 PASS");
 }
 }
 class WidgetCommand{static final Object lock=new Object();}
 class DirectCloudModel{static long presenceWindow(String source){return 120000;}}
 class WidgetViewStore{static ProfileWidgetRead.Route active(Context c,String d){return null;}}
 class ProfileWidgetRead{
 static final Map<String,Prefs> map=new HashMap<>();static SharedPreferences cache(Context c,String id){return map.computeIfAbsent(id,k->new Prefs());}
 static class Route{final String id,identity,source="ha";Route(String id,String identity){this.id=id;this.identity=identity;}boolean current(Context c){return true;}}
 }
 class Prefs implements SharedPreferences,SharedPreferences.Editor {Map<String,Object> data=new HashMap<>();public String getString(String k,String d){return (String)data.getOrDefault(k,d);} public long getLong(String k,long d){return (Long)data.getOrDefault(k,d);} public Editor edit(){return this;}public Editor putString(String k,String v){data.put(k,v);return this;}public Editor putLong(String k,long v){data.put(k,v);return this;}public Editor remove(String k){data.remove(k);return this;}public void apply(){}}
 ''')
 names=['WidgetPresence','HaVehicleLink','HaVehicleRefresh','AutostartState','VehicleSafety']
 subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-d',output,*map(str,out.glob('*.java')),*[str(src/(n+'.java')) for n in names]],check=True)
 subprocess.run(['java','-cp',output,'ru.rak.ha.CacheReplay'],check=True)
