package ru.rak.ha;
import org.json.JSONObject;
/** Ordering within a single authorization-scoped display, never for command proof. */
final class DisplayFieldOrder {
 static boolean older(JSONObject incoming,JSONObject remembered){
  if(incoming==null||remembered==null)return false;
  long previous=VehicleSafety.observedMillis(remembered.optString("last_updated",""));
  long next=VehicleSafety.observedMillis(incoming.optString("last_updated",""));
  return previous>0&&next<previous;
 }
}
