package ru.rak.ha;

import java.math.BigDecimal;
import java.util.*;
import org.json.*;

/** Profile-scoped, display-only calculated sensors. Never inserted into the live state or command registry. */
final class CustomSensors {
    static final String PREFIX="sensor.rak_custom_", PREF="custom_sensors:";
    static final int LIMIT=32;
    final CloudScreen c;
    private String scope="",saved="";
    private final LinkedHashMap<String,Definition> definitions=new LinkedHashMap<>();
    CustomSensors(CloudScreen c){this.c=c;}
    static boolean custom(String id){return id!=null&&id.startsWith(PREFIX);}
    static String newId(){return PREFIX+UUID.randomUUID();}
    static boolean numeric(CloudScreen c,JSONObject e){
        if(e==null||!c.belongs(e)||!e.optString("entity_id").startsWith("sensor."))return false;
        String kind=e.optString("catalog_kind");
        if(!kind.isEmpty())return "number".equals(kind);
        String[] m=c.metric(e);
        return m!=null&&"sensor".equals(m[3])&&!RakApiVehicle.textField(m[0])&&!m[0].contains("vendor")&&!m[0].contains("heating");
    }
    static String unit(JSONObject s){JSONObject at=s==null?null:s.optJSONObject("attributes");return at==null?"":at.optString("unit_of_measurement","");}
    static final class Binding {
        final String id,unit,constant;
        Binding(String id,String unit,String constant){this.id=id;this.unit=unit;this.constant=constant;}
        static Binding number(String raw){return new Binding("","",SensorExpression.number(raw.trim().replace(',','.')).toPlainString());}
        static Binding sensor(String id,String unit){if(id==null||!id.startsWith("sensor.")||id.length()>256)throw new IllegalArgumentException("Недопустимый датчик");return new Binding(id,unit,"");}
        JSONObject json()throws JSONException{return new JSONObject().put("id",id).put("unit",unit).put("constant",constant);}
        static Binding read(JSONObject j)throws JSONException{return j.optString("id").isEmpty()?number(j.getString("constant")):sensor(j.getString("id"),j.optString("unit"));}
    }
    static final class Definition {
        final String id,name,shortName,unit,formula,icon;final int digits;final boolean fixed;
        final Binding[] bindings;final SensorExpression expression;
        Definition(String id,String name,String shortName,String unit,String formula,String icon,int digits,boolean fixed,Binding[] bindings){
            if(!custom(id)||!id.substring(PREFIX.length()).matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new IllegalArgumentException("Некорректный ID");
            this.id=id;this.name=clean(name,80,true);this.shortName=clean(shortName,24,false);this.unit=clean(unit,24,false);
            this.formula=formula.trim();this.expression=SensorExpression.compile(formula);
            if(digits<0||digits>8)throw new IllegalArgumentException("Точность: от 0 до 8");
            if(!Arrays.asList("gauge","fuel","battery","temperature").contains(icon))throw new IllegalArgumentException("Неизвестная иконка");
            this.icon=icon;this.digits=digits;this.fixed=fixed;this.bindings=bindings.clone();
            for(int i:expression.variables)if(this.bindings[i]==null)throw new IllegalArgumentException("Выберите значение "+(char)('A'+i));
        }
        static String clean(String value,int max,boolean required){
            String v=value==null?"":value.trim();if(v.length()>max||required&&v.isEmpty())throw new IllegalArgumentException(required?"Введите название (до 80 символов)":"Слишком длинная подпись");
            for(int i=0;i<v.length();i++)if(Character.isISOControl(v.charAt(i)))throw new IllegalArgumentException("Недопустимый символ");
            return v;
        }
        JSONObject json()throws JSONException{
            JSONArray vars=new JSONArray();for(Binding b:bindings)vars.put(b==null?JSONObject.NULL:b.json());
            return new JSONObject().put("id",id).put("name",name).put("short",shortName).put("unit",unit).put("formula",formula).put("icon",icon).put("digits",digits).put("fixed",fixed).put("vars",vars);
        }
        static Definition read(JSONObject j)throws JSONException{
            Binding[] vars=new Binding[SensorExpression.MAX_VARS];JSONArray arr=j.getJSONArray("vars");if(arr.length()!=vars.length)throw new JSONException("vars");
            for(int i=0;i<vars.length;i++){JSONObject row=arr.optJSONObject(i);if(row!=null)vars[i]=Binding.read(row);}
            return new Definition(j.getString("id"),j.getString("name"),j.optString("short"),j.optString("unit"),j.getString("formula"),j.optString("icon","gauge"),j.optInt("digits",2),j.optBoolean("fixed"),vars);
        }
    }
    String key(){return PREF+c.metricScope();}
    private void load(){
        String key=key(),raw=c.selected.isEmpty()?"":c.p.getString(key,"");
        if(key.equals(scope)&&raw.equals(saved))return;
        scope=key;saved=raw;definitions.clear();
        try{JSONArray arr=new JSONArray(raw);if(arr.length()>LIMIT)return;for(int i=0;i<arr.length();i++){
            try{Definition d=Definition.read(arr.getJSONObject(i));definitions.put(d.id,d);}catch(Exception ignored){}
        }}catch(JSONException ignored){}
    }
    List<Definition> all(){load();return new ArrayList<>(definitions.values());}
    Definition get(String id){load();return definitions.get(id);}
    private static void visit(String id,Map<String,Definition> map,Set<String> stack,Set<String> done){
        if(done.contains(id))return;
        if(!stack.add(id))throw new IllegalArgumentException("Циклическая зависимость датчиков");
        Definition d=map.get(id);
        if(d!=null)for(int i:d.expression.variables){Binding b=d.bindings[i];if(custom(b.id))visit(b.id,map,stack,done);}
        stack.remove(id);done.add(id);
    }
    void validate(Definition d){
        load();LinkedHashMap<String,Definition> next=new LinkedHashMap<>(definitions);next.put(d.id,d);
        if(next.size()>LIMIT)throw new IllegalArgumentException("Не более 32 пользовательских датчиков");
        visit(d.id,next,new HashSet<>(),new HashSet<>());
        if(d.expression.variables.stream().allMatch(i->d.bindings[i].id.isEmpty())){
            BigDecimal[] numbers=new BigDecimal[SensorExpression.MAX_VARS];for(int i:d.expression.variables)numbers[i]=SensorExpression.number(d.bindings[i].constant);d.expression.evaluate(numbers);
        }
    }
    private boolean persist(Map<String,Definition> next){
        try{JSONArray a=new JSONArray();for(Definition d:next.values())a.put(d.json());
            if(!c.p.edit().putString(key(),a.toString()).commit())return false;
            scope="";load();return true;
        }catch(JSONException e){return false;}
    }
    boolean save(Definition d){validate(d);LinkedHashMap<String,Definition> next=new LinkedHashMap<>(definitions);next.put(d.id,d);return persist(next);}
    boolean remove(String id){load();LinkedHashMap<String,Definition> next=new LinkedHashMap<>(definitions);next.remove(id);return persist(next);}
    JSONObject entity(String id){Definition d=get(id);return d==null?null:entity(d);}
    JSONObject entity(Definition d){
        try{return c.obj("entity_id",d.id,"device_id",c.selected,"unique_id",d.id,"platform","rak_custom","name",d.name,"catalog_kind","number");}catch(JSONException invalid){return null;}
    }
    void append(Collection<JSONObject> out){if(c.selected.isEmpty())return;for(Definition d:all()){JSONObject e=entity(d);if(e!=null)out.add(e);}}
    static final class Result {
        final BigDecimal value;final String quality,error,observed;
        Result(BigDecimal value,String quality,String error,String observed){this.value=value;this.quality=quality;this.error=error;this.observed=observed;}
        static Result missing(String error){return new Result(null,"unknown",error,"");}
    }
    Result evaluate(Definition d){
        load();return evaluate(d,new HashSet<>(),new HashMap<>());
    }
    private Result evaluate(Definition d,Set<String> stack,Map<String,Result> memo){
        if(memo.containsKey(d.id))return memo.get(d.id);
        if(!stack.add(d.id))return Result.missing("Циклическая зависимость");
        try{
            BigDecimal[] values=new BigDecimal[SensorExpression.MAX_VARS];String quality="valid",observed="";
            for(int i:d.expression.variables){
                Binding b=d.bindings[i];String variable=String.valueOf((char)('A'+i));
                if(b.id.isEmpty()){values[i]=SensorExpression.number(b.constant);continue;}
                Result source;
                if(custom(b.id)){
                    Definition dependency=definitions.get(b.id);
                    if(dependency==null)return Result.missing("Датчик "+variable+" удалён");
                    if(!b.unit.equals(dependency.unit))return Result.missing("Изменилась единица "+variable);
                    source=evaluate(dependency,stack,memo);
                }else{
                    // Read exclusively from the current authorized registry. Do not recover
                    // a missing or explicitly invalid field from the local snapshot.
                    JSONObject e=c.entities.get(b.id);
                    if(!c.ready||!numeric(c,e))return Result.missing("Нет данных "+variable);
                    JSONObject s=c.states.get(b.id);
                    if(!c.a.demo()&&!OnlineSettings.direct(c.p))s=RakApiVehicle.displayProjection(s);
                    else if(!c.a.demo()&&s!=null){
                        c.snapshot.load(c);
                        JSONObject remembered=c.snapshot.values.get(b.id);
                        // Respect the same withdrawal watermark as the card, but never invent a missing live input.
                        if(DisplayFieldOrder.older(s,remembered))s=remembered;
                    }
                    if(s==null)return Result.missing("Нет данных "+variable);
                    if(!b.unit.equals(unit(s)))return Result.missing("Изменилась единица "+variable);
                    String q=s.optString("quality","valid");
                    if(!Arrays.asList("valid","stale","unverified").contains(q))return Result.missing("Нет данных "+variable);
                    BigDecimal value;
                    try{value=SensorExpression.number(s.optString("state"));}catch(IllegalArgumentException ex){return Result.missing("Нет числового значения "+variable);}
                    if(c.displayStale(b.id)&&!"unverified".equals(q))q="stale";
                    source=new Result(value,q,"",s.optString("last_updated",""));
                }
                if(source.value==null)return Result.missing(variable+": "+source.error);
                values[i]=source.value;
                if("stale".equals(source.quality))quality="stale";
                else if("unverified".equals(source.quality)&&!"stale".equals(quality))quality="unverified";
                if(!source.observed.isEmpty()){
                    try{if(observed.isEmpty()||java.time.Instant.parse(source.observed).isBefore(java.time.Instant.parse(observed)))observed=source.observed;}catch(RuntimeException ignored){}
                }
            }
            if(c.metricStale()&&"valid".equals(quality))quality="stale";
            Result out=new Result(d.expression.evaluate(values),quality,"",observed);memo.put(d.id,out);return out;
        }catch(RuntimeException invalid){return Result.missing(invalid.getMessage()==null?"Ошибка вычисления":invalid.getMessage());}
        finally{stack.remove(d.id);}
    }
    JSONObject state(String id){
        Definition d=get(id);if(d==null)return null;Result result=evaluate(d);
        try{return c.obj("entity_id",id,"state",result.value==null?"unknown":result.value.toPlainString(),"quality",result.quality,"last_updated",result.observed,"attributes",c.obj("friendly_name",d.name,"unit_of_measurement",d.unit));}catch(JSONException invalid){return null;}
    }
    String format(Definition d,String raw){
        return SensorValueFormatter.number(raw,d.digits,d.fixed)+(d.unit.isEmpty()?"":" "+d.unit);
    }
    String title(Definition d,boolean compact){return compact&&!d.shortName.isEmpty()?d.shortName:d.name;}
    int icon(Definition d){switch(d.icon){case "fuel":return R.drawable.ic_fuel;case "battery":return R.drawable.ic_battery;case "temperature":return R.drawable.ic_temperature;default:return R.drawable.ic_gauge;}}
}
