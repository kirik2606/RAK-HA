package ru.rak.ha;
public final class TecelCacheReadChecks {
 static void check(boolean yes){if(!yes)throw new AssertionError();}
 public static void main(String[] args){
  TecelCacheReads r=new TecelCacheReads();
  check(!r.blocksProof("A","guard",1000,190000L));r.request("A",1200,190010L); check(r.floor("A")==190010L&&r.floor("B")==0);
  check(r.inWindow("A",1500)&&!r.inWindow("B",1500));check(r.blocksProof("A","guard",1000,190000L));
  r.field("A","guard",189000,195000);check(r.blocksProof("A","guard",1000,190000));
  r.field("B","guard",192000,195000);check(r.blocksProof("A","guard",1000,190000));
  r.field("A","rpm",192000,195000);check(r.blocksProof("A","guard",1000,190000));
  r.field("A","guard",191000,195000);check(!r.blocksProof("A","guard",1000,190000));
  r.field("A","guard",204000,195000);check(r.blocksProof("A","guard",1000,190000));
  check(!r.inWindow("A",13000));check(!r.blocksProof("A","guard",15000,195000));
  // Joining a read for A may not suppress B or report a known failure as success.
  r.request("A",20000,210000);check(r.joinable("A",20001)&&!r.inWindow("B",20001));
  r.request("B",20001,210001);check(r.joinable("A",20002)&&r.joinable("B",20002));
  check(r.complete("A",20000,false)&&!r.joinable("A",20003)&&r.joinable("B",20003));
  check(!r.complete("A",20000,true)&&r.complete("B",20001,true)&&r.joinable("B",20004));
  r.request("A",30000,220000);check(!r.complete("A",20000,false)&&r.joinable("A",30001));
  check(r.complete("A",30000,true)&&!r.complete("A",30000,false));
  // Watch's implicit replay has the same evidence fence, but does not touch actual read budgets/lifetimes.
  r.watchReplay("W",10000,50000L);
  check(r.replayWindow("W",10001)&&!r.inWindow("W",10001)&&!r.requested("W")&&!r.joinable("W",10001));
  check(r.nextAllowed("W")==0&&r.floor("W")==50000L&&r.blocksProof("W","guard",10001,50001));
  r.field("W","guard",50002,50002);check(!r.blocksProof("W","guard",10001,50001));
  check(!r.replayWindow("W",20000)&&!r.replayWindow("X",10001)&&!r.blocksProof("X","guard",10001,50001));
  System.out.println("Tecel cache identity/physical evidence checks: OK");
 }
}
