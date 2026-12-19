package ru.rak.ha;

public class StarLineDiagnosticLogicChecks {
 static void require(boolean value,String label) { if(!value) throw new AssertionError(label); }
 public static void main(String[] args) {
  long now=1730000000000L;
  long sampleTs=1729999997L;
  StarLineTimerSnapshot zero=StarLineTimerSnapshot.of(0,true,sampleTs);
  require(zero.quality(now)==StarLineTimerSnapshot.Quality.OBSERVED,"zero is observed");
  require(zero.timer.longValue()==0L && Boolean.TRUE.equals(zero.active),"typed raw zero and true");
  require(zero.export(now).equals("StarLine · исходные поля\\nr_start_timer: 0\\nr_start: true\\nstate.ts: 1729999997\\nСтатус: получено".replace("\\n","\n")),"only a whitelisted export");
  require(zero.quality(now+121000)==StarLineTimerSnapshot.Quality.EXPIRED,"old has separate quality");
  require(StarLineTimerSnapshot.of(1,false,now/1000+31).quality(now)==StarLineTimerSnapshot.Quality.MISSING,"future timestamp is invalid");
  require(StarLineTimerSnapshot.of("45",true,sampleTs).quality(now)==StarLineTimerSnapshot.Quality.MISSING,"string is not raw integer");
  require(StarLineTimerSnapshot.of(-1,true,sampleTs).timer==null,"no negative timer");
  require(StarLineTimerSnapshot.of(12.5,true,sampleTs).timer==null,"no fractional timer");
  require(StarLineTimerSnapshot.of(true,true,sampleTs).timer==null,"no boolean timer");
  require(StarLineTimerSnapshot.of(45,0,sampleTs).active==null,"no coercion of start flag");
  require(StarLineTimerSnapshot.of(45,false,sampleTs).active==Boolean.FALSE,"explicit false not missing");
  require(StarLineTimerSnapshot.of(45,false,null).stamp==null,"no fabricated timestamp");
  require(StarLineTimerSnapshot.of(null,null,null).export(now).contains("нет данных"),"unavailable meaningful");
  require(StarLineTimerSnapshot.sameBinding("profile-epoch","plate-a","profile-epoch","plate-a"),"current scoped");
  require(!StarLineTimerSnapshot.sameBinding("profile-epoch","plate-a","changed","plate-a"),"profile changed");
  require(!StarLineTimerSnapshot.sameBinding("profile-epoch","plate-a","profile-epoch","plate-b"),"car changed");
  require(!StarLineTimerSnapshot.sameBinding("profile-epoch","plate-a","profile-epoch",""),"signout or vehicle absent");
  System.out.println("PASS: StarLine timer quality, export, and binding");
 }
}

