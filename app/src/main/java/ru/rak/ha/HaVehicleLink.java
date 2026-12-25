package ru.rak.ha;

/** Display-only evidence window for one paired HA vehicle. No transport or command authority. */
final class HaVehicleLink {
    static final long OPEN_GRACE_MS=HaVehicleRefresh.WAIT_MS;
    static final long MANUAL_GRACE_MS=HaVehicleRefresh.WAIT_MS;
    enum Phase { HIDDEN, CHECKING, LIVE, QUIET, OFFLINE, EMPTY, UNCONFIRMED }

    static final class Snapshot {
        final boolean nativeSource;
        final long coreAt, latestAt, offlineAt, exchangeAt;
        Snapshot(boolean nativeSource,long coreAt,long offlineAt){this(nativeSource,coreAt,coreAt,offlineAt);}
        Snapshot(boolean nativeSource,long coreAt,long latestAt,long offlineAt){this(nativeSource,coreAt,latestAt,offlineAt,0);}
        Snapshot(boolean nativeSource,long coreAt,long latestAt,long offlineAt,long exchangeAt){
            this.exchangeAt=nativeSource?Math.max(0,exchangeAt):0;
            this.nativeSource=nativeSource;
            this.coreAt=nativeSource?Math.max(0,coreAt):0;
            this.latestAt=nativeSource?Math.max(0,latestAt):0;
            this.offlineAt=nativeSource?Math.max(0,offlineAt):0;
        }
    }

    static final class View {
        final Phase phase;
        final long at;
        final boolean exchange;
        View(Phase phase,long at){this(phase,at,false);}
        View(Phase phase,long at,boolean exchange){this.phase=phase;this.at=at;this.exchange=exchange;}
        private static final View HIDDEN=new View(Phase.HIDDEN,0);
        private static final View CHECKING=new View(Phase.CHECKING,0);
        private static final View OFFLINE=new View(Phase.OFFLINE,0);
        private static final View UNCONFIRMED=new View(Phase.UNCONFIRMED,0);
        private static final View EMPTY=new View(Phase.EMPTY,0);
        String label(){
            switch(phase){
                case OFFLINE:return "Поставщик сообщает: авто не в сети";
                case CHECKING:
                case EMPTY:return "Пока нет данных от авто";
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
    // Only the actual offline report establishes a barrier for field presentation.
    private long opened=-1,manualStarted=-1,latestAt,offlineAt,exchangeAt;
    private boolean nativeSeen,scopedSnapshot;

    boolean matches(String key){return scopedSnapshot&&key!=null&&!key.isEmpty()&&scope.equals(key);}
    void clear(){scope="";opened=-1;latestAt=offlineAt=exchangeAt=0;nativeSeen=scopedSnapshot=false;finishManual();}
    /** Hide the badge until the new transport is authenticated to this same vehicle scope. */
    void detach(){scopedSnapshot=false;}
    void accept(String key,Snapshot sample,long elapsed){
        if(key==null||key.isEmpty()||sample==null)return;
        if(!scope.equals(key)){
            scope=key;opened=elapsed;latestAt=offlineAt=exchangeAt=0;nativeSeen=false;
            if(!manualScope.equals(key))finishManual();
        }
        scopedSnapshot=true;
        nativeSeen|=sample.nativeSource;
        latestAt=Math.max(latestAt,sample.latestAt);
        exchangeAt=Math.max(exchangeAt,sample.exchangeAt);
        offlineAt=Math.max(offlineAt,sample.offlineAt);
    }
    boolean fieldCurrent(String key,long at,long wall){
        return matches(key)&&nativeSeen&&at>offlineAt&&currentStamp(at,wall);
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
        long contactAt=Math.max(latestAt,exchangeAt);
        boolean fromExchange=exchangeAt>latestAt;
        if(fieldCurrent(key,contactAt,wall))return new View(Phase.LIVE,contactAt,fromExchange);
        if(offlineAt>=contactAt&&currentStamp(offlineAt,wall))return View.OFFLINE;
        // An in-flight read does not replace valid last-known presentation.
        if(contactAt>0)return new View(Phase.QUIET,contactAt,fromExchange);
        if(within(opened,elapsed,OPEN_GRACE_MS)||(manualScope.equals(key)&&within(manualStarted,elapsed,MANUAL_GRACE_MS)))
            return View.CHECKING;
        return nativeSeen?View.EMPTY:View.UNCONFIRMED;
    }
}
