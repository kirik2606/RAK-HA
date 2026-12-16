package ru.rak.ha;
/** Semantic link colors, intentionally independent of the selected theme/accent. */
final class LinkStatus {
 static final int OFFLINE=0xffe34d4d, CONNECTING=0xffe5b728, ONLINE=0xff27b765;
 static int color(boolean ready,boolean connecting,boolean initialData,boolean fresh,String connection){
  if(ready&&fresh&&"on".equals(connection))return ONLINE;
  if((!ready&&connecting)||(ready&&initialData&&!"off".equals(connection)))return CONNECTING;
  return OFFLINE;
 }
 static boolean recentClosedSession(long observed,long now){return observed>0&&now>=observed&&now-observed<120000L;}
 static String label(int color){return color==ONLINE?"На связи":color==CONNECTING?"Подключение":"Нет подтверждённой связи";}
}
