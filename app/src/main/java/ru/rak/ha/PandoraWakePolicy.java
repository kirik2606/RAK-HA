package ru.rak.ha;

/** A foreground/manual intent is independent of the POST delivery result. */
final class PandoraWakePolicy {
 enum Outcome { SKIPPED, ACCEPTED, REJECTED, UNCERTAIN }
 private int requested=1, completed;
 synchronized void request(){requested++;}
 synchronized int pending(){return requested==completed?0:requested;}
 synchronized void complete(int generation){if(generation==requested)completed=generation;}
 static boolean retainCooldown(Outcome result){return result==Outcome.ACCEPTED||result==Outcome.UNCERTAIN;}
 static boolean completes(Outcome result){return result!=Outcome.SKIPPED;}
 static Outcome classify(Object status){
  if("success".equals(status))return Outcome.ACCEPTED;
  if("error".equals(status)||"fail".equals(status)||"failed".equals(status)||"failure".equals(status))return Outcome.REJECTED;
  return Outcome.UNCERTAIN;
 }
}
