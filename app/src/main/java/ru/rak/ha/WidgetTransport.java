package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;

/** Read-only widget projection from the paired v1 API. No direct HA API or token. */
final class WidgetTransport implements AutoCloseable {
    private final VehicleReadScope reads=new VehicleReadScope();private final VehicleReadScope.Read read=reads.begin("widget");
    private volatile RakApiSession active;
    private volatile boolean closed;
    final RakApiVehicle.Access access;
    final Context c;
    final String device;
    final Map<String,String> ids=new HashMap<>();
    WidgetTransport(Context context,String requested) throws Exception {
        c=context.getApplicationContext();device=requested;access=new RakApiVehicle.Access(c,device);
        for(String key:VehicleWidgets.KEYS) {
            try { ids.put(key,RakApiVehicle.id(key)); } catch(IllegalArgumentException absent) { /* not in v1 */ }
        }
    }
    boolean current(){return access.current();}
    static final class Snapshot {
        final long received=System.currentTimeMillis();
        final JSONObject fields,capabilities;
        Snapshot(JSONObject fields,JSONObject capabilities){this.fields=fields;this.capabilities=capabilities;}
    }
    private static final WidgetWakePolicy.Automatic automaticWakes=new WidgetWakePolicy.Automatic();
    static boolean wakeCapable(JSONObject caps){return caps!=null&&WidgetWakePolicy.capable(RakApiVehicle.available(caps,"vehicle_data_available"),RakApiVehicle.permitted(caps,"vehicle.read"),RakApiVehicle.available(caps,"vehicle_refresh_available"),RakApiVehicle.available(caps,"tecel_session_independent"),RakApiVehicle.available(caps,"vehicle_refresh_resets_idle"));}
    static boolean wakeProvider(RakApiSession s,JSONObject caps,java.util.function.BooleanSupplier valid,String autoScope)throws Exception{
        if(!wakeCapable(caps)||!valid.getAsBoolean())return false;
        long attempt=android.os.SystemClock.elapsedRealtime();
        if(!autoScope.isEmpty()&&!automaticWakes.claim(autoScope,attempt))return false;
        try{return s.refreshVehicle().observes();}
        catch(java.io.IOException optional){
            // A revoked or broken session is closed by the RPC layer: never continue on it.
            if(!s.openForRead())throw optional;
            if(!autoScope.isEmpty())automaticWakes.release(autoScope,attempt);
            return false; // soft failure of optional wake; same session can still authorize its ordinary state read
        }
    }
    Snapshot get(long timeout)throws Exception {return get(timeout,()->false,"");}
    Snapshot get(long timeout,java.util.function.BooleanSupplier wake,String autoScope)throws Exception {return get(timeout,wake,autoScope,()->{});}
    Snapshot get(long timeout,java.util.function.BooleanSupplier wake,String autoScope,Runnable admitted)throws Exception {
        if(timeout<=0||closed)throw new IllegalArgumentException();
        try(WidgetReadDeadline budget=new WidgetReadDeadline(timeout,android.os.SystemClock::elapsedRealtime,this::close)){
            try(RakApiSession session=access.connectReadOnly(read)){
                active=session;if(closed)throw new java.io.IOException("Read cancelled");
                JSONObject capabilities=session.capabilities();
                if(!RakApiVehicle.available(capabilities,"vehicle_data_available"))throw new java.io.IOException("No read permission");
                if(wakeProvider(session,capabilities,()->!closed&&read.current()&&current()&&wake.getAsBoolean(),autoScope))admitted.run();
                if(closed||!read.current()||!current())throw new java.io.IOException("Read cancelled");
                JSONObject fields=RakApiVehicle.fields(session.state());
                if(closed||!read.current()||!current())throw new java.io.IOException("Read cancelled");
                budget.accept();return new Snapshot(fields,capabilities);
            }catch(Exception e){throw budget.failure(e);}
        }finally{active=null;read.end();}
    }
    @Override public void close(){closed=true;reads.cancel("widget");RakApiSession s=active;if(s!=null)s.close();}
    void publish(Snapshot s){
        String[] values=new String[VehicleWidgets.KEYS.length];
        for(int i=0;i<values.length;i++){String key=VehicleWidgets.KEYS[i];values[i]=ids.containsKey(key)?RakApiVehicle.value(key,s.fields.optJSONObject(key)):"";}
        new Handler(Looper.getMainLooper()).post(()->{
            SharedPreferences cache=c.getSharedPreferences(VehicleWidgets.CACHE,0);
            if(!current()||cache.getLong("received",0)>s.received)return;
            SharedPreferences.Editor ed=cache.edit();
            for(String key:new String[]{"battery_voltage","rpm","speed","temperature"})ed.putString("unit_"+key,RakApiVehicle.unit(s.fields.optJSONObject(key)));
            for(String key:WidgetCommand.KEYS)ed.putString("cmd_"+key,RakApiVehicle.permittedCommand(s.capabilities,RakApiVehicle.action(key))?"v1":"");
            boolean independent=RakApiVehicle.available(s.capabilities,"tecel_session_independent");
            WidgetPresence.record(c,WidgetPresence.active(c,device),HaVehicleLinkSnapshot.read(s.capabilities,s.fields,s.received));
            AutostartState auto=RakApiVehicle.engineReadout(RakApiVehicle.autostart(s.fields,s.capabilities,s.received),s.fields);
            int actual=RakApiVehicle.autostartAction(s.fields,s.capabilities,s.received);
            int displayStart=HaVehicleLink.WidgetCacheAction.preserveOnlyPresenceVeto(actual,RakApiVehicle.widgetAutostartAction(s.fields,s.capabilities,s.received),HaVehicleLinkSnapshot.presence(s.fields,s.capabilities,s.received));
            ed.putInt(WidgetPresence.PRESENTATION_AUTOSTART,displayStart).putBoolean("vehicle_refresh_resets_idle",wakeCapable(s.capabilities)).putBoolean("tecel_session_independent",independent).putInt("autostart_action",actual).putLong("autostart_checked",s.received).apply();
            String remote=auto.active==null?"unknown":auto.active?"on":"off";
            String physical=auto.running==null?"unknown":auto.running?"on":"off";
            VehicleWidgets.publish(c,device,values,!independent&&!"on".equals(values[9]),s.received,ids,null,physical,remote);
        });
    }
}
