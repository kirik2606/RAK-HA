package ru.rak.ha;

import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/** One authenticated session. Cache observations are not physical command confirmations. */
final class TecelCacheReads {
 static final long WINDOW_MS=10000;
 private final Map<String,Long> last=new HashMap<>(), wallAt=new HashMap<>();
 // A new Watch may also replay cached data. It is not a cache RPC and
 // must not spend a cache-read quota, imply a pending RPC or delay the +5/+15 plan.
 private final Map<String,Long> watchAt=new HashMap<>(),watchWall=new HashMap<>();
 void watchReplay(String id,long elapsed,long wall){watchAt.put(id,elapsed);watchWall.put(id,wall);}
 boolean replayWindow(String id,long now){long at=watchAt.getOrDefault(id,-1L);
  return inWindow(id,now)||(at>=0&&now>=at&&now-at<WINDOW_MS);}
 private final Map<String,Map<String,Long>> source=new HashMap<>();
 private final Map<String,Long> pending=new HashMap<>();
 private final Set<String> failed=new HashSet<>();
 void request(String id,long elapsed,long wall){last.put(id,elapsed);wallAt.put(id,wall);pending.put(id,elapsed);failed.remove(id);}
 long nextAllowed(String id){Long t=last.get(id);return t==null?0:t+WINDOW_MS;}
 boolean joinable(String id,long now){return inWindow(id,now)&&!failed.contains(id);}
 boolean complete(String id,long elapsed,boolean ok){
  Long active=pending.get(id);if(active==null||active.longValue()!=elapsed)return false;
  pending.remove(id);if(!ok)failed.add(id);return true;
 }
 long floor(String id){return Math.max(wallAt.getOrDefault(id,0L),watchWall.getOrDefault(id,0L));}
 boolean inWindow(String id,long now){Long at=last.get(id);return at!=null&&now>=at&&now-at<WINDOW_MS;}
 boolean requested(String id){return last.containsKey(id);}
 void field(String id,String key,long at,long wall){
  source.computeIfAbsent(id,k->new HashMap<>()).put(key,at>0&&at<=wall?at:0L);
 }
 boolean blocksProof(String id,String key,long started,long sentWall){
  long at=Math.max(last.getOrDefault(id,-1L),watchAt.getOrDefault(id,-1L));if(at<0||started-at>=WINDOW_MS)return false;
  Map<String,Long> fields=source.get(id);
  return sentWall<=0||fields==null||fields.getOrDefault(key,0L)<=sentWall;
 }
}
