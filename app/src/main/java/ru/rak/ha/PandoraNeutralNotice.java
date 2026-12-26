package ru.rak.ha;

import java.io.IOException;
import org.json.JSONObject;

/** Known manufacturer Start refusal. A WS report has no attempt ID, so it
 * cannot settle an attempt, change vehicle state or disable a future action. */
final class PandoraNeutralNotice {
 static final String HTTP_DETAIL="Pandora отклонила автозапуск: нейтраль не подготовлена";
 static final String WAIT_DETAIL="Pandora сообщила: не установлена программная нейтраль. Не удалось связать сообщение с текущей попыткой. Проверьте автомобиль перед повторной командой.";
 static final class Refusal extends IOException { Refusal(){super(HTTP_DETAIL);} }
 private PandoraNeutralNotice(){}
 private static boolean start(String action){return "autolaunch_on".equals(action);}
 private static boolean four(Object code){return (code instanceof Integer||code instanceof Long)&&((Number)code).longValue()==4;}
 static boolean streamReport(JSONObject frame,String device){
  if(frame==null||device==null||device.isEmpty()||!"command".equals(frame.opt("type")))return false;
  JSONObject data=frame.optJSONObject("data");
  return data!=null&&device.equals(DirectCloudModel.id(data.opt("dev_id")))&&four(data.opt("command"))&&four(data.opt("result"));
 }
 // A monotonic client receipt time bounds an *unlinked* report. It does not
 // authenticate when the vehicle produced it: this stream is account-wide.
 static boolean withinStart(String action,String actionDevice,String selected,int session,int currentSession,long sent,long received,long now,long deadline){
  return start(action)&&selected!=null&&!selected.isEmpty()&&selected.equals(actionDevice)&&session==currentSession&&sent>0&&received>sent&&received<=now&&now<deadline;
 }
 // Only the directly returned error text may identify the current POST's
 // refusal. Do not treat an unverified HTTP result number or a generic failure
 // as a neutral error, and never apply the Start text to Extend (same wire code).
 static boolean explicitPostRefusal(JSONObject reply,String device,String action){
  if(reply==null||!start(action)||device==null||device.isEmpty()||!"error".equals(reply.opt("status")))return false;
  for(String key:new String[]{"id","dev_id","device_id"})
   if(reply.has(key)&&!device.equals(DirectCloudModel.id(reply.opt(key))))return false;
  if(reply.has("command")&&!four(reply.opt("command")))return false;
  if(reply.has("action_result"))return false; // Do not infer mixed reply semantics.
  Object text=reply.opt("error_text");
  return "Невозможно запустить двигатель. Не установлена нейтраль/ программная нейтраль".equals(text)
      ||"Cannot start engine. Programmable neutral/P position was not set up.".equals(text);
 }
}
