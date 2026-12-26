package ru.rak.ha;
import android.os.Handler;
import android.os.SystemClock;
import okhttp3.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/** Foreground-only push stream, HTTP remains the bounded recovery path. */
final class PandoraLiveSocket implements AutoCloseable {
 private static final OkHttpClient WS=DirectCloudApi.HTTP.newBuilder().callTimeout(0,TimeUnit.MILLISECONDS).readTimeout(0,TimeUnit.MILLISECONDS).pingInterval(15,TimeUnit.SECONDS).build();
 private final DirectCloudApi api;private final Handler ui;private final String device;private final BooleanSupplier current;private final Consumer<DirectCloudModel.Vehicle> data;private final Runnable lost,auth;private final LongConsumer neutralNotice;
 private WebSocket socket;private boolean closed;private long lastFrame;private long retryMs=5000;
 private final Runnable reconnect=this::start,watch=this::watch;
 PandoraLiveSocket(DirectCloudApi api,Handler ui,String device,BooleanSupplier current,Consumer<DirectCloudModel.Vehicle> data,Runnable lost,Runnable auth,LongConsumer neutralNotice){this.api=api;this.ui=ui;this.device=device;this.current=current;this.data=data;this.lost=lost;this.auth=auth;this.neutralNotice=neutralNotice;}
 void start(){
  if(closed||!current.getAsBoolean()||socket!=null)return;
  long cooldown=DirectCloudApi.cooldown(api.provider);if(cooldown>0){ui.postDelayed(reconnect,cooldown);return;}
  try{
   Request req=new Request.Builder().url(DirectCloudApi.url(DirectCloudApi.PANDORA_API,"api/v5/updates/ws","access_token",DirectCloudApi.secret(api.credentials,"token"))).build();
   lastFrame=SystemClock.elapsedRealtime();
   socket=WS.newWebSocket(req,new WebSocketListener(){
    @Override public void onOpen(WebSocket ws,Response response){ui.post(()->{if(!valid(ws)){ws.cancel();return;}lastFrame=SystemClock.elapsedRealtime();});}
    @Override public void onMessage(WebSocket ws,String text){if(text.length()>262144){ws.cancel();return;}long received=SystemClock.elapsedRealtime();ui.post(()->{
     if(!valid(ws))return;lastFrame=SystemClock.elapsedRealtime();
     try{org.json.JSONObject frame=new org.json.JSONObject(text);if("command".equals(frame.optString("type"))){org.json.JSONObject detail=frame.optJSONObject("data");if(detail!=null&&device.equals(DirectCloudModel.id(detail.opt("dev_id"))))android.util.Log.d("RAK-Pandora","Command result frame received");if(PandoraNeutralNotice.streamReport(frame,device))neutralNotice.accept(received);return;}DirectCloudModel.Vehicle v=api.pushPandora(device,text);if(v!=null){retryMs=5000;data.accept(v);}}catch(Exception ignored){}
    });}
    @Override public void onClosing(WebSocket ws,int code,String reason){ws.close(1000,null);ui.post(()->failed(ws,0,0));}
    @Override public void onClosed(WebSocket ws,int code,String reason){ui.post(()->failed(ws,0,0));}
    @Override public void onFailure(WebSocket ws,Throwable error,Response response){
     int code=response==null?0:response.code();long wait=code==429?DirectCloudApi.retryAfter(response.header("Retry-After")):0;
     ui.post(()->failed(ws,code,wait));
    }
   });
   ui.removeCallbacks(watch);ui.postDelayed(watch,15000);
  }catch(DirectCloudApi.Failure e){if(e.auth)auth.run();else again();}
 }
 private boolean valid(WebSocket ws){return !closed&&current.getAsBoolean()&&ws==socket;}
 private void watch(){if(closed||!current.getAsBoolean())return;if(socket!=null&&SystemClock.elapsedRealtime()-lastFrame>=180000){failed(socket,0,0);return;}ui.postDelayed(watch,15000);}
 private void failed(WebSocket ws,int code,long wait){
  if(!valid(ws))return;socket=null;ws.cancel();ui.removeCallbacks(watch);
  if(code==401||code==403){close();auth.run();return;}
  if(code==429)api.limit(wait);lost.run();again();
 }
 private void again(){if(closed||!current.getAsBoolean())return;ui.removeCallbacks(reconnect);ui.postDelayed(reconnect,Math.max(retryMs,DirectCloudApi.cooldown(api.provider)));retryMs=Math.min(120000,retryMs*2);}
 @Override public void close(){closed=true;ui.removeCallbacks(reconnect);ui.removeCallbacks(watch);WebSocket ws=socket;socket=null;if(ws!=null)ws.cancel();}
}
