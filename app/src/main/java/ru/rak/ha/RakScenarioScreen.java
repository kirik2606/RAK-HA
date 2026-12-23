package ru.rak.ha;

import android.app.Dialog;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Native HA scenarios only. Each mutation has one explicit confirmation and one API invocation. */
final class RakScenarioScreen {
    final CloudScreen c;
    final AtomicBoolean running=new AtomicBoolean();
    volatile int generation;volatile boolean mutating;final VehicleReadScope reads=new VehicleReadScope();
    volatile RakApiSession session;ProfileWidgetRead.Route archivedRoute;String routeEpoch="";
    Dialog dialog;LinearLayout body;ScrollView scroll;TextView notice;String nextNotice="";
    JSONObject caps=new JSONObject();RakScenarioSchema catalog;
    final Map<String,String> names=new HashMap<>();
    RakScenarioScreen(CloudScreen c){this.c=c;}
    MainActivity a(){return c.a;}
    boolean busy(){return running.get();}
    boolean permitted(String p){return RakApiVehicle.permitted(caps,"scenario."+p);}
    boolean management(){return RakApiVehicle.available(caps,"scenario_management_available");}
    boolean catalogAllowed(JSONObject current){return RakApiVehicle.available(current,"scenario_management_available")&&(RakApiVehicle.permitted(current,"scenario.create")||RakApiVehicle.permitted(current,"scenario.read"));}
    RakScenarioSchema fresh(RakApiSession s,JSONObject current)throws Exception{
        if(RakScenarioSchema.mode(current)!=RakScenarioSchema.DYNAMIC||!catalogAllowed(current))throw new SecurityException();
        return s.scenarioSchema();
    }
    // Return the common list entry for unknown schema versions: never guess the spec format.
    JSONObject listEntry(RakApiSession s,String id)throws Exception{
        JSONArray rows=s.scenarios().getJSONArray("scenarios");
        for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null&&id.equals(row.opt("scenario_id")))return row;}
        throw new IllegalArgumentException("Scenario no longer available");
    }
    boolean available(){return !VehicleProfiles.drafting(c.p)&&!c.a.demo()&&!OnlineSettings.direct(c.p)&&c.ready&&
            (RakApiVehicle.permitted(c.rakCaps,"scenario.read")||RakApiVehicle.available(c.rakCaps,"scenario_management_available"));}
    boolean valid(int g){if(generation!=g||!a().resumed||a().gate.locked||VehicleProfiles.drafting(c.p))return false;if(archivedRoute!=null)return "archived_vehicle_settings".equals(a().page)&&archivedRoute.id.equals(a().editedProfile)&&VehicleProfiles.current(c.p,routeEpoch)&&archivedRoute.current(a());return c.active&&(c.attached||"vehicle_settings".equals(a().page))&&!OnlineSettings.direct(c.p); }
    void close(){
        generation++;reads.cancel("scenario");archivedRoute=null;routeEpoch="";RakApiSession s=session;if(s!=null)s.close();Dialog old=dialog;dialog=null;body=null;scroll=null;notice=null;nextNotice="";catalog=null;
        if(old!=null)old.dismiss();
    }
    void open(){
        if(!available()||!a().resumed||a().gate.locked)return;
        close();openDialog();
    }
    void openFor(String id){
        if(!ArchivedVehicleSettings.valid(a(),id)||!VehicleProfiles.allowed(a())||!OnlineSettings.canSwitch(a()))return;
        ProfileWidgetRead.Route route=ProfileWidgetRead.Route.capture(c.p,id);if(route==null||!"ha".equals(route.source)){a().notice("Для автоматизаций требуется Home Assistant");return;}
        close();archivedRoute=route;routeEpoch=VehicleProfiles.token(c.p);openDialog();
    }
    void openDialog(){MainActivity a=a();LinearLayout root=a.vertical();
        notice=a.text("",14,MainActivity.TEXT);notice.setVisibility(android.view.View.GONE);notice.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);root.addView(notice,new LinearLayout.LayoutParams(-1,-2));
        scroll=new ScrollView(a);body=a.vertical();scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        Dialog owned=new UiDialog(a).setTitle(archivedRoute==null?"Сценарии Home Assistant":"Сценарии · "+VehicleProfiles.label(c.p,archivedRoute.id)).setFixedView(root).setNegativeButton("Закрыть",null).show();
        dialog=owned;
        owned.setOnDismissListener(d->{a.dialogs.remove(owned);if(dialog==owned)close();});
        load();
    }
    void clear(){if(body!=null)body.removeAllViews();if(scroll!=null)scroll.scrollTo(0,0);}
    void feedback(String message,boolean error){
        if(notice==null)return;notice.setText(message);notice.setTextColor(error?MainActivity.WARN:MainActivity.ACCENT);
        notice.setVisibility(message.isEmpty()?android.view.View.GONE:android.view.View.VISIBLE);
        if(!message.isEmpty()){notice.setPadding(a().dp(10),a().dp(8),a().dp(10),a().dp(8));notice.setBackground(a().panel(MainActivity.BG,DesignTokens.CARD));}
    }
    void text(String value){body.addView(a().text(value,14,MainActivity.TEXT));}
    void note(String value){body.addView(a().text(value,13,MainActivity.MUTED));}
    // Views are added after UiDialog.show(); assign spacing at insertion, not only during dialog creation.
    static void addSpacedButton(MainActivity a,LinearLayout parent,Button button){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=a.dp(DesignTokens.GAP);
        parent.addView(button,lp);
    }
    Button button(String label,boolean primary,Runnable task){Button b=a().button(label,primary);addSpacedButton(a(),body,b);b.setOnClickListener(v->{if(dialog!=null&&valid(generation))task.run();});return b;}
    void loading(){clear();feedback("",false);note("Запрос к RAK HA…");android.widget.ProgressBar progress=new android.widget.ProgressBar(a(),null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(MainActivity.ACCENT));body.addView(progress,new LinearLayout.LayoutParams(-1,a().dp(4)));}
    interface Operation{JSONObject run(RakApiSession s,JSONObject current)throws Exception;}
    interface Completed{void result(JSONObject data);}
    void request(boolean mutation,String permission,Operation op,Completed done){
        int g=generation;if(!valid(g)||!running.compareAndSet(false,true)){feedback("Дождитесь завершения предыдущего запроса",true);return;}
        mutating=mutation;ProfileWidgetRead.Route route=archivedRoute;RakApiVehicle.Access access;
        try{access=route==null?new RakApiVehicle.Access(a(),c.selected):null;}catch(Exception e){running.set(false);feedback("Подключение изменилось",true);return;}
        final VehicleReadScope.Read read=mutation?null:reads.begin("scenario");
        loading();
        new Thread(()->{
            JSONObject response=null,current=null;Exception error=null;boolean attempted=false;
            try(RakApiSession s=route==null?access.connect(read):connectArchived(route,read)){
                session=s;if(!valid(g)||!(route==null?access.current():route.current(a())))return;
                current=s.capabilities();
                if(permission!=null&&!RakApiVehicle.permitted(current,"scenario."+permission))throw new SecurityException();
                if(mutation&&!RakApiVehicle.available(current,"scenario_management_available"))throw new SecurityException();
                if(!valid(g)||!(route==null?access.current():route.current(a()))||SecureStorage.deviceLocked(a())||mutation&&WidgetCommand.busy(a()))return;
                attempted=mutation;response=op.run(s,current);
            }catch(Exception e){error=e;}
            finally{
                if(read!=null)read.end();session=null;running.set(false);
                final JSONObject result=response,newCaps=current;final Exception failure=error;final boolean uncertain=attempted&&error!=null;
                c.ui.post(()->{
                    if(!valid(g)||dialog==null)return;
                    if(newCaps!=null)caps=newCaps;
                    if(failure!=null||result==null){clear();nextNotice="";feedback(uncertain?"Результат изменения неизвестен. Обновите список HA; не повторяйте операцию автоматически.":"Операция недоступна · проверьте разрешения и состояние HA.",true);button("Обновить список",true,this::load);return;}
                    done.result(result);
                });
            }
        },"rak-scenario").start();
    }
    RakApiSession connectArchived(ProfileWidgetRead.Route route,VehicleReadScope.Read read)throws Exception{RakApiIdentity.Profile p=RakApiIdentity.Profile.parse(new JSONObject(route.credentials(a())));if(!route.current(a())||!route.device.equals(RakApiVehicle.device(p)))throw new SecurityException();return RakApiSession.connect(a(),p,read);}
    void load(){
        request(false,null,(s,current)->{
            if(RakApiVehicle.available(current,"scenario_management_available")&&RakApiVehicle.permitted(current,"scenario.read"))return s.scenarios();
            return new JSONObject().put("scenarios",new JSONArray());
        },this::list);
    }
    void list(JSONObject data){
        clear();catalog=null;feedback(nextNotice,false);nextNotice="";note("Автоматизации хранятся и выполняются в HA. Телефон не является планировщиком.");
        note(RakApiVehicle.available(caps,"scenarios_available")?"Автономное исполнение разрешено HA; условия и доступность команды проверяются на сервере.":"Автономное исполнение не разрешено или недоступно в HA.");
        button("Обновить",false,this::load);
        if(management()&&permitted("create")){
            if(RakScenarioSchema.mode(caps)==RakScenarioSchema.UNSUPPORTED)note("Версия конструктора HA не поддерживается этим приложением.");
            else if(data.optJSONArray("scenarios")!=null)button("Создать сценарий",true,this::createForm);
        }
        if(permitted("read"))button("Результаты сценариев",false,()->results(""));
        if(!management()){note("Управление сценариями не делегировано в HA или недоступно.");return;}
        if(!permitted("read")){note("Нет права просмотра списка.");return;}
        JSONArray rows=data.optJSONArray("scenarios");names.clear();
        if(rows==null){note("Некорректный ответ HA.");return;}
        if(rows.length()==0)note("Сценариев пока нет.");
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;String id=row.optString("scenario_id");
            try{RakApiWire.uuid(id);}catch(Exception e){continue;}
            String name=row.optString("name","Сценарий");names.put(id,name);
            button(name+" · "+enabled(row)+" · "+execution(row),false,()->detail(id));
        }
    }
    static String enabled(JSONObject row){Object state=row.opt("enabled");return Boolean.TRUE.equals(state)?"Включён":Boolean.FALSE.equals(state)?"Выключен":"Статус неизвестен";}
    static String execution(JSONObject row){return Boolean.TRUE.equals(row.opt("execution_available"))?"Исполнение доступно":"Исполнение недоступно";}
    void detail(String id){
      java.util.concurrent.atomic.AtomicReference<RakScenarioSchema> schema=new java.util.concurrent.atomic.AtomicReference<>();
      request(false,"read",(s,current)->{
          int mode=RakScenarioSchema.mode(current);
          if(mode==RakScenarioSchema.DYNAMIC){schema.set(fresh(s,current));return s.scenarioDynamic(id);}
          return listEntry(s,id);
      },row->{
        catalog=schema.get();int mode=RakScenarioSchema.mode(caps);RakScenarioSchema shown=catalog;
        clear();button("‹ Список сценариев",false,this::load);
        text(names.containsKey(id)?names.get(id):"Сценарий");note(enabled(row)+" · "+execution(row));
        JSONObject spec=row.optJSONObject("spec");boolean supported=Boolean.TRUE.equals(row.opt("supported"))&&spec!=null;
        boolean editable=false;
        if(mode==RakScenarioSchema.DYNAMIC&&supported&&shown!=null){
            try{
                text("Действие: "+shown.describeAction(spec));text("Когда: "+shown.describeTrigger(spec.optJSONObject("trigger")));
                text("При каких условиях: "+shown.describeCondition(spec.optJSONObject("conditions")));
                editable=shown.supportsSpec(spec,true);
                if(!shown.supportsSpec(spec,true,permitted("create")))note("Часть конфигурации недоступна или не поддерживается; копирование и включение ограничены.");
            }catch(RuntimeException invalid){note("Содержимое сценария не поддерживается.");}
        }else note("Сценарий или версия схемы не поддерживаются этим приложением.");
        final boolean allowed=editable;
        // Catalog availability refers to creation. Read/control-only clients can still request enable; HA authorizes it.
        final boolean canEnable=mode==RakScenarioSchema.DYNAMIC&&supported&&shown!=null&&shown.supportsSpec(spec,true,permitted("create"));
        note("Редактирование существующего сценария — только в Home Assistant.");
        if(management()&&permitted("create")&&allowed)button("Копировать выключенным",false,()->copy(id,shown,spec));
        if(management()&&permitted("control")){
            if(!Boolean.FALSE.equals(row.opt("enabled")))button("Выключить",false,()->confirm("Выключить сценарий?","Будущие автоматические запуски этого сценария будут отключены.",()->mutate("control",(s,current)->s.disableScenario(id,true))));
            if(canEnable&&Boolean.FALSE.equals(row.opt("enabled"))){
                if(mode==RakScenarioSchema.DYNAMIC){
                    String warning=shown.warning(spec.optString("action"));
                    if(!warning.trim().isEmpty())button("Включить",true,()->confirm("Включить автоматизацию HA?",warning+"\n\nАвтоматизация будет выполняться в HA без телефона.",()->mutate("control",(s,current)->{
                        RakScenarioSchema fresh=fresh(s,current);JSONObject latest=s.scenarioDynamic(id);
                        requireUnchanged(latest,spec,fresh,RakApiVehicle.permitted(current,"scenario.create"));
                        if(!warning.equals(fresh.warning(spec.optString("action"))))throw new SecurityException();
                        return s.enableDynamic(id,true);
                    })));
                }
            }
        }
        if(management()&&permitted("delete"))button("Удалить",false,()->confirm("Удалить сценарий?","Будет удалена нативная автоматизация HA. Изменение необратимо.",()->mutate("delete",(s,current)->s.deleteScenario(id,true))));
    });}
    void confirm(String title,String message,Runnable task){
        int g=generation;new UiDialog(a()).setTitle(title).setMessage(message).setNegativeButton("Отмена",null).setPositiveButton("Подтвердить",(d,k)->{if(valid(g)&&dialog!=null)task.run();}).show();
    }
    void mutate(String permission,Operation op){request(true,permission,op,result->{nextNotice="HA подтвердил изменение сценария";load();});}
    static void requireUnchanged(JSONObject row,JSONObject old,RakScenarioSchema schema,boolean actionAvailable)throws Exception{
        JSONObject latest=row.optJSONObject("spec");
        if(!Boolean.TRUE.equals(row.opt("supported"))||latest==null||!sameJson(latest,old))throw new SecurityException();
        schema.validate(latest,true,actionAvailable);
    }
    static boolean sameJson(Object a,Object b){
        if(a instanceof JSONObject&&b instanceof JSONObject){JSONObject x=(JSONObject)a,y=(JSONObject)b;if(x.length()!=y.length())return false;
            for(java.util.Iterator<String> it=x.keys();it.hasNext();){String k=it.next();if(!y.has(k)||!sameJson(x.opt(k),y.opt(k)))return false;}return true;}
        if(a instanceof JSONArray&&b instanceof JSONArray){JSONArray x=(JSONArray)a,y=(JSONArray)b;if(x.length()!=y.length())return false;for(int i=0;i<x.length();i++)if(!sameJson(x.opt(i),y.opt(i)))return false;return true;}
        return a==null?b==null:RakScenarioSchema.equal(a,b);
    }
    void copy(String id,RakScenarioSchema shown,JSONObject spec){
        EditText name=new EditText(a());name.setSingleLine(true);name.setSaveEnabled(false);name.setText((names.containsKey(id)?names.get(id):"Сценарий")+" · копия");a().styleField(name);
        int g=generation;new UiDialog(a()).setTitle("Название новой копии").setView(name).setMessage("Копия будет выключена.").setNegativeButton("Отмена",null).setPositiveButton("Создать",(d,k)->{
            if(!valid(g)||dialog==null)return;try{
                String n=name.getText().toString().trim();
                shown.validateValue(shown.name,n,new JSONObject(),true);
                mutate("create",(s,current)->{
                    if(!RakApiVehicle.permitted(current,"scenario.read"))throw new SecurityException();
                    RakScenarioSchema fresh=fresh(s,current);requireUnchanged(s.scenarioDynamic(id),spec,fresh,true);
                    JSONObject result=s.copyDynamic(id,n,fresh,true);
                    if(!Boolean.FALSE.equals(result.opt("enabled")))throw new IllegalStateException();return result;
                });
            }catch(Exception e){feedback("Проверьте название",true);}
        }).show();
    }
    void createForm(){
        java.util.concurrent.atomic.AtomicReference<RakScenarioSchema> schema=new java.util.concurrent.atomic.AtomicReference<>();
        request(false,"create",(s,current)->{
            if(!RakApiVehicle.available(current,"scenario_management_available"))throw new SecurityException();
            RakScenarioSchema fetched=fresh(s,current);schema.set(fetched);
            if(RakApiVehicle.permitted(current,"scenario.read")&&s.scenarios().getJSONArray("scenarios").length()>=fetched.maxScenarios) return new JSONObject().put("limit",true);
            return new JSONObject();
        },unused->{
            catalog=schema.get();
            if(unused.optBoolean("limit")){clear();feedback("Достигнут лимит сценариев HA.",true);button("‹ Список сценариев",false,this::load);return;}
            dynamicForm(catalog);
        });
    }
    void dynamicForm(RakScenarioSchema schema){
        clear();feedback("",false);button("‹ Список сценариев",false,this::load);
        try{
            RakDynamicScenarioEditor editor=new RakDynamicScenarioEditor(c,body,schema);
            button("Сохранить сценарий",true,()->{
                try{
                    JSONObject spec=editor.spec();confirm("Создать сценарий?","Он будет создан в HA выключенным.",()->mutate("create",(s,current)->{
                        RakScenarioSchema fresh=fresh(s,current);JSONObject result=s.createDynamic(spec,fresh,true);
                        if(!Boolean.FALSE.equals(result.opt("enabled")))throw new IllegalStateException();return result;
                    }));
                }catch(Exception invalid){feedback("Заполните обязательные поля, выберите доступные варианты и проверьте ограничения.",true);}
            });
        }catch(RuntimeException invalid){feedback("Каталог HA не поддерживается.",true);}
    }
    void results(String before){
      java.util.concurrent.atomic.AtomicReference<RakScenarioSchema> schema=new java.util.concurrent.atomic.AtomicReference<>();
      request(false,"read",(s,current)->{
          if(RakScenarioSchema.mode(current)==RakScenarioSchema.DYNAMIC&&catalogAllowed(current))try{schema.set(fresh(s,current));}catch(IllegalArgumentException unsupported){}
          return s.scenarioResults(before);
      },data->{
        catalog=schema.get();
        clear();button("‹ Список сценариев",false,this::load);note("Результаты попыток автоматизации HA. Отправка не доказывает физического выполнения.");
        JSONArray rows=data.optJSONArray("rows");if(rows==null){note("Некорректный ответ HA.");return;}
        if(rows.length()==0)note("Нет результатов.");
        for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row==null)continue;String id=row.optString("scenario_id"),name=names.get(id),at=row.optString("at");try{at=java.time.OffsetDateTime.parse(at).atZoneSameInstant(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"));}catch(Exception ignored){}
            text((name==null?"Сценарий":name)+" · "+(catalog!=null?catalog.actionLabel(row.optString("action")):"Неизвестное действие"));note(at+" · "+RakApiVehicle.result(row));
        }
        Object next=data.opt("next_before");
        if(next instanceof String&&!next.equals(before))try{String cursor=RakApiWire.uuid((String)next);button("Следующая страница",false,()->results(cursor));}catch(Exception ignored){}
        if(!before.isEmpty())button("Последние результаты",false,()->results(""));
    });}
}
