package ru.rak.ha;

import java.math.BigDecimal;
import java.util.*;

/** Display-only transforms of recorded HA samples. No interpolation or persistence. */
final class HistoryLogic {
 static String nativeUnit(String key){switch(key){case "odometer":return "km";case "battery_voltage":return "V";case "fuel_level":return "L";case "rpm":return "RPM";case "temperature":case "outside_temperature":case "engine_temperature":return "°C";case "speed":case "gnss_speed":return "km/h";case "gsm_level":return "%";case "altitude":return "m";case "latitude":case "longitude":case "azimuth":return "°";default:return "";}}
 static final class Point {
  final long time; final int nanosWithinMillis; final String state,unit;final boolean synthetic,textual;
  Point(long t,String s,String u){this(t,s,u,false);}
  Point(long t,String s,String u,boolean synthetic){this(t,s,u,synthetic,false);}
  Point(long t,String s,String u,boolean synthetic,boolean textual){this(t,s,u,synthetic,textual,0);}
  Point(long t,String s,String u,boolean synthetic,boolean textual,int nanos){time=t;nanosWithinMillis=nanos;state=s==null?"":s;unit=u==null?"":u;this.synthetic=synthetic;this.textual=textual;}
  BigDecimal number(){if(textual)return null;try{BigDecimal n=new BigDecimal(state);return Double.isFinite(n.doubleValue())?n:null;}catch(RuntimeException e){return null;}}
  boolean known(){return !state.isEmpty()&&!Arrays.asList("unknown","unavailable","null").contains(state.toLowerCase(Locale.ROOT));}
 }
 static boolean equal(Point a,Point b){BigDecimal x=a.number(),y=b.number();return x!=null&&y!=null&&a.unit.equals(b.unit)&&x.compareTo(y)==0;}
 static List<Point> compress(List<Point> input){
  ArrayList<Point> out=new ArrayList<>();int i=0;
  while(i<input.size()){
   Point first=input.get(i);int j=i+1;
   while(j<input.size()&&input.get(j).time>input.get(j-1).time&&equal(first,input.get(j)))j++;
   out.add(first);if(j>i+1)out.add(input.get(j-1));i=j;
  }return out;
 }
 /** One bucket per selected interval; empty/unknown buckets remain gaps.
  * HA state is held until the next sample, bounded by the bucket. No extrapolation before first sample. */
 static final class Bucket {
  final long from,to; double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY,weighted=0,weight=0,last;
  int count;boolean gap;
  Bucket(long from,long to){this.from=from;this.to=to;}
  void add(double n,long duration){min=Math.min(min,n);max=Math.max(max,n);last=n;count++;if(duration>0){weighted+=n*duration;weight+=duration;}}
  double mean(){return weight>0?weighted/weight:last;}
 }
 static List<Bucket> aggregate(List<Point> input,long start,long end,int days,java.time.ZoneId zone){
  ArrayList<Bucket> out=new ArrayList<>();long from=start;
  while(from<end&&out.size()<(days==1?25:days)){
   long next=days==1?from+3600000L:java.time.Instant.ofEpochMilli(from).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
   long to=Math.min(end,next);if(to<=from)break;out.add(new Bucket(from,to));from=to;
  }
  int j=0;for(int i=0;i<input.size()&&j<out.size();i++){
   Point point=input.get(i);if(point.time>end)break;
   long until=i+1<input.size()?Math.min(end,input.get(i+1).time):end;
   if(until<start)continue;
   long cursor=Math.max(start,point.time);BigDecimal n=point.number();
   while(j+1<out.size()&&cursor>=out.get(j).to)j++;
   for(int k=j;k<out.size();k++){
    Bucket b=out.get(k);long a=Math.max(cursor,b.from),z=Math.min(until,b.to);
    if(z>a||point.time>=b.from&&point.time<b.to&&point.time==until||point.time==end&&b.to==end){
     if(n==null)b.gap=true;else b.add(n.doubleValue(),Math.max(0,z-a));
    }
    if(until<=b.to)break;
   }
  }
  return out;
 }
 /** Sequential covered range, never extrapolate into an unrequested interval. */
 static final class Batch {
  static final long MIN_CHUNK=15*60*1000L;
  static final int LIMIT=150000;
  final long start,end;long cursor,chunk;int size;boolean limited;final Map<String,List<Point>> data=new LinkedHashMap<>();
  Batch(long start,long end,int days,List<String> ids){this.start=start;this.end=end;cursor=start;chunk=(days==1?6:24)*3600000L;for(String id:ids)data.put(id,new ArrayList<>());}
  long next(){return Math.min(end,cursor+chunk);}
  boolean complete(){return cursor>=end;}
  int percent(){return (int)Math.min(100,(cursor-start)*100/Math.max(1,end-start));}
  boolean split(){if(next()-cursor<=MIN_CHUNK)return false;chunk=Math.max(MIN_CHUNK,(next()-cursor)/2);return true;}
  Map<String,Point> anchors(){
   Map<String,Point> result=new LinkedHashMap<>();
   for(Map.Entry<String,List<Point>> e:data.entrySet())if(!e.getValue().isEmpty()){
    Point p=e.getValue().get(e.getValue().size()-1);if(!p.synthetic&&p.known()&&p.time<cursor)result.put(e.getKey(),p);
   }
   return result;
  }
  boolean accept(Map<String,List<Point>> part,long from,long to){return accept(part,from,to,Collections.emptySet());}
  boolean accept(Map<String,List<Point>> part,long from,long to,Set<String> matchedAnchors){
   if(from!=cursor||to<=from||to>end)return false;
   Map<String,List<Point>> pending=new LinkedHashMap<>();int added=0;
   for(Map.Entry<String,List<Point>> entry:data.entrySet()){
    List<Point> current=entry.getValue(),incoming=part.getOrDefault(entry.getKey(),Collections.emptyList());ArrayList<Point> extra=new ArrayList<>();Point prev=current.isEmpty()?null:current.get(current.size()-1);
    if(from!=start&&prev!=null&&prev.known()&&prev.time<from&&!matchedAnchors.contains(entry.getKey())){prev=new Point(from,"unknown",prev.unit,true);extra.add(prev);}
    // Initial state supplied by Recorder establishes continuity, but is not a new event.
    for(Point point:incoming){
     if(point.time>to)continue;
     if(point.time<from&&from!=start){if(prev!=null&&sameState(prev,point))continue;point=new Point(from,point.state,point.unit,true,point.textual);}
     if(prev!=null&&(point.time<prev.time||sameState(prev,point)&&(point.time==prev.time||point.time==from&&from!=start)))continue;
     extra.add(point);prev=point;
    }
    // Matching the previous archive row joins the recorded HA state, never a new observation.
    // Empty/unavailable windows with no matching row keep the gap inserted above.
    added+=extra.size();if(size+added>LIMIT)return false;pending.put(entry.getKey(),extra);
   }
   for(Map.Entry<String,List<Point>> e:pending.entrySet())data.get(e.getKey()).addAll(e.getValue());size+=added;cursor=to;return true;
  }
 }
 static boolean sameState(Point a,Point b){return a.unit.equals(b.unit)&&(a.state.equals(b.state)||equal(a,b));}
 static final class Event {
  final long time;final boolean engine,on;
  Event(long t,boolean e,boolean v){time=t;engine=e;on=v;}
 }
 static List<Event> transitions(List<Point> input,boolean engine){
  ArrayList<Event> out=new ArrayList<>();int before=-1;long previous=Long.MIN_VALUE;String previousUnit=null;
  for(Point p:input){
   int next=-1;
   if(engine){BigDecimal n=p.number();if(n!=null&&n.signum()>=0)next=n.signum()>0?1:0;}
   else if("on".equals(p.state))next=1;else if("off".equals(p.state))next=0;
   if(!p.synthetic&&before>=0&&next>=0&&before!=next&&p.time>previous&&(!engine||p.unit.equals(previousUnit)))out.add(new Event(p.time,engine,next==1));
   before=next;previous=p.time;previousUnit=p.unit;
  }return out;
 }
}
