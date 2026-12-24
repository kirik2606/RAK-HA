package ru.rak.ha;
import java.io.*;
import java.util.*;
import com.google.common.util.concurrent.ListenableFuture;

// Android and WorkManager boundary ports only; no network, APK parsing or install activity.
class android {
 static class R {static class attr {static final int progressBarStyleHorizontal=0;}}
 static class content {static class res {static class ColorStateList {static Object valueOf(int c){return null;}}}}
 static class provider {static class Settings {static final String ACTION_MANAGE_UNKNOWN_APP_SOURCES="settings";}}
}
class Manifest { static class permission {static final String POST_NOTIFICATIONS="notification";}}
class Build {static class VERSION {static int SDK_INT=36;}}
class R {static class drawable {static final int ic_nav_settings=0;}}
class PackageManager {static final int PERMISSION_GRANTED=0;boolean allowed=true;boolean canRequestPackageInstalls(){return allowed;}}
class Uri {static Uri parse(String x){return new Uri();}}
class FileProvider {static Uri getUriForFile(Context a,String n,File f){return new Uri();}}
class Intent {static final int FLAG_GRANT_READ_URI_PERMISSION=1,FLAG_ACTIVITY_NEW_TASK=2,FLAG_ACTIVITY_CLEAR_TOP=4;static final String ACTION_VIEW="view";String action;
 Intent(Context c,Class<?> k){action="";} Intent setAction(String a){action=a;return this;} Intent(String a){action=a;} Intent(String a,Uri u){action=a;}
 Intent setDataAndType(Uri u,String t){return this;} Intent addFlags(int f){return this;}}
class Context {static final String NOTIFICATION_SERVICE="notification"; final NotificationManager nm=new NotificationManager(); Object getSystemService(String service){return nm;} int permission=0;int checkSelfPermission(String s){return permission;} final SharedPreferences p=new SharedPreferences();String current="5.4.24";File dir;File getFilesDir(){return dir;}}
class SharedPreferences {
 final Map<String,Object> vals=new HashMap<>();
 String getString(String k,String d){return (String)vals.getOrDefault(k,d);}
 boolean getBoolean(String k,boolean d){return (boolean)vals.getOrDefault(k,d);}
 long getLong(String k,long d){return (long)vals.getOrDefault(k,d);}
 Editor edit(){return new Editor();}
 final class Editor {Editor putString(String k,String v){vals.put(k,v);return this;}Editor putLong(String k,long v){vals.put(k,v);return this;}Editor putBoolean(String k,boolean v){vals.put(k,v);return this;}Editor remove(String k){vals.remove(k);return this;}void apply(){}boolean commit(){return true;}}
}
class Data {
 static final Data EMPTY=new Data();Map<String,Object> vals=new HashMap<>();
 String getString(String k){return (String)vals.get(k);}long getLong(String k,long d){return (long)vals.getOrDefault(k,d);}
 static class Builder {Data d=new Data();Builder putString(String k,String v){d.vals.put(k,v);return this;}Builder putLong(String k,long v){d.vals.put(k,v);return this;}Builder putBoolean(String k,boolean v){d.vals.put(k,v);return this;}Data build(){return d;}}
}
class OneTimeWorkRequest {
 final UUID id=UUID.randomUUID(); UUID getId(){return id;}static class Builder {
 Builder(Class<?> kind){}Builder setInputData(Data d){return this;}OneTimeWorkRequest build(){return new OneTimeWorkRequest();}}}
