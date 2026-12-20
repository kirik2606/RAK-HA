package ru.rak.ha;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import java.util.HashMap;
import java.util.Map;
import java.util.ArrayList;

/** Only explicitly allowlisted non-secret fields are serialized. HA addresses stay in the same process. */
final class ConnectionFormState {
 private String context="";
 private final Map<String,String> values=new HashMap<>(),baseline=new HashMap<>();
 private final ArrayList<EditText> secrets=new ArrayList<>();
 private static boolean haAddress(String name){return "ha_local".equals(name)||"ha_external".equals(name);}
 private static boolean persistentField(String name){return "login".equals(name)||"app_id".equals(name)||"phone".equals(name)||"model".equals(name)||"password_mode".equals(name)||"legacy".equals(name);}
 private static boolean allowed(String name){return persistentField(name)||haAddress(name);}
 void begin(String key){if(!context.equals(key)){clear();context=key;}secrets.clear();baseline.clear();}
 String value(String name,String original){if(!allowed(name))throw new IllegalArgumentException();baseline.put(name,original);return values.getOrDefault(name,original);}
 void set(String name,String value){if(!allowed(name))throw new IllegalArgumentException();if(value!=null&&(haAddress(name)||value.length()<=1024))values.put(name,value);}
 void attach(String name,EditText field){
  String key=context,original=field.getText().toString();field.setSaveEnabled(false);field.setText(value(name,original));
  field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){if(key.equals(context))set(name,s.toString());}public void afterTextChanged(Editable e){}});
 }
 void accept(String name,String value){baseline.put(name,value);values.remove(name);}
 // A typed URL can contain userinfo, query parameters or tokens. Never put it in saved instance state.
 static final class HaDraft {
  final String context,local,external;
  HaDraft(String context,String local,String external){this.context=context;this.local=local;this.external=external;}
 }
 HaDraft retainHaAddresses(){
  if(!context.startsWith("cloud_settings:")||!values.containsKey("ha_local")&&!values.containsKey("ha_external"))return null;
  return new HaDraft(context,values.get("ha_local"),values.get("ha_external"));
 }
 void restoreHaAddresses(Object previous){
  if(!(previous instanceof HaDraft))return;
  HaDraft draft=(HaDraft)previous;
  if(!context.equals(draft.context))return;
  set("ha_local",draft.local);set("ha_external",draft.external);
 }
 void secret(EditText field){field.setSaveEnabled(false);secrets.add(field);}
 boolean dirty(){for(String name:baseline.keySet())if(!baseline.get(name).equals(values.getOrDefault(name,baseline.get(name))))return true;for(EditText field:secrets)if(field.length()>0)return true;return false;}
 void releaseViews(){secrets.clear();}
 void clear(){context="";values.clear();baseline.clear();secrets.clear();}
 void save(Bundle out){Bundle safe=new Bundle();safe.putString("context",context);for(Map.Entry<String,String> e:values.entrySet())if(persistentField(e.getKey()))safe.putString(e.getKey(),e.getValue());out.putBundle("connection_form",safe);}
 void restore(Bundle in){if(in==null)return;Bundle safe=in.getBundle("connection_form");if(safe==null)return;context=safe.getString("context","");for(String name:safe.keySet())if(persistentField(name))set(name,safe.getString(name,""));}
}
