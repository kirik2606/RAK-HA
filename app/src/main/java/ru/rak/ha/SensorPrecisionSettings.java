package ru.rak.ha;

import android.app.Dialog;
import android.content.SharedPreferences;
import android.widget.*;
import java.util.*;
import org.json.JSONObject;

/** Display-only settings, scoped to the same vehicle/source as the metric slots. */
final class SensorPrecisionSettings {
    private static final String PREFIX="sensor_precision:";
    static final class Precision {
        final int digits;final boolean fixed;
        Precision(int digits,boolean fixed){this.digits=digits;this.fixed=fixed;}
    }
    static String pref(String scope,String key){return PREFIX+scope+key;}
    static String scope(String profile,String source,String device){return (VehicleProfiles.PRIMARY.equals(profile)?"":"profile:"+profile+":")+source+":"+device+":";}
    static Precision automatic(String key,String unit){return new Precision(SensorValueFormatter.digits(key,unit),SensorValueFormatter.fixed(key,unit));}
    static Precision override(SharedPreferences p,String scope,String key){
        if(p==null||SensorValueFormatter.coordinates(key))return null;
        String raw=p.getString(pref(scope,key),"");
        if(!raw.matches("(-1|[0-8]):[01]"))return null;
        int split=raw.indexOf(':');return new Precision(Integer.parseInt(raw.substring(0,split)),raw.endsWith(":1"));
    }
    static Precision get(SharedPreferences p,String scope,String key,String unit){
        Precision selected=override(p,scope,key);return selected==null?automatic(key,unit):selected;
    }
    static String number(SharedPreferences p,String scope,String key,String raw,String unit){
        Precision selected=get(p,scope,key,unit);return SensorValueFormatter.number(raw,selected.digits,selected.fixed);
    }
    static String withUnit(SharedPreferences p,String scope,String key,String raw,String unit){
        return number(p,scope,key,raw,unit)+(unit==null||unit.isEmpty()?"":" "+unit);
    }
    static String key(CloudScreen c,JSONObject e){
        String[] m=c.metric(e);return m==null?e.optString("entity_id"):m[0];
    }
    static boolean current(CloudScreen c,String scope,String profile){return c.metricSettingsOpen()&&scope.equals(c.metricScope())&&VehicleProfiles.current(c.p,profile);}
    static void show(CloudScreen c){
        if(!c.metricSettingsOpen())return;MainActivity a=c.a;String scope=c.metricScope(),profile=VehicleProfiles.token(c.p);
        ArrayList<JSONObject> sensors=new ArrayList<>();for(JSONObject e:c.rawDisplayEntities())if(CustomSensors.numeric(c,e)&&!SensorValueFormatter.coordinates(key(c,e)))sensors.add(e);
        sensors.sort(Comparator.comparing(e->c.label(e,c.displayState(e.optString("entity_id"))),String.CASE_INSENSITIVE_ORDER));
        LinearLayout body=a.vertical();body.addView(a.text("Изменяется только представление числа. GPS, исходная телеметрия, формулы и управление сохраняют полную точность.",14,MainActivity.MUTED));
        if(sensors.isEmpty())body.addView(a.text("Нет известных числовых датчиков",14,MainActivity.MUTED));
        final Dialog[] dialog={null};
        for(JSONObject e:sensors){
            String key=key(c,e),id=e.optString("entity_id");JSONObject state=c.displayState(id);String unit=CustomSensors.unit(state);
            Precision precision=override(c.p,scope,key);
            Button b=a.button(c.label(e,state)+" · "+(precision==null?"Авто":label(precision.digits))+" · "+c.dashboardValue(e,state,c.metric(e)),false);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=a.dp(DesignTokens.GAP);body.addView(b,lp);
            b.setOnClickListener(v->{if(current(c,scope,profile)){dialog[0].dismiss();edit(c,e,scope,profile,key,unit);}});
        }
        dialog[0]=new UiDialog(a).setTitle("Точность показаний").setView(body).setNegativeButton("Закрыть",null).show();
    }
    static String label(int digits){return digits==-2?"Автоматически":digits==-1?"Исходная точность":digits==0?"Целое число":digits+" знаков после запятой";}
    static void edit(CloudScreen c,JSONObject e,String scope,String profile,String key,String unit){
        if(!current(c,scope,profile))return;MainActivity a=c.a;
        Precision old=override(c.p,scope,key);final int[] digits={old==null?-2:old.digits};
        LinearLayout body=a.vertical();Button choice=a.button(label(digits[0]),false);body.addView(choice);
        StyledToggle fixed=new StyledToggle(a);fixed.setText("Показывать конечные нули");fixed.setChecked(old==null?automatic(key,unit).fixed:old.fixed);body.addView(fixed);
        TextView preview=a.text("",16,MainActivity.TEXT);body.addView(preview);
        Runnable update=()->{choice.setText(label(digits[0]));fixed.setEnabled(digits[0]>=0);JSONObject s=c.displayState(e.optString("entity_id"));String raw=s==null?"":s.optString("state","");
            Precision selected=digits[0]==-2?automatic(key,unit):new Precision(digits[0],fixed.isChecked());
            preview.setText("Предпросмотр: "+(c.valid(raw)?SensorValueFormatter.number(raw,selected.digits,selected.fixed)+(unit.isEmpty()?"":" "+unit):"—"));};
        fixed.setOnCheckedChangeListener((v,on)->update.run());update.run();
        choice.setOnClickListener(v->{String[] names=new String[11];for(int i=0;i<names.length;i++)names[i]=label(i-2);new UiDialog(a).setTitle("Точность").setItems(names,(d,i)->{if(current(c,scope,profile)){digits[0]=i-2;update.run();}}).setNegativeButton("Отмена",null).show();});
        new UiDialog(a).setTitle(c.label(e,c.displayState(e.optString("entity_id")))).setView(body).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,k)->{
            if(!current(c,scope,profile))return;SharedPreferences.Editor ed=c.p.edit();if(digits[0]==-2)ed.remove(pref(scope,key));else ed.putString(pref(scope,key),digits[0]+":"+(fixed.isChecked()?"1":"0"));
            if(ed.commit()){c.metricSettingsChanged();VehicleWidgets.refresh(a);show(c);}else a.notice("Не удалось сохранить точность");
        }).show();
    }
}