enum ExistingWorkPolicy {REPLACE}
class WorkInfo {
 enum State{RUNNING,SUCCEEDED,FAILED,CANCELLED; boolean isFinished(){return this!=RUNNING;}}
 static WorkInfo running=new WorkInfo(State.RUNNING,Data.EMPTY,new Data.Builder().putString("phase","Скачивание").putLong("bytes",3).putLong("total",10).build());
 final State s;final Data d,progress;
 WorkInfo(State s,Data d,Data p){this.s=s;this.d=d;this.progress=p;}State getState(){return s;}Data getOutputData(){return d;}Data getProgress(){return progress;}
}
class WorkManager {
 static WorkManager wm; static WorkManager getInstance(Context c){return wm;}
 Map<UUID,WorkInfo> info=new HashMap<>();int cancels,starts,queries;boolean nullQueries,hangQueries,throwQueries;
 void enqueueUniqueWork(String n,ExistingWorkPolicy x,OneTimeWorkRequest r){starts++;info.put(r.id,WorkInfo.running);}
 void cancelWorkById(UUID u){cancels++;info.remove(u);}
 ListenableFuture<WorkInfo> getWorkInfoById(UUID u){
  queries++;return new ListenableFuture<WorkInfo>(){public boolean cancel(boolean b){return true;}public boolean isDone(){return !hangQueries;}public WorkInfo get(){if(throwQueries)throw new RuntimeException("injected");return nullQueries?null:info.get(u);}};}
}
class SystemClock {static long now=1000;static long elapsedRealtime(){return now;}}
class Looper {static Looper getMainLooper(){return new Looper();}}
class Handler {
 record Event(long at,Runnable r){}
 static List<Event> q=new ArrayList<>();
 Handler(Looper l){}
 void postDelayed(Runnable r,long d){q.add(new Event(SystemClock.now+d,r));}
 void removeCallbacks(Runnable r){q.removeIf(e->e.r==r);}
 static void reset(){q.clear();SystemClock.now=1000;}
 static void advance(long time){long end=SystemClock.now+time;int n=0;while(true){
  Event e=q.stream().filter(x->x.at<=end).min(Comparator.comparingLong(Event::at)).orElse(null);if(e==null)break;
  q.remove(e);SystemClock.now=e.at;e.r.run();if(++n>200000)throw new AssertionError("event runaway");
 }SystemClock.now=end;}
}
class View {
 static final int GONE=8,VISIBLE=0;
 boolean attached=true,enabled=true;int visibility=VISIBLE; Listener click;
 interface Listener{void click(View v);} interface OnAttachStateChangeListener{void onViewAttachedToWindow(View v);void onViewDetachedFromWindow(View v);}
 List<OnAttachStateChangeListener> listeners=new ArrayList<>();
 void addOnAttachStateChangeListener(OnAttachStateChangeListener x){listeners.add(x);}
 boolean isAttachedToWindow(){return attached;}void post(Runnable r){new Handler(null).postDelayed(r,0);}
 void setVisibility(int n){visibility=n;} void setEnabled(boolean v){enabled=v;} void setOnClickListener(Listener l){click=l;}
 void click(){if(enabled&&visibility==VISIBLE&&click!=null)click.click(this);}
 void detach(){attached=false;for(var l:listeners)l.onViewDetachedFromWindow(this);}
 void attach(){attached=true;for(var l:listeners)l.onViewAttachedToWindow(this);}
}
class TextView extends View {String text;TextView(String t){text=t;}void setText(String t){text=t;}}
class Button extends TextView {Button(String t){super(t);}}
class LinearLayout extends View {
 static class LayoutParams{LayoutParams(int x,int y){}}
 List<View> children=new ArrayList<>();int getChildCount(){return children.size();}
 void setPadding(int a,int b,int c,int d){} void addView(View v){children.add(v);}void addView(View v,LayoutParams p){addView(v);}
}
class ProgressBar extends View {ProgressBar(Context c,Object a,int i){}void setMax(int i){} void setProgressTintList(Object x){}void setIndeterminateTintList(Object x){}void setProgress(int i){}void setIndeterminate(boolean b){}}
class Switch extends TextView {Switch(){super("");}void setChecked(boolean v){}interface Checked{void on(Switch v,boolean b);}void setOnCheckedChangeListener(Checked c){}}
class StyledToggle extends Switch {StyledToggle(MainActivity a){}}
class LegalScreen {static boolean accepted(Context a){return true;}static boolean accepted(SharedPreferences p){return true;}}
class MainActivity extends Context {
 static final int TEXT=1,MUTED=2,ACCENT=3;
 String page="updates";boolean resumed=true,focused=true,finish=false;
 boolean failLaunch=false,deliverWhenUnfocused=false;int launches,visibleLaunches,notices;int dialogsOpened;
 final SharedPreferences prefs=new SharedPreferences();final Gate gate=new Gate();static class Gate{boolean locked=false;}
 List<Dialog> dialogs=new ArrayList<>();LinearLayout root=new LinearLayout();Map<String,Button> buttons=new HashMap<>();
 List<TextView> texts=new ArrayList<>();PackageManager pm=new PackageManager();
 MainActivity(File f){dir=f;}
 boolean hasWindowFocus(){return focused;}boolean isFinishing(){return finish;}boolean isDestroyed(){return false;}void notice(String m){notices++;}
 void base(String a,String b,String c){for(var t:texts)t.detach();texts.clear();buttons.clear();root=new LinearLayout();page=a;}
 void settingsBack(Runnable r){}void settings(){}void wrapCard(int f,String s,int i){}
 TextView text(String t,int n,int c){TextView v=new TextView(t);texts.add(v);return v;}
 LinearLayout vertical(){return new LinearLayout();}
 int dp(int x){return x;}Button button(String t,boolean b){Button v=new Button(t);buttons.put(t,v);return v;}
 PackageManager getPackageManager(){return pm;} String getPackageName(){return "ru.rak.ha";}
 int checkSelfPermission(String s){return permission;}void requestPermissions(String[] p,int i){}
 void startActivity(Intent i){launches++;if(failLaunch)throw new RuntimeException("injected installer failure");if(focused||deliverWhenUnfocused){visibleLaunches++;}}
}
class Dialog {boolean showing;Dialog(boolean showing){this.showing=showing;}boolean isShowing(){return showing;}}
class UiDialog extends Dialog {
 final MainActivity a;UiDialog(MainActivity a){super(true);this.a=a;}UiDialog setTitle(String x){return this;}UiDialog setMessage(String x){return this;}
 interface OnClick{void click(Object d,int k);}
 UiDialog setNegativeButton(String x,OnClick c){return this;}UiDialog setPositiveButton(String x,OnClick c){return this;}
 void show(){a.dialogsOpened++;a.dialogs.add(this);}
}

