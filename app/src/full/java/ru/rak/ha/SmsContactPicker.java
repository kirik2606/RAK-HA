package ru.rak.ha;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.os.Process;
final class SmsContactPicker {
 static final class Result {final String number,name;Result(String n,String s){number=n;name=s;}}
 static String value(Cursor c,String... names){for(String name:names){int col=c.getColumnIndex(name);if(col>=0){String v=c.getString(col);if(v!=null&&!v.trim().isEmpty())return v;}}return "";}
 static Result parse(Cursor c){
  if(c==null||!c.moveToFirst())throw new IllegalArgumentException("empty selection");
  String number="";for(String column:new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER,"number","phone_number",ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER}){number=SmsPhoneInput.contact(value(c,column));if(!number.isEmpty())break;}
  String name=SmsSenderName.clean(value(c,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,"display_name_alt","name"));
  if(number.isEmpty()||c.moveToNext())throw new IllegalArgumentException("select one valid phone number");
  return new Result(number,name);
 }
 static Intent intent(){return new Intent(Intent.ACTION_PICK).setDataAndType(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);}
 static Result read(Context c,Intent data){
  Uri uri=data.getData();if(uri==null&&data.getClipData()!=null&&data.getClipData().getItemCount()==1)uri=data.getClipData().getItemAt(0).getUri();
  if(uri==null||!"content".equals(uri.getScheme())||(!ContactsContract.AUTHORITY.equals(uri.getAuthority())&&c.checkUriPermission(uri,Process.myPid(),Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED))throw new SecurityException("no selected URI");
  ContentResolver resolver=c.getContentResolver();
  try(Cursor row=resolver.query(uri,new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME},null,null,null)){return parse(row);}
  catch(RuntimeException first){try(Cursor row=resolver.query(uri,null,null,null,null)){return parse(row);}}
 }
}
