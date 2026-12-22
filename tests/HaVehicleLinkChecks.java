package ru.rak.ha;

/** Intentional data-only fixtures; no adapter, socket, command or provider call. */
final class HaVehicleLinkChecks {
    static void require(boolean value,String label){if(!value)throw new AssertionError(label);}
    static final String A="profile-a\ncar-a",B="profile-b\ncar-b";
    static final long W=1_800_000_000_000L,E=80_000L;
    static HaVehicleLink.Snapshot samples(boolean nativeSource,long latest,long offline){
        return new HaVehicleLink.Snapshot(nativeSource,latest,offline);
    }
    static void phase(HaVehicleLink link,String scope,boolean ha,boolean permitted,long wall,long elapsed,
                      HaVehicleLink.Phase expected,String label){
        HaVehicleLink.View result=link.view(scope,ha,permitted,wall,elapsed);
        require(result.phase==expected,label+": "+result.phase);
    }
    static void run(){
        HaVehicleLink a=new HaVehicleLink();
        phase(a,A,false,true,W,E,HaVehicleLink.Phase.HIDDEN,"HA transport unavailable is not vehicle offline");
        phase(a,A,true,false,W,E,HaVehicleLink.Phase.HIDDEN,"no read permissions is not offline");
        phase(a,A,true,true,W,E,HaVehicleLink.Phase.HIDDEN,"no cross-scope data before first scoped snapshot");
        a.accept(A,samples(true,0,0),E);
        phase(a,A,true,true,W,E,HaVehicleLink.Phase.CHECKING,"native empty cold opening");
        a.accept(A,samples(true,0,0),E+HaVehicleLink.OPEN_GRACE_MS-100);
        phase(a,A,true,true,W+HaVehicleLink.OPEN_GRACE_MS,E+HaVehicleLink.OPEN_GRACE_MS,
            HaVehicleLink.Phase.EMPTY,"empty native source is not confirmed offline");
        a.beginManual(A,E+15_000);
        phase(a,A,true,true,W+15_000,E+15_000,HaVehicleLink.Phase.CHECKING,"new user pull shows bounded wait");
        a.accept(A,samples(true,0,0),E+16_000);
        a.beginManual(A,E+17_000); // duplicate feedback cannot extend that pull
        phase(a,A,true,true,W+15_000+HaVehicleLink.MANUAL_GRACE_MS,E+15_000+HaVehicleLink.MANUAL_GRACE_MS,
            HaVehicleLink.Phase.EMPTY,"accepted/duplicate read is not a new sample and cannot prolong wait");
        a.finishManual();
        long first=W+30_000;
        a.accept(A,samples(true,first,0),E+30_000);
        phase(a,A,true,true,first,E+30_000,HaVehicleLink.Phase.LIVE,"one native dynamic observation restores status");
        require(a.view(A,true,true,first,E+30_000).at==first,"time is vehicle evidence, not receipt of HA poll");
        a.accept(A,samples(true,0,0),E+31_000);
        phase(a,A,true,true,first+1000,E+31_000,HaVehicleLink.Phase.LIVE,
            "empty same-scope read cannot delete a still-current prior vehicle observation");
        a.accept(A,samples(true,first-1000,0),E+32_000);
        require(a.view(A,true,true,first+2000,E+32_000).at==first,"older read must not move shown vehicle observation backwards");
        a.detach();
        phase(a,A,true,true,first+3000,E+33_000,HaVehicleLink.Phase.HIDDEN,"route handoff hides the unauthenticated vehicle badge");
        a.accept(A,samples(true,first-2000,0),E+33_001);
        require(a.view(A,true,true,first+3001,E+33_001).at==first,"exact same-profile handoff can retain newer unexpired proof");
        phase(a,A,true,true,first+AutostartState.SAMPLE_MS,E+150_000,HaVehicleLink.Phase.LIVE,"inclusive source window");
        phase(a,A,true,true,first+AutostartState.SAMPLE_MS+1,E+150_001,HaVehicleLink.Phase.QUIET,"quiet data expires without any later poll; not an outage");
        require(a.view(A,true,true,first+121_000,E+151_000).at==first,
             "last data time must be the original observation, not an HA poll");
        a.accept(A,samples(true,first,0),E+151_000);
        phase(a,A,true,true,first+121_000,E+151_000,HaVehicleLink.Phase.QUIET,"cached identical replay does not make old data current");
        long restored=first+121_000;
        a.accept(A,samples(true,restored,0),E+151_000);
        phase(a,A,true,true,restored,E+151_000,HaVehicleLink.Phase.LIVE,"a newer scoped sample restores service");
        long off=restored+1_000;
        a.accept(A,samples(true,restored,off),E+152_000);
        phase(a,A,true,true,off,E+152_000,HaVehicleLink.Phase.OFFLINE,"fresh explicit offline at least as recent as core is decisive");
        a.accept(A,samples(true,restored-10,0),E+153_000);
        phase(a,A,true,true,off+1000,E+153_000,HaVehicleLink.Phase.OFFLINE,"out-of-order core and missing offline bit cannot clear amber");
        a.detach();
        phase(a,A,true,true,off+2000,E+154_000,HaVehicleLink.Phase.HIDDEN,"route change without a new scoped receipt cannot inherit a badge");
        a.accept(A,samples(true,restored,0),E+154_000);
        phase(a,A,true,true,off+2000,E+154_000,HaVehicleLink.Phase.OFFLINE,"route renewal cannot rearm cold or clear exact offline barrier");
        a.accept(A,samples(true,off+3000,0),E+155_000);
        phase(a,A,true,true,off+3000,E+155_000,HaVehicleLink.Phase.LIVE,"newest vehicle data supersedes cached offline");
        phase(a,A,true,true,off+3000+AutostartState.SAMPLE_MS+1,E+275_001,
            HaVehicleLink.Phase.QUIET,"an expired explicit outage cannot stay a definite offline");
        a.clear();
        phase(a,A,true,false,off+3000,E+155_000,HaVehicleLink.Phase.HIDDEN,"revocation clears vehicle readout");
        a.accept(A,samples(true,off+3000,0),E+155_000);
        phase(a,B,true,true,off+3000,E+155_001,HaVehicleLink.Phase.HIDDEN,"profile switch cannot borrow source or timestamps");
        a.accept(B,samples(false,0,0),E+155_002);
        phase(a,B,true,true,off+4000,E+156_000,HaVehicleLink.Phase.CHECKING,"legacy cold wait");
        phase(a,B,true,true,off+16_000,E+170_000,HaVehicleLink.Phase.UNCONFIRMED,"legacy HA update is not a provider proof");
        a.accept(B,samples(true,off+16_000,0),E+170_000);
        phase(a,B,true,true,off+16_000,E+170_000,HaVehicleLink.Phase.LIVE,"later true provider evidence upgrades ambiguity");
    }
    static void quietReadPresentation(){
        HaVehicleLink link=new HaVehicleLink();
        long old=W-2*AutostartState.SAMPLE_MS;
        link.accept(A,samples(true,old,0),E);
        HaVehicleLink.View last=link.view(A,true,true,W,E);
        require(last.phase==HaVehicleLink.Phase.QUIET&&last.at==old&&last.label().isEmpty(),
            "a background opening keeps the last measurement and has no progress label");
        link.beginManual(A,E+1000);
        last=link.view(A,true,true,W+1000,E+1000);
        require(last.phase==HaVehicleLink.Phase.QUIET&&last.at==old&&last.label().isEmpty(),
            "a pending pull must not erase the last measurement");
        link.accept(A,samples(true,old,W+1000),E+1000);
        require(link.view(A,true,true,W+1000,E+1000).label().equals("Поставщик сообщает: авто не в сети"),
            "a real provider offline report is not muted");
        link.finishManual();
        link.accept(B,samples(true,0,0),E+2000);
        HaVehicleLink.View empty=link.view(B,true,true,W+2000,E+2000);
        require(empty.phase==HaVehicleLink.Phase.CHECKING&&empty.label().equals("Пока нет данных от авто"),
            "cold opening shows a true empty state, not polling progress");
        link.accept(A,samples(false,0,0),E+3000);
        require(link.view(A,true,true,W+3000+HaVehicleLink.OPEN_GRACE_MS,E+3000+HaVehicleLink.OPEN_GRACE_MS)
            .label().equals("Связь с авто не подтверждена"),"genuine no-data outcome remains visible");
    }
    public static void main(String[] args){run();quietReadPresentation();System.out.println("PASS: vehicle scope, cold/pull deadlines, expiry, replay, permissions and quiet presentation");}
}
