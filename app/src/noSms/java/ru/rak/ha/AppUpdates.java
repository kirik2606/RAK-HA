package ru.rak.ha;

import android.content.Context;
import android.content.pm.PackageManager;

/** Store builds are updated by the installed app store, not by an in-app worker. */
final class AppUpdates {
 private AppUpdates() {}
 static void schedule(Context c) {}
 static void show(MainActivity activity) {}
 static String version(Context c) {
  try { return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName; }
  catch(PackageManager.NameNotFoundException e) { return "—"; }
 }
}
