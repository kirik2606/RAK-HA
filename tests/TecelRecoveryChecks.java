package ru.rak.ha;

/** Fixed-clock release regressions. All observations synthetic; no provider or command calls. */
public final class TecelRecoveryChecks {
 static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
 static final long NOW=1_800_000_000_000L;
 static Object create(Class<?> enclosing,String type)throws Exception{
  try{return Class.forName(enclosing.getName()+"$"+type).getDeclaredConstructor().newInstance();}
  catch(ClassNotFoundException baseline){return null;}
 }
 static void deferred(Object r,long now)throws Exception{
  if(r!=null)r.getClass().getDeclaredMethod("deferred",long.class).invoke(r,now);
 }
 static boolean retry(Object r,long now,boolean eligible,boolean fresh,boolean manual)throws Exception{
  return r!=null&&(Boolean)r.getClass().getDeclaredMethod("retry",long.class,boolean.class,boolean.class,boolean.class)
    .invoke(r,now,eligible,fresh,manual);
 }
 static void startFrame(Object hint,long now,boolean eligible,boolean missing,long at)throws Exception{
  if(hint!=null)hint.getClass().getDeclaredMethod("accept",long.class,boolean.class,boolean.class,long.class).invoke(hint,now,eligible,missing,at);
 }
 static boolean start(Object hint,long wall,boolean eligible)throws Exception{
  return hint!=null&&(Boolean)hint.getClass().getDeclaredMethod("available",long.class,boolean.class).invoke(hint,wall,eligible);
 }
 public static void main(String[] args)throws Exception{
  if("refresh".equals(args[0])){
   Object r=create(HaVehicleRefresh.class,"DeferredTecel");
   require(!retry(r,20_000,true,false,false),"successful/unavailable/manual-only paths never arm a cold retry");
   deferred(r,1_000);
   require(!retry(r,10_999,true,false,false),"must respect ten-second server allowance");
   require(retry(r,12_000,true,false,false),"cold Tecel DEFERRED needs one bounded read after budget release");
   deferred(r,12_500);
   require(!retry(r,24_000,true,false,false),"second deferral must not loop");
   for(int condition=0;condition<3;condition++){
    Object canceled=create(HaVehicleRefresh.class,"DeferredTecel");
    deferred(canceled,1_000);
    require(!retry(canceled,7_000,condition!=0,condition==1,condition==2),"cancel during wait on scope/permission, fresh data, or explicit Pull");
    require(!retry(canceled,12_000,true,false,false),"canceled retry cannot revive");
   }
   Object late=create(HaVehicleRefresh.class,"DeferredTecel");
   deferred(late,1_000);
   require(!retry(late,40_000,true,false,false),"does not execute after its bounded deadline");
  }else if("start".equals(args[0])){
   Object hint=create(HaVehicleLink.class,"StartHint");
   startFrame(hint,NOW,true,false,NOW-35_000);
   startFrame(hint,NOW+1_000,true,true,0);
   require(start(hint,NOW+84_999,true),"empty authenticated HA read does not gray current Start before original expiry");
   require(!start(hint,NOW+85_000,true),"reading or repainting must never extend the original timestamp");
   startFrame(hint,NOW+90_000,true,false,NOW+89_000);
   startFrame(hint,NOW+91_000,true,false,0);
   require(!start(hint,NOW+92_000,true),"explicit but unusable/contradictory sample clears");
   startFrame(hint,NOW+93_000,true,false,NOW+89_000);
   require(!start(hint,NOW+94_000,true),"older replay cannot restore a cleared hint");
   startFrame(hint,NOW+96_000,true,false,NOW+95_000);
   require(!start(hint,NOW+97_000,false),"fresh proof is insufficient without current server Start permission");
   startFrame(hint,NOW+98_000,false,true,0);
   require(!start(hint,NOW+99_000,true),"permission revocation invalidates retained proof");
   Object foreign=create(HaVehicleLink.class,"StartHint");
   require(!start(foreign,NOW+96_000,true),"another scope starts empty");
   startFrame(foreign,NOW,true,false,NOW+1);
   require(!start(foreign,NOW+10,true),"future timestamps are never used");
  }else throw new AssertionError("unknown scenario");
  System.out.println("TECEL_RECOVERY_"+args[0]+"_OK");
 }
}
