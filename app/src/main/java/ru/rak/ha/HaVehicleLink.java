package ru.rak.ha;

/** Scoped vehicle evidence; display and the explicit-offline START veto only. No transport authority. */
final class HaVehicleLink {
    static final long OPEN_GRACE_MS=HaVehicleRefresh.WAIT_MS;
    static final long MANUAL_GRACE_MS=HaVehicleRefresh.WAIT_MS;
    enum Phase { HIDDEN, CHECKING, LIVE, QUIET, OFFLINE, EMPTY, UNCONFIRMED }

    static final class Snapshot {
        final boolean nativeSource;
        final long coreAt, latestAt, offlineAt, exchangeAt, onlineAt, offlineActivity, onlineActivity;
        Snapshot(boolean nativeSource,long coreAt,long offlineAt){this(nativeSource,coreAt,coreAt,offlineAt);}
        Snapshot(boolean nativeSource,long coreAt,long latestAt,long offlineAt){this(nativeSource,coreAt,latestAt,offlineAt,0);}
        Snapshot(boolean nativeSource,long coreAt,long latestAt,long offlineAt,long exchangeAt){this(nativeSource,coreAt,latestAt,offlineAt,exchangeAt,0);}
        Snapshot(boolean nativeSource,long coreAt,long latestAt,long offlineAt,long exchangeAt,long onlineAt){this(nativeSource,coreAt,latestAt,offlineAt,exchangeAt,onlineAt,0,0);}
        Snapshot(boolean nativeSource,long coreAt,long latestAt,long offlineAt,long exchangeAt,long onlineAt,long offlineActivity,long onlineActivity){
            this.offlineActivity=nativeSource?Math.max(0,offlineActivity):0;
            this.onlineActivity=nativeSource?Math.max(0,onlineActivity):0;
            this.onlineAt=nativeSource?Math.max(0,onlineAt):0;
            this.exchangeAt=nativeSource?Math.max(0,exchangeAt):0;
            this.nativeSource=nativeSource;
            this.coreAt=nativeSource?Math.max(0,coreAt):0;
            this.latestAt=nativeSource?Math.max(0,latestAt):0;
            this.offlineAt=nativeSource?Math.max(0,offlineAt):0;
        }
    }

    /** Deliberately separate type for widget rendering/cache, never a dispatch grant. */
    static final class WidgetCacheAction {
        private final int value;
        WidgetCacheAction(int value){this.value=value;}
        int cacheValue(){return value;}
        static int preserveOnlyPresenceVeto(int actual,WidgetCacheAction base,View presence){
            return actual==AutostartState.NONE&&base!=null&&base.value==AutostartState.START&&presence.blocksStart(AutostartState.START)?AutostartState.START:AutostartState.NONE;
        }
        static int render(int actual,int separatelyStored,View presence){
            if(presence.blocksStart(actual))return AutostartState.NONE;
            if(actual==AutostartState.NONE&&separatelyStored==AutostartState.START&&!presence.blocksStart(AutostartState.START))return AutostartState.START;
            return actual;
        }
    }

