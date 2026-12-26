package ru.rak.ha;

import android.os.SystemClock;
import org.json.JSONObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentLinkedQueue;

/** One foreground live feed. Each renewed channel is authenticated and starts with a new snapshot. */
final class RakDashboard implements AutoCloseable {
    final CloudScreen c;
    final RakApiVehicle.Access access;
    private volatile boolean cancelled;
    private volatile boolean running;
    private volatile RakApiSession session;
    private final AtomicBoolean refresh=new AtomicBoolean();
    private final VehicleReadScope reads=new VehicleReadScope();private final VehicleReadScope.Read read=reads.begin("foreground");
    private volatile Thread worker;
    private final ConcurrentLinkedQueue<Long> providerManual=new ConcurrentLinkedQueue<>();
    private final long foreground;
    private final String refreshScope,wakeScope;
    private HaVehicleRefresh.Wait providerWait,lateProviderWait;
    private long lateProviderUntil;
    private final HaVehicleRefresh.DeferredTecel deferredTecel=new HaVehicleRefresh.DeferredTecel();
    private HaVehicleRefresh.Status providerStatus;
    private volatile long fastUntil;
    void fastReadFor(long ms){fastUntil=SystemClock.elapsedRealtime()+Math.min(20000,Math.max(0,ms));refresh();}
    void stopFastRead(){fastUntil=0;}
    private boolean fast(){return SystemClock.elapsedRealtime()<fastUntil;}
    RakDashboard(CloudScreen c) {
        this.c=c;access=new RakApiVehicle.Access(c.a,c.selected);
        foreground=MainActivity.haRefreshForeground.ticket();
        refreshScope=VehicleProfiles.active(access.prefs)+"\n"+access.selected;
        wakeScope=access.vehicleProfile+"\n"+access.selected;
        long ticket=c.haManualTicket();if(ticket>0)providerManual.offer(ticket);
    }
    void start() {
        running = true;
        worker=new Thread(() -> { try { run(); } finally { running = false;read.end(); } }, "rak-live");worker.start();
    }
    void refresh() { refresh.set(true); }
    void requestProviderRefresh(long ticket){if(ticket>0)providerManual.offer(ticket);refresh();}
    void cancelProviderRefresh(){providerManual.clear();}
    boolean current() { return !cancelled && access.current(); }
    boolean running() { return running && !cancelled; }
    private void check() throws IOException { if(!current())throw new IOException("RAK feed cancelled"); }
    private void post(JSONObject caps,JSONObject state,JSONObject location,JSONObject catalog,boolean external,boolean full)throws Exception{
        JSONObject cp=new JSONObject(caps.toString()), st=new JSONObject(state.toString()), lo=new JSONObject(location.toString());
        java.util.ArrayList<RakSensorCatalog.Sensor> extras=RakSensorCatalog.parse(catalog);
        long received=System.currentTimeMillis();
        c.ui.post(()->{if(current()&&c.rakLive==this&&c.active)c.rakSnapshot(cp,st,lo,extras,external,received,full);});
    }
    private void admitProvider(long ticket,HaVehicleRefresh.Status status){
        if(ticket>0)c.ui.post(()->{if(current()&&c.rakLive==this&&c.active)c.rakProviderRefreshAdmitted(ticket,status);});
    }
    private void finishProvider(long ticket,HaVehicleRefresh.Outcome outcome){
        if(ticket>0)c.ui.post(()->{if(current()&&c.rakLive==this&&c.active)c.rakProviderRefreshFinished(ticket,outcome);});
    }
    static Map<String,HaVehicleRefresh.Sample> observations(JSONObject state,long now,boolean currentOnly){
        Map<String,HaVehicleRefresh.Sample> readings=new HashMap<>();
        for(String key:RakApiVehicle.STATE){
            if("connection".equals(key)||"serial_no".equals(key)||"last_update".equals(key))continue;
            JSONObject field=state.optJSONObject(key);
            if(field==null||Boolean.TRUE.equals(field.opt("last_known"))||"unknown".equals(RakApiVehicle.value(key,field))||!RakApiVehicle.directEvidence(field))continue;
            long received=VehicleSafety.observedMillis(RakApiVehicle.observed(field));
            if(received<=0||received>now)continue;
            boolean marker="last_device_exchange_time".equals(key);
            long packet=VehicleSafety.observedMillis(marker?RakApiVehicle.value(key,field):RakApiVehicle.sourcePacket(field));
            long measured=marker?0:VehicleSafety.observedMillis(RakApiVehicle.measured(field));
            // The HA receipt bounds credible source clocks but is never evidence by itself.
            readings.put(key,new HaVehicleRefresh.Sample(packet>0&&packet<=received?packet:0,
                    measured>0&&measured<=received?measured:0));
        }
        return readings;
    }
    /** Called only after a primary snapshot was offered to the UI; no extra polling cadence. */
    private boolean refreshProviderAfterSnapshot(RakApiSession s,JSONObject caps,JSONObject state,boolean stateAllowed)throws Exception{
        Long requested=providerManual.poll();long manual=requested==null?0:requested;
        boolean canRead=stateAllowed&&RakApiVehicle.permitted(caps,"vehicle.read");
        boolean supported=canRead&&RakApiVehicle.available(caps,"vehicle_refresh_available");
        boolean bound=current()&&MainActivity.haRefreshForeground.current(foreground);
        if(!bound)return false;
        boolean nativeTecel=supported&&RakApiVehicle.available(caps,"tecel_session_independent");
        boolean resetsIdle=nativeTecel&&RakApiVehicle.available(caps,"vehicle_refresh_resets_idle");
        long wall=System.currentTimeMillis(),mono=SystemClock.elapsedRealtime();
        if(lateProviderWait!=null){
            if(!supported||mono>=lateProviderUntil||manual>0)lateProviderWait=null;
            else if(lateProviderWait.observe(observations(state,wall,true))){
                finishProvider(lateProviderWait.manual,HaVehicleRefresh.Outcome.OBSERVED);
                lateProviderWait=null;
            }
        }
        if(providerWait!=null&&manual>0&&resetsIdle){
            // A new user gesture renews the lease, not merely the old observation.
            providerWait=null;providerStatus=null;
        }
        if(providerWait!=null){
            if(manual>0){providerWait.joinManual(manual);if(supported)admitProvider(manual,providerStatus);}
            boolean expired=providerWait.expired(mono);
            boolean observed=!expired&&supported&&providerWait.observe(observations(state,wall,true));
            if(observed||expired||!supported||providerWait.pollLimitReached()){
                HaVehicleRefresh.Outcome outcome=!canRead?HaVehicleRefresh.Outcome.NO_READ:
                        !supported?HaVehicleRefresh.Outcome.UNAVAILABLE:
                        observed?HaVehicleRefresh.Outcome.OBSERVED:providerStatus.missing();
                finishProvider(providerWait.manual,outcome);
                if(providerWait.manual>0&&outcome.inline()){
                    lateProviderWait=providerWait;
                    lateProviderUntil=mono+HaVehicleRefresh.ManualFeedback.SHOW_MS;
                }
                providerWait=null;providerStatus=null;
            }
            return false;
        }
        boolean cold=MainActivity.haRefreshForeground.claimCold(foreground,resetsIdle?wakeScope:refreshScope,supported,bound);
        boolean fresh=nativeTecel&&HaVehicleLinkSnapshot.read(caps,state,wall).coreAt>0;
        boolean deferredRetry=!resetsIdle&&deferredTecel.retry(mono,nativeTecel,fresh,manual>0);
        if(manual==0&&!cold&&!deferredRetry)return false;
        if(!supported){finishProvider(manual,canRead?HaVehicleRefresh.Outcome.LEGACY:HaVehicleRefresh.Outcome.NO_READ);return false;}
        check();if(!MainActivity.haRefreshForeground.current(foreground))return false;
        providerStatus=s.refreshVehicle();
        if(cold&&manual==0&&nativeTecel&&!resetsIdle&&!fresh&&providerStatus==HaVehicleRefresh.Status.DEFERRED)
            deferredTecel.deferred(SystemClock.elapsedRealtime());
        if(providerStatus.observes()){
            providerWait=new HaVehicleRefresh.Wait(observations(state,wall,false),wall,mono,manual);
            admitProvider(manual,providerStatus);
        }else{
            finishProvider(manual,providerStatus.missing());
            providerStatus=null;
        }
        return true;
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
            return kind!=RakApiTransport.Failure.ENDPOINT||diagnostic==null||!ReadRecovery.temporaryHttp(diagnostic.http);
        }
        return false;
    }
    static ReadRecovery.OptionalOutcome optionalFailure(boolean primaryAccepted,Exception e){
        RakConnectionLog.Diagnostic d=RakConnectionLog.diagnostic(e);
        int http=d==null?0:d.http;
        boolean unavailable=e instanceof RakApiTransport.Refused&&!((RakApiTransport.Refused)e).forbidden;
        return ReadRecovery.optional(primaryAccepted,http,unavailable,blocksAutomaticReconnect(e)||!(e instanceof IOException));
    }
    private void run(){
        try{
            long optionalRetryAfter=0;
            boolean quickLocationRenewUsed=false;
            while(current()){
                refresh.set(false);
                boolean renewAfterOptional=false,renewImmediately=false;
                try(RakApiSession s=access.connect(read)){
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
                        if(stateAllowed)post(caps,state,locationAllowed?cachedLocation:new JSONObject(),stateReply,s.external(),!locationAllowed);
                        if(refreshProviderAfterSnapshot(s,caps,state,stateAllowed))requests++;
                        // In the bounded command window prioritize vehicle state, not GPS.
                        // Continue checking authorization each cycle, and keep the normal request cap.
                        boolean fastRead=fast()&&stateAllowed;
                        requests+=(stateAllowed?1:0);
                        if(!fastRead){
                            JSONObject location=new JSONObject();
                            if(locationAllowed&&SystemClock.elapsedRealtime()>=optionalRetryAfter){
                                requests++;
                                try{location=RakApiVehicle.fields(s.location());quickLocationRenewUsed=false;}
                                catch(Exception problem){
                                    ReadRecovery.OptionalOutcome recover=optionalFailure(stateAllowed,problem);
                                    if(recover==ReadRecovery.OptionalOutcome.FAIL)throw problem;
                                    cachedLocation=new JSONObject();
                                    optionalRetryAfter=SystemClock.elapsedRealtime()+30000;
                                    if(recover==ReadRecovery.OptionalOutcome.RENEW){
                                        post(caps,state,cachedLocation,stateReply,s.external(),true);
                                        renewAfterOptional=true;
                                        // A valid primary read preceded this optional failure. Reauthenticate
                                        // once without the idle delay; keep the GPS cooldown and all scopes.
                                        renewImmediately=!quickLocationRenewUsed;quickLocationRenewUsed=true;
                                        c.ui.post(()->{if(current()&&c.rakLive==this)c.rakOptionalInterrupted();});
                                        break;
                                    }
                                }
                            }
                            cachedLocation=location;
                            // This diagnostic is local bookkeeping, not a second read of vehicle state.
                            try{
                                JSONObject diagnostic=RakTelemetrySummary.of(caps,state,location,stateReply);
                                String signature=diagnostic.toString();if(!signature.equals(lastDiagnostic)){s.telemetryDiagnostic(diagnostic);lastDiagnostic=signature;}
                            }catch(org.json.JSONException|IllegalArgumentException ignored){lastDiagnostic="";}
                            // With no location permission the primary snapshot was already complete.
                            if(!stateAllowed||locationAllowed)post(caps,state,location,stateReply,s.external(),true);
                        }
                        if(!locationAllowed)cachedLocation=new JSONObject();
                        for(int n=0;n<(fast()?6:20)&&current()&&!refresh.get()&&providerManual.isEmpty();n++)Thread.sleep(250);
                        check();refresh.getAndSet(false);
                        caps=s.capabilities();requests++;
                    }
                    if(current()&&!renewAfterOptional)s.finish();
                }finally{session=null;}
                if(renewAfterOptional&&!renewImmediately)for(int n=0;n<20&&current()&&!refresh.get()&&providerManual.isEmpty();n++)Thread.sleep(250);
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
    @Override public void close(){cancelled=true;reads.cancel("foreground");Thread t=worker;if(t!=null)t.interrupt();RakApiSession s=session;if(s!=null)s.close();}
}
