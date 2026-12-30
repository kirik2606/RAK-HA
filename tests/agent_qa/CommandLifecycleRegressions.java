package ru.rak.ha;
import java.util.concurrent.*;
import org.json.*;
import android.os.SystemClock;

/** Runs the production RakCommandJob with deterministic time and a cancellable fake connection. */
public class CommandLifecycleRegressions {
 static int n;static void check(boolean value,String label){if(!value)throw new AssertionError(label);n++;}
 static CloudScreen start(String key){return start(key,0);}
 static CloudScreen start(String key,int expected){
  CloudScreen c=new CloudScreen();RakCommandJob job=new RakCommandJob(c,key,expected);c.rakCommand=job;
  c.pendingAction=new CloudScreen.PendingAction();
  try{var field=RakCommandJob.class.getDeclaredField("attempt");field.setAccessible(true);field.set(job,c.pendingAction);}catch(NoSuchFieldException baseline){}catch(Exception broken){throw new AssertionError(broken);}
  job.start();return c;
 }
 static void await(CountDownLatch l)throws Exception{if(!l.await(3,TimeUnit.SECONDS))throw new AssertionError("latch");}
 public static void main(String[] args)throws Exception{
  int failures=0;
  try{
   RakApiSession.reset(false);SystemClock.time=1000;var c=start("guard_on");await(c.finished);
   check(RakApiSession.sends==1,"one execute");check(c.pendingAction.deadline==37000,"+16s preflight must not steal 16s from observation: "+c.pendingAction.deadline);
   check(c.reads==1,"one read burst at dispatch");check(c.rakCommand.attemptedWall>0,"dispatch mark");
   System.out.println("A01 slow-preflight PASS, 1 execute; observation ends +36s after click");
  }catch(AssertionError e){System.out.println("A01 FAIL "+e);failures++;}
  try{
   RakApiSession.reset(true);SystemClock.time=1000;var c=start("guard_on");await(RakApiSession.connectStarted);c.rakCommand.close();
   boolean closed=RakApiSession.cancelled.await(400,TimeUnit.MILLISECONDS);RakApiSession.resumeConnect.countDown();await(c.finished);
   check(closed,"in-flight connect was not cancelled");check(RakApiSession.sends==0,"command sent after retirement");
   System.out.println("A03 in-flight-cancel PASS, closed before connect returned; 0 executes");
  }catch(AssertionError e){System.out.println("A03 FAIL "+e);failures++;}
  try{
   RakApiSession.reset(false);SystemClock.time=1000;RakApiSession.lossAtPrepare=true;var c=start("autolaunch_on",2);await(c.finished);
   check(RakApiSession.sends==0,"presence changes after prepare, before execute: 0 dispatch");
   System.out.println("A04 START offline after prepare PASS, 0 executes");
  }catch(AssertionError e){System.out.println("A04 FAIL "+e);failures++;}
  if(failures!=0)throw new AssertionError(failures+" failed");
 }
}
class CloudScreen{
 static final long ACTION_WAIT_MS=20000; Object a=new Object(),rakLive=new Object();String selected="A";NativeCachedAutostart rakNativeAutostart;
 static class PendingAction{volatile long deadline=SystemClock.elapsedRealtime()+ACTION_WAIT_MS;}
 RakCommandJob rakCommand;PendingAction pendingAction;int reads;final CountDownLatch finished=new CountDownLatch(1);
 static class Ui{void post(Runnable work){work.run();}}final Ui ui=new Ui();void startBurst(){reads++;}void rakCommandFinished(RakCommandJob job,String s){finished.countDown();}
}
class NativeCachedAutostart{boolean retained,manualTecelStart;String proofGeneration="";int action;boolean current(NativeCachedAutostart o,long t){return false;}}
class AutostartState{static int START=2,STOP=3; enum Phase{ON,STARTING,OFF}Phase phase=Phase.OFF;Boolean running=false;int action(boolean x){return 2;}}
class SecureStorage{static boolean deviceLocked(Object o){return false;}}class VehicleSafety{static int rpm(String v){return 0;}}
class RakApiVehicle{
 static String action(String key){return key;}static String manualTecelStartGeneration(JSONObject j){return "";}static String retainedStartGeneration(JSONObject j,long t){return "";}
 static boolean permittedCommand(JSONObject j,String key){return true;}static boolean available(JSONObject j,String key){return true;}
 static boolean nativeCachedAutostart(JSONObject j,String k){return false;}static boolean extraAction(String k){return false;}
 static boolean additionalCatalog(JSONObject j,String k,boolean b){return false;}static JSONObject fields(JSONObject j){return j;}
 static String value(String k,JSONObject j){return "connection".equals(k)?"on":"off";}
 static String engineField(JSONObject c,JSONObject f){return "rpm";}static String commandValue(String f,JSONObject j){return "0";}
 static AutostartState autostart(JSONObject j,JSONObject c,long t){return new AutostartState();}
 static int autostartAction(JSONObject j,JSONObject c,long t){return autostart(j,c,t).action(false);}
 static boolean nonTecelManualStart(JSONObject j,JSONObject c,long t){return false;}
 static boolean explicitManualAction(JSONObject j,String a){return false;}static boolean autostartExtend(JSONObject a,JSONObject b,long n){return false;}
 static String baseline(String k,JSONObject j){return "base";}static String result(JSONObject j){return "result";}
 static class Access{
  String vehicleProfile="epoch A",selected;Access(Object a,String s){selected=s;}boolean current(){return true;}
  RakApiSession connect()throws Exception{return connect(null);}
  RakApiSession connect(VehicleReadScope.Read r)throws Exception{
   RakApiSession.connectStarted.countDown();if(r!=null)r.attach(RakApiSession.cancelled::countDown);
   if(RakApiSession.block)CommandLifecycleRegressions.await(RakApiSession.resumeConnect);
   if(r!=null&&!r.current())throw new java.io.IOException();return new RakApiSession();
  }
 }
}
class RakApiSession implements AutoCloseable{
 static CountDownLatch connectStarted,cancelled,resumeConnect;static boolean block,lossAtPrepare;static int sends;
 static void reset(boolean b){block=b;sends=0;lossAtPrepare=false;WidgetPresence.offline=false;connectStarted=new CountDownLatch(1);cancelled=new CountDownLatch(1);resumeConnect=new CountDownLatch(1);}
 static class Offer{}JSONObject capabilities(){return new JSONObject();}JSONObject state(){return new JSONObject();}
 JSONObject commandCheck(String a){return new JSONObject().put("available",true);}
 Offer prepareConfirmedCommand(String a,boolean b,boolean c){SystemClock.time+=16000;if(lossAtPrepare)WidgetPresence.offline=true;return new Offer();}
 Offer prepareConfirmedManualTecelStart(String a,boolean b,String s){throw new AssertionError();}
 Offer prepareConfirmedRetainedStart(String a,boolean b,String s){throw new AssertionError();}
 JSONObject executeConfirmedCommand(Offer o,boolean a){sends++;SystemClock.time+=6000;return new JSONObject().put("status","sent");}
 JSONObject commandStatus(String a,String id){throw new AssertionError();}public void close(){}
}

class ProfileWidgetRead{static class Route{}}
class HaVehicleLinkSnapshot{static Object read(JSONObject caps,JSONObject fields,long now){return new Object();}}
class WidgetPresence{static volatile boolean offline;static ProfileWidgetRead.Route active(Object c,String id){return new ProfileWidgetRead.Route();}static void record(Object c,ProfileWidgetRead.Route r,Object sample){}static boolean blocks(Object c,ProfileWidgetRead.Route r,int action){return offline&&action==AutostartState.START;}}
