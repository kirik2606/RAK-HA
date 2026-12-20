package ru.rak.ha;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.widget.Button;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicReference;

/** Real touch and screenshot tests in the disposable demo app, never paired to a vehicle. */
final class RakShortNavProbe {
    private static final String LOG="RakShortNav";
    private static final String[] PAGES={"cloud","controls","inbox","settings"};
    private static final String[] LABELS={"Авто","SMS","Входящие","Настройки"};
    private final Instrumentation instrumentation;
    private final Context context;
    private final RakOfflineVisualProbe helper;

    RakShortNavProbe(Instrumentation i,Context c) {
        instrumentation=i;context=c;helper=new RakOfflineVisualProbe(i,c);
    }

    private static void require(boolean value,String safeStage) {
        if(!value) {
            android.util.Log.w(LOG,safeStage);
            throw new AssertionError(safeStage);
        }
    }

    private static Rect bounds(android.view.View v) {
        int[] point=new int[2];v.getLocationOnScreen(point);
        return new Rect(point[0],point[1],point[0]+v.getWidth(),point[1]+v.getHeight());
    }

    private Bitmap frame(String name)throws Exception {
        Bitmap frame=instrumentation.getUiAutomation().takeScreenshot();
        require(frame!=null,"NAV_CAPTURE");
        try(FileOutputStream file=new FileOutputStream(new File(context.getFilesDir(),name+".png"))) {
            require(frame.compress(Bitmap.CompressFormat.PNG,100,file),"NAV_CAPTURE_WRITE");
        }
        // The visibility proof samples pixels, which requires a software bitmap.
        if(frame.getConfig()==Bitmap.Config.HARDWARE){
            Bitmap pixels=frame.copy(Bitmap.Config.ARGB_8888,false);
            frame.recycle();
            require(pixels!=null,"NAV_CAPTURE_SOFTWARE_COPY");
            return pixels;
        }
        return frame;
    }

    private void awaitCompositedFrame(MainActivity a)throws Exception {
        java.util.concurrent.CountDownLatch submitted=new java.util.concurrent.CountDownLatch(1);
        helper.ui("next hardware frame",()->{
            android.view.View decor=a.getWindow().getDecorView();
            require(decor.isHardwareAccelerated(),"NAV_HW_WINDOW");
            decor.getViewTreeObserver().registerFrameCommitCallback(submitted::countDown);
            a.navigation.invalidate();
            decor.invalidate();
        });
        require(submitted.await(3,java.util.concurrent.TimeUnit.SECONDS),"NAV_FRAME_NOT_SUBMITTED");
        // A registered frame is submitted, not yet visible. Let SurfaceFlinger reach the next cycle.
        java.util.concurrent.CountDownLatch presented=new java.util.concurrent.CountDownLatch(1);
        helper.ui("next compositor cycle",()->a.navigation.postOnAnimation(()->a.navigation.postOnAnimation(presented::countDown)));
        require(presented.await(3,java.util.concurrent.TimeUnit.SECONDS),"NAV_FRAME_NOT_PRESENTED");
    }

