#!/usr/bin/env python3
"""Offline replay of the exact CloudScreen command entry point on a recognized hold/tap.
Android views/preferences and provider transport are fixture boundaries; no RPC or CI job.
"""
import argparse
from pathlib import Path
import subprocess
import tempfile

parser = argparse.ArgumentParser()
parser.add_argument("json_jar", type=Path)
args = parser.parse_args()
tests = Path(__file__).resolve().parent
src = tests.parents[1] / "app/src/main/java/ru/rak/ha"
source = (src / "CloudScreen.java").read_text()


def section(first, following):
    return source[source.index(first):source.index(following, source.index(first))]


with tempfile.TemporaryDirectory() as output:
    out = Path(output)
    code = r'''
package ru.rak.ha;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class HoldConfirmationReplay {
 static int n;
 static void check(boolean value, String why) { if(!value)throw new AssertionError(why);n++; }
 static Fixture previous() { return new Fixture(System.currentTimeMillis()-30_000); }
 public static void main(String[] args) throws Exception {
  Fixture first=new Fixture(0);first.press(true);
  check(first.a.dialogs==0&&first.tecel.sends==1,"first recognized hold sends once");
  Fixture prior=previous();Object shown=prior.directHumanStartChoice();
  prior.press(true);
  check(prior.a.dialogs==0&&prior.tecel.sends==1,"recognized hold after prior receipt must send once with no second popup");
  check(prior.persisted>0&&prior.persisted==prior.pendingAction.humanStartAttempt
      &&prior.retained.pendingAttempt()==prior.persisted,"prior receipt is atomically replaced before I/O");
  prior.invoke("autolaunch_on","Автозапуск",true,0,2,true,null,shown);
  check(prior.tecel.sends==1,"stale/repeated gesture does not send twice");
  Fixture tap=previous();tap.press(false);
  check(tap.a.dialogs==1&&tap.tecel.sends==0,"short tap requires confirmation, zero I/O");
  check(tap.a.message.contains("Предыдущий запуск не подтверждён RAK"),"prior attempt warning remains on short tap");
  tap.a.accept.run();check(tap.tecel.sends==1,"explicit tap confirmation sends once");
  Fixture cancel=previous();cancel.press(false);
  check(cancel.a.dialogs==1&&cancel.tecel.sends==0&&cancel.retained.pendingAttempt()==cancel.persisted,"dismiss before confirmation does not reserve/send");
  Fixture tooSoon=new Fixture(System.currentTimeMillis()-1_000);
  check(tooSoon.directHumanStartChoice()==null,"existing command window remains ineligible");
  tooSoon.press(true);check(tooSoon.a.dialogs==0&&tooSoon.tecel.sends==0,"no dispatch within established prior window");
  Fixture blocked=previous();Object stale=blocked.directHumanStartChoice();blocked.running=true;
  blocked.invoke("autolaunch_on","Автозапуск",true,0,2,true,null,stale);
  check(blocked.tecel.sends==0&&blocked.a.dialogs==0,"explicit engine-running interlock rejects stale choice");
  Fixture revoked=previous();stale=revoked.directHumanStartChoice();revoked.tecel.permission=false;
  revoked.invoke("autolaunch_on","Автозапуск",true,0,2,true,null,stale);
  check(revoked.tecel.sends==0&&revoked.a.dialogs==0,"revoked provider permission rejects stale choice");
  Fixture lock=previous();stale=lock.directHumanStartChoice();lock.a.gate.locked=true;
  lock.invoke("autolaunch_on","Автозапуск",true,0,2,true,null,stale);
  check(lock.tecel.sends==0&&lock.a.dialogs==0,"locked screen denies send");
  Fixture failure=previous();long previous=failure.persisted;failure.storeAllowed=false;failure.press(true);
  check(failure.tecel.sends==0&&failure.a.dialogs==0&&failure.retained.pendingAttempt()==previous
       &&failure.persisted==previous,"receipt persistence failure stops I/O without extra confirmation");
  Fixture busy=previous();stale=busy.directHumanStartChoice();WidgetCommand.busy=true;
  busy.invoke("autolaunch_on","Автозапуск",true,0,2,true,null,stale);
  WidgetCommand.busy=false;check(busy.tecel.sends==0&&busy.a.dialogs==0,"widget command already busy: no dispatch");
  Fixture profile=previous();profile.press(false);VehicleProfiles.profile="other-profile";
  profile.a.accept.run();VehicleProfiles.profile="fixture-profile";
  check(profile.tecel.sends==0,"profile changed while confirmation open: no dispatch");
  Fixture changed=previous();changed.press(false);changed.gen++;
  changed.a.accept.run();check(changed.tecel.sends==0,"confirmation cannot send after route generation changes");
  Fixture offline=previous();offline.press(false);
  offline.offline=true;offline.a.accept.run();
  check(offline.tecel.sends==0,"presence veto received after opening confirmation: zero dispatch");
  Fixture alreadyOffline=previous();alreadyOffline.offline=true;alreadyOffline.press(true);
  check(alreadyOffline.tecel.sends==0,"explicit presence veto before recognized hold: zero dispatch");
  TecelHumanStartChecks.run();
  System.out.println("CloudScreen recognized hold/tap replay: "+n+" checks PASS; existing TecelHumanStartChecks PASS");
 }
}
final class Fixture {
 static final String[] KEYS={"guard_on","guard_off","autolaunch_on","autolaunch_off"};
 final App a=new App();final Object p=new Object();final TecelRetainedStart retained;
 final TecelManualStart interlocks=new TecelManualStart("");
 final Map<String,String> requests=new HashMap<>(),devices=Map.of("synthetic-device","fixture");
 final Map<String,TecelRetainedStart> tecelRetainedStarts=new HashMap<>();
 int gen=1;boolean ready=true,active=true,running,storeAllowed=true,offline;
 boolean vehicleOffline(){return offline;}
 long persisted;String selected="synthetic-device";
 final FakeTecel tecel=new FakeTecel(this);final External external=null;
 Object rakLive;NativeCachedAutostart rakNativeAutostart;RakCommandJob rakCommand;PendingAction pendingAction;
 Fixture(long prior){persisted=prior;retained=new TecelRetainedStart(prior);}
 void press(boolean direct){Object choice=directHumanStartChoice();if(choice!=null)invoke("autolaunch_on","Автозапуск",direct,0,2,true,null,choice);}
 boolean independentTecel(){return true;}
 String command(String key){return tecel.permission?key:null;}
 boolean usableCommand(int i){return i==2&&directHumanStartChoice()!=null&&pendingAction==null;}
 boolean available(String id){return id!=null;}
 boolean externalManualStart(int i){return false;}boolean haNonTecelManualStart(int i){return false;}boolean manualHaAction(int i){return false;}
 String stateOf(String domain,String key){return "on";}
 int dynamicCommand(int group){return usableCommand(2)?2:-1;}
 int liveEngineCommand(){return -1;}
 AutostartState autostartStatus(){return new AutostartState(false,running,false,null,AutostartState.Phase.OFF,AutostartState.Readiness.READY,true,true,null,null);}
 TecelManualStart manualInterlocks(boolean ha){return interlocks;}
 TecelRetainedStart retainedStartState(String device){return retained;}
 String retainedStartKey(String device){return device;}
 boolean storeHumanAttempt(String device,long expected,long at){if(!storeAllowed||persisted!=expected)return false;persisted=at;return true;}
 boolean storeRetainedStartAttempt(String device,long at){throw new AssertionError("unrelated retained lane");}
 long directRetainedStartOffer(){return 0;}
 NativeCachedAutostart visibleNativeAutostart(){return null;}
 void checkRoute(){}void queue(){}void simulateWaiting(String key,String label,int group,int expected){throw new AssertionError("not demo");}
 String display(String device){return device;}
 void beginAction(String key){pendingAction=new PendingAction();}
 void endAction(boolean ok,String heading,String message){throw new AssertionError(heading);}
 // Production direct eligibility and command entry point inserted verbatim below.
'''
    code += section(" boolean manualDirectAction(", " boolean manualClosedAction(")
    code += section(" Object directHumanStartChoice(", " int engineCommand(")
    code += section(" void invoke(String key,String label,boolean direct,int group,int expected,boolean allowCached,NativeCachedAutostart nativeIntent,Object humanChoice)", " void widgetCommand(")
    code += r'''
}
class App{boolean resumed=true;Gate gate=new Gate();int dialogs;String message;Runnable accept;boolean demo(){return false;}void notice(String text){}}
class Gate{boolean locked;}
class UiDialog{
 final App a;UiDialog(App a){this.a=a;}
 UiDialog setTitle(String text){return this;}UiDialog setMessage(String message){a.message=message;return this;}
 interface Click{void click(Object d,int w);}
 UiDialog setNegativeButton(String text,Click action){return this;}
 UiDialog setPositiveButton(String text,Click action){a.accept=()->action.click(null,0);return this;}
 void show(){a.dialogs++;}
}
class WidgetCommand{static final Object lock=new Object();static final AtomicBoolean appCommand=new AtomicBoolean();static boolean busy;static boolean busy(App a){return busy;}}
class LegalScreen{static boolean accepted(Object p){return true;}}
class VehicleProfiles{static boolean drafting(Object p){return false;}static String profile="fixture-profile";static String token(Object p){return profile;}static boolean current(Object p,String offered){return profile.equals(offered);}}
class OnlineSettings{static boolean direct(Object p){return true;}static boolean external(Object p){return false;}static String source(Object p){return "tecel";}static String name(Object p){return "synthetic Tecel";}}
class NativeCachedAutostart{int action;boolean retained,manualTecelStart;boolean current(NativeCachedAutostart other,long time){return false;}}
class RakCommandJob{RakCommandJob(Fixture c,String key,int expected,boolean independent,NativeCachedAutostart intent){throw new AssertionError("not HA");}void start(){}void close(){}}
class PendingAction{boolean directManualSession,rakManualSession,rakRetainedStart;long humanStartAttempt,sentWall;String request;}
class External{boolean busy;void command(String device,String key){throw new AssertionError("not external");}}
class FakeTecel{
 final Fixture c;int sends;boolean permission=true;FakeTecel(Fixture c){this.c=c;}
 boolean manualSessionAvailable(String selected,String key){return permission;}
 boolean explicitHumanStartSupported(String selected){return permission;}
 String command(String device,String key){
  HoldConfirmationReplay.check(device.equals(c.selected)&&"autolaunch_on".equals(key),"exact selected device/action");
  HoldConfirmationReplay.check(c.persisted==c.pendingAction.humanStartAttempt&&c.persisted>0,"receipt committed before transport");
  sends++;return "synthetic-request";
 }
}
'''
    (out / "HoldConfirmationReplay.java").write_text(code)
    classes = ("TecelManualStart", "TecelRetainedStart", "TecelModel", "TecelTelemetry", "AutostartState", "VehicleSafety")
    human = tests.parents[1] / "app/src/androidTest/java/ru/rak/ha/TecelHumanStartChecks.java"
    subprocess.run(["java", "-m", "jdk.compiler/com.sun.tools.javac.Main", "-encoding", "UTF-8",
                    "-cp", str(args.json_jar.resolve()), "-d", str(out), str(out / "HoldConfirmationReplay.java"),
                    str(human), *[str(src / (name + ".java")) for name in classes]], check=True)
    subprocess.run(["java", "-cp", str(out)+":"+str(args.json_jar.resolve()), "ru.rak.ha.HoldConfirmationReplay"], check=True)
