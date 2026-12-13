package ru.rak.ha;
/** Pure helpers for bounded update operations and validated version-specific paths. */
final class UpdatePolicy {
 static final long OPERATION_MS=150000L, UI_WAIT_MS=180000L;
 static boolean version(String value){return value!=null&&value.matches("[0-9]{1,6}(\\.[0-9]{1,6}){1,3}");}
 static boolean candidate(String value){return value!=null&&value.matches("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}-rc\\.[1-9][0-9]{0,5}");}
 static int compare(String a,String b){if(!version(a)||!version(b)&&!candidate(b))return 0;boolean rc=candidate(b);String base=rc?b.substring(0,b.indexOf("-rc.")):b;String[] aa=a.split("\\."),bb=base.split("\\.");for(int i=0;i<Math.max(aa.length,bb.length);i++){int x=i<aa.length?Integer.parseInt(aa[i]):0,y=i<bb.length?Integer.parseInt(bb[i]):0;if(x!=y)return Integer.compare(x,y);}return rc?1:0;}
 static boolean expired(long started,long now){return started<=0||now<started||now-started>=UI_WAIT_MS;}
 static int percent(long bytes,long total){return total<=0?-1:(int)Math.min(100,Math.max(0,100.0*bytes/total));}
 static long remaining(long deadline,long now){return Math.max(0,deadline-now);}
}
