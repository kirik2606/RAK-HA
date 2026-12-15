package ru.rak.ha;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Presentation only: never round source state, coordinates or command evidence. */
final class SensorValueFormatter {
    private SensorValueFormatter() {}
    static boolean coordinates(String key) {
        String k=key==null?"":key.toLowerCase(Locale.ROOT);
        return k.equals("latitude")||k.equals("longitude")||k.endsWith("_latitude")||k.endsWith("_longitude")||k.equals("lat")||k.equals("lon")||k.equals("lng")||k.endsWith("_gps_lat")||k.endsWith("_gps_lon")||k.endsWith("_gps_lng")||k.endsWith("_geo_lat")||k.endsWith("_geo_lon")||k.endsWith("_geo_lng");
    }
    static int digits(String key,String unit) {
        if(coordinates(key))return -1;
        String k=key==null?"":key.toLowerCase(Locale.ROOT);
        switch(k){
            case "rpm": case "speed": case "gnss_speed": case "gsm_level": case "satellites": return 0;
            case "temperature": case "outside_temperature": case "engine_temperature": case "altitude": case "azimuth": return 1;
            default:return 2;
        }
    }
    static boolean fixed(String key,String unit) {
        return "battery_voltage".equals(key)||"V".equalsIgnoreCase(unit)||"В".equals(unit);
    }
    static String number(String raw,String key,String unit) {
        return number(raw,digits(key,unit),fixed(key,unit));
    }
    static String number(String raw,int digits,boolean fixed) {
        if(raw==null||raw.length()>128)return raw;
        try {
            BigDecimal n=new BigDecimal(raw);
            if(Math.abs((long)n.scale())>128||n.precision()>128)return raw;
            if(digits<0)return n.toPlainString().replace('.',',');
            n=n.setScale(digits,RoundingMode.HALF_UP);
            if(!fixed)n=n.stripTrailingZeros();
            return n.toPlainString().replace('.',',');
        }catch(NumberFormatException|ArithmeticException invalid){return raw;}
    }
    static String withUnit(String raw,String key,String unit) {
        String formatted=number(raw,key,unit);
        return formatted+(unit==null||unit.isEmpty()?"":" "+unit);
    }
}