class PendingIntent{static final int FLAG_UPDATE_CURRENT=1,FLAG_IMMUTABLE=2;static PendingIntent getActivity(Context c,int i,Intent in,int flags){return new PendingIntent();}}
class NotificationChannel{NotificationChannel(String a,String b,int c){}int getImportance(){return 1;}}
class NotificationManager{static final int IMPORTANCE_DEFAULT=3,IMPORTANCE_NONE=0,IMPORTANCE_LOW=2;boolean enabled=true;Map<Object,Notification> posted=new HashMap<>();boolean areNotificationsEnabled(){return enabled;}void createNotificationChannel(NotificationChannel c){}NotificationChannel getNotificationChannel(String c){return new NotificationChannel("","",1);}void notify(int id,Notification n){posted.put(id,n);}void cancel(int id){posted.remove(id);}void notify(String tag,int id,Notification n){posted.put(tag+":"+id,n);}void cancel(String tag,int id){posted.remove(tag+":"+id);}}
class Notification{static class Builder{Builder(Context c,String key){}Builder(Context c){}Builder setSmallIcon(int x){return this;}Builder setContentIntent(PendingIntent p){return this;}Builder setOnlyAlertOnce(boolean v){return this;}Builder setContentTitle(String s){return this;}Builder setContentText(String s){return this;}Builder setAutoCancel(boolean v){return this;}Builder setProgress(int m,int p,boolean i){return this;}Builder setOngoing(boolean v){return this;}Builder setSilent(boolean x){return this;}Builder setTimeoutAfter(long x){return this;}Notification build(){return new Notification();}}}
class Result{Data data;static Result success(Data d){Result r=new Result();r.data=d;return r;}static Result success(){return success(Data.EMPTY);}}
