#!/usr/bin/env python3
"""Offline regression: execute exact AppUpdates methods with Android/WorkManager boundary ports.

The instrumented signed-upgrade probe additionally exercises the actual system
shade and activity focus on the single existing Android migration emulator.
This test deliberately does not install an APK, talk to GitHub or access any car.
"""
from pathlib import Path
import subprocess
import tempfile

D=Path(__file__).resolve().parent
P=D.parents[1]
source=(P/'app/src/full/java/ru/rak/ha/AppUpdates.java').read_text()
def segment(a,b):
    return source[source.index(a):source.index(b)]

def run(build):
    src='''package ru.rak.ha;
    import java.io.*;
    import java.util.*;
    import com.google.common.util.concurrent.ListenableFuture;
    final class AppUpdates {
     static final String MANUAL="rak-update-manual", DAILY="rak-update-daily", CHANNEL="app_updates",PROGRESS_CHANNEL="app_updates_progress";
     static final int NOTICE=9401,PROGRESS_NOTICE=9402; static final Object STATE=new Object();
     static AppUpdates active;
     Data visibleProgress=Data.EMPTY; boolean aborted,manual,stopped;Context context;UUID uuid=UUID.randomUUID();
     boolean manual(){return manual;} boolean isStopped(){return stopped;}
     UUID getId(){return uuid;}Context getApplicationContext(){return context;}
     void abort(){aborted=true;}
     static void schedule(Context c){}
     static SharedPreferences prefs(Context c){return c.p;}
     static String version(Context c){return c.current;}
    '''
    src+=segment(' static File folder(',' static void schedule(')
    src+=segment(' static boolean pending(',' boolean manual()')
    src+=segment(' boolean owns(',' static void check(')
    src+=segment(' static void check(',' void abort()')
    src+=segment(' static int compare(',' static String hex(')
    if 'static NotificationManager updateNotifications(' in source:src+=segment(' static NotificationManager updateNotifications(',' static void cleanup(')
    src+=segment(' static boolean canShow(',' Result finish(')
    src+=segment(' Result finish(',' @NonNull @Override public Result doWork()')
    src+=source[source.index(' static String mb('):]
    (build/'AppUpdates.java').write_text(src)
    (build/'UpdatePolicy.java').write_text((P/'app/src/main/java/ru/rak/ha/UpdatePolicy.java').read_text())
    ports=D/'updater'
    files=[build/'AppUpdates.java',build/'UpdatePolicy.java',ports/'Ports.java',ports/'Replay.java',ports/'Desired.java',ports/'com/google/common/util/concurrent/ListenableFuture.java']
    subprocess.run(['javac','-d',str(build),*map(str,files)],check=True)
    subprocess.run(['java','-cp',str(build),'ru.rak.ha.Desired',str(build/'fixtures')],check=True)

if __name__=='__main__':
    with tempfile.TemporaryDirectory() as path:
        run(Path(path))
