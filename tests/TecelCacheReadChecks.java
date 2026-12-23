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
  System.out.println("Tecel cache identity/physical evidence checks: OK");
 }
}
