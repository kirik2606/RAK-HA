package ru.rak.ha;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** Native HA settings. The existing active key is never replaced before authenticated approval. */
final class RakPairingScreen {
    final CloudScreen c;
    MainActivity a(){return c.a;}
    volatile int generation;
    volatile String code="";
    final java.util.concurrent.atomic.AtomicBoolean busy=new java.util.concurrent.atomic.AtomicBoolean();
    RakQrScanner scanner;
    Button scanButton,qrPair,permissionButton,permissionSettings;
    EditText qrInput;
    TextView qrStatus,permissionStatus;
    ProgressBar qrProgress;
    Dialog approvalDialog;
    boolean keepApprovalDialog,rebuildOnResume,permissionInFlight,openApprovalAfterLoad;

    String target="",targetEpoch="";ProfileRakPairing scoped;
    RakPairingScreen(CloudScreen c){this.c=c;}
    boolean archived(){return scoped!=null;}
    String target(){return target.isEmpty()?VehicleProfiles.active(c.p):target;}
    boolean configured(){return archived()?scoped.exists(ProfileRakPairing.ACTIVE):RakApiProfiles.configured(c.p);}
    boolean pending(){return archived()?scoped.exists(ProfileRakPairing.PENDING):RakApiProfiles.awaitingApproval(c.p); }
    RakApiIdentity.Profile activePair()throws Exception{return archived()?scoped.read(ProfileRakPairing.ACTIVE):RakApiProfiles.active(a());}
    RakApiIdentity.Profile pendingPair()throws Exception{return archived()?scoped.read(ProfileRakPairing.PENDING):RakApiProfiles.pending(a());}
    void pauseTarget(){if(!archived())c.pause();}
    void resetTarget(){if(archived()){ProfileWidgetRead.clear(a(),target());VehicleWidgets.refresh(a());}else c.resetSource();}
    void completeTarget(){MainActivity a=a();if(VehicleProfiles.editingDraft(c.p,target())){VehicleProfiles.finishDraft(a);return;}if(archived()){ProfileWidgetRead.clear(a,target());VehicleWidgets.refresh(a);a.editedProfile=target();a.returnToSettings("archived_online_settings");a.startUnlocked();}else{DashboardSnapshot.clearSource(a,false);c.resetSource();VehicleWidgets.clear(a);if(VehicleProfiles.drafting(a.prefs))VehicleProfiles.finishDraft(a);else if(a.settingsTrail.contains("online_settings"))a.returnToSettings("online_settings");else c.show();}}

