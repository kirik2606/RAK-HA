package ru.rak.ha;
import java.io.*;
import java.util.*;

final class Replay {
 static final String V="5.4.25";
 static File root;static int seq;
 static final String CHECK="Проверить обновления",LOAD="Скачать обновление",INSTALL="Установить обновление",STOP="Отменить";
 static void expect(boolean b,String m){if(!b)throw new AssertionError(m);}
 static MainActivity scenario(String name)throws Exception{
  Handler.reset();WorkManager.wm=new WorkManager();AppUpdates.active=null;
  MainActivity a=new MainActivity(new File(root,++seq+"-"+name));
  AppUpdates.folder(a).mkdirs();
  // A harmless placeholder for a file already marked verified by the fake Worker.
  // No APK parsing or install is being tested; startActivity is a recording port.
  try(FileWriter out=new FileWriter(AppUpdates.versionFile(a,V))){out.write("test-only, not an APK");}
  AppUpdates.show(a);Handler.advance(1);
  a.buttons.get(CHECK).click();
  Handler.advance(500);
  expect(!id(a).isEmpty(),"work started");
  expect(!a.buttons.get(CHECK).enabled,"check busy");
  return a;
 }
 static String id(MainActivity a){return a.p.getString("manual_work_id","");}
 static void ready(MainActivity a){
  a.p.edit().putString("ready_version",V).apply();
  WorkManager.wm.info.put(UUID.fromString(id(a)),new WorkInfo(WorkInfo.State.SUCCEEDED,new Data.Builder().putString("outcome","ready").putString("message","OK").putString("version",V).putLong("total",10).putLong("bytes",10).build(),Data.EMPTY));
 }
 static boolean prompted(MainActivity a){return a.p.getBoolean("install_prompted_"+V,false);}
 static void controls(MainActivity a,boolean enabled){for(String key:List.of(CHECK,LOAD,INSTALL))expect(a.buttons.get(key).enabled==enabled,key+" enabled should be "+enabled);}
}
