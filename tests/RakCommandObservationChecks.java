package ru.rak.ha;
public final class RakCommandObservationChecks {
    static void require(boolean value){if(!value)throw new AssertionError("Command observation");}
    public static void main(String[] args){
        String before="2026-01-01T10:00:00Z",after="2026-01-01T10:00:00.001Z";
        require(!RakCommandObservation.confirmed("guard_on",before,before,"on"));
        require(!RakCommandObservation.confirmed("guard_on",before,after,"off"));
        require(!RakCommandObservation.confirmed("guard_on",before,after,"unknown"));
        require(RakCommandObservation.confirmed("guard_on",before,after,"on"));
        require(RakCommandObservation.confirmed("guard_off",before,after,"off"));
        require(!RakCommandObservation.confirmed("autolaunch_on",before,after,"0"));
        require(RakCommandObservation.confirmed("autolaunch_on",before,after,"800"));
        require(RakCommandObservation.confirmed("autolaunch_off",before,after,"0"));
        require(!RakCommandObservation.confirmed("autolaunch_off",before,after,"unknown"));
        require(!RakCommandObservation.confirmed("autolaunch_off","",after,"0"));
        require(!RakCommandObservation.confirmed("autolaunch_off",after,before,"0"));
        require(!RakCommandObservation.confirmed("guard_off",before,before,"off"));
        require(!RakCommandObservation.confirmed("autolaunch_on",before,after,"unknown"));
        require(!RakCommandObservation.confirmed("autolaunch_on",before,before,"800"));
        System.out.println("Command observation checks passed");
    }
}
