package ru.rak.ha;

final class HaWidgetPollWindowChecks {
 static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);System.out.println("PASS: "+reason);}
 static final class Fake {
  long now;int sends,reads;long changedAt,readCost;
  void send(long ackDelay){sends++;now+=ackDelay;}
  void sleep(long duration){now+=duration;}
  boolean read(){reads++;now+=readCost;return now>=changedAt;}
 }
 static void run()throws Exception{
  Fake late=new Fake();late.changedAt=15200;long deadline=late.now+HaWidgetPollWindow.WINDOW_MS;late.send(4200);
  require(HaWidgetPollWindow.observe(deadline,()->late.now,()->true,late::sleep,late::read)&&late.now>=15200&&late.now<20000&&late.sends==1,
    "one send + ACK at 4.2s observes late state at 15.2s before actual 20s deadline");
  Fake timeout=new Fake();timeout.changedAt=Long.MAX_VALUE;timeout.send(4200);
  require(!HaWidgetPollWindow.observe(20000,()->timeout.now,()->true,timeout::sleep,timeout::read)&&timeout.now==20000&&timeout.sends==1,
    "one send and complete observation timeout ends exactly 20 seconds after dispatch, not 10 seconds after ACK");
  Fake slow=new Fake();slow.changedAt=19000;slow.readCost=5000;slow.send(18000);
  require(!HaWidgetPollWindow.observe(20000,()->slow.now,()->true,slow::sleep,slow::read)&&slow.reads==1&&slow.sends==1,
    "a read returning after deadline cannot prove command success");
  Fake ackExpired=new Fake();ackExpired.changedAt=19000;ackExpired.send(20001);
  require(!HaWidgetPollWindow.observe(20000,()->ackExpired.now,()->true,ackExpired::sleep,ackExpired::read)&&ackExpired.reads==0&&ackExpired.sends==1,
    "late ACK cannot restart an observation window");
  Fake cancelled=new Fake();cancelled.changedAt=15200;cancelled.send(1000);
  require(!HaWidgetPollWindow.observe(20000,()->cancelled.now,()->cancelled.now<9000,cancelled::sleep,cancelled::read)&&cancelled.now==9000&&cancelled.sends==1,
    "scope/authorization cancellation stops further observation without replay");
  require(HaWidgetPollWindow.pending(30000,20000)&&!HaWidgetPollWindow.pending(30000,30000)&&!HaWidgetPollWindow.pending(30000,1000),
    "persisted elapsed-only marker bounded across wall adjustment/reboot");
  require(HaWidgetPollWindow.pendingReservation(45000,10000)&&HaWidgetPollWindow.pendingReservation(45000,44999)
    &&!HaWidgetPollWindow.pendingReservation(45000,45000)&&!HaWidgetPollWindow.pendingReservation(45000,1000),
    "persisted pre-send reservation covers confirmation plus read window but cannot become unbounded");
 }
 public static void main(String[] args)throws Exception{run();}
}
