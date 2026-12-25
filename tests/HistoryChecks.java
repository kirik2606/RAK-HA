package ru.rak.ha;
import java.util.*;
public final class HistoryChecks {
 static HistoryLogic.Point p(long t,String s,String u){return new HistoryLogic.Point(t,s,u);}
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  List<HistoryLogic.Point> raw=Arrays.asList(p(1,"12","V"),p(2,"12.1","V"),p(3,"12.10","V"),p(4,"12.1","V"),p(5,"12.2","V"));
  List<HistoryLogic.Point> c=HistoryLogic.compress(raw);check(c.size()==4&&c.get(1).time==2&&c.get(2).time==4);
  check(HistoryLogic.compress(Arrays.asList(p(1,"1","V"),p(2,"unknown","V"),p(3,"1","V"))).size()==3);
  check(HistoryLogic.compress(Arrays.asList(p(1,"1","V"),p(2,"1","mV"),p(3,"1","V"))).size()==3);
  check(HistoryLogic.compress(Arrays.asList(p(1,"1.00001","V"),p(2,"1.00002","V"),p(3,"1.00001","V"))).size()==3);
  List<HistoryLogic.Event> e=HistoryLogic.transitions(Arrays.asList(p(1,"0","rpm"),p(2,"800","rpm"),p(3,"900","rpm"),p(4,"unknown","rpm"),p(5,"0","rpm"),p(6,"800","rpm"),p(7,"0","rpm")),true);check(e.size()==3&&e.get(0).time==2&&e.get(1).time==6&&e.get(2).time==7);
  check(HistoryLogic.transitions(Arrays.asList(p(1,"unknown",""),p(2,"on",""),p(3,"off","")),false).size()==1);
  List<HistoryLogic.Bucket> buckets=HistoryLogic.aggregate(Arrays.asList(p(0,"10","V"),p(900000,"14","V"),p(1800000,"14","V"),p(7200000,"20","V")),0,86400000,1,java.time.ZoneId.of("UTC"));
  check(buckets.size()==24&&buckets.get(0).count==3&&buckets.get(0).min==10&&buckets.get(0).max==14&&buckets.get(1).count>0&&buckets.get(1).mean()==14&&buckets.get(2).mean()==20);
  check(Math.abs(buckets.get(0).mean()-13)<0.001);
  List<HistoryLogic.Bucket> gaps=HistoryLogic.aggregate(Arrays.asList(p(-100,"12","V"),p(3600000,"unknown","V"),p(10800000,"13","V")),0,86400000,1,java.time.ZoneId.of("UTC"));
  check(gaps.get(0).mean()==12&&gaps.get(1).count==0&&gaps.get(2).count==0&&gaps.get(3).mean()==13);
  HistoryLogic.Batch b=new HistoryLogic.Batch(0,86400000L,1,Collections.singletonList("s"));
  long first=b.next();check(first==21600000L&&b.percent()==0);Map<String,List<HistoryLogic.Point>> part=new HashMap<>();part.put("s",Arrays.asList(p(0,"12","V"),p(first,"13","V")));check(b.accept(part,0,first)&&b.percent()==25);
  long second=b.next();part.put("s",Arrays.asList(p(first,"13","V"),p(first+1,"14","V")));check(b.accept(part,first,second)&&b.data.get("s").size()==3&&b.percent()==50);
  check(!b.accept(part,first,second));check(b.split()&&b.next()-b.cursor==10800000L);check(b.accept(Collections.emptyMap(),b.cursor,b.next()));check(b.data.get("s").get(3).synthetic&&!b.data.get("s").get(3).known());
  // Same actual Recorder anchor across a partition is not a new sample. An unverified
  // result must never acquire continuity merely because the HTTP request succeeded.
  Map<String,List<HistoryLogic.Point>> stable=Collections.singletonMap("s",Collections.singletonList(p(3,"12","V")));
  HistoryLogic.Batch joined=new HistoryLogic.Batch(0,30,1,Collections.singletonList("s"));
  check(joined.accept(stable,0,10)&&joined.anchors().get("s").time==3);
  check(joined.accept(Collections.emptyMap(),10,20,Collections.singleton("s"))&&joined.data.get("s").size()==1);
  check(joined.accept(Collections.emptyMap(),20,30,Collections.emptySet())&&joined.data.get("s").size()==2&&joined.anchors().isEmpty());
  List<HistoryLogic.Event> synthetic=HistoryLogic.transitions(Arrays.asList(p(0,"off",""),new HistoryLogic.Point(1,"on","",true),p(2,"off","")),false);check(synthetic.size()==1&&synthetic.get(0).time==2);
  System.out.println("History checks passed");
 }
}
