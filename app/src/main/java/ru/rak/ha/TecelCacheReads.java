package ru.rak.ha;

import java.util.HashMap;
import java.util.Map;

/** One authenticated session. Cache observations are not physical command confirmations. */
final class TecelCacheReads {
 static final long WINDOW_MS=10000;
 private final Map<String,Long> last=new HashMap<>(), wallAt=new HashMap<>();
 private final Map<String,Map<String,Long>> source=new HashMap<>();
 void request(String id,long elapsed,long wall){last.put(id,elapsed);wallAt.put(id,wall);}
 long floor(String id){return wallAt.getOrDefault(id,0L);}
 boolean inWindow(String id,long now){Long at=last.get(id);return at!=null&&now>=at&&now-at<WINDOW_MS;}
 boolean requested(String id){return last.containsKey(id);}
 void field(String id,String key,long at,long wall){
  source.computeIfAbsent(id,k->new HashMap<>()).put(key,at>0&&at<=wall?at:0L);
 }
 boolean blocksProof(String id,String key,long started,long sentWall){
  Long at=last.get(id);if(at==null||started-at>=WINDOW_MS)return false;
  Map<String,Long> fields=source.get(id);
  return sentWall<=0||fields==null||fields.getOrDefault(key,0L)<=sentWall;
 }
}
