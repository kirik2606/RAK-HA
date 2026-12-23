package ru.rak.ha;
public final class TecelAfterCommandChecks {
 static void eq(long a,long b){if(a!=b)throw new AssertionError(a+" != "+b);}
 public static void main(String[] args) {
  TecelAfterCommand p=new TecelAfterCommand(100_000);
  eq(p.due(101_000,0),105_000); p.readAt(105_000); eq(p.due(109_000,0),115_000); p.readAt(115_000); eq(p.due(116_000,0),-1);
  p=new TecelAfterCommand(100_000); eq(p.due(108_000,0),108_000); p.readAt(108_000); eq(p.due(108_000,0),118_000); eq(p.due(120_000,0),-1);
  p=new TecelAfterCommand(100_000);eq(p.due(101_000,112_000),112_000);p.readAt(112_000);eq(p.due(112_000,0),-1);
  System.out.println("Tecel after-command 5/15 boundaries PASS");
 }
}