    void cancel(){
        generation++;
        openApprovalAfterLoad=false;
        RakQrScanner old=scanner;scanner=null;if(old!=null)old.close();
        if(!keepApprovalDialog&&approvalDialog!=null){approvalDialog.dismiss();approvalDialog=null;}
    }
    boolean settingsVisible(){
        MainActivity a=a();
        return a.resumed&&!a.isFinishing()&&!a.isDestroyed()&&LegalScreen.accepted(c.p)&&a.gate!=null&&!a.gate.locked
            &&"cloud_settings".equals(a.page)&&VehicleProfiles.current(c.p,targetEpoch)&&VehicleProfiles.editable(c.p,target());
    }
    boolean current(int g){return generation==g&&settingsVisible();}
    void onResume(){
        if(!settingsVisible())return;
        if(rebuildOnResume&&!busy.get()){rebuildOnResume=false;show();return;}
        refreshPermission();
    }
    interface Operation { void run(int g)throws Exception; }
    void work(Button button,Operation operation,Runnable success){work(button,operation,success,null,null,()->{});}
    void work(Button button,Operation operation,Runnable success,TextView status,ProgressBar progress,Runnable finished){
        if(!busy.compareAndSet(false,true)){a().notice("Дождитесь завершения предыдущей операции");return;}
        int g=++generation;
        CharSequence originalLabel=button.getText();
        button.setText("Выполняется…");button.setEnabled(false);
        if(progress!=null)progress.setVisibility(View.VISIBLE);
        new Thread(()->{
            Exception error=null;
            try{operation.run(g);}catch(Exception e){error=e;}
            final Exception failure=error;
            c.ui.post(()->{
                busy.set(false);
                if(!current(g)){
                    if("cloud_settings".equals(a().page)){
                        rebuildOnResume=true;
                        if(settingsVisible())onResume();
                    }
                    if(a().resumed&&c.active&&!busy.get())c.connect();
                    return;
                }
                button.setText(originalLabel);button.setEnabled(true);
                if(progress!=null)progress.setVisibility(View.GONE);
                finished.run();
                if(failure==null)success.run();
                else {
                    String message=SecureStorage.needsAuth(failure)?SecureStorage.error(failure):
                        failure instanceof RakApiProfiles.AddressFailure?((RakApiProfiles.AddressFailure)failure).result+"\nНастройки не сохранены":
                        failure instanceof RakApiTransport.Refused&&((RakApiTransport.Refused)failure).forbidden?"Доступ ещё не одобрен или отозван в HA. Проверьте подтверждение в Home Assistant.":
                        RakConnectionLog.explanation(failure,"Не удалось выполнить операцию RAK HA. Проверьте адрес, QR и разрешения.");
                    if(status!=null)setStatus(status,message,MainActivity.WARN);
                    else a().banner("Не удалось выполнить операцию",message,false);
                }
                if(settingsVisible()&&openApprovalAfterLoad&&!busy.get()){
                    openApprovalAfterLoad=false;showApprovalDialog();
                }
                if(settingsVisible()&&!busy.get())a().startUnlocked();
            });
        },"rak-pair-settings").start();
    }
    Button button(String text,boolean primary,Runnable action){
        Button b=a().button(text,primary);a().root.addView(b);b.setOnClickListener(v->action.run());return b;
    }
    ProgressBar newProgress(){
        ProgressBar progress=new ProgressBar(a(),null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);progress.setVisibility(View.GONE);return progress;
    }
    ProgressBar progress(){ProgressBar p=newProgress();a().root.addView(p,new LinearLayout.LayoutParams(-1,a().dp(4)));return p;}
    TextView statusView(){
        TextView status=a().text("",14,MainActivity.MUTED);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(View.GONE);return status;
    }
    void setStatus(TextView status,String text,int color){
        if(status==null)return;
        status.setTextColor(color);status.setText(text);status.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);
    }
    void showFor(String id){if(!VehicleProfiles.editable(c.p,id)){VehicleProfiles.manage(a());return;}if(!id.equals(target)||!VehicleProfiles.current(c.p,targetEpoch)){code="";cancel();}target=id;targetEpoch=VehicleProfiles.token(c.p);scoped=id.equals(VehicleProfiles.active(c.p))?null:new ProfileRakPairing(a(),id);show();}
    void show(){
        MainActivity a=a();if(target.isEmpty()){showFor(VehicleProfiles.active(c.p));return;}if(!VehicleProfiles.current(c.p,targetEpoch)||!VehicleProfiles.editable(c.p,target)){VehicleProfiles.manage(a);return;}
        a.connectionProfile=target;a.base("cloud_settings","Home Assistant",VehicleProfiles.label(a.prefs,target)+" · HTTPS");
        a.settingsBack(()->OnlineSettings.show(a));ConnectionHelp.attach(a,"ha");
        rebuildOnResume=false;
        scanButton=null;qrPair=null;qrInput=null;qrStatus=null;qrProgress=null;
        permissionStatus=null;permissionButton=null;permissionSettings=null;
        boolean configured=configured(),pending=pending();
        int start=a.root.getChildCount();
        TextView state=a.text(configured?"Сопряжение сохранено":pending?"Ожидается подтверждение в HA":"Телефон не подключён",18,configured?MainActivity.ACCENT:MainActivity.TEXT);
        a.root.addView(state);
        a.root.addView(a.text(configured?"Локальный маршрут предпочтителен. Внешний HTTPS используется при подтверждённой недоступности локального.":pending?"Введите код с телефона в Home Assistant, затем проверьте подключение.":"Подключите телефон к RAK HA Integration через одноразовый QR-код.",14,MainActivity.MUTED));
        a.wrapCard(start,"Подключение",R.drawable.ic_guard_status);
        if(!"ha".equals(VehicleProfiles.source(c.p,target()))){
            a.root.addView(a.text("Сейчас работает "+OnlineSettings.label(VehicleProfiles.source(c.p,target()))+". До успешной проверки Home Assistant этот источник сохраняется. Проверьте, что HA назначена та же машина.",14,MainActivity.MUTED));
            if(configured&&!pending){Button activate=a.button("Проверить и включить Home Assistant",true);a.root.addView(activate);ProgressBar activationProgress=progress();TextView activationStatus=statusView();a.root.addView(activationStatus);
                activate.setOnClickListener(v->{if(!settingsVisible()||!OnlineSettings.canSwitch(a))return;pauseTarget();setStatus(activationStatus,"Проверяем сохранённое сопряжение…",MainActivity.MUTED);
                    work(activate,g->{if(archived())scoped.activate(()->current(g));else RakApiProfiles.activateSaved(a,()->current(g));},()->{completeTarget();a.startUnlocked();a.banner("Home Assistant подключён","Прежние настройки сохранены",true);},activationStatus,activationProgress,()->{});
                });
            }
        }
        permissionCard();

        EditText local=null,external=null;
        if(configured){
            a.beginConnectionForm("cloud_settings",target(),"ha");
            int addresses=a.root.getChildCount();
            a.root.addView(a.text("Используйте HTTPS-адреса из интеграции. Локальный порт может отличаться от порта HA.",14,MainActivity.MUTED));
            final EditText l=c.field("Локальный адрес","https://192.168.1.100:PORT","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
            final EditText e=c.field("Внешний HTTPS-адрес","https://ha.example.org","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
            local=l;external=e;
            for(EditText address:new EditText[]{l,e}){
                address.setSaveEnabled(false);
                address.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            }
            Button save=a.button("Проверить и сохранить адреса",true);a.root.addView(save);
            ProgressBar addressProgress=progress();
            TextView addressStatus=statusView();a.root.addView(addressStatus);
            save.setEnabled(false);l.setEnabled(false);e.setEnabled(false);
            setStatus(addressStatus,"Загрузка сохранённых адресов…",MainActivity.MUTED);
            work(save,g->{RakApiIdentity.Profile p=activePair();if(p==null)throw new IllegalStateException();
                c.ui.post(()->{if(current(g)){l.setText(p.local);e.setText(p.external);a.connectionForm.attach("ha_local",l);a.connectionForm.attach("ha_external",e);l.setEnabled(true);e.setEnabled(true);}});},
                ()->setStatus(addressStatus,"",MainActivity.MUTED),addressStatus,addressProgress,
                ()->save.setEnabled(l.isEnabled()&&e.isEnabled()));
            save.setOnClickListener(v->{
                if(busy.get()||!l.isEnabled()||!e.isEnabled()||!OnlineSettings.canSwitch(a))return;
                String newLocal=l.getText().toString().trim(),newExternal=e.getText().toString().trim();
                pauseTarget();l.setEnabled(false);e.setEnabled(false);
                setStatus(addressStatus,"Проверяем заполненные адреса…",MainActivity.MUTED);
                work(save,g->{if(!current(g))throw new IllegalStateException();if(archived())scoped.editAddresses(newLocal,newExternal,()->current(g));else RakApiProfiles.editAddresses(a,newLocal,newExternal,()->current(g));},
                    ()->{a.connectionForm.accept("ha_local",l.getText().toString());a.connectionForm.accept("ha_external",e.getText().toString());
                        setStatus(addressStatus,"Адреса проверены и сохранены"+(newLocal.isEmpty()?" · локальный не указан":"")+(newExternal.isEmpty()?" · внешний не указан":""),MainActivity.ACCENT);resetTarget();},
                    addressStatus,addressProgress,()->{l.setEnabled(true);e.setEnabled(true);});
            });
            a.wrapCard(addresses,"Адреса подключения",R.drawable.ic_signal);
        }
        if(pending)pendingCard();else qrCard(configured);
        diagnosticButtons(local,external);
        if(configured){
            int manage=a.root.getChildCount();
            a.root.addView(a.text("Удаляет сопряжение на телефоне. Для отзыва серверного доступа удалите телефон также в HA.",13,MainActivity.MUTED));
            Button forget=a.destructive("Удалить сопряжение");a.root.addView(forget);forget.setTextColor(MainActivity.WARN);
            forget.setOnClickListener(v->new UiDialog(a).setTitle("Удалить сопряжение?").setMessage("Отзовите доступ этого устройства также в HA.").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,k)->{
                if(busy.get()||!OnlineSettings.canSwitch(a))return;pauseTarget();
                work(forget,g->{if(current(g)){if(archived())scoped.remove(ProfileRakPairing.ACTIVE,()->current(g));else RakApiProfiles.forgetActive(a);}},()->{
                    if(!archived()){DashboardSnapshot.clearSource(a,false);VehicleWidgets.clear(a);}a.connectionForm.clear();resetTarget();show();a.banner("Сопряжение удалено","",true);
                });
            }).show());
            a.wrapCard(manage,"Управление сопряжением",R.drawable.ic_nav_settings);
        }
        // The explanation is offered once on initial HA setup. No automatic repeat after denial.
        if(!configured&&!pending&&RakLanPermission.missing(a)&&!c.p.getBoolean("rak_lan_explained",false)){
            c.ui.post(()->{
                if(!settingsVisible()||!RakLanPermission.missing(a)||busy.get()||c.p.getBoolean("rak_lan_explained",false))return;
                c.p.edit().putBoolean("rak_lan_explained",true).apply();
                new UiDialog(a).setCentered().setTitle("Доступ к локальной сети")
                    .setMessage("Разрешите RAK HA подключаться к Home Assistant напрямую по домашней сети. Без доступа локальное подключение не будет работать. Внешний HTTPS можно использовать, если он настроен.")
                    .setNegativeButton("Не сейчас",null).setPositiveButton("Разрешить",(d,k)->requestLocalPermission()).show();
            });
        }
    }
    void permissionCard(){
        MainActivity a=a();if(!RakLanPermission.required(a))return;
        int start=a.root.getChildCount();
        permissionStatus=statusView();a.root.addView(permissionStatus);
        permissionButton=button("Разрешить доступ",true,this::requestLocalPermission);
        permissionSettings=button("Настройки Android",false,()->{
            if(busy.get()||!settingsVisible())return;
            try{a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:"+a.getPackageName())));}
            catch(Exception e){a.notice("Настройки Android → Приложения → RAK HA → Разрешения → Устройства поблизости");}
        });
        a.wrapCard(start,"Доступ к локальной сети",R.drawable.ic_signal);
        refreshPermission();
    }
    void refreshPermission(){
        if(permissionStatus==null||!settingsVisible())return;
        boolean missing=RakLanPermission.missing(a());
        setStatus(permissionStatus,missing?"Локальное подключение недоступно без разрешения Android. Внешнее подключение может работать независимо.":"Доступ к локальной сети разрешён.",missing?MainActivity.WARN:MainActivity.ACCENT);
        permissionButton.setVisibility(missing?View.VISIBLE:View.GONE);
        permissionButton.setEnabled(!permissionInFlight);
        permissionSettings.setVisibility(missing?View.VISIBLE:View.GONE);
    }
    void requestLocalPermission(){
        MainActivity a=a();
        if(!settingsVisible()||busy.get()||permissionInFlight||!RakLanPermission.missing(a))return;
        permissionInFlight=true;c.p.edit().putBoolean("rak_lan_explained",true).apply();
        refreshPermission();
        try{a.requestPermissions(new String[]{RakLanPermission.PERMISSION},RakLanPermission.REQUEST);}
        catch(RuntimeException failure){permissionInFlight=false;refreshPermission();a.notice("Откройте настройки Android и разрешите доступ к локальной сети.");}
    }
    void localPermissionResult(){
        permissionInFlight=false;
        if(!settingsVisible())return;
        refreshPermission();
        if(!RakLanPermission.missing(a())){
            a().banner("Локальная сеть разрешена","Теперь можно использовать прямое подключение HA.",true);
            if(!archived()&&configured()){if(c.active)c.checkRoute();else c.resume();}
        }else a().banner("Локальная сеть не разрешена","Разрешение можно выдать в настройках Android. Внешний HTTPS остаётся доступен, если настроен.",false);
    }
    void qrCard(boolean configured){
        MainActivity a=a();int start=a.root.getChildCount();
        a.root.addView(a.text("В Home Assistant откройте Настройки → Устройства и службы → RAK HA Integration → Настроить → Подключить телефон. Отсканируйте появившийся QR-код. Он действует 5 минут.",14,MainActivity.MUTED));
        scanButton=button("Сканировать QR-код",true,this::requestScan);
        qrProgress=progress();qrStatus=statusView();a.root.addView(qrStatus);
        final Button manual=button("Ввести QR вручную",false,()->{});
        EditText qr=new EditText(a);qr.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        qr.setHint("Содержимое QR-приглашения");qr.setSaveEnabled(false);qr.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        qr.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);qr.setMaxLines(5);a.styleField(qr);a.root.addView(qr);
        Button pair=a.button("Подключить по QR",true);a.root.addView(pair);qrPair=pair;qrInput=qr;
        qr.setVisibility(View.GONE);pair.setVisibility(View.GONE);
        manual.setOnClickListener(v->{if(busy.get())return;boolean open=qr.getVisibility()!=View.VISIBLE;
            qr.setVisibility(open?View.VISIBLE:View.GONE);pair.setVisibility(open?View.VISIBLE:View.GONE);
            manual.setText(open?"Скрыть ручной ввод":"Ввести QR вручную");if(!open)qr.setText("");
        });
        pair.setOnClickListener(v->{if(busy.get()||!OnlineSettings.canSwitch(a))return;String raw=qr.getText().toString();qr.setText("");begin(pair,raw);});
        a.wrapCard(start,configured?"QR-код и сопряжение":"Подключение по QR",R.drawable.ic_lock);
    }
    void pendingCard(){
        MainActivity a=a();int start=a.root.getChildCount();
        a.root.addView(a.text("Сопряжение создано, но ещё не подтверждено администратором Home Assistant.",14,MainActivity.MUTED));
        button(code.isEmpty()?"Проверить подтверждение":"Показать код подтверждения",true,this::showApprovalDialog);
        Button cancel=a.button("Отменить сопряжение",false);a.root.addView(cancel);cancel.setTextColor(MainActivity.WARN);
        cancel.setOnClickListener(v->new UiDialog(a).setTitle("Отменить сопряжение?").setMessage("Для новой попытки потребуется новое QR-приглашение.").setNegativeButton("Назад",null).setPositiveButton("Отменить",(d,k)->{
            if(busy.get()||!settingsVisible())return;
            work(cancel,g->{if(current(g)){if(archived())scoped.remove(ProfileRakPairing.PENDING,()->current(g));else RakApiProfiles.cancelPending(a);}},()->{code="";show();a.banner("Сопряжение отменено","",true);});
        }).show());
        a.wrapCard(start,"Подтверждение телефона",R.drawable.ic_lock);
    }
    void showApprovalDialog(){
        MainActivity a=a();
        if(!settingsVisible()||busy.get()||approvalDialog!=null||!pending())return;
        final String displayedCode=code;
        LinearLayout content=a.vertical();
        if(!displayedCode.isEmpty()){
            TextView number=a.text(displayedCode,34,MainActivity.TEXT);
            number.setGravity(Gravity.CENTER);number.setTypeface(android.graphics.Typeface.MONOSPACE,android.graphics.Typeface.BOLD);
            number.setPadding(0,a.dp(14),0,a.dp(14));number.setBackground(a.panel(MainActivity.BG,DesignTokens.CARD));content.addView(number,new LinearLayout.LayoutParams(-1,-2));
        }
        TextView status=statusView();content.addView(status);
        ProgressBar progress=newProgress();content.addView(progress,new LinearLayout.LayoutParams(-1,a.dp(4)));
        Button copy=a.button("Скопировать код",false),confirm=a.button("Проверить подключение",true),close=a.button("Закрыть",false);
        if(!displayedCode.isEmpty())content.addView(copy,new LinearLayout.LayoutParams(-1,-2));
        content.addView(confirm,new LinearLayout.LayoutParams(-1,-2));
        content.addView(close,new LinearLayout.LayoutParams(-1,-2));
        Dialog dialog=new UiDialog(a).setCentered().setTitle("Подтверждение телефона")
                .setMessage(displayedCode.isEmpty()?"Код не сохранился после перезапуска. Если уже ввели его в HA, проверьте подключение. Иначе закройте окно, отмените сопряжение и создайте новый QR.":"Введите этот шестизначный код в окне «Подтверждение телефона» в Home Assistant. После подтверждения нажмите кнопку проверки.")
                .setView(content).show();
        approvalDialog=dialog;
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d->{a.dialogs.remove(dialog);if(approvalDialog==dialog)approvalDialog=null;});
        close.setOnClickListener(v->{if(!busy.get())dialog.dismiss();});
        copy.setOnClickListener(v->{
            if(busy.get()||approvalDialog!=dialog||!settingsVisible()||displayedCode.isEmpty())return;
            ClipboardManager clipboard=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
            if(clipboard==null){setStatus(status,"Не удалось скопировать код",MainActivity.WARN);return;}
            ClipData clip=ClipData.newPlainText("Код подтверждения RAK HA",displayedCode);
            if(Build.VERSION.SDK_INT>=33){PersistableBundle extras=new PersistableBundle();extras.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE,true);clip.getDescription().setExtras(extras);}
            clipboard.setPrimaryClip(clip);setStatus(status,"Код скопирован",MainActivity.ACCENT);
        });
        confirm.setOnClickListener(v->{
            if(busy.get()||approvalDialog!=dialog||!settingsVisible()||!OnlineSettings.canSwitch(a))return;
            keepApprovalDialog=true;try{pauseTarget();}finally{keepApprovalDialog=false;}
            dialog.setCancelable(false);close.setEnabled(false);copy.setEnabled(false);
            setStatus(status,"Проверяем подтверждение в HA…",MainActivity.MUTED);
            work(confirm,g->{
                RakApiIdentity.Profile p=pendingPair();if(p==null||!current(g))throw new IllegalStateException();
                try(RakApiSession s=RakApiSession.connect(a,p)){if(archived())scoped.promote(p,s,()->current(g));else RakApiProfiles.promote(a,p,s,()->current(g),true);}
            },()->{
                dialog.dismiss();code="";completeTarget();a.banner("Телефон подключён","Доступ подтверждён в Home Assistant.",true);
            },status,progress,()->{dialog.setCancelable(true);close.setEnabled(true);copy.setEnabled(true);});
        });
    }
    void diagnosticButtons(EditText local,EditText external){
        MainActivity a=a();int start=a.root.getChildCount();
        ProgressBar progress;
        TextView status=statusView();
        if(local!=null&&external!=null){
            Button l=a.button("Проверить локальное подключение",false),e=a.button("Проверить внешнее подключение",false);
            a.root.addView(l);a.root.addView(e);progress=progress();a.root.addView(status);
            l.setOnClickListener(v->testRoute(l,e,local,false,status,progress));
            e.setOnClickListener(v->testRoute(e,l,external,true,status,progress));
        }else{
            a.root.addView(a.text("Проверки адресов будут доступны после сопряжения. Журнал можно выгрузить и без подключения.",13,MainActivity.MUTED));
            a.root.addView(status);
        }
        button("Скачать логи",false,()->{if(!busy.get())a.exportRakLogs();else setStatus(status,"Дождитесь окончания проверки",MainActivity.MUTED);});
        button("Очистить логи",false,()->{if(busy.get())return;new UiDialog(a).setTitle("Очистить журнал подключения?").setNegativeButton("Отмена",null).setPositiveButton("Очистить",(d,k)->{
            if(busy.get()||!settingsVisible())return;
            try{RakConnectionLog.clear(a);setStatus(status,"Журнал очищен",MainActivity.ACCENT);}catch(Exception failure){setStatus(status,"Не удалось очистить журнал",MainActivity.WARN);}
        }).show();});
        a.wrapCard(start,"Диагностика подключения",R.drawable.ic_signal);
    }
    void testRoute(Button target,Button other,EditText input,boolean external,TextView status,ProgressBar progress){
        MainActivity a=a();if(busy.get()||input==null||!input.isEnabled()||!OnlineSettings.canSwitch(a))return;
        String origin=input.getText().toString().trim(),label=external?"Внешнее":"Локальное";
        if(origin.isEmpty()){setStatus(status,label+" подключение: адрес не указан",MainActivity.WARN);return;}
        pauseTarget();other.setEnabled(false);setStatus(status,label+" подключение: проверяем…",MainActivity.MUTED);
        work(target,g->{if(!current(g))throw new IllegalStateException();RakApiIdentity.Profile p=activePair();RakApiProfiles.checkAddress(a,p,origin,external);},
            ()->setStatus(status,label+" подключение: защищённое соединение и авторизация подтверждены",MainActivity.ACCENT),
            status,progress,()->other.setEnabled(true));
    }
    void requestScan(){
        if(scanButton==null||busy.get()||!settingsVisible())return;
        if(!a().granted(android.Manifest.permission.CAMERA)){a().requestPermissions(new String[]{android.Manifest.permission.CAMERA},RakQrScanner.REQUEST_CAMERA);return;}
        openScanner();
    }
    void permissionResult(boolean granted){
        if(!granted){a().notice("Камера не разрешена. Можно ввести QR вручную.");return;}
        c.ui.post(()->{if(settingsVisible()){if(scanButton==null)show();openScanner();}});
    }
    void openScanner(){
        if(scanButton==null||busy.get()||!settingsVisible()||pending())return;
        if(scanner!=null)scanner.close();
        Button target=scanButton;scanner=new RakQrScanner(a(),raw->begin(target,raw));scanner.show();
    }
    void begin(Button button,String raw){
        MainActivity a=a();if(!settingsVisible()||!OnlineSettings.canSwitch(a)||busy.get())return;
        final RakApiIdentity.Invitation invitation;
        try{invitation=RakApiIdentity.Invitation.parse(raw);}catch(Exception e){setStatus(qrStatus,"Недействительное или просроченное QR-приглашение",MainActivity.WARN);return;}
        Button camera=scanButton,manual=qrPair;EditText input=qrInput;
        pauseTarget();if(camera!=null)camera.setEnabled(false);if(manual!=null)manual.setEnabled(false);if(input!=null)input.setEnabled(false);
        setStatus(qrStatus,"Приглашение проверено · защищённое соединение…",MainActivity.MUTED);
        work(button,g->{
            if(!current(g)){invitation.discard();return;}
            if(archived()?scoped.updateFromInvitation(invitation,()->current(g)):RakApiProfiles.updateFromInvitation(a,invitation,()->current(g))){
                code="";c.ui.post(()->{if(current(g))resetTarget();});return;
            }
            RakApiIdentity.Pending candidate=RakApiIdentity.pair(a,invitation,()->c.ui.post(()->{
                if(current(g))setStatus(qrStatus,"Защищённое соединение установлено · сопряжение…",MainActivity.MUTED);
            }));
            boolean saved=false;
            try{if(!current(g))return;if(archived())scoped.savePending(candidate,()->current(g));else RakApiProfiles.savePending(a,candidate);saved=true;code=candidate.code;}
            finally{if(!saved)RakApiIdentity.delete(candidate.profile.alias);}
        },()->{show();if(pending()){if(busy.get())openApprovalAfterLoad=true;else showApprovalDialog();}else a.banner("Адреса обновлены","Сопряжение сохранено.",true);},
        qrStatus,qrProgress,()->{if(camera!=null)camera.setEnabled(true);if(manual!=null)manual.setEnabled(true);if(input!=null)input.setEnabled(true);});
    }
}
