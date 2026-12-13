package ru.rak.ha;
import android.app.KeyguardManager;
import android.content.*;
import android.os.Build;
import android.security.keystore.*;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Purpose-bound secrets; no plaintext or authentication-bypass fallback. */
final class SecureStorage {
 static final int AUTH_SECONDS=300,REQUEST_DEVICE_AUTH=9031;
 static final String LEGACY="rak_gsm_v1";
 enum Kind {
  HA("cloud_","ha"),TECEL("tecel_","tecel"),EXTERNAL("external_","external"),SMS("","sms"),
  RAK_PAIR("rak_pair_","rak_pair"),RAK_PENDING("rak_pending_","rak_pending");
  final String cipher,iv,purpose;
  Kind(String prefix,String purpose){cipher=prefix+"cipher";iv=prefix+"iv";this.purpose=purpose;}
  String alias(boolean bound){return SecretEnvelope.alias(purpose,bound);}
  byte[] aad(boolean bound){return SecretEnvelope.aad(purpose,bound);}
 }
 static final class MigrationRequired extends GeneralSecurityException {}
 private SecureStorage(){}
 static SharedPreferences prefs(Context c){return c.getSharedPreferences("settings",Context.MODE_PRIVATE);}
 static boolean deviceSecure(Context c){KeyguardManager k=c.getSystemService(KeyguardManager.class);return k!=null&&k.isDeviceSecure();}
 static boolean deviceLocked(Context c){KeyguardManager k=c.getSystemService(KeyguardManager.class);return k==null||k.isDeviceLocked();}
 static boolean protectedMode(Context c){return prefs(c).contains("app_pin_mac")&&deviceSecure(c);}
 static boolean bound(String value){return SecretEnvelope.bound(value);}
 static boolean modern(String value){return SecretEnvelope.modern(value);}
 static boolean present(SharedPreferences p,Kind k){return p.contains(k.cipher)||p.contains(k.iv);}
 static boolean needsAuth(Exception e){for(Throwable t=e;t!=null;t=t.getCause()){if(t instanceof UserNotAuthenticatedException)return true;if(t.getCause()==t)break;}return false;}
 static String error(Exception e){return needsAuth(e)?"Требуется системная авторизация Android. Заблокируйте и снова откройте RAK HA.":e instanceof MigrationRequired?"Откройте RAK HA для обновления защиты подключения.":"Не удалось открыть защищённые данные. Проверьте настройки подключения.";}
 static KeyStore store()throws Exception{KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);return k;}
 static SecretKey existing(String alias)throws Exception{Key key=store().getKey(alias,null);if(!(key instanceof SecretKey))throw new GeneralSecurityException("Missing key");return (SecretKey)key;}
 static KeyGenParameterSpec spec(String alias,boolean bound,boolean strongBox){
  KeyGenParameterSpec.Builder b=new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).setIsStrongBoxBacked(strongBox);
  if(bound){b.setUserAuthenticationRequired(true);if(Build.VERSION.SDK_INT>=30)b.setUserAuthenticationParameters(AUTH_SECONDS,KeyProperties.AUTH_BIOMETRIC_STRONG|KeyProperties.AUTH_DEVICE_CREDENTIAL);else b.setUserAuthenticationValidityDurationSeconds(AUTH_SECONDS);}
  return b.build();
 }
 static SecretKey generate(String alias,boolean bound,boolean strongBox)throws Exception{
  KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");g.init(spec(alias,bound,strongBox));return g.generateKey();
 }
 static int securityLevel(SecretKey key)throws Exception{
  KeyInfo info=(KeyInfo)SecretKeyFactory.getInstance(key.getAlgorithm(),"AndroidKeyStore").getKeySpec(key,KeyInfo.class);
  if(Build.VERSION.SDK_INT>=31)return info.getSecurityLevel();
  return info.isInsideSecureHardware()?1:0;
 }
 static synchronized SecretKey key(Context c,Kind k,boolean bound)throws Exception{
  String alias=k.alias(bound);if(store().containsAlias(alias))return existing(alias);
  if(bound&&!deviceSecure(c))throw new GeneralSecurityException("System credential required");
  SecretKey result;
  if(c.getPackageManager().hasSystemFeature("android.hardware.strongbox_keystore")){
   try{result=generate(alias,bound,true);}catch(StrongBoxUnavailableException e){result=generate(alias,bound,false);}
  }else result=generate(alias,bound,false);
  securityLevel(result);return result;
 }
 static final class Encoded {
  final String cipher,iv;Encoded(String c,String i){cipher=c;iv=i;}
  void write(SharedPreferences.Editor ed,Kind k){ed.putString(k.cipher,cipher).putString(k.iv,iv);}
 }
 static byte[] decrypt(Kind k,String value,String iv)throws Exception{
  if(value.isEmpty()||iv.isEmpty())throw new GeneralSecurityException("Incomplete credential");
  boolean bound=bound(value),modern=modern(value);byte[] nonce=Base64.decode(iv,Base64.NO_WRAP),encrypted=Base64.decode(modern?value.substring(3):value,Base64.NO_WRAP);
  try{if(nonce.length!=12)throw new GeneralSecurityException("Invalid nonce");Cipher x=Cipher.getInstance("AES/GCM/NoPadding");x.init(Cipher.DECRYPT_MODE,existing(modern?k.alias(bound):LEGACY),new GCMParameterSpec(128,nonce));if(modern)x.updateAAD(k.aad(bound));return x.doFinal(encrypted);}finally{Arrays.fill(encrypted,(byte)0);Arrays.fill(nonce,(byte)0);}
 }
 static Encoded encrypt(Context c,Kind k,boolean bound,byte[] bytes)throws Exception{
  if(bound&&deviceLocked(c))throw new UserNotAuthenticatedException();
  Cipher x=Cipher.getInstance("AES/GCM/NoPadding");x.init(Cipher.ENCRYPT_MODE,key(c,k,bound));x.updateAAD(k.aad(bound));
  byte[] encrypted=x.doFinal(bytes);
  try{Encoded out=new Encoded((bound?"v3:":"v2:")+Base64.encodeToString(encrypted,Base64.NO_WRAP),Base64.encodeToString(x.getIV(),Base64.NO_WRAP));byte[] check=decrypt(k,out.cipher,out.iv);try{if(!MessageDigest.isEqual(bytes,check))throw new GeneralSecurityException("Verification failed");}finally{Arrays.fill(check,(byte)0);}return out;}finally{Arrays.fill(encrypted,(byte)0);}
 }
 static synchronized void write(Context c,SharedPreferences.Editor ed,Kind k,byte[] bytes)throws Exception{
  try{boolean bound=protectedMode(c)||bound(prefs(c).getString(k.cipher,""));encrypt(c,k,bound,bytes).write(ed,k);}finally{Arrays.fill(bytes,(byte)0);}
 }
 /** Caller holds the profile/command lock through the editor commit. */
 static synchronized void writeProfile(Context c,SharedPreferences.Editor ed,Kind k,String profile,byte[] bytes)throws Exception{
  try{SharedPreferences p=prefs(c);if(!VehicleProfiles.ids(p).contains(profile))throw new GeneralSecurityException("Profile removed");String ck=VehicleProfiles.key(p,profile,k.cipher),ik=VehicleProfiles.key(p,profile,k.iv);Encoded encoded=encrypt(c,k,protectedMode(c)||bound(p.getString(ck,"")),bytes);ed.putString(ck,encoded.cipher).putString(ik,encoded.iv);}finally{Arrays.fill(bytes,(byte)0);}
 }
 static void policy(Context c,String cipher)throws Exception{
  if(protectedMode(c)&&!bound(cipher))throw new MigrationRequired();
  if(bound(cipher)&&deviceLocked(c))throw new UserNotAuthenticatedException();
 }
 static synchronized byte[] read(Context c,Kind k,String cipher,String iv)throws Exception{
  SharedPreferences p=prefs(c);if(!cipher.equals(p.getString(k.cipher,""))||!iv.equals(p.getString(k.iv,"")))throw new GeneralSecurityException("Credential changed");
  if(cipher.isEmpty()&&iv.isEmpty())return new byte[0];policy(c,cipher);return decrypt(k,cipher,iv);
 }
 static synchronized byte[] read(Context c,Kind k)throws Exception{SharedPreferences p=prefs(c);return read(c,k,p.getString(k.cipher,""),p.getString(k.iv,""));}
 static String readText(Context c,Kind k)throws Exception{byte[] b=read(c,k);try{return new String(b,StandardCharsets.UTF_8);}finally{Arrays.fill(b,(byte)0);}}
 static String readText(Context c,Kind k,String cipher,String iv)throws Exception{byte[] b=read(c,k,cipher,iv);try{return new String(b,StandardCharsets.UTF_8);}finally{Arrays.fill(b,(byte)0);}}
 /** Explicit profile access for an already confirmed widget. Callers hold WidgetCommand.lock. */
 static synchronized void verifyProfileEnvelope(Context c,Kind k,String profile,String cipher,String iv)throws Exception{
  SharedPreferences p=prefs(c);
  if(!VehicleProfiles.ids(p).contains(profile)||cipher.isEmpty()||iv.isEmpty()
     ||!cipher.equals(p.getString(VehicleProfiles.key(p,profile,k.cipher),""))
     ||!iv.equals(p.getString(VehicleProfiles.key(p,profile,k.iv),"")))throw new GeneralSecurityException("Profile credential changed");
  policy(c,cipher);
 }
 static synchronized void checkProfileAccess(Context c,Kind k,String profile,String cipher,String iv)throws Exception{
  verifyProfileEnvelope(c,k,profile,cipher,iv);
  if(bound(cipher)){Cipher x=Cipher.getInstance("AES/GCM/NoPadding");x.init(Cipher.ENCRYPT_MODE,existing(k.alias(true)));byte[] proof=x.doFinal(new byte[0]);Arrays.fill(proof,(byte)0);}
 }
 static synchronized String readProfileText(Context c,Kind k,String profile,String cipher,String iv)throws Exception{
  verifyProfileEnvelope(c,k,profile,cipher,iv);byte[] b=decrypt(k,cipher,iv);try{return new String(b,StandardCharsets.UTF_8);}finally{Arrays.fill(b,(byte)0);}
 }
 /** Prove access to the actual bound key without decrypting a password just to reuse a session. */
 static synchronized void checkAccess(Context c,Kind k)throws Exception{
  SharedPreferences p=prefs(c);String value=p.getString(k.cipher,"");if(value.isEmpty()||p.getString(k.iv,"").isEmpty())throw new GeneralSecurityException("Missing credential");policy(c,value);
  if(bound(value)){Cipher x=Cipher.getInstance("AES/GCM/NoPadding");x.init(Cipher.ENCRYPT_MODE,existing(k.alias(true)));byte[] proof=x.doFinal(new byte[0]);Arrays.fill(proof,(byte)0);}
 }
 /** Stage all replacements, verify, then commit once. Old data and keys remain on any failure. */
 static synchronized void migrate(Context c,boolean downgrade,SharedPreferences.Editor ed)throws Exception{
  SharedPreferences p=prefs(c);boolean desired=protectedMode(c);
  for(String pre:VehicleProfiles.credentialPrefixes(p))for(Kind k:Kind.values()){
   String ck=pre+k.cipher,ik=pre+k.iv;if(!p.contains(ck)&&!p.contains(ik))continue;String value=p.getString(ck,""),iv=p.getString(ik,"");boolean target=SecretEnvelope.target(desired,bound(value),downgrade);
   if((target||bound(value))&&deviceLocked(c))throw new UserNotAuthenticatedException();
   if(modern(value)&&bound(value)==target){if(bound(value)){byte[] proof=decrypt(k,value,iv);Arrays.fill(proof,(byte)0);}continue;}
   byte[] plain=decrypt(k,value,iv);try{Encoded encoded=encrypt(c,k,target,plain);ed.putString(ck,encoded.cipher).putString(ik,encoded.iv);}finally{Arrays.fill(plain,(byte)0);}
  }
  if(!ed.commit())throw new GeneralSecurityException("Credential migration not committed");
  cleanup(c);
 }
 static synchronized void prepare(Context c)throws Exception{
  // Even an empty protected profile must establish a current Android authorization before new credentials are saved.
  if(protectedMode(c)){if(deviceLocked(c))throw new UserNotAuthenticatedException();Cipher proof=Cipher.getInstance("AES/GCM/NoPadding");try{proof.init(Cipher.ENCRYPT_MODE,key(c,Kind.HA,true));}catch(KeyPermanentlyInvalidatedException e){if(VehicleProfiles.anyCredential(prefs(c),Kind.HA))throw e;store().deleteEntry(Kind.HA.alias(true));proof.init(Cipher.ENCRYPT_MODE,key(c,Kind.HA,true));}byte[] bytes=proof.doFinal(new byte[0]);Arrays.fill(bytes,(byte)0);}
  migrate(c,false,prefs(c).edit());
 }
 static synchronized void cleanup(Context c){
  SharedPreferences p=prefs(c);boolean legacy=false;
  for(Kind k:Kind.values()){
   boolean unbound=false,bound=false,unknown=false;for(String pre:VehicleProfiles.credentialPrefixes(p)){if(!p.contains(pre+k.cipher)&&!p.contains(pre+k.iv))continue;String value=p.getString(pre+k.cipher,"");if(!modern(value)){legacy=true;unknown=true;}else if(bound(value))bound=true;else unbound=true;}
   if(!unknown&&(unbound||bound)){if(!unbound)try{store().deleteEntry(k.alias(false));}catch(Exception ignored){}if(!bound)try{store().deleteEntry(k.alias(true));}catch(Exception ignored){}}
  }
  if(!legacy)try{store().deleteEntry(LEGACY);}catch(Exception ignored){}
 }
 static synchronized void delete(Context c,Kind k){
  if(VehicleProfiles.anyCredential(prefs(c),k))return;
  try{KeyStore ks=store();ks.deleteEntry(k.alias(false));ks.deleteEntry(k.alias(true));}catch(Exception ignored){}
  cleanup(c);
 }
 static Intent systemPrompt(Context c){
  KeyguardManager k=c.getSystemService(KeyguardManager.class);return k==null?null:k.createConfirmDeviceCredentialIntent("RAK HA","Подтвердите блокировку Android для доступа к защищённым ключам");
 }
}
