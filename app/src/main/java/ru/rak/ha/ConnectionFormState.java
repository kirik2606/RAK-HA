package ru.rak.ha;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import java.util.HashMap;
import java.util.Map;
import java.util.ArrayList;

/** Only explicitly allowlisted non-secret form fields survive recreation. No password, QR, token or GSM code. */
final class ConnectionFormState {
 private String context="";
 private final Map<String,String> values=new HashMap<>(),baseline=new HashMap<>();
 private final ArrayList<EditText> secrets=new ArrayList<>();
 private static boolean allowed(String name){return "login".equals(name)||"app_id".equals(name)||"phone".equals(name)||"model".equals(name)||"password_mode".equals(name)||"legacy".equals(name);}
 void begin(String key){if(!context.equals(key)){clear();context=key;}secrets.clear();baseline.clear();}
 String value(String name,String original){if(!allowed(name))throw new IllegalArgumentException();baseline.put(name,original);return values.getOrDefault(name,original);}
 void set(String name,String value){if(!allowed(name))throw new IllegalArgumentException();if(value!=null&&value.length()<=1024)values.put(name,value);}
 void attach(String name,EditText field){
  String key=context,original=field.getText().toString();field.setSaveEnabled(false);field.setText(value(name,original));
  field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){if(key.equals(context))set(name,s.toString());}public void afterTextChanged(Editable e){}});
 }
 void secret(EditText field){field.setSaveEnabled(false);secrets.add(field);}
 boolean dirty(){for(String name:baseline.keySet())if(!baseline.get(name).equals(values.getOrDefault(name,baseline.get(name))))return true;for(EditText field:secrets)if(field.length()>0)return true;return false;}
 void releaseViews(){secrets.clear();}
 void clear(){context="";values.clear();baseline.clear();secrets.clear();}
 void save(Bundle out){Bundle safe=new Bundle();safe.putString("context",context);for(Map.Entry<String,String> e:values.entrySet())if(allowed(e.getKey()))safe.putString(e.getKey(),e.getValue());out.putBundle("connection_form",safe);}
 void restore(Bundle in){if(in==null)return;Bundle safe=in.getBundle("connection_form");if(safe==null)return;context=safe.getString("context","");for(String name:safe.keySet())if(allowed(name))set(name,safe.getString(name,""));}
}
