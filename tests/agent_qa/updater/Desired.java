package ru.rak.ha;
import java.io.*;
import java.util.*;

final class Desired {
 interface Case {void run()throws Exception;}
 static int failed,passed;
 static void check(String n,Case r){try{r.run();passed++;System.out.println("PASS "+n);}catch(Throwable e){failed++;System.out.println("FAIL "+n+" :: "+e.getMessage());}}
 static MainActivity scenario(String n)throws Exception{return Replay.scenario(n);}
 static void done(MainActivity a){Replay.ready(a);Handler.advance(2000);}
 static void yes(boolean v,String m){Replay.expect(v,m);}
 static void controls(MainActivity a){Replay.controls(a,true);}
 static String id(MainActivity a){return Replay.id(a);}
 static void explicitReady(MainActivity a){
  a.buttons.get(Replay.INSTALL).click();Handler.advance(500);
  yes(!id(a).isEmpty(),"explicit click creates verification operation");
  WorkManager.wm.info.put(UUID.fromString(id(a)),new WorkInfo(WorkInfo.State.SUCCEEDED,new Data.Builder().putString("outcome","install_ready").putString("message","OK").putString("version",Replay.V).build(),Data.EMPTY));
  Handler.advance(2000);
 }
 static void run(int sdk)throws Exception{
  Build.VERSION.SDK_INT=sdk;
  String tag="SDK"+sdk+" ";
  check(tag+"default-off preserves READY and buttons",()->{
   MainActivity a=scenario("default-off");done(a);controls(a);
   yes(a.launches==0,"default setting caused unsolicited installer attempt");
   yes(id(a).isEmpty()&&a.buttons.get(Replay.INSTALL).visibility==View.VISIBLE,"durable READY missing");
   explicitReady(a);yes(a.visibleLaunches==1&&id(a).isEmpty(),"explicit install not launched exactly once");
  });
  check(tag+"rejected tap keeps accepted manual presentation",()->{
   for(String second:new String[]{Replay.INSTALL,Replay.CHECK,Replay.LOAD}){
    MainActivity a=scenario("double-"+second);done(a);
    a.buttons.get(Replay.INSTALL).click();String owner=id(a);a.buttons.get(second).click();
    yes(!owner.isEmpty()&&owner.equals(id(a)),"double tap replaced work");
    WorkManager.wm.info.put(UUID.fromString(owner),new WorkInfo(WorkInfo.State.SUCCEEDED,new Data.Builder().putString("outcome","install_ready").putString("version",Replay.V).build(),Data.EMPTY));
    Handler.advance(2000);yes(a.visibleLaunches==1,"rejected tap lost presentation: "+second);
   }
  });
  check(tag+"auto opt-in respects shade and defers",()->{
   MainActivity a=scenario("opt-in-shade");a.p.edit().putBoolean("auto_open_installer",true).apply();
   a.focused=false;done(a);controls(a);
   yes(a.launches==0&&id(a).isEmpty(),"finished while unfocused launched installer/left controls locked");
   a.focused=true;Handler.advance(2000);
   // Auto path may schedule a distinct signature revalidation worker.
   if(!id(a).isEmpty()){
    WorkManager.wm.info.put(UUID.fromString(id(a)),new WorkInfo(WorkInfo.State.SUCCEEDED,new Data.Builder().putString("outcome","install_ready").putString("version",Replay.V).build(),Data.EMPTY));Handler.advance(2000);
   }
   yes(a.visibleLaunches==1&&a.launches==1,"lost/repeated automatic prompt after focus restored");
   Handler.advance(4000);yes(a.launches==1,"automatic prompt repeated");
  });
  check(tag+"terminal+pause does not retain busy",()->{
   MainActivity a=scenario("terminal-paused");a.resumed=false;a.focused=false;done(a);
   a.p.edit().putLong("manual_started",System.currentTimeMillis()-180001).apply();Handler.advance(2000);
   yes(id(a).isEmpty(),"terminal retained manual_work_id while paused");controls(a);
   a.resumed=true;a.focused=true;Handler.advance(2000);yes(a.launches==0,"unexpected install on resume with auto off");
  });
  check(tag+"terminal+dialog does not retain busy",()->{
   MainActivity a=scenario("terminal-dialog");a.dialogs.add(new Dialog(true));done(a);
   a.p.edit().putLong("manual_started",System.currentTimeMillis()-180001).apply();Handler.advance(2000);
   yes(id(a).isEmpty(),"terminal retained manual_work_id under dialog");controls(a);a.dialogs.clear();
   Handler.advance(1000);yes(a.launches==0,"unexpected install on dialog dismissal with auto off");
  });
  check(tag+"detached status resumes one poll after attach",()->{
   MainActivity a=scenario("reattach");TextView status=a.texts.get(1);status.detach();Replay.ready(a);Handler.advance(2000);
   status.attach();Handler.advance(2000);controls(a);
   yes(id(a).isEmpty(),"manual ID retained after reattach");yes(Handler.q.size()==1,"poll should have exactly one scheduled callback");
   yes(a.buttons.get(Replay.INSTALL).visibility==View.VISIBLE,"READY missing after detach");
  });
  check(tag+"new screen reuses READY, does not reinstall",()->{
   MainActivity a=scenario("screen-rebuild");done(a);AppUpdates.show(a);Handler.advance(2000);
   controls(a);yes(a.launches==0,"unsolicited install on reopen");explicitReady(a);yes(a.launches==1,"manual install after screen recreate failed");
  });
  check(tag+"denied/system refusal leaves explicit retry",()->{
   MainActivity a=scenario("installer-refusal");done(a);a.pm.allowed=false;
   explicitReady(a);yes(a.launches==0&&a.dialogsOpened==1,"permission dialog path incorrect");
   a.dialogs.clear();a.pm.allowed=true;a.failLaunch=true;explicitReady(a);yes(a.notices==1,"missing failure feedback");
   a.failLaunch=false;explicitReady(a);yes(a.visibleLaunches==1,"explicit retry did not reuse READY");
   controls(a);yes(a.buttons.get(Replay.INSTALL).visibility==View.VISIBLE,"ready lost by refusal");
  });
  check(tag+"explicit refusal does not trigger an automatic retry",()->{
   MainActivity a=scenario("refusal-auto");done(a);a.p.edit().putBoolean("auto_open_installer",true).apply();
   a.failLaunch=true;explicitReady(a);Handler.advance(4000);
   yes(a.launches==1&&id(a).isEmpty(),"explicit refusal triggered unintended auto attempt");
   a.failLaunch=false;explicitReady(a);yes(a.visibleLaunches==1,"explicit retry still possible");
  });
  check(tag+"stale invisible dialog does not block explicit install",()->{
   MainActivity a=scenario("stale-dialog");done(a);a.dialogs.add(new Dialog(false));explicitReady(a);
   yes(a.visibleLaunches==1&&id(a).isEmpty(),"stale invisible modal blocked launch");
  });
  check(tag+"worker settles without a screen and ignores old IDs",()->{
   MainActivity a=scenario("worker-settlement");String first=id(a);a.texts.get(1).detach();
   AppUpdates worker=new AppUpdates();worker.context=a;worker.uuid=UUID.fromString(first);worker.manual=true;
   AppUpdates.notifyProgress(a,first,"Скачивание",3,10);
   AppUpdates.notifyReady(a,Replay.V);Replay.ready(a);
   worker.finish(a.p,"ready","Готово",Replay.V);
   yes(id(a).isEmpty()&&a.p.getString("ready_version","").equals(Replay.V),"worker failed independent settlement");
   yes(!a.nm.posted.containsKey(first+":"+AppUpdates.PROGRESS_NOTICE),"progress stays after terminal");
   if(sdk>=33)a.permission=-1;
   int before=a.nm.posted.size();AppUpdates.notifyProgress(a,first,"Скачивание",3,10);
   if(sdk>=33)yes(a.nm.posted.size()==before,"notification emitted without permission");
   a.permission=0;
   AppUpdates.check(a,true);String second=id(a);yes(!second.isEmpty()&&!second.equals(first),"fresh request absent");
   worker.finish(a.p,"error","old completion","");
   yes(id(a).equals(second)&&!a.p.getString("status","").equals("old completion"),"old completion cleared/overwrote fresh request");
   AppUpdates.cancel(a,first,"old cancel");
   yes(id(a).equals(second),"old cancel cleared fresh request");
   AppUpdates.notifyProgress(a,second,"Скачивание",1,10);
   AppUpdates.notifyProgress(a,first,"Поздний callback",9,10);
   AppUpdates.clearProgress(a,first);
   yes(a.nm.posted.containsKey(second+":"+AppUpdates.PROGRESS_NOTICE)
       &&!a.nm.posted.containsKey(first+":"+AppUpdates.PROGRESS_NOTICE),"notification ownership leaked across operations");

  });
  check(tag+"cancel mid-download and retry",()->{
   MainActivity a=scenario("stop-retry");String previous=id(a);
   a.buttons.get(Replay.STOP).click();Handler.advance(500);
   yes(id(a).isEmpty(),"cancel did not clear ID");controls(a);
   a.buttons.get(Replay.CHECK).click();Handler.advance(500);
   yes(!id(a).isEmpty()&&!id(a).equals(previous),"retry did not start new request");
  });
 }
 public static void main(String[] args)throws Exception{Replay.root=new File(args[0]);Replay.root.mkdirs();for(int sdk:new int[]{29,33,37})run(sdk);System.out.println("passed="+passed+" failed="+failed);if(failed>0)System.exit(1);}
}
