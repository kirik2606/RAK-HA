#!/usr/bin/env python3
"""Exercise the release dashboard loop with offline session/clock ports. No CI lane."""
import subprocess
import tempfile
from pathlib import Path

src = Path(__file__).resolve().parents[2] / "app/src/main/java/ru/rak/ha"
dashboard = (src / "RakDashboard.java").read_text()
loop = dashboard[dashboard.index("    static boolean blocksAutomaticReconnect"):dashboard.index("    @Override public void close()")]
ports = """
package ru.rak.ha;
import java.io.*; import java.util.*; import java.util.concurrent.atomic.AtomicBoolean;
class Probe {
 final AtomicBoolean refresh=new AtomicBoolean(); final Queue<Long> providerManual=new ArrayDeque<>();
 final Access access=new Access(); Object read; RakApiSession session; final Screen c=new Screen();
 final String mode; boolean done=false; int snapshots,interrupted,failed; boolean denied,blocked;
 final List<Long> connects=new ArrayList<>(), locations=new ArrayList<>(), closes=new ArrayList<>();
 Probe(String m){mode=m;c.rakLive=this;}
 class Access { RakApiSession connect(Object scope)throws IOException{connects.add(SystemClock.time);
  if(connects.size()>8)throw new AssertionError("unbounded reconnects");
  if(mode.equals("revoke")&&connects.size()==2)throw new RakApiTransport.Refused(true);
  if(mode.equals("primary")&&connects.size()==2)throw new IOException("primary failed");
  return new RakApiSession();
 }}
 class RakApiSession implements AutoCloseable {
  boolean external(){return false;} JSONObject capabilities(){return new JSONObject();}
  JSONObject state(){return new JSONObject();} JSONObject stateExtended(){return state();}
  JSONObject location()throws IOException{locations.add(SystemClock.time);
   if(mode.equals("omit"))throw new RakApiTransport.Refused(false);
   if(mode.equals("rearm")&&locations.size()==2)return new JSONObject();
   throw new Http502();
  }
  void finish(){} void telemetryDiagnostic(JSONObject ignored){} public void close(){closes.add(SystemClock.time);}
 }
 class Screen{Probe rakLive; final Ui ui=new Ui(); void rakOptionalInterrupted(){interrupted++;}
  void rakFailure(String msg,boolean b,boolean d){failed++;blocked=b;denied=d;done=true;}}
 static class Ui{void post(Runnable r){r.run();}}
 static class Thread{static void sleep(long t){SystemClock.time+=t;}}
 static class SystemClock{static long time;static long elapsedRealtime(){return time;}}
 static class JSONObject{}
 static class RakApiVehicle{static boolean available(JSONObject o,String k){return true;}static JSONObject fields(JSONObject o){return o;}}
 static class RakSensorCatalog{static boolean enabled(JSONObject o){return false;}}
 static class RakTelemetrySummary{static JSONObject of(JSONObject...o)throws org.json.JSONException{return new JSONObject();}}
 static class Http502 extends IOException{}
 static class RakApiTransport{
  enum Failure{NETWORK,SECURITY_OR_PROTOCOL,ENDPOINT,CLOSED}
  static class ConnectFailure extends IOException{Failure kind;}
  static class Refused extends IOException{boolean forbidden;Refused(boolean x){forbidden=x;}}
 }
 static class SecureStorage{static boolean needsAuth(Exception e){return false;}static String error(Exception e){return "";}
  static class MigrationRequired extends Exception{}}
 static class RakConnectionLog{static class Diagnostic{int http=502;}
  static Diagnostic diagnostic(Exception e){return e instanceof Http502?new Diagnostic():null;}static String explanation(Exception e,String s){return s;}}
 boolean current(){return !done;}
 void check()throws IOException{if(!current())throw new IOException("scope closed");}
 boolean fast(){return false;}
 boolean refreshProviderAfterSnapshot(RakApiSession s,JSONObject caps,JSONObject state,boolean allowed){return false;}
 void post(JSONObject caps,JSONObject state,JSONObject location,JSONObject catalog,boolean ext,boolean full){snapshots++;
  if((mode.equals("sustain")||mode.equals("rearm"))&&connects.size()==3||mode.equals("omit")&&full)done=true;}
 void expect(boolean ok,String msg){if(!ok)throw new AssertionError(mode+" "+msg+": connect="+connects+", gps="+locations+", close="+closes);}
 static Probe probe(String mode){SystemClock.time=0; Probe p=new Probe(mode);p.run();return p;}
 public static void main(String[] args){
  Probe p=probe("sustain");p.expect(p.connects.equals(List.of(0L,0L,35000L)),"first optional-only renewal should be immediate; repeated failure retains backoff");
  p.expect(p.locations.equals(List.of(0L,30000L))&&p.interrupted==2&&p.closes.size()==3,"GPS cooldown or session cleanup");
  p=probe("rearm");p.expect(p.connects.equals(List.of(0L,0L,35000L))&&p.locations.equals(List.of(0L,30000L,35000L)),"successful GPS resets fast-renew budget");
  p=probe("omit");p.expect(p.connects.size()==1&&p.interrupted==0&&!p.blocked,"authenticated optional omission does not discard transport");
  for(String m:List.of("revoke","primary")){p=probe(m);
   p.expect(p.connects.equals(List.of(0L,0L))&&p.closes.size()==1&&p.snapshots==2&&p.failed==1&&p.denied==m.equals("revoke"),"failed primary goes through normal failure path, no new snapshot/retry");}
  System.out.println("PASS: optional RENEW, repeated 502, success/re-arm, OMIT, revoked and failed primary; no command transport.");
 }
"""
with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp)
    (path / "Probe.java").write_text(ports + loop + "\n}")
    (path / "JSONException.java").write_text("package org.json; public class JSONException extends Exception{}")
    subprocess.run(["java", "-m", "jdk.compiler/com.sun.tools.javac.Main", "-d", tmp,
                    str(path / "JSONException.java"), str(path / "Probe.java"), str(src / "ReadRecovery.java")], check=True)
    subprocess.run(["java", "-cp", tmp, "ru.rak.ha.Probe"], check=True)
