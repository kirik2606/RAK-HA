package ru.rak.ha;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Fresh disposable emulator, only the in-memory demo. No server, no commands. */
final class RakOfflineVisualProbe {
    final Instrumentation instrumentation;
    final Context context;
    RakOfflineVisualProbe(Instrumentation i, Context c){instrumentation=i;context=c;}
    static void require(boolean value){if(!value)throw new AssertionError("Offline visual assertion");}
    // Bounded method-only stack before the input watchdog fires.
    void ui(Runnable check){ui("readiness",check);}
    void ui(String stage,Runnable check){
        AtomicReference<Throwable> error=new AtomicReference<>();
        AtomicBoolean finished=new AtomicBoolean();
        Thread main=android.os.Looper.getMainLooper().getThread();
        Thread watchdog=new Thread(()->{
            try{Thread.sleep(3000);}catch(InterruptedException ignored){return;}
            if(!finished.get()){
                android.util.Log.w("RakOfflineVisual","Slow UI stage: "+stage);
                StackTraceElement[] frames=main.getStackTrace();
                for(int n=0;n<Math.min(24,frames.length);n++)
                    android.util.Log.w("RakOfflineVisual",frames[n].getClassName()+"."+frames[n].getMethodName()+":"+frames[n].getLineNumber());
            }
        },"offline-visual-watchdog");
        watchdog.setDaemon(true);watchdog.start();
        try{instrumentation.runOnMainSync(()->{try{check.run();}catch(Throwable failure){error.set(failure);}});}
        finally{finished.set(true);watchdog.interrupt();}
        if(error.get()!=null)throw new AssertionError("Offline UI: "+stage,error.get());
    }
    static boolean click(View v,String label){if(v instanceof android.widget.CompoundButton&&label.contentEquals(((android.widget.CompoundButton)v).getText())){android.widget.CompoundButton toggle=(android.widget.CompoundButton)v;boolean before=toggle.isChecked();toggle.performClick();return toggle.isChecked()!=before;}if(v instanceof android.widget.Button&&label.contentEquals(((android.widget.Button)v).getText()))return v.performClick();if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(click(g.getChildAt(i),label))return true;}return false;}
    static boolean clickDialog(MainActivity a,String label){for(android.app.Dialog d:new java.util.ArrayList<>(a.dialogs))if(d.isShowing()&&click(d.getWindow().getDecorView(),label))return true;return false;}
    static View described(View v,String label){
        if(label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View found=described(g.getChildAt(i),label);if(found!=null)return found;}}
        return null;
    }
    static View dialogControl(MainActivity a,String label){
        for(android.app.Dialog d:new java.util.ArrayList<>(a.dialogs))if(d.isShowing()){View v=described(d.getWindow().getDecorView(),label);if(v!=null)return v;}
        return null;
    }
    void safeFrame(MainActivity a){
        if(android.os.Build.VERSION.SDK_INT<35)return;
        require(a.bannerHost!=null&&a.bannerHost.getWidth()>0&&a.bannerHost.getHeight()>0);
        androidx.core.view.WindowInsetsCompat insets=androidx.core.view.ViewCompat.getRootWindowInsets(a.bannerHost);
        require(insets!=null);
        androidx.core.graphics.Insets bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()|
                androidx.core.view.WindowInsetsCompat.Type.displayCutout());
        require(a.bannerHost.getPaddingLeft()>=bars.left&&a.bannerHost.getPaddingTop()>=bars.top
                &&a.bannerHost.getPaddingRight()>=bars.right&&a.bannerHost.getPaddingBottom()>=bars.bottom);
        View shell=a.bannerHost.getChildAt(0);
        require(shell.getTop()>=a.bannerHost.getPaddingTop()&&shell.getBottom()<=a.bannerHost.getHeight()-a.bannerHost.getPaddingBottom());
    }
    void run(String theme)throws Exception{
        require(!RakApiProfiles.configured(SecureStorage.prefs(context))&&!OnlineSettings.saved(SecureStorage.prefs(context)));
        require(AppUpdates.prefs(context).edit().putBoolean("auto_check",false).putBoolean("auto_download",false).commit());
        boolean first=!LegalScreen.accepted(SecureStorage.prefs(context));
        require(java.util.Arrays.asList("system","light","dark","amoled").contains(theme));
        require(SecureStorage.prefs(context).edit().putString("theme_mode",theme).commit());
        MainActivity a=(MainActivity)instrumentation.startActivitySync(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            if(first){instrumentation.waitForIdleSync();ui("accept-legal",()->{require("legal_accept".equals(a.page));require(click(a.root,"Принимаю условия"));});}
            AtomicBoolean ready=new AtomicBoolean();
            long until=SystemClock.elapsedRealtime()+15000;
            while(SystemClock.elapsedRealtime()<until){
                ui(()->ready.set(a.demo()&&a.resumed&&a.cloud.ready&&a.cloud.attached));
                if(ready.get())break;
                Thread.sleep(100);
            }
            require(ready.get());
            instrumentation.waitForIdleSync();
            ui("dashboard",()->{
                safeFrame(a);
                AppPalette palette=AppPalette.read(a);require(MainActivity.contrast(palette.text,palette.bg)>=4.5&&MainActivity.contrast(palette.accent,palette.panel)>=4.5);
                if("light".equals(theme))require(palette.light);if("dark".equals(theme))require(!palette.light&&!palette.amoled);if("amoled".equals(theme))require(palette.amoled&&palette.bg==0xff000000);
                a.cloud.render();
                require("cloud".equals(a.page)&&a.cloud.diagram!=null&&a.cloud.actions!=null);
                require(a.serviceButton!=null&&a.serviceButton.getVisibility()==View.VISIBLE);
                require(a.scenarioButton!=null&&a.scenarioButton.getVisibility()==View.GONE);
                require(a.cloud.connectionHelp.getVisibility()==View.GONE);
                require(a.navigation!=null);
                for(android.widget.Button tab:a.navigation.items){
                    require(tab.getHeight()>=a.navigation.minimumItemHeight(tab));
                    require(tab.getLayout()!=null&&tab.getLayout().getEllipsisCount(tab.getLayout().getLineCount()-1)==0);
                }
                for(int raw:palette.light?MainActivity.LIGHT_ACCENTS:MainActivity.DARK_ACCENTS){
                    int accent=AppPalette.accessibleAccent(raw,palette.light,palette.bg,palette.panel);
                    require(MainActivity.contrast(accent,AppPalette.statusSurface(palette.panel,accent,14))>=4.5);
                }
                CloudScreen empty=new CloudScreen(a);empty.data=a.vertical();empty.renderDashboard();
                View emptyMessage=empty.data.getChildAt(empty.data.getChildCount()-1);
                require(emptyMessage instanceof android.widget.TextView&&"Ожидание параметров автомобиля…".contentEquals(((android.widget.TextView)emptyMessage).getText()));
                empty.renderDashboard();require(empty.data.getChildAt(empty.data.getChildCount()-1)==emptyMessage);
                empty.ready=true;empty.renderDashboard();
                View readyEmpty=empty.data.getChildAt(empty.data.getChildCount()-1);
                require(readyEmpty instanceof android.widget.TextView&&"Нет доступных параметров".contentEquals(((android.widget.TextView)readyEmpty).getText()));
            });
            instrumentation.waitForIdleSync();
            ui("additional-button-editor",()->{
                DemoSession.engine(false);DemoSession.load(a.cloud);a.cloud.render();
                View editor=described(a.getWindow().getDecorView(),"Настройка кнопок управления");
                require(editor!=null&&editor.performClick());
                require(clickDialog(a,"Продлить автозапуск"));
                require(clickDialog(a,"Открыть багажник"));
                require(clickDialog(a,"Включить предпусковой подогреватель"));
                View move=dialogControl(a,"Переместить выше: Открыть багажник");
                require(move!=null&&move.performClick());
                require(clickDialog(a,"Сохранить"));
                require(ExtraVehicleActions.selected(a.cloud).equals(java.util.Arrays.asList("trunk_open","autolaunch_extend","heater_on")));
                require(!ExtraVehicleActions.enabled(a.cloud,"autolaunch_extend"));
                require(ExtraVehicleActions.enabled(a.cloud,"trunk_open"));
                android.widget.LinearLayout fixedRow=(android.widget.LinearLayout)a.cloud.actions.getChildAt(0);
                android.widget.LinearLayout second=(android.widget.LinearLayout)a.cloud.actions.getChildAt(1);
                android.widget.LinearLayout third=(android.widget.LinearLayout)a.cloud.actions.getChildAt(2);
                require(fixedRow.getChildCount()==2&&second.getChildCount()==2&&third.getChildCount()==1);
                require("Открыть багажник".contentEquals(((android.widget.Button)second.getChildAt(0)).getText()));
                require(!second.getChildAt(1).isEnabled()&&second.getChildAt(1).getAlpha()<1f);
                for(View tile:new View[]{second.getChildAt(0),second.getChildAt(1),third.getChildAt(0)}){
                    android.widget.LinearLayout.LayoutParams lp=(android.widget.LinearLayout.LayoutParams)tile.getLayoutParams();
                    require(lp.width==0&&lp.weight==1f);
                }
                DemoSession.engine(true);DemoSession.load(a.cloud);a.cloud.render();
                require(ExtraVehicleActions.enabled(a.cloud,"autolaunch_extend"));
                DemoSession.engine(false);DemoSession.load(a.cloud);
                ExtraVehicleActions.demoSelection.clear();a.cloud.actionSignature="";a.cloud.render();
            });
            ui("settings",()->{
                a.settings();
                require("settings".equals(a.page)&&a.root.getChildCount()>0);
                require(a.hasInternalBack());
            });
            instrumentation.waitForIdleSync();
            ui(()->safeFrame(a));
            ui("support-feedback",()->{
                a.supportPage();require("support".equals(a.page));
                java.util.ArrayList<View> found=new java.util.ArrayList<>();
                a.root.findViewsWithText(found,"Обратная связь",View.FIND_VIEWS_WITH_TEXT);
                require(!found.isEmpty());
                a.aboutPage();require("about".equals(a.page));found.clear();
                a.root.findViewsWithText(found,"Обратная связь",View.FIND_VIEWS_WITH_TEXT);require(found.isEmpty());
            });
            instrumentation.waitForIdleSync();
            ui(()->safeFrame(a));
            ui("return-dashboard",()->{
                a.cloud.show();
                require("cloud".equals(a.page)&&a.cloud.diagram!=null);
            });
            instrumentation.waitForIdleSync();
            ui(()->safeFrame(a));
            ui("calculated-sensor-editor",()->{
                a.cloud.sensorSettings();
                require("sensor_settings".equals(a.page));
                CustomSensorScreen.show(a.cloud);
                require(clickDialog(a,"＋ Добавить датчик"));
                require(clickDialog(a,"До полного бака (проценты)"));
                require(clickDialog(a,"Рассчитать предпросмотр"));
                for(android.app.Dialog dialog:new java.util.ArrayList<>(a.dialogs))dialog.dismiss();
                SensorPrecisionSettings.show(a.cloud);require(!a.dialogs.isEmpty());
                for(android.app.Dialog dialog:new java.util.ArrayList<>(a.dialogs))dialog.dismiss();
                a.cloud.show();
            });
            ui("non-secret-form-restore",()->{ConnectionFormState form=new ConnectionFormState();form.begin("synthetic:one");android.widget.EditText login=new android.widget.EditText(a),secret=new android.widget.EditText(a);form.attach("login",login);form.secret(secret);login.setText("synthetic-login");secret.setText("synthetic-secret");require(form.dirty());android.os.Bundle bundle=new android.os.Bundle();form.save(bundle);android.os.Bundle safe=bundle.getBundle("connection_form");require(safe!=null&&!safe.containsKey("password")&&!safe.toString().contains("synthetic-secret"));ConnectionFormState restored=new ConnectionFormState();restored.restore(bundle);restored.begin("synthetic:one");require("synthetic-login".equals(restored.value("login","")));restored.begin("synthetic:two");require("".equals(restored.value("login","")));});
            ui("sms-phone-and-contact",()->{require("+7 (900) 123-45-67".equals(SmsPhoneInput.format("89001234567")));require("+79001234567".equals(SmsPhoneInput.contact("900 123 45 67")));require("+442012345678".equals(SmsPhoneInput.contact("+44 20 1234 5678")));require(SmsPhoneInput.canonical("+7").isEmpty());require(SmsPhoneInput.canonical("+7 (900) 123-45-678").isEmpty());android.database.MatrixCursor row=new android.database.MatrixCursor(new String[]{"number","name"});row.addRow(new Object[]{"8\u00a0900 123-45-67","Synthetic"});SmsContactPicker.Result contact=SmsContactPicker.parse(row);require("+79001234567".equals(contact.number)&&"Synthetic".equals(contact.name));row.close();android.widget.EditText phone=new android.widget.EditText(a);phone.setText("+7");SmsPhoneInput.attach(phone);phone.setText("+79001234567");require("+7 (900) 123-45-67".equals(phone.getText().toString()));phone.setText("+7");phone.getText().append("89001234567");require("+7 (900) 123-45-67".equals(phone.getText().toString()));android.widget.ProgressBar progress=ConnectionProgress.add(a);require(progress.getVisibility()==android.view.View.GONE);ConnectionProgress.set(progress,true);require(progress.getVisibility()==android.view.View.VISIBLE);ConnectionProgress.set(progress,false);require(progress.getVisibility()==android.view.View.GONE);a.root.removeView(progress);});
            ui("cancel-detached-first-car",()->{require(VehicleProfiles.ids(a.prefs).isEmpty());a.openDemoSetup();require(!a.demo());VehicleProfiles.beginSetup(a,"sms");require(VehicleProfiles.drafting(a.prefs)&&VehicleProfiles.ids(a.prefs).isEmpty());require(VehicleProfiles.cancelDraft(a));require(a.demo()&&!VehicleProfiles.drafting(a.prefs)&&VehicleProfiles.ids(a.prefs).isEmpty());});
        }finally{
            instrumentation.runOnMainSync(a::finish);
            instrumentation.waitForIdleSync();
        }
    }
}
