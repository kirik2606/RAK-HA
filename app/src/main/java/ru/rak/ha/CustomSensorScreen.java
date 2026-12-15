package ru.rak.ha;

import android.app.Dialog;
import android.text.InputType;
import android.widget.*;
import java.util.*;
import org.json.JSONObject;

/** Native, profile-bound editor. Input selectors only expose numeric display sensors. */
final class CustomSensorScreen {
    final CloudScreen c;final MainActivity a;final CustomSensors store;
    final String scope,profile;
    CustomSensorScreen(CloudScreen c){this.c=c;a=c.a;store=c.customSensors;scope=c.metricScope();profile=VehicleProfiles.token(c.p);}
    boolean current(){return c.metricSettingsOpen()&&scope.equals(c.metricScope())&&VehicleProfiles.current(c.p,profile)&&!c.selected.isEmpty();}
    static void show(CloudScreen c){new CustomSensorScreen(c).list();}
    static void edit(CloudScreen c,String id){CustomSensorScreen screen=new CustomSensorScreen(c);CustomSensors.Definition d=screen.store.get(id);if(d!=null)screen.editor(d,null);}
    void add(LinearLayout body,Button b){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=a.dp(DesignTokens.GAP);body.addView(b,lp);}
    void list(){
        if(!current())return;LinearLayout body=a.vertical();final Dialog[] dialog={null};
        body.addView(a.text("Формулы работают локально с показаниями этого автомобиля. Не используются для команд и автоматизаций.",14,MainActivity.MUTED));
        for(CustomSensors.Definition d:store.all()){
            CustomSensors.Result result=store.evaluate(d);String value=result.value==null?"—":store.format(d,result.value.toPlainString());
            Button b=a.button(d.name+" · "+value+(result.value!=null&&!"valid".equals(result.quality)?" · неактуально":""),false);
            add(body,b);b.setOnClickListener(v->{if(!current())return;dialog[0].dismiss();editor(d,null);});
        }
        Button create=a.button("＋ Добавить датчик",true);add(body,create);create.setEnabled(store.all().size()<CustomSensors.LIMIT);
        create.setOnClickListener(v->{if(!current())return;dialog[0].dismiss();chooseTemplate();});
        dialog[0]=new UiDialog(a).setTitle("Пользовательские датчики").setView(body).setNegativeButton("Закрыть",null).show();
    }
    static final String[][] TEMPLATES={
        {"Собственная формула","","","","gauge",""},
        {"До полного бака (литры)","До полного","л","max(0,A-B-C)","fuel","A — объём бака в литрах; B — остаток в литрах; C — свободный запас в литрах."},
        {"До полного бака (проценты)","До полного","л","max(0,A*(1-B/100)-C)","fuel","A — объём бака в литрах; B — остаток в процентах; C — свободный запас в литрах."},
        {"Топливо в литрах","Топливо","л","A*B/100","fuel","A — объём бака в литрах; B — остаток в процентах."},
        {"Топливо в процентах","Топливо","%","B/A*100","fuel","A — объём бака в литрах; B — остаток в литрах."},
        {"Запас хода","Запас хода","км","A/B*100","fuel","A — остаток топлива в литрах; B — расход в л/100 км."},
        {"До обслуживания","До ТО","км","max(0,A-B)","gauge","A — целевой пробег; B — текущий пробег, оба в км."},
        {"Разница температур","Разница","°C","A-B","temperature","A и B — температуры в одной единице."},
        {"Среднее трёх датчиков","Среднее","","(A+B+C)/3","gauge","A, B и C — датчики с одинаковой единицей."},
        {"Километры в мили","Мили","mi","A/1.609344","gauge","A — расстояние в км."},
        {"Цельсий в Фаренгейт","Температура","°F","A*9/5+32","temperature","A — температура в °C."}
    };
    void chooseTemplate(){
        String[] names=new String[TEMPLATES.length];for(int i=0;i<names.length;i++)names[i]=TEMPLATES[i][0];
        new UiDialog(a).setTitle("Добавить датчик").setItems(names,(d,i)->{if(current())editor(null,TEMPLATES[i]);}).setNegativeButton("Отмена",null).show();
    }
    EditText field(LinearLayout body,String hint,String value,int max){
        EditText e=new EditText(a);e.setSingleLine(true);e.setHint(hint);e.setText(value);e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(max)});a.styleField(e);
        body.addView(a.text(hint,13,MainActivity.MUTED));body.addView(e);return e;
    }
    void editor(CustomSensors.Definition old,String[] template){
        if(!current())return;String id=old==null?CustomSensors.newId():old.id;
        String[] t=template==null?TEMPLATES[0]:template;
        LinearLayout body=a.vertical();if(!t[5].isEmpty())body.addView(a.text(t[5]+" Проверьте единицы источников."+(t[0].startsWith("До полного")?" Результат заправки приблизительный.":""),14,MainActivity.MUTED));
        EditText name=field(body,"Название",old==null?(t==TEMPLATES[0]?"":t[0]):old.name,80);
        EditText shortName=field(body,"Короткое название (необязательно)",old==null?t[1]:old.shortName,24);
        EditText unit=field(body,"Единица измерения",old==null?t[2]:old.unit,24);
        EditText formula=field(body,"Формула (A–P, точка в дробях)",old==null?t[3]:old.formula,SensorExpression.MAX_LENGTH);
        formula.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        body.addView(a.text("Операции + − * /, скобки, min, max, abs, clamp, round, if; сравнения > < >= <= == !=.",12,MainActivity.MUTED));
        EditText digits=field(body,"Знаков после запятой (0–8)",old==null?"2":String.valueOf(old.digits),1);digits.setInputType(InputType.TYPE_CLASS_NUMBER);
        StyledToggle fixed=new StyledToggle(a);fixed.setText("Показывать конечные нули");fixed.setChecked(old!=null&&old.fixed);body.addView(fixed);
        final String[] icon={old==null?t[4]:old.icon};String[] icons={"gauge","fuel","battery","temperature"},iconLabels={"Показатель","Топливо","Аккумулятор","Температура"};
        Button iconButton=a.button("Иконка: "+iconLabels[Arrays.asList(icons).indexOf(icon[0])],false);add(body,iconButton);
        iconButton.setOnClickListener(v->new UiDialog(a).setTitle("Иконка").setItems(iconLabels,(d,i)->{if(current()){icon[0]=icons[i];iconButton.setText("Иконка: "+iconLabels[i]);}}).setNegativeButton("Отмена",null).show());
        CustomSensors.Binding[] bindings=old==null?new CustomSensors.Binding[SensorExpression.MAX_VARS]:old.bindings.clone();
        if(old==null&&t[0].startsWith("До полного"))bindings[2]=CustomSensors.Binding.number("0");
        LinearLayout rows=a.vertical();body.addView(rows);final int[] count={3};
        if(old!=null)for(int i:old.expression.variables)count[0]=Math.max(count[0],i+1);
        Button more=a.button("＋ Добавить переменную",false);add(body,more);
        TextView status=a.text("",14,MainActivity.MUTED);body.addView(status);
        Runnable rebuild=()->{
            rows.removeAllViews();for(int i=0;i<count[0];i++){final int index=i;
                Button b=a.button(bindingLabel(i,bindings[i]),false);add(rows,b);
                b.setOnClickListener(v->pickBinding(id,index,bindings,()->b.setText(bindingLabel(index,bindings[index]))));
            }more.setEnabled(count[0]<bindings.length);
        };rebuild.run();more.setOnClickListener(v->{if(current()&&count[0]<bindings.length){count[0]++;rebuild.run();}});
        final CustomSensors.Definition[] candidate={null};
        java.util.function.BooleanSupplier validate=()->{
            if(!current())return false;
            try{int places=Integer.parseInt(digits.getText().toString());candidate[0]=new CustomSensors.Definition(id,name.getText().toString(),shortName.getText().toString(),unit.getText().toString(),formula.getText().toString(),icon[0],places,fixed.isChecked(),bindings);
                store.validate(candidate[0]);CustomSensors.Result value=store.evaluate(candidate[0]);status.setText(value.value==null?"Предпросмотр: — · "+value.error:"Предпросмотр: "+store.format(candidate[0],value.value.toPlainString())+("valid".equals(value.quality)?"":" · неактуально"));status.setTextColor(value.value==null?MainActivity.WARN:MainActivity.TEXT);return true;
            }catch(RuntimeException e){candidate[0]=null;status.setText(e.getMessage()==null?"Проверьте формулу":e.getMessage());status.setTextColor(MainActivity.WARN);return false;}
        };
        Button preview=a.button("Рассчитать предпросмотр",false);add(body,preview);preview.setOnClickListener(v->validate.getAsBoolean());
        final Dialog[] dialog={null};
        if(old!=null){Button delete=a.button("Удалить датчик",false);add(body,delete);delete.setOnClickListener(v->new UiDialog(a).setTitle("Удалить "+old.name+"?").setMessage("Карточки и формулы, ссылающиеся на датчик, останутся без значения до изменения настройки.").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,k)->{if(current()&&store.remove(id)){dialog[0].dismiss();refresh();list();}}).show());}
        dialog[0]=new UiDialog(a).setTitle(old==null?"Новый датчик":"Редактировать датчик").setView(body).setNegativeButton("Отмена",null)
            .setPositiveValidator(validate).setPositiveButton("Сохранить",(d,k)->{if(!current()||candidate[0]==null)return;try{if(store.save(candidate[0])){refresh();list();}else a.notice("Не удалось сохранить датчик");}catch(RuntimeException e){a.notice("Не удалось сохранить формулу");}}).show();
    }
    void refresh(){c.dashboardLayout="";c.heroLayoutKey="";c.metricSettingsChanged();}
    String bindingLabel(int index,CustomSensors.Binding b){
        String prefix=String.valueOf((char)('A'+index))+" — ";if(b==null)return prefix+"Выбрать датчик или число";
        if(b.id.isEmpty())return prefix+b.constant.replace('.',',');
        JSONObject e=CustomSensors.custom(b.id)?store.entity(b.id):c.entities.get(b.id);
        return prefix+(e==null?"Недоступный датчик":c.label(e,c.displayState(b.id)))+(b.unit.isEmpty()?" (без единицы)":" · "+b.unit);
    }
    void pickBinding(String self,int index,CustomSensors.Binding[] bindings,Runnable change){
        if(!current())return;
        ArrayList<String> names=new ArrayList<>(Arrays.asList("Постоянное число","Не задано"));
        ArrayList<CustomSensors.Binding> choices=new ArrayList<>(Arrays.asList(null,null));
        ArrayList<JSONObject> sensors=new ArrayList<>();
        for(JSONObject e:c.rawDisplayEntities())if(CustomSensors.numeric(c,e))sensors.add(e);
        sensors.sort(Comparator.comparing(e->c.label(e,c.displayState(e.optString("entity_id"))),String.CASE_INSENSITIVE_ORDER));
        for(JSONObject e:sensors){
            String id=e.optString("entity_id");JSONObject state=c.displayState(id);String u=CustomSensors.unit(state);
            names.add(c.label(e,state)+" · "+(state==null?"—":c.dashboardValue(e,state,c.metric(e)))+(u.isEmpty()?" (единица не задана)":""));
            choices.add(CustomSensors.Binding.sensor(id,u));
        }
        for(CustomSensors.Definition d:store.all())if(!self.equals(d.id)){names.add(d.name+" · пользовательский"+(d.unit.isEmpty()?"":" · "+d.unit));choices.add(CustomSensors.Binding.sensor(d.id,d.unit));}
        new UiDialog(a).setTitle("Переменная "+(char)('A'+index)).setItems(names.toArray(new String[0]),(d,i)->{
            if(!current())return;if(i==0){LinearLayout content=a.vertical();EditText value=field(content,"Число",bindings[index]!=null&&bindings[index].id.isEmpty()?bindings[index].constant:"",128);
                value.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED);
                final CustomSensors.Binding[] parsed={null};new UiDialog(a).setTitle("Постоянное значение").setView(content).setNegativeButton("Отмена",null).setPositiveValidator(()->{try{parsed[0]=CustomSensors.Binding.number(value.getText().toString());return true;}catch(RuntimeException e){value.setError("Введите число");return false;}}).setPositiveButton("Готово",(x,k)->{if(current()){bindings[index]=parsed[0];change.run();}}).show();
            }else{bindings[index]=choices.get(i);change.run();}
        }).setNegativeButton("Отмена",null).show();
    }
}
