package ru.rak.ha;
/** Semantic link colors, intentionally independent of the selected theme/accent. */
final class LinkStatus {
 static final int OFFLINE=0xffe34d4d, CONNECTING=0xffe5b728, ONLINE=0xff27b765;
 static int color(boolean ready,boolean connecting,boolean initialData,boolean fresh,String connection){
  if(ready&&fresh&&"on".equals(connection))return ONLINE;
  if((!ready&&connecting)||(ready&&initialData&&!"off".equals(connection)))return CONNECTING;
  return OFFLINE;
 }
 static int cloudColor(boolean ready,boolean connecting){return ready?ONLINE:connecting?CONNECTING:OFFLINE;}
 static String sessionLabel(String connection){return "on".equals(connection)?"Сессия авто активна":"off".equals(connection)?"Сессия авто неактивна":"Статус сессии неизвестен";}
 static boolean observationRecent(long at,long now){return at>0&&now>=at&&now-at<120000L;}
 static String cloudLabel(String source,int color){return color==ONLINE?source+" подключён":color==CONNECTING?"Подключение…":"Нет связи с сервером";}
 static boolean recentClosedSession(long observed,long now){return observed>0&&now>=observed&&now-observed<120000L;}
 /** One initial observation window per foreground subscription, not periodic polling. */
 static final class InitialObservation {
  static final long RETRY_DELAY_MS=6000L,WINDOW_MS=15000L;
  long acknowledgedAt=-1;boolean consumed,connectedSeen;String state="";
  void acknowledge(long now){if(acknowledgedAt<0)acknowledgedAt=now;}
  void observe(String raw){
   if("Connected".equals(raw))connectedSeen=true;
   state=raw==null?"":raw;
  }
  boolean pending(long now){
   if(acknowledgedAt<0)return true;
   return !connectedSeen&&!"ConnectFailed".equals(state)&&now>=acknowledgedAt&&now-acknowledgedAt<WINDOW_MS;
  }
  boolean consumeRetry(long now,boolean eligible){
   if(consumed||acknowledgedAt<0||now<acknowledgedAt||now-acknowledgedAt<RETRY_DELAY_MS)return false;
   consumed=true;
   return eligible&&!connectedSeen&&now-acknowledgedAt<WINDOW_MS&&(state.isEmpty()||"Disconnected".equals(state));
  }
  void manualRefresh(){consumed=true;}
 }
 static String label(int color){return color==ONLINE?"На связи":color==CONNECTING?"Подключение":"Нет подтверждённой связи";}
}