    static final class View {
        final Phase phase;
        final long at;
        final boolean exchange,report;
        View(Phase phase,long at){this(phase,at,false);}
        View(Phase phase,long at,boolean exchange){this(phase,at,exchange,false);}
        View(Phase phase,long at,boolean exchange,boolean report){this.phase=phase;this.at=at;this.exchange=exchange;this.report=report;}
        private static final View HIDDEN=new View(Phase.HIDDEN,0);
        private static final View CHECKING=new View(Phase.CHECKING,0);
        boolean blocksStart(int action){return action==AutostartState.START&&phase==Phase.OFFLINE;}
        private static final View UNCONFIRMED=new View(Phase.UNCONFIRMED,0);
        private static final View EMPTY=new View(Phase.EMPTY,0);
        String label(){
            switch(phase){
                case OFFLINE:return "Автомобиль не в сети";
                case LIVE:return report?"Поставщик сообщает: авто в сети":"";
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
    private long opened=-1,manualStarted=-1,latestAt,offlineAt,exchangeAt,onlineAt,offlineActivity,onlineActivity;
    private boolean nativeSeen,scopedSnapshot;

    boolean matches(String key){return scopedSnapshot&&key!=null&&!key.isEmpty()&&scope.equals(key);}
    void clear(){scope="";opened=-1;latestAt=offlineAt=exchangeAt=onlineAt=offlineActivity=onlineActivity=0;nativeSeen=scopedSnapshot=false;finishManual();}
    /** Hide the badge until the new transport is authenticated to this same vehicle scope. */
    void detach(){scopedSnapshot=false;}
    void accept(String key,Snapshot sample,long elapsed){
        if(key==null||key.isEmpty()||sample==null)return;
        if(!scope.equals(key)){
            scope=key;opened=elapsed;latestAt=offlineAt=exchangeAt=onlineAt=offlineActivity=onlineActivity=0;nativeSeen=false;
            if(!manualScope.equals(key))finishManual();
        }
        scopedSnapshot=true;
        nativeSeen|=sample.nativeSource;
        latestAt=Math.max(latestAt,sample.latestAt);
        exchangeAt=Math.max(exchangeAt,sample.exchangeAt);
        if(sample.offlineAt>offlineAt&&!repeatedActivity(sample.offlineActivity,offlineActivity)&&!olderActivity(sample.offlineActivity,onlineActivity)){offlineAt=sample.offlineAt;offlineActivity=sample.offlineActivity;}
        if(sample.onlineAt>onlineAt&&!repeatedActivity(sample.onlineActivity,onlineActivity)&&!(offlineActivity>0&&sample.onlineActivity>0&&sample.onlineActivity<=offlineActivity)){
            onlineAt=sample.onlineAt;onlineActivity=sample.onlineActivity;
        }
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

    /** A newer physical/report observation beats a loss; a tie does not. No receipt fallback. */
    static View presenceView(long physical,long offline,long online,long now,long window){return presenceView(physical,offline,online,0,now,window);}
    static View presenceView(long physical,long offline,long online,long onlineActivity,long now,long window){
        physical=valid(physical,now);offline=valid(offline,now);online=valid(online,now);
        long contact=Math.max(physical,online);
        if(offline>0&&offline>=contact&&now-offline<=window)return new View(Phase.OFFLINE,offline);
        boolean positiveCurrent=onlineActivity==0||valid(onlineActivity,now)>0&&now-onlineActivity<=window;
        if(online>physical&&online>offline&&now-online<=window&&positiveCurrent)return new View(Phase.LIVE,online,false,true);
        if(physical>offline&&now-physical<=window)return new View(Phase.LIVE,physical);
        if(physical>0)return new View(Phase.QUIET,physical);
        return View.UNCONFIRMED;
    }
    static boolean repeatedActivity(long candidate,long prior){return candidate>0&&prior>0&&candidate<=prior;}
    static boolean olderActivity(long candidate,long prior){return candidate>0&&prior>0&&candidate<prior;}
    static long onlineAfterLoss(long online,long onlineActivity,long offlineActivity){
        return offlineActivity>0&&onlineActivity>0&&onlineActivity<=offlineActivity?0:online;
    }
    private static long valid(long at,long now){return at>0&&at<=now?at:0;}
    private static boolean within(long start,long now,long duration){return start>=0&&now>=start&&now-start<duration;}
    static boolean currentStamp(long at,long now){return at>0&&at<=now&&now-at<=AutostartState.SAMPLE_MS;}

    View view(String key,boolean haConnected,boolean permitted,long wall,long elapsed){
        if(!haConnected||!permitted||!matches(key))return View.HIDDEN;
        long contactAt=Math.max(latestAt,exchangeAt);
        boolean fromExchange=exchangeAt>latestAt;
        long positive=onlineAfterLoss(onlineAt,onlineActivity,offlineActivity);
        if(fieldCurrent(key,contactAt,wall)&&(contactAt>=positive||onlineActivity>0&&!currentStamp(onlineActivity,wall)))return new View(Phase.LIVE,contactAt,fromExchange);
        if(positive>offlineAt&&positive>contactAt&&currentStamp(positive,wall)&&(onlineActivity==0||currentStamp(onlineActivity,wall)))return new View(Phase.LIVE,positive,false,true);
        if(offlineAt>=Math.max(contactAt,positive)&&currentStamp(offlineAt,wall))return new View(Phase.OFFLINE,offlineAt);
        // An in-flight read does not replace valid last-known presentation.
        if(contactAt>0)return new View(Phase.QUIET,contactAt,fromExchange);
        if(within(opened,elapsed,OPEN_GRACE_MS)||(manualScope.equals(key)&&within(manualStarted,elapsed,MANUAL_GRACE_MS)))
            return View.CHECKING;
        return nativeSeen?View.EMPTY:View.UNCONFIRMED;
    }
}
