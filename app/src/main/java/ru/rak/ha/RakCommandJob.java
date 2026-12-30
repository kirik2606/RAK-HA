package ru.rak.ha;

import android.os.SystemClock;
import org.json.JSONObject;

/** Explicit foreground action. Cancellation closes the only channel; uncertain execute is never retried. */
final class RakCommandJob implements AutoCloseable {
    final CloudScreen c;
    final RakApiVehicle.Access access;
    final String key,action;
    final int expected;
    final boolean manualSession;
    final NativeCachedAutostart nativeIntent;
    volatile long expires=SystemClock.elapsedRealtime()+30000;
    volatile CloudScreen.PendingAction attempt;
    private final VehicleReadScope scope=new VehicleReadScope();
    private final VehicleReadScope.Read channel;
    volatile boolean cancelled;
    private volatile RakApiSession session;
    // The pre-execute observation belongs to this authenticated channel, not to the display cache.
    String baseline="";
    boolean mayHaveExecuted;
    long attemptedWall;
    String status="not_sent";
    RakCommandJob(CloudScreen c,String key,int expected){
        this(c,key,expected,false);
    }
    RakCommandJob(CloudScreen c,String key,int expected,boolean manualSession){
        this(c,key,expected,manualSession,null);
    }
    RakCommandJob(CloudScreen c,String key,int expected,boolean manualSession,NativeCachedAutostart nativeIntent){
        this.c=c;this.key=key;this.expected=expected;this.manualSession=manualSession;action=RakApiVehicle.action(key);
        if(nativeIntent!=null&&(!manualSession||nativeIntent.action!=expected
            ||!("start".equals(action)&&expected==AutostartState.START||"stop".equals(action)&&expected==AutostartState.STOP)))
            throw new IllegalArgumentException("Invalid cached autostart choice");
        this.nativeIntent=nativeIntent;
        access=new RakApiVehicle.Access(c.a,c.selected);channel=scope.begin(access.vehicleProfile);
    }
    private boolean nativeChoiceCurrent(){
        return nativeIntent==null||nativeIntent.current(c.rakNativeAutostart,System.currentTimeMillis());
    }
    boolean valid(){return !cancelled&&access.current()&&SystemClock.elapsedRealtime()<expires&&!SecureStorage.deviceLocked(c.a);}
    void start(){new Thread(this::run,"rak-command").start();}
    static String autostartPreflightMessage(AutostartState state,int expected,boolean allowTecelManual){
        if(state.action(allowTecelManual)==expected)return null;
        if(expected==AutostartState.START&&state.running==null
            &&state.phase!=AutostartState.Phase.ON&&state.phase!=AutostartState.Phase.STARTING)
            return "Не удалось подтвердить, что двигатель выключен";
        return "Состояние автозапуска изменилось";
    }
    private void readAfterDispatch(){
        c.ui.post(()->{if(c.rakCommand==this&&c.pendingAction==attempt&&valid()&&c.rakLive!=null)c.startBurst();});
    }
    private synchronized boolean dispatchWindow(boolean nativeCached){
        if(!valid()||!nativeChoiceCurrent()||attempt==null||!channel.current())return false;
        if(WidgetPresence.blocks(c.a,WidgetPresence.active(c.a,access.selected),expected))return false;
        long now=SystemClock.elapsedRealtime();
        if(now>=expires)return false;
        attemptedWall=System.currentTimeMillis();
        if(nativeCached)baseline=java.time.Instant.ofEpochMilli(attemptedWall).toString();
        attempt.deadline=expires=now+CloudScreen.ACTION_WAIT_MS;
        mayHaveExecuted=true;status="unknown";return true;
    }
    private void run(){
        String message="Команда отменена до отправки";boolean executing=false;
        try(RakApiSession s=access.connect(channel)){
            session=s;if(!valid())return;
            JSONObject caps=s.capabilities();
            boolean retained=nativeIntent!=null&&nativeIntent.retained;
            boolean manualTecel=nativeIntent!=null&&nativeIntent.manualTecelStart;
            // Bind the user's exact choice to the new authenticated prepare/execute session.
            // A reread of the vehicle or legacy capabilities cannot establish this separate authority.
            if(manualTecel){
                if(!"start".equals(action)||!nativeIntent.proofGeneration.equals(RakApiVehicle.manualTecelStartGeneration(caps))){
                    message="Действие недоступно";return;
                }
            }else if(!(retained?nativeIntent.proofGeneration.equals(RakApiVehicle.retainedStartGeneration(caps,System.currentTimeMillis())):
                    RakApiVehicle.permittedCommand(caps,action))
                ||!RakApiVehicle.available(caps,"vehicle_data_available")){message="Действие недоступно";return;}
            boolean extra=RakApiVehicle.extraAction(key);
            boolean nativeCached=nativeIntent!=null;
            JSONObject fields=null;
            if(nativeCached){
                // The exact provider-backed offer replaces projection-only revalidation.
                // A failed or revoked opt-in must not downgrade to another method.
                if(!nativeChoiceCurrent()||!retained&&!manualTecel&&!RakApiVehicle.nativeCachedAutostart(caps,action)){
                    message="Текущая проверка не разрешила автозапуск";return;
                }
            }else if(extra){if(!RakApiVehicle.additionalCatalog(caps,key,true)){message="Действие недоступно";return;}}
            else{
            fields=RakApiVehicle.fields(s.state());
            ProfileWidgetRead.Route route=WidgetPresence.active(c.a,access.selected);
            WidgetPresence.record(c.a,route,HaVehicleLinkSnapshot.read(caps,fields,System.currentTimeMillis()));
            if(WidgetPresence.blocks(c.a,route,expected)){message="Автомобиль не в сети";return;}
            String guard=RakApiVehicle.value("guard",fields.optJSONObject("guard"));
            String engine=RakApiVehicle.engineField(caps,fields);
            int rpm=VehicleSafety.rpm(RakApiVehicle.commandValue(engine,fields.optJSONObject(engine)));
            AutostartState autostart=RakApiVehicle.autostart(fields,caps,System.currentTimeMillis());
            int actual=expected<2?("on".equals(guard)?1:"off".equals(guard)?0:-1):expected;
            if(expected>=2){
                String failure=!RakApiVehicle.available(caps,"tecel_session_independent")?
                    (RakApiVehicle.autostartAction(fields,caps,System.currentTimeMillis())==expected?null:"Состояние автозапуска изменилось"):
                    autostartPreflightMessage(autostart,expected,
                    manualSession&&RakApiVehicle.available(caps,"tecel_session_independent")&&RakApiVehicle.explicitManualAction(caps,"start"));
                if(failure!=null){message=failure;return;}
            }
            String connection=RakApiVehicle.value("connection",fields.optJSONObject("connection"));
            // Explicit dialog action only; no inferred toggle, no widget or automatic retry.
            boolean eligible=manualSession?(RakApiVehicle.explicitManualAction(caps,action)&&(caps.has("manual_command_actions")||"off".equals(connection))&&(actual<0||actual==expected)):
                    (("on".equals(connection)||expected==AutostartState.START&&RakApiVehicle.nonTecelManualStart(fields,caps,System.currentTimeMillis()))&&actual==expected);
            if(!eligible){
                message="Состояние HA изменилось · выберите действие заново";return;
            }
            }
            if(!nativeCached&&!Boolean.TRUE.equals(s.commandCheck(action).opt("available"))){message="Сервер не разрешает команду";return;}
            if(!valid()||!nativeChoiceCurrent())return;
            RakApiSession.Offer offer=manualTecel?s.prepareConfirmedManualTecelStart(action,true,nativeIntent.proofGeneration):
                retained?s.prepareConfirmedRetainedStart(action,true,nativeIntent.proofGeneration):
                s.prepareConfirmedCommand(action,true,nativeCached);
            if(!valid())return;
            if("autolaunch_extend".equals(key)&&!RakApiVehicle.autostartExtend(RakApiVehicle.fields(s.state()),caps,System.currentTimeMillis())){
                message="Нет подтверждённого времени для продления";return;
            }
            if(!valid()||!nativeChoiceCurrent())return;
            if(!extra&&!nativeCached)baseline=RakApiVehicle.baseline(expected<2?"guard":RakApiVehicle.engineField(caps,fields),fields);
            // The retained observation authorizes no result. Require a later
            // received remote-phase observation to confirm a cached-route action.
            if(!dispatchWindow(nativeCached))return;
            executing=true;readAfterDispatch();
            JSONObject result=s.executeConfirmedCommand(offer,true);
            status=result.optString("status","unknown");
            message=RakApiVehicle.result(result);
            if("unknown".equals(result.optString("status"))&&result.has("attempt_id")&&valid()){
                try{JSONObject checked=s.commandStatus(action,result.getString("attempt_id"));status=checked.optString("status","unknown");message=RakApiVehicle.result(checked);}catch(Exception ignored){}
            }
        }catch(Exception e){message=executing?"Результат неизвестен · не повторяйте команду":"Команда не отправлена · проверьте подключение";}
        finally{
            channel.end();
            session=null;final String result=message;
            c.ui.post(()->c.rakCommandFinished(this,result));
        }
    }
    @Override public void close(){synchronized(this){cancelled=true;}scope.cancel(access.vehicleProfile);RakApiSession s=session;if(s!=null)s.close();}
}