    private void inspect(MainActivity a,int active,boolean rail,String fixture)throws Exception {
        android.util.Log.i(LOG,"NAV_INSPECT "+fixture);
        helper.await("settled navigation",()->a.resumed&&a.navigation!=null&&a.navigation.isLaidOut()
            &&!a.navigation.isLayoutRequested()&&!a.bannerHost.isLayoutRequested()
            &&a.navigation.hasWindowFocus()&&!a.navigation.firstLayout&&a.navigation.animator==null
            &&a.navigation.position==a.navigation.target);
        awaitCompositedFrame(a);
        instrumentation.getUiAutomation().waitForIdle(100,3000);
        Bitmap frame=frame(fixture);
        android.util.Log.i(LOG,"NAV_CAPTURED "+frame.getWidth()+"x"+frame.getHeight()+" "+frame.getConfig());
        try {
            helper.ui("all native navigation tabs",()->{
                NavIsland bar=a.navigation;
                require(bar.items.size()==4,"NAV_EXPECT_FOUR_TABS");
                Rect nav=bounds(bar);
                boolean complete=true;
                for(int i=0;i<bar.items.size();i++) {
                    Button b=bar.items.get(i);
                    Rect hit=new Rect(),absolute=bounds(b);
                    boolean nativeVisible=b.getLocalVisibleRect(hit)&&nav.contains(absolute)
                        &&hit.width()>=a.dp(48)&&hit.height()>=a.dp(48);
                    android.util.Log.i(LOG,"NAV_TAB "+i+" full="+nativeVisible+" rail="+bar.rail
                        +" item="+absolute.flattenToString()+" nav="+nav.flattenToString()
                        +" heightDp="+UiInsets.availableHeight(a)/a.getResources().getDisplayMetrics().density);
                    complete&=nativeVisible;
                }
                require(complete,"NAV_CLIPPED");
                require(bar.rail==rail,"NAV_PRESENTATION");
                require(bar.target==active&&PAGES[active].equals(a.page),"NAV_ACTIVE_PAGE");
                for(int i=0;i<4;i++){
                    Button b=bar.items.get(i);Rect button=bounds(b);
                    require(b.isSelected()==(active==i),"NAV_ACTIVE_SEMANTICS");
                    require(LABELS[i].contentEquals(b.getText())&&b.getContentDescription()!=null,"NAV_VISIBLE_TITLE");
                    android.text.Layout label=b.getLayout();
                    require(label!=null&&label.getLineCount()>0,"NAV_LABEL_LAYOUT");
                    for(int line=0;line<label.getLineCount();line++)require(label.getEllipsisCount(line)==0,"NAV_LABEL_ELLIPSIS");
                    require(b.getCompoundPaddingTop()+b.getCompoundPaddingBottom()+label.getHeight()<=b.getHeight(),"NAV_LABEL_CLIPPED");
                    int x=button.left+a.dp(10),y=button.centerY();
                    require(x>=0&&y>=0&&x<frame.getWidth()&&y<frame.getHeight(),"NAV_SAMPLE_BOUNDS");
                    int sample=frame.getPixel(x,y);
                    int colorDifference=Math.abs(Color.red(sample)-Color.red(bar.selectionSurface))
                        +Math.abs(Color.green(sample)-Color.green(bar.selectionSurface))
                        +Math.abs(Color.blue(sample)-Color.blue(bar.selectionSurface));
                    require((colorDifference<=4)==(i==active),"NAV_ACTIVE_CAPSULE_"+i+"_"+colorDifference);
                }
                try{helper.safeFrame(a);}
                catch(AssertionError failed){
                    androidx.core.view.WindowInsetsCompat all=androidx.core.view.ViewCompat.getRootWindowInsets(a.bannerHost);
                    androidx.core.graphics.Insets insets=all==null?androidx.core.graphics.Insets.NONE:all.getInsets(
                        androidx.core.view.WindowInsetsCompat.Type.systemBars()|androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                    android.view.View shell=a.bannerHost.getChildAt(0);
                    android.util.Log.w(LOG,"NAV_SAFE_FRAME "+fixture+" inset="+insets
                        +" shell="+shell.getTop()+":"+shell.getBottom()+" host="+a.bannerHost.getHeight()
                        +" pad="+a.bannerHost.getPaddingTop()+":"+a.bannerHost.getPaddingBottom());
                    throw failed;
                }
            });
        } finally {frame.recycle();}
    }

    private void hit(MainActivity a,int target)throws Exception {
        int[] x=new int[2];
        helper.ui("navigation real touch coordination",()->{
            Button v=a.navigation.items.get(target);Rect physical=bounds(v),visible=new Rect();
            require(v.getLocalVisibleRect(visible)&&visible.width()>=a.dp(48)&&visible.height()>=a.dp(48),"NAV_TOUCH_TARGET");
            x[0]=physical.centerX();x[1]=physical.centerY();
        });
        long down=SystemClock.uptimeMillis();
        android.util.Log.i(LOG,"NAV_TOUCH "+PAGES[target]+" "+x[0]+":"+x[1]);
        helper.nativeTouch(down,MotionEvent.ACTION_DOWN,x[0],x[1]);
        helper.nativeTouch(down,MotionEvent.ACTION_UP,x[0],x[1]);
        helper.await("native navigation reached "+PAGES[target],()->PAGES[target].equals(a.page));
        instrumentation.waitForIdleSync();
        // Keep the tap real and let the touched RippleDrawable and 410 ms capsule transition end.
        SystemClock.sleep(500L);
    }

    private static void assertSameProfile(MainActivity a,String token) {
        require(VehicleProfiles.current(a.prefs,token)&&a.demo(),"NAV_PROFILE_REPLACED");
    }

    void run(String fixture,boolean expectedRail,boolean control,boolean resize)throws Exception {
        require(fixture.matches("[a-z0-9-]{1,60}"),"NAV_FIXTURE_NAME");
        SharedPreferences p=SecureStorage.prefs(context);
        require(!RakApiProfiles.configured(p)&&!OnlineSettings.saved(p),"NAV_TEST_ISOLATION");
        require(AppUpdates.prefs(context).edit().putBoolean("auto_check",false).putBoolean("auto_download",false).commit(),"NAV_UPDATER_OFF");
        p.edit().putString("theme_mode","dark").commit();
        MainActivity original=helper.launch();
        try {
            if(!LegalScreen.accepted(p)){
                helper.await("disposable app legal acceptance",()->"legal_accept".equals(original.page));
                helper.ui(()->require(RakOfflineVisualProbe.click(original.root,"Принимаю условия"),"NAV_DEMO_ACCEPT"));
            }
            helper.await("disposable dashboard",()->original.demo()&&original.cloud.attached&&original.navigation!=null);
            helper.ui(()->original.cloud.stopStartup());
            inspect(original,0,expectedRail,fixture+"-auto");
            if(control)return;
            String token=VehicleProfiles.token(p);
            for(int index:new int[]{3,1,2,0,3}){
                hit(original,index);
                inspect(original,index,expectedRail,fixture+"-"+PAGES[index]);
                helper.ui(()->assertSameProfile(original,token));
            }
            if(resize)resizeWhileSettings(original,token,fixture);
        } catch(Exception|AssertionError failure){
            for(Throwable cause=failure;cause!=null;cause=cause.getCause()){
                android.util.Log.w(LOG,"NAV_FAILURE_CLASS "+cause.getClass().getName());
                for(StackTraceElement where:cause.getStackTrace())
                    if(where.getClassName().startsWith("ru.rak.ha."))
                        android.util.Log.w(LOG,"NAV_FAILURE_AT "+where.getClassName()+":"+where.getLineNumber());
            }
            throw failure;
        } finally {
            helper.ui(original::finish);
            instrumentation.waitForIdleSync();
        }
    }

    private void resizeWhileSettings(MainActivity original,String token,String fixture)throws Exception {
        Application host=original.getApplication();
        AtomicReference<MainActivity> current=new AtomicReference<>(original);
        Application.ActivityLifecycleCallbacks observer=new Application.ActivityLifecycleCallbacks(){
            public void onActivityCreated(Activity a,Bundle state){}
            public void onActivityStarted(Activity a){}
            public void onActivityResumed(Activity a){if(a instanceof MainActivity)current.set((MainActivity)a);}
            public void onActivityPaused(Activity a){}
            public void onActivityStopped(Activity a){}
            public void onActivitySaveInstanceState(Activity a,Bundle state){}
            public void onActivityDestroyed(Activity a){}
        };
        helper.ui(()->host.registerActivityLifecycleCallbacks(observer));
        try {
            // Change display geometry with Settings open. No force-stop or relaunch.
            resize("1920x1300");
            helper.await("tall landscape expanded",()->{
                MainActivity a=current.get();
                return a.resumed&&a.navigation!=null&&a.navigation.rail&&UiInsets.availableHeight(a)>a.dp(500);
            });
            MainActivity tall=current.get();helper.ui(()->assertSameProfile(tall,token));
            inspect(tall,3,true,fixture+"-expanded-settings");
            resize("1440x640");
            helper.await("short landscape restored",()->{
                MainActivity a=current.get();
                return a.resumed&&a.navigation!=null&&!a.navigation.rail&&UiInsets.availableHeight(a)<a.dp(330);
            });
            MainActivity shorter=current.get();helper.ui(()->assertSameProfile(shorter,token));
            inspect(shorter,3,false,fixture+"-returned-settings");
            hit(shorter,0);helper.ui(()->shorter.cloud.stopStartup());
            inspect(shorter,0,false,fixture+"-returned-auto");
            android.util.Log.i(LOG,"NAV_LIVE_RESIZE completed");
        } finally {
            helper.ui(()->{
                host.unregisterActivityLifecycleCallbacks(observer);
                MainActivity active=current.get();
                if(active!=original)active.finish();
            });
        }
    }

    private void resize(String size)throws Exception {
        try(ParcelFileDescriptor.AutoCloseInputStream input=new ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.getUiAutomation().executeShellCommand("wm size "+size))) {
            byte[] buf=new byte[512];while(input.read(buf)!=-1){}
        }
    }
}
