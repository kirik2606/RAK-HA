package ru.rak.ha;

import android.os.SystemClock;
import org.json.JSONObject;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** One foreground live feed. Each renewed channel is authenticated and starts with a new snapshot. */
final class RakDashboard implements AutoCloseable {
    final CloudScreen c;
    final RakApiVehicle.Access access;
    private volatile boolean cancelled;
    private volatile boolean running;
    private volatile RakApiSession session;
    private final AtomicBoolean refresh=new AtomicBoolean();
    private volatile long fastUntil;
    void fastReadFor(long ms){fastUntil=SystemClock.elapsedRealtime()+Math.min(20000,Math.max(0,ms));refresh();}
    void stopFastRead(){fastUntil=0;}
    private boolean fast(){return SystemClock.elapsedRealtime()<fastUntil;}
    RakDashboard(CloudScreen c) { this.c=c; access=new RakApiVehicle.Access(c.a,c.selected); }
    void start() {
        running = true;
        new Thread(() -> { try { run(); } finally { running = false; } }, "rak-live").start();
    }
    void refresh() { refresh.set(true); }
    boolean current() { return !cancelled && access.current(); }
    boolean running() { return running && !cancelled; }
    private void check() throws IOException { if(!current())throw new IOException("RAK feed cancelled"); }
    private void post(JSONObject caps,JSONObject state,JSONObject location,JSONObject catalog,boolean external,boolean full)throws Exception{
        JSONObject cp=new JSONObject(caps.toString()), st=new JSONObject(state.toString()), lo=new JSONObject(location.toString());
        java.util.ArrayList<RakSensorCatalog.Sensor> extras=RakSensorCatalog.parse(catalog);
        long received=System.currentTimeMillis();
        c.ui.post(()->{if(current()&&c.rakLive==this&&c.active)c.rakSnapshot(cp,st,lo,extras,external,received,full);});
    }
    // Only the read-only dashboard can reconnect after a temporary HTTP failure.
    // Authorization, incompatible API, TLS and rate-limit failures remain blocked.
    static boolean blocksAutomaticReconnect(Exception e){
        if(e instanceof java.security.GeneralSecurityException||SecureStorage.needsAuth(e))return true;
        if(e instanceof RakApiTransport.Refused)return ((RakApiTransport.Refused)e).forbidden;
        if(e instanceof RakApiTransport.ConnectFailure){
            RakApiTransport.Failure kind=((RakApiTransport.ConnectFailure)e).kind;
            if(kind==RakApiTransport.Failure.NETWORK||kind==RakApiTransport.Failure.CLOSED)return false;
            RakConnectionLog.Diagnostic diagnostic=RakConnectionLog.diagnostic(e);
            return kind!=RakApiTransport.Failure.ENDPOINT||diagnostic==null||diagnostic.http!=503;
        }
        return false;
    }
    private void run(){
        try{
            while(current()){
                refresh.set(false);
                try(RakApiSession s=access.connect()){
                    session=s;check();
                    long until=SystemClock.elapsedRealtime()+780000;
                    JSONObject caps=s.capabilities();
                    int requests=1;String lastDiagnostic="";JSONObject cachedLocation=new JSONObject();
                    while(current()&&requests<51&&SystemClock.elapsedRealtime()<until){
                        check();
                        boolean stateAllowed=RakApiVehicle.available(caps,"vehicle_data_available");
                        boolean locationAllowed=RakApiVehicle.available(caps,"location_available");
                        JSONObject stateReply=stateAllowed?(RakSensorCatalog.enabled(caps)?s.stateExtended():s.state()):new JSONObject();
                        JSONObject state=stateAllowed?RakApiVehicle.fields(stateReply):new JSONObject();
                        if(stateAllowed)post(caps,state,locationAllowed?cachedLocation:new JSONObject(),stateReply,s.external(),false);
                        // In the bounded command window prioritize vehicle state, not GPS.
                        // Continue checking authorization each cycle, and keep the normal request cap.
                        boolean fastRead=fast()&&stateAllowed;
                        requests+=(stateAllowed?1:0);
                        if(!fastRead){
                            JSONObject location=locationAllowed?RakApiVehicle.fields(s.location()):new JSONObject();cachedLocation=location;
                            requests+=(locationAllowed?1:0);
                            JSONObject diagnostic=RakTelemetrySummary.of(caps,state,location,stateReply);
                            String signature=diagnostic.toString();if(!signature.equals(lastDiagnostic)){s.telemetryDiagnostic(diagnostic);lastDiagnostic=signature;}
                            post(caps,state,location,stateReply,s.external(),true);
                        }
                        if(!locationAllowed)cachedLocation=new JSONObject();
                        for(int n=0;n<(fast()?6:20)&&current()&&!refresh.get();n++)Thread.sleep(250);
                        check();refresh.getAndSet(false);
                        caps=s.capabilities();requests++;
                    }
                    if(current())s.finish();
                }finally{session=null;}
            }
        }catch(Exception e){
            if(!current())return;
            boolean denied=e instanceof RakApiTransport.Refused&&((RakApiTransport.Refused)e).forbidden;
            boolean security=blocksAutomaticReconnect(e);
            String message=SecureStorage.needsAuth(e)||e instanceof SecureStorage.MigrationRequired?SecureStorage.error(e):
                    denied?"Доступ RAK HA отклонён · проверьте разрешение в HA":
                    RakConnectionLog.explanation(e,security?"Не удалось подтвердить защищённое соединение RAK HA":"Нет связи с RAK HA");
            c.ui.post(()->{if(current()&&c.rakLive==this)c.rakFailure(message,denied||security||SecureStorage.needsAuth(e),denied);});
        }
    }
    @Override public void close(){cancelled=true;RakApiSession s=session;if(s!=null)s.close();}
}
