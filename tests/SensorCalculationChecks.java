package ru.rak.ha;

import java.math.BigDecimal;
public final class SensorCalculationChecks {
    static void eq(String expected,String actual){if(!expected.equals(actual))throw new AssertionError(expected+" != "+actual);}
    static void fail(Runnable r){try{r.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError("Invalid input accepted");}
    static String calc(String expr,String... args){BigDecimal[] values=new BigDecimal[SensorExpression.MAX_VARS];for(int i=0;i<args.length;i++)values[i]=SensorExpression.number(args[i]);return SensorExpression.compile(expr).evaluate(values).stripTrailingZeros().toPlainString();}
    public static void main(String[] args){
        eq("32.75",calc("max(0,A-B-C)","60","25.25","2"));
        eq("20.2",calc("max(0,A*(1-B/100)-C)","60","63","2"));
        eq("32.618653",calc("A-B-C","60","25.257891","2.123456"));
        eq("14",calc("2+3*4"));eq("20",calc("(2+3)*4"));
        eq("0",calc("max(0,A-B)","30","45"));
        eq("10",calc("clamp(A,0,10)","15"));
        eq("1.24",calc("round(abs(-1.235),2)"));
        eq("5",calc("if(A>0,5,1/0)","1"));
        fail(()->calc("A/0","1"));fail(()->calc("A+B","1"));fail(()->calc("clamp(0,2,1)"));
        fail(()->calc("round(1,99)"));fail(()->SensorExpression.compile("java.lang.Runtime"));
        fail(()->SensorExpression.compile("min(1)"));fail(()->SensorExpression.compile("((((((((((((((((((((((((((1))))))))))))))))))))))))))"));
        eq("12,74",SensorValueFormatter.number("12.739999771118164","battery_voltage","V"));
        eq("12,50",SensorValueFormatter.number("12.5","battery_voltage","V"));
        eq("83,57",SensorValueFormatter.number("83.5678","charge","%"));
        eq("23,5",SensorValueFormatter.number("23.499999999","temperature","°C"));
        eq("52,367573123456",SensorValueFormatter.number("52.367573123456","latitude","°"));
        eq("4,904139123456",SensorValueFormatter.number("4.904139123456","sensor.rak_extra_longitude","°"));
        eq("52,367573123456",SensorValueFormatter.number("52.367573123456","sensor.rak_extra_gps_lat","°"));
        eq("0",SensorValueFormatter.number("0.004",2,false));eq("-1,24",SensorValueFormatter.number("-1.235",2,false));
        eq("unknown",SensorValueFormatter.number("unknown","battery_voltage","V"));
        System.out.println("Sensor calculation and formatting checks passed");
    }
}
