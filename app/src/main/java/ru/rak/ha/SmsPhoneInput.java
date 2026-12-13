package ru.rak.ha;
import android.text.*;
import android.widget.EditText;
final class SmsPhoneInput {
 private SmsPhoneInput(){}
 static String compact(String raw){
  if(raw==null)return "";StringBuilder out=new StringBuilder();
  for(int i=0;i<raw.length();i++){char c=raw.charAt(i);if(c>='0'&&c<='9'||c=='+'&&out.length()==0)out.append(c);
   else if(Character.isWhitespace(c)||Character.isSpaceChar(c)||c=='('||c==')'||c=='-'||c=='\u2010'||c=='\u2011'||c=='\u2013'||c=='\u200e'||c=='\u200f')continue;
   else return "";}
  return out.toString();
 }
 static String prefix(String raw){
  String n=compact(raw);if(n.isEmpty())return "";
  if(n.startsWith("00"))return "+"+n.substring(2);
  if(n.startsWith("+"))return n;
  if(n.length()==11&&(n.startsWith("8")||n.startsWith("7")))return "+7"+n.substring(1);
  if(n.length()==10)return "+7"+n;
  if(n.length()<10&&(n.startsWith("8")||n.startsWith("7")))return "+7"+n.substring(1);
  return n.length()<10?"+7"+n:n;
 }
 static String format(String raw){
  String n=prefix(raw);if(!n.startsWith("+7")||n.length()>12)return n;
  String d=n.substring(2);StringBuilder b=new StringBuilder("+7");
  if(d.length()>0)b.append(" (").append(d.substring(0,Math.min(3,d.length())));
  if(d.length()>3)b.append(") ").append(d.substring(3,Math.min(6,d.length())));
  if(d.length()>6)b.append("-").append(d.substring(6,Math.min(8,d.length())));
  if(d.length()>8)b.append("-").append(d.substring(8));return b.toString();
 }
 static String saved(String raw){
  String n=compact(raw);if(n.isEmpty())return "";
  if(!n.startsWith("+")&&n.length()!=10&&!(n.length()==11&&(n.startsWith("7")||n.startsWith("8")))&&!n.startsWith("00"))return raw;
  return format(raw);
 }
 static String canonical(String raw){
  String n=compact(raw);
  if(n.startsWith("+7"))return n.matches("\\+7[0-9]{10}")?n:"";
  return n.matches("\\+[1-9][0-9]{6,14}")?n:"";
 }
 static String contact(String raw){return canonical(prefix(raw));}
 static void attach(EditText field){
  field.addTextChangedListener(new TextWatcher(){
   boolean editing;String previous="";int added;
   public void beforeTextChanged(CharSequence s,int start,int count,int after){if(!editing){previous=s.toString();added=after;}}
   public void onTextChanged(CharSequence s,int start,int before,int count){}
   public void afterTextChanged(Editable e){
    if(editing)return;String old=e.toString(),input=old;
    if("+7".equals(previous)&&added>1&&old.startsWith("+7")){String pasted=old.substring(2),full=contact(pasted);if(!full.isEmpty())input=full;}
    String next=format(input);if(old.equals(next)||!old.isEmpty()&&compact(input).isEmpty())return;
    int selection=field.getSelectionEnd(),right=0;if(selection<0||!input.equals(old))selection=old.length();
    for(int i=Math.min(selection,old.length());i<old.length();i++)if(Character.isDigit(old.charAt(i)))right++;
    editing=true;try{field.setText(next);int pos=next.length();while(pos>0&&right>0){if(Character.isDigit(next.charAt(--pos)))right--;}field.setSelection(Math.min(pos,next.length()));}finally{editing=false;}
   }
  });
 }
}
