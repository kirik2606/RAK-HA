package ru.rak.ha;
import android.content.SharedPreferences;

/** SMS settings belong to the current vehicle; absent model preserves installed TEC settings. */
final class SmsProfile {
 static final String MODEL="sms_model",PASSWORD="sms_password";
 private SmsProfile(){}
 static String model(SharedPreferences p){return p.getString(MODEL,SmsProtocol.TEC);}
 static boolean password(SharedPreferences p){return p.getBoolean(PASSWORD,true);}
 static boolean configured(SharedPreferences p){
  return SmsProtocol.commands(model(p)).length>0&&p.contains("cipher")&&p.contains("iv")&&!SmsSenderName.phone(p.getString("number","")).isEmpty();
 }
 /** Immutable SMS routing information for an explicit saved profile, never an active-profile swap. */
 static final class Config {
  final String id,model,number,cipher,iv;final boolean password,legacy;
  Config(SharedPreferences p,String id){
   this.id=id;model=p.getString(VehicleProfiles.key(p,id,MODEL),SmsProtocol.TEC);
   number=p.getString(VehicleProfiles.key(p,id,"number"),"");
   cipher=p.getString(VehicleProfiles.key(p,id,"cipher"),"");iv=p.getString(VehicleProfiles.key(p,id,"iv"),"");
   password=p.getBoolean(VehicleProfiles.key(p,id,PASSWORD),true);legacy=p.getBoolean(VehicleProfiles.key(p,id,"legacy"),false);
  }
  boolean ready(){return SmsProtocol.commands(model).length>0&&!cipher.isEmpty()&&!iv.isEmpty()&&!SmsSenderName.phone(number).isEmpty();}
  boolean same(Config other){return other!=null&&id.equals(other.id)&&model.equals(other.model)&&number.equals(other.number)&&cipher.equals(other.cipher)&&iv.equals(other.iv)&&password==other.password&&legacy==other.legacy;}
 }
 static Config capture(SharedPreferences p,String id){synchronized(WidgetCommand.lock){return id!=null&&VehicleProfiles.ids(p).contains(id)?new Config(p,id):null;}}
 static String format(SharedPreferences p,String raw){return SmsProtocol.TEC.equals(model(p))?SmsDisplay.format(raw):raw==null?"":raw;}
 static String category(SharedPreferences p,String raw){return SmsProtocol.TEC.equals(model(p))?SmsDisplay.category(raw):"";}
}
