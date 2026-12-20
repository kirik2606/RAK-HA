package ru.rak.ha;

/** Display-only evidence window for one paired HA vehicle. No transport or command authority. */
final class HaVehicleLink {
    static final long OPEN_GRACE_MS=HaVehicleRefresh.WAIT_MS;
    static final long MANUAL_GRACE_MS=HaVehicleRefresh.WAIT_MS;
    enum Phase { HIDDEN, CHECKING, LIVE, OFFLINE, UNCONFIRMED }

    static final class Snapshot {
        final boolean nativeSource;
        final long coreAt, offlineAt;
        Snapshot(boolean nativeSource,long coreAt,long offlineAt){
            this.nativeSource=nativeSource;
            this.coreAt=nativeSource?Math.max(0,coreAt):0;
            this.offlineAt=nativeSource?Math.max(0,offlineAt):0;
        }
    }

    static final class View {
        final Phase phase;
        final long at;
        View(Phase phase,long at){this.phase=phase;this.at=at;}
        private static final View HIDDEN=new View(Phase.HIDDEN,0);
        private static final View CHECKING=new View(Phase.CHECKING,0);
        private static final View OFFLINE=new View(Phase.OFFLINE,0);
        private static final View UNCONFIRMED=new View(Phase.UNCONFIRMED,0);
        String label(){
            switch(phase){
                case CHECKING:return "Получаем данные авто…";
                case OFFLINE:return "Нет связи с авто";
                case UNCONFIRMED:return "Связь с авто не подтверждена";
                default:return "";
            }
        }
    }

    /**
     * Main-screen Start presentation only. Source times are never rewritten,
     * and no retained fields reach telemetry, widget, or command transport.
     */
    static final class StartHint {
        private long at,seen;
        void clear(){at=seen=0;}
        void accept(long now,boolean eligible,boolean missing,long proofAt){
            if(!eligible){at=0;return;}
            if(missing)return;
            if(fresh(proofAt,now)&&proofAt>=seen&&(at>0||proofAt>seen)){at=proofAt;seen=proofAt;}
            else at=0;
        }
        boolean available(long now,boolean eligible){return originalObservation(now,eligible)>0;}
        long originalObservation(long now,boolean eligible){return eligible&&fresh(at,now)?at:0;}
        private static boolean fresh(long proof,long now){return proof>0&&proof<=now&&now-proof<AutostartState.SAMPLE_MS;}
    }

    private String scope="",manualScope="";
    // The latest presentation proof does not stand in for per-sensor data.
    // The high-water mark persists separately so old late packets cannot
    // restore an expired or explicitly disconnected status.
    private long opened=-1,manualStarted=-1,shownCoreAt,seenCore,barrier;
    private boolean nativeSeen,scopedSnapshot;

    boolean matches(String key){return scopedSnapshot&&key!=null&&!key.isEmpty()&&scope.equals(key);}
    void clear(){scope="";opened=-1;shownCoreAt=seenCore=barrier=0;nativeSeen=scopedSnapshot=false;finishManual();}
    /** Hide the badge until the new transport is authenticated to this same vehicle scope. */
    void detach(){scopedSnapshot=false;}
    void accept(String key,Snapshot sample,long elapsed){
        if(key==null||key.isEmpty()||sample==null)return;
        if(!scope.equals(key)){
            scope=key;opened=elapsed;shownCoreAt=seenCore=barrier=0;nativeSeen=false;
            if(!manualScope.equals(key))finishManual();
        }
        scopedSnapshot=true;
        nativeSeen|=sample.nativeSource;
        seenCore=Math.max(seenCore,sample.coreAt);
        barrier=Math.max(barrier,sample.offlineAt);
        if(shownCoreAt<=barrier)shownCoreAt=0;
        // An empty/older same-scope read does not delete a still-current proof
        // or move its timestamp backwards. A new stronger proof replaces it.
        if(sample.coreAt>barrier&&sample.coreAt==seenCore)shownCoreAt=Math.max(shownCoreAt,sample.coreAt);
    }
    void beginManual(String key,long elapsed){
        if(key==null||key.isEmpty())return;
        if(manualScope.equals(key)&&within(manualStarted,elapsed,MANUAL_GRACE_MS))return;
        manualScope=key;manualStarted=elapsed;
    }
    void finishManual(){manualScope="";manualStarted=-1;}

    private static boolean within(long start,long now,long duration){return start>=0&&now>=start&&now-start<duration;}
    static boolean currentStamp(long at,long now){return at>0&&at<=now&&now-at<=AutostartState.SAMPLE_MS;}

    View view(String key,boolean haConnected,boolean permitted,long wall,long elapsed){
        if(!haConnected||!permitted||!matches(key))return View.HIDDEN;
        if(shownCoreAt>barrier&&currentStamp(shownCoreAt,wall))return new View(Phase.LIVE,shownCoreAt);
        if(within(opened,elapsed,OPEN_GRACE_MS)||(manualScope.equals(key)&&within(manualStarted,elapsed,MANUAL_GRACE_MS)))
            return View.CHECKING;
        if(!nativeSeen)return View.UNCONFIRMED;
        // A lingering or late arrival from before a completed loss of evidence
        // cannot clear the alert even if its own TTL has not elapsed.
        barrier=Math.max(barrier,seenCore);shownCoreAt=0;
        return View.OFFLINE;
    }
}
