package ru.rak.ha;

import java.time.Instant;

/** Read-only confirmation of a new HA observation; never proof of physical execution. */
final class RakCommandObservation {
    static boolean confirmed(String key,String baseline,String observed,String value){
        try{if(!Instant.parse(observed).isAfter(Instant.parse(baseline)))return false;}
        catch(RuntimeException invalid){return false;}
        switch(key){
            case "guard_on":return "on".equals(value);
            case "guard_off":return "off".equals(value);
            case "autolaunch_on":return VehicleSafety.rpm(value)>0;
            case "autolaunch_off":return VehicleSafety.rpm(value)==0;
            default:return false;
        }
    }
    static boolean confirmed(String key,String baseline,String observed,String measured,long attempted,String field,String value){
        return confirmed(key,baseline,observed,measured,"",attempted,field,value);
    }
    static boolean confirmed(String key,String baseline,String observed,String measured,String packet,long attempted,String field,String value){
        // A baseline sampled before dispatch is not a dispatch receipt. A cached
        // change from between those two points cannot confirm this command.
        Instant when=Instant.ofEpochMilli(attempted),now=Instant.now(),seen=parse(observed);
        if(attempted<=0||seen==null||!seen.isAfter(when)||seen.isAfter(now))return false;
        if(packet!=null&&!packet.isEmpty()){
            // Source packet ordering is not a physical measurement. It can disqualify an
            // old replay; it cannot establish a fresh value without an HA observation.
            Instant origin=parse(packet);
            if(origin==null||!origin.isAfter(when)||origin.isAfter(seen)||origin.isAfter(now))return false;
        }
        if(measured!=null&&!measured.isEmpty()){
            Instant physical=parse(measured);
            if(physical==null||!physical.isAfter(when)||physical.isAfter(seen)||physical.isAfter(now))return false;
        }
        return confirmed(key,baseline,observed,VehicleSafety.commandValue(field,value));
    }
    static String latest(String first,String second){
        Instant a=parse(first),b=parse(second);
        return a==null?(b==null?"":second):b==null||a.compareTo(b)>=0?first:second;
    }
    private static Instant parse(String value){
        try{return Instant.parse(value);}catch(RuntimeException invalid){return null;}
    }
    static String label(String key,String field){
        if("remote_start".equals(field)||"remote_start_session".equals(field)){
            if("autolaunch_on".equals(key))return "Автозапуск активен";
            if("autolaunch_off".equals(key))return "Автозапуск не активен";
        }
        return label(key);
    }
    static String label(String key){
        switch(key){
            case "guard_on":return "Охрана включена";
            case "guard_off":return "Охрана выключена";
            case "autolaunch_on":return "Двигатель запущен";
            case "autolaunch_off":return "Двигатель остановлен";
            default:return "Состояние изменилось";
        }
    }
}
