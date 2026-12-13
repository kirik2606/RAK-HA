package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.function.BooleanSupplier;

/** HA pairing and address editing for an explicit saved profile. Same v2 transport and Keystore. */
final class ProfileRakPairing {
 static final SecureStorage.Kind ACTIVE=SecureStorage.Kind.RAK_PAIR,PENDING=SecureStorage.Kind.RAK_PENDING;
 final Context c;final SharedPreferences prefs;final String id,epoch;
 ProfileRakPairing(Context c,String id){this.c=c;this.id=id;prefs=SecureStorage.prefs(c);epoch=VehicleProfiles.token(prefs);}
 boolean current(){return VehicleProfiles.current(prefs,epoch)&&VehicleProfiles.editable(prefs,id)&&LegalScreen.accepted(prefs)&&!DemoSession.enabled(c);}
 String key(String k){return VehicleProfiles.key(prefs,id,k);}
 boolean exists(SecureStorage.Kind kind){return prefs.contains(key(kind.cipher))&&prefs.contains(key(kind.iv));}
 RakApiIdentity.Profile read(SecureStorage.Kind kind)throws Exception{
  synchronized(WidgetCommand.lock){if(!current())throw new GeneralSecurityException("Profile changed");
   if(!exists(kind))return null;
   return RakApiIdentity.Profile.parse(new JSONObject(SecureStorage.readProfileText(c,kind,id,prefs.getString(key(kind.cipher),""),prefs.getString(key(kind.iv),""))));
  }
 }
 void guard(BooleanSupplier valid)throws Exception{
  if(!current()||!valid.getAsBoolean()||WidgetCommand.busy(c)||WidgetCommand.appCommand.get()||WidgetCommand.sending.get()||WidgetRead.running.get())throw new GeneralSecurityException("Profile changed or busy");
 }
 void stage(SharedPreferences.Editor ed,SecureStorage.Kind kind,RakApiIdentity.Profile p)throws Exception{SecureStorage.writeProfile(c,ed,kind,id,p.json().toString().getBytes(StandardCharsets.UTF_8));}
 void savePending(RakApiIdentity.Pending candidate,BooleanSupplier valid)throws Exception{
  synchronized(WidgetCommand.lock){synchronized(RakApiProfiles.class){synchronized(SecureStorage.class){
   guard(valid);RakApiIdentity.Profile old=read(PENDING);SharedPreferences.Editor ed=prefs.edit();stage(ed,PENDING,candidate.profile);if(!ed.commit())throw new GeneralSecurityException("Pending not saved");
   if(old!=null&&!old.alias.equals(candidate.profile.alias))RakApiProfiles.removeUnusedAliases(c,java.util.Collections.singleton(old.alias));SecureStorage.cleanup(c);
  }}}
 }
 void select(SharedPreferences.Editor ed,RakApiIdentity.Profile candidate){
  String old=VehicleProfiles.source(prefs,id);
  if(!"ha".equals(old)&&OnlineSettings.validSource(old))ed.putString(key(OnlineSettings.deviceKey(old)),prefs.getString(key("cloud_device"),""));
  ed.putString(key(VehicleProfiles.TITLE),VehicleProfiles.label(prefs,id)).putString(key("online_source"),"ha").putString(key("ha_device"),RakApiVehicle.device(candidate)).putString(key("cloud_device"),RakApiVehicle.device(candidate));
 }
 void promote(RakApiIdentity.Profile candidate,RakApiSession session,BooleanSupplier valid)throws Exception{
  if(candidate==null||session==null||!session.matches(candidate))throw new GeneralSecurityException("Pairing mismatch");
  session.capabilities();
  synchronized(WidgetCommand.lock){synchronized(RakApiProfiles.class){synchronized(SecureStorage.class){
   guard(valid);if(!candidate.same(read(PENDING)))throw new GeneralSecurityException("Pending changed");RakApiIdentity.Profile old=read(ACTIVE);
   SharedPreferences.Editor ed=prefs.edit();stage(ed,ACTIVE,candidate);select(ed,candidate);
   for(String k:new String[]{PENDING.cipher,PENDING.iv,SecureStorage.Kind.HA.cipher,SecureStorage.Kind.HA.iv,"cloud_wifi_names","cloud_url","cloud_backup_url","cloud_http"})ed.remove(key(k));
   if(!ed.commit())throw new GeneralSecurityException("Promotion not saved");
   if(old!=null&&!old.alias.equals(candidate.alias))RakApiProfiles.removeUnusedAliases(c,java.util.Collections.singleton(old.alias));SecureStorage.cleanup(c);ProfileWidgetRead.clear(c,id);
  }}}
 }
 void activate(BooleanSupplier valid)throws Exception{
  RakApiIdentity.Profile candidate=read(ACTIVE);if(candidate==null)throw new GeneralSecurityException("No pairing");
  try(RakApiSession session=RakApiSession.connect(c,candidate)){session.capabilities();}
  synchronized(WidgetCommand.lock){synchronized(RakApiProfiles.class){synchronized(SecureStorage.class){
   guard(valid);if(!candidate.same(read(ACTIVE)))throw new GeneralSecurityException("Pairing changed");SharedPreferences.Editor ed=prefs.edit();select(ed,candidate);if(!ed.commit())throw new GeneralSecurityException("Activation not saved");ProfileWidgetRead.clear(c,id);
  }}}
 }
 void editAddresses(String local,String external,BooleanSupplier valid)throws Exception{
  RakApiIdentity.Profile old=read(ACTIVE);if(old==null)throw new GeneralSecurityException("No pairing");RakApiIdentity.Profile candidate=old.withAddresses(local,external);
  Exception l=null,e=null;
  if(!candidate.local.isEmpty()){if(!valid.getAsBoolean())throw new GeneralSecurityException("Cancelled");try{RakApiProfiles.checkAddress(c,candidate,candidate.local,false);}catch(Exception error){l=error;}}
  if(!candidate.external.isEmpty()){if(!valid.getAsBoolean())throw new GeneralSecurityException("Cancelled");try{RakApiProfiles.checkAddress(c,candidate,candidate.external,true);}catch(Exception error){e=error;}}
  if(l!=null||e!=null)throw new RakApiProfiles.AddressFailure(l,e,candidate.local.isEmpty(),candidate.external.isEmpty());
  synchronized(WidgetCommand.lock){synchronized(RakApiProfiles.class){synchronized(SecureStorage.class){
   guard(valid);if(!old.same(read(ACTIVE)))throw new GeneralSecurityException("Pairing changed");SharedPreferences.Editor ed=prefs.edit();stage(ed,ACTIVE,candidate);if(!ed.commit())throw new GeneralSecurityException("Addresses not saved");SecureStorage.cleanup(c);ProfileWidgetRead.clear(c,id);
  }}}
 }
 boolean updateFromInvitation(RakApiIdentity.Invitation invitation,BooleanSupplier valid)throws Exception{
  RakApiIdentity.Profile old=read(ACTIVE);if(old==null||!old.serverId.equals(invitation.serverId))return false;
  try{if(!old.spki.equals(invitation.spki))throw new GeneralSecurityException("Server key changed");editAddresses(invitation.local,invitation.external,valid);return true;}finally{invitation.discard();}
 }
 void remove(SecureStorage.Kind kind,BooleanSupplier valid)throws Exception{
  synchronized(WidgetCommand.lock){synchronized(RakApiProfiles.class){synchronized(SecureStorage.class){
   guard(valid);RakApiIdentity.Profile old=read(kind);SharedPreferences.Editor ed=prefs.edit().remove(key(kind.cipher)).remove(key(kind.iv));
   if(kind==ACTIVE){ed.remove(key("ha_device"));if("ha".equals(VehicleProfiles.source(prefs,id)))ed.remove(key("cloud_device"));}
   if(!ed.commit())throw new GeneralSecurityException("Removal not saved");
   if(old!=null)RakApiProfiles.removeUnusedAliases(c,java.util.Collections.singleton(old.alias));SecureStorage.cleanup(c);if(kind==ACTIVE)ProfileWidgetRead.clear(c,id);
  }}}
 }
}
