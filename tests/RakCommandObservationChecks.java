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
        long attempted=java.time.Instant.parse("2026-01-01T10:00:00.500Z").toEpochMilli();
        String received="2026-01-01T10:00:01Z",measured="2026-01-01T10:00:00.750Z";
        require(!RakCommandObservation.confirmed("guard_on",before,received,"",after,attempted,"guard","on"));
        require(!RakCommandObservation.confirmed("guard_on",before,received,"",received+"-bad",attempted,"guard","on"));
        require(RakCommandObservation.confirmed("guard_on",before,received,"",measured,attempted,"guard","on"));
        require(!RakCommandObservation.confirmed("guard_on",before,after,"",attempted,"guard","on"));
        require(!RakCommandObservation.confirmed("guard_on",before,java.time.Instant.ofEpochMilli(attempted).toString(),"",attempted,"guard","on"));
        require(!RakCommandObservation.confirmed("guard_on",before,received,java.time.Instant.ofEpochMilli(attempted).toString(),attempted,"guard","on"));
        require(!RakCommandObservation.confirmed("autolaunch_on",before,received,after,attempted,"engine_running","on"));
        require(RakCommandObservation.confirmed("autolaunch_on",before,received,measured,attempted,"engine_running","on"));
        require(RakCommandObservation.confirmed("autolaunch_off",before,received,"",attempted,"engine_running","off"));
        require(!RakCommandObservation.confirmed("autolaunch_off",before,received,"",attempted,"engine_running","unknown"));
        require(RakCommandObservation.confirmed("autolaunch_on",before,received,"",attempted,"remote_start","on"));
        require(!RakCommandObservation.confirmed("autolaunch_on",received,received,"",attempted,"remote_start","on"));
        require("Автозапуск активен".equals(RakCommandObservation.label("autolaunch_on","remote_start")));
        require(received.equals(RakCommandObservation.latest(received,after)));
        require(after.equals(RakCommandObservation.latest("invalid",after)));
        require("remote_start".equals(VehicleSafety.haEngineField(true,received,after,"off")));
        require("rpm".equals(VehicleSafety.haEngineField(false,received,after,"off")));
        require("engine_running".equals(VehicleSafety.haEngineField(false,after,received,"on")));
        require("engine_running".equals(VehicleSafety.haEngineField(false,"",received,"on")));
        System.out.println("Command observation checks passed");
    }
}
