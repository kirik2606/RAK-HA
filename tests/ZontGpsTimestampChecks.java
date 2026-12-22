package ru.rak.ha;
import java.util.Collections;
/** Genuine unmodified field clock seam: fails on 5.4.17; fabricated data only. */
public final class ZontGpsTimestampChecks {
 public static void main(String[] ignored)throws Exception{
  long sample=1800000000000L,received=sample+30000L;
  DirectCloudModel.Vehicle v=new DirectCloudModel.Vehicle("17","Synthetic",
   DirectCloudModel.obj("geo",DirectCloudModel.obj("lat",-31.0,"lon",122.0),"provider_gps_at",sample),Collections.emptySet());
  for(String field:new String[]{"latitude","longitude"})if(DirectCloudModel.measuredAt(v,"zont",field,received)!=sample)
   throw new AssertionError("ZONT point was re-dated to receipt for "+field);
 }
}
