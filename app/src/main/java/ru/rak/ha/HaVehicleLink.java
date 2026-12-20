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

    private String scope="",manualScope="";
    private long opened=-1,manualStarted=-1,seenCore,barrier;
    private boolean nativeSeen;
    private Snapshot current;

    boolean matches(String key){return current!=null&&key!=null&&!key.isEmpty()&&scope.equals(key);}
    void clear(){scope="";opened=-1;seenCore=barrier=0;nativeSeen=false;current=null;finishManual();}
    /** Renewal of HA transport does not renew the opening window or erase a same-vehicle replay barrier. */
    void detach(){current=null;}
    void accept(String key,Snapshot sample,long elapsed){
        if(key==null||key.isEmpty()||sample==null)return;
        if(!scope.equals(key)){
            scope=key;opened=elapsed;seenCore=barrier=0;nativeSeen=false;
            if(!manualScope.equals(key))finishManual();
        }
        current=sample;
        nativeSeen|=sample.nativeSource;
        seenCore=Math.max(seenCore,sample.coreAt);
        barrier=Math.max(barrier,sample.offlineAt);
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
        if(current.coreAt>barrier&&currentStamp(current.coreAt,wall))return new View(Phase.LIVE,current.coreAt);
        if(within(opened,elapsed,OPEN_GRACE_MS)||(manualScope.equals(key)&&within(manualStarted,elapsed,MANUAL_GRACE_MS)))
            return View.CHECKING;
        if(!nativeSeen)return View.UNCONFIRMED;
        // A lingering or late arrival from before a completed loss of evidence
        // cannot clear the alert even if its own TTL has not elapsed.
        barrier=Math.max(barrier,seenCore);
        return View.OFFLINE;
    }
}
