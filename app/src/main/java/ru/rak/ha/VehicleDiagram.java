package ru.rak.ha;
import android.content.Context;
import android.graphics.*;
import android.view.View;

final class VehicleDiagram extends View {
 final Paint p=new Paint(3);final AppPalette palette;String[] states={"","","","","",""};boolean stale=true,lockOld=true,guardOld=true,engineOld=true;boolean[] doorOld={true,true,true,true,true,true};String lock="",guard="",engineLabel="";int engine=-1;String[] telemetry={"","","",""};boolean compact=false;boolean reserveMetricSpace;String[] metricLabels={"АКБ","Обороты","Скорость","Салон"};int[] metricIcons={R.drawable.ic_battery,R.drawable.ic_engine,R.drawable.ic_gauge,R.drawable.ic_temperature};boolean[] metricMuted=new boolean[4];
 VehicleDiagram(Context c){super(c);palette=AppPalette.read(c);setContentDescription("Схема автомобиля: двери, капот, багажник");}
 void update(String[] s,boolean old,String l,String g,int e,String label){boolean[] doors=new boolean[s.length];java.util.Arrays.fill(doors,old);updateFields(s,old,doors,l,old,g,old,e,old,label);}
 void updateFields(String[] s,boolean offline,boolean[] doors,String l,boolean lOld,String g,boolean gOld,int e,boolean eOld,String label){states=s.clone();stale=offline;doorOld=doors.clone();lock=l;lockOld=lOld;guard=g;guardOld=gOld;engine=e;engineOld=eOld;engineLabel=label;setContentDescription("Автомобиль: "+("on".equals(l)?"замок открыт": "off".equals(l)?"замок закрыт":"")+(lOld?", данные о замке неактуальны":"")+", "+label+(eOld&&e>=0?", данные о двигателе неактуальны":"")+", "+("on".equals(g)?"под охраной":"off".equals(g)?"снят с охраны":"")+(gOld?", данные об охране неактуальны":"")+(offline?", данные неактуальны":""));invalidate();}
 void metrics(String[] values,boolean small){telemetry=values.clone();compact=small;invalidate();}
 void customMetrics(String[] values,String[] labels,int[] icons,boolean[] muted){metricLabels=labels.clone();metricIcons=icons.clone();metricMuted=muted.clone();metrics(values,false);StringBuilder description=new StringBuilder(getContentDescription());for(int i=0;i<values.length;i++)description.append(". ").append(labels[i]).append(": ").append(values[i]);description.append(". Удерживайте показатель для выбора датчика");setContentDescription(description.toString());}
 boolean showsMetrics(){boolean show=!compact&&getWidth()/Math.max(1f,getHeight())>=1.13f;boolean any=false;for(String s:telemetry)if(s!=null&&!s.isEmpty())any=true;return show&&(any||reserveMetricSpace);}
 int metricAt(float x,float y){if(!showsMetrics())return -1;float scale=Math.min(getWidth()/320f,getHeight()/232f);if(scale<=0)return -1;float px=(x-(getWidth()-320*scale)/2)/scale,py=(y-(getHeight()-232*scale)/2)/scale;for(int i=0;i<4;i++){float cx=i%2==0?43:277,cy=i<2?65:162;if(Math.abs(px-cx)<=36&&Math.abs(py-cy)<=25)return i;}return -1;}
 boolean bodyAt(float x,float y){float scale=Math.min(getWidth()/(showsMetrics()?320f:174f),getHeight()/232f);if(scale<=0)return false;float px=(x-(getWidth()-320*scale)/2)/scale,py=(y-(getHeight()-232*scale)/2)/scale;return px>=119&&px<=201&&py>=12&&py<=219;}
 void rect(Canvas c,float l,float t,float r,float b,float radius,int color){p.setColor(color);p.setStyle(Paint.Style.FILL);c.drawRoundRect(l,t,r,b,radius,radius,p);}
 void tire(Canvas c,float l,float t,float r,float b){rect(c,l,t,r,b,5,0xff000000);p.setColor(0xff50565a);p.setStrokeWidth(.8f);p.setStyle(Paint.Style.STROKE);c.drawRoundRect(l+.4f,t+.4f,r-.4f,b-.4f,5,5,p);p.setStyle(Paint.Style.FILL);}
 void line(Canvas c,float x,float y,float x2,float y2,int color,float width){p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);p.setStrokeCap(Paint.Cap.ROUND);c.drawLine(x,y,x2,y2,p);p.setStyle(Paint.Style.FILL);}
 int color(int i){if(stale||doorOld[i])return 0xff53616b;return "on".equals(states[i])?SYMBOL_WARN:"off".equals(states[i])?SYMBOL_GOOD:0xff53616b;}
 static final int SYMBOL_IDLE=0xff84939e,SYMBOL_GOOD=0xff69baff,SYMBOL_WARN=0xffffb366;
 void drawSymbol(Canvas c,int res,float x,float y,int color,boolean highlighted){
  // Semantic colors remain independent of the selected UI accent.
  if(highlighted){p.setStyle(Paint.Style.FILL);p.setShader(new RadialGradient(x,y,17,new int[]{(color&0xffffff)|0x66000000,(color&0xffffff)|0x18000000,color&0xffffff},new float[]{0f,.65f,1f},Shader.TileMode.CLAMP));c.drawCircle(x,y,17,p);p.setShader(null);}
  int fill=highlighted?(color==SYMBOL_WARN?0xff493424:0xff183c55):0xff28343e;
  rect(c,x-12,y-12,x+12,y+12,7,fill);
  p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(highlighted?1.8f:1f);p.setColor(highlighted?color:0xff596874);c.drawRoundRect(x-12,y-12,x+12,y+12,7,7,p);p.setStyle(Paint.Style.FILL);
  android.graphics.drawable.Drawable icon=getContext().getDrawable(res).mutate();icon.setTint(color);icon.setBounds((int)x-9,(int)y-9,(int)x+9,(int)y+9);icon.draw(c);
 }

 void outline(Canvas c,Path path,int color,float width){p.setColor(color);p.setStrokeWidth(width);p.setStyle(Paint.Style.STROKE);c.drawPath(path,p);p.setStyle(Paint.Style.FILL);}
 void metric(Canvas c,int i,float x,float y){if(i>=telemetry.length||telemetry[i]==null||telemetry[i].isEmpty())return;String value=telemetry[i];boolean old=stale||metricMuted[i];int tint=old?palette.muted:palette.accent;
  rect(c,x-36,y-25,x+36,y+25,11,palette.bg);
  android.graphics.drawable.Drawable icon=getContext().getDrawable(metricIcons[i]).mutate();icon.setTint(tint);icon.setBounds((int)x-7,(int)y-20,(int)x+7,(int)y-6);icon.draw(c);
  p.setStyle(Paint.Style.FILL);p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));p.setTextAlign(Paint.Align.CENTER);p.setTextSize(13);while(p.measureText(value)>64&&p.getTextSize()>8)p.setTextSize(p.getTextSize()-1);p.setColor(old?palette.muted:palette.text);String shown=android.text.TextUtils.ellipsize(value,new android.text.TextPaint(p),64,android.text.TextUtils.TruncateAt.END).toString();c.drawText(shown,x,y+8,p);p.setTypeface(Typeface.DEFAULT);p.setTextSize(9);p.setColor(palette.muted);String label=metricLabels[i];while(p.measureText(label)>64&&p.getTextSize()>7)p.setTextSize(p.getTextSize()-.5f);c.drawText(android.text.TextUtils.ellipsize(label,new android.text.TextPaint(p),64,android.text.TextUtils.TruncateAt.END).toString(),x,y+20,p);
 }
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);boolean show=showsMetrics();
  float width=show?320:174;float scale=Math.min(getWidth()/width,getHeight()/232f);c.save();c.translate((getWidth()-320*scale)/2,(getHeight()-232*scale)/2);c.scale(scale,scale);
  if(show){metric(c,0,43,65);metric(c,1,277,65);metric(c,2,43,162);metric(c,3,277,162);}
  // Approved B geometry: all fixed body panels share one metal fill. Closed
  // seams are strokes only; their endpoints stay clear of glazing and lights.
  p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);
  for(int side=0;side<2;side++){
   c.save();if(side==1)c.scale(-1,1,160,0);
   tire(c,112,34,126,65);tire(c,112,166,126,197);c.restore();
  }
  metal(c,body(),0xffa1b3bc,1.3f);
  for(int side=0;side<2;side++){
   c.save();if(side==1)c.scale(-1,1,160,0);
   metal(c,mirror(),0xff96aab6,1);outline(c,mirrorHighlight(),0xffb1c2cb,1.2f);c.restore();
  }
  glass(c,frontGlass(),48,88);glass(c,rearGlass(),159,195);
  glass(c,sideGlass(),75,169);c.save();c.scale(-1,1,160,0);glass(c,sideGlass(),75,169);c.restore();
  metal(c,roof(),0xff647b88,.8f);
  // Hood is contained inside the body, above the front glass, between the lamps.
  if(isOpen(4)){
   fill(c,hood(),0xff0c151c);outline(c,hood(),SYMBOL_WARN,1.2f);rect(c,143,29,177,46,3,0xff465661);
   line(c,138,31,182,31,0xff718792,1);line(c,138,36,182,36,0xff718792,1);
   metal(c,hoodLid(),SYMBOL_WARN,1.4f);
  }else{
   outline(c,hood(),seam(4),1);line(c,139,31,135,53,0x88a1b3bc,.7f);line(c,181,31,185,53,0x88a1b3bc,.7f);
  }
  // All four doors use the same local coordinates, mirrored for the right side.
  for(int i=0;i<4;i++){
   boolean front=i<2;c.save();if(i%2==1)c.scale(-1,1,160,0);
   if(isOpen(i)){
    Path bay=front?frontBay():rearBay();fill(c,bay,0xff101a22);outline(c,bay,SYMBOL_WARN,1.1f);
    c.save();c.rotate(42,122,front?88:125);
    metal(c,front?frontDoor():rearDoor(),SYMBOL_WARN,1.5f);fill(c,front?frontDoorGlass():rearDoorGlass(),0xff29404e);c.restore();
   }else{
    outline(c,front?frontSeam():rearSeam(),seam(i),.9f);
    line(c,124.6f,front?110:141,124.6f,front?116:147,0xffb1c2cb,1.1f);
   }
   c.restore();
  }
  // Trunk stays between the rear lamps. Two-unit inset prevents the thick
  // rear lamp stroke touching the closed or opened lid.
  if(isOpen(5)){
   fill(c,trunk(),0xff101a22);outline(c,trunk(),SYMBOL_WARN,1.2f);metal(c,trunkLid(),SYMBOL_WARN,1.3f);
  }else outline(c,trunk(),seam(5),1);
  boolean running=engine==1&&!stale&&!engineOld;
  for(int side=0;side<2;side++){
   c.save();if(side==1)c.scale(-1,1,160,0);
   Path lamp=headlight();
   if(running)outline(c,lamp,0x26ffe8a0,7);
   p.setShader(new LinearGradient(121,22,134,42,running?new int[]{0xfffffce5,0xffffe6a3,0xffcf9e49}:new int[]{0xffe0eaf0,0xffa2b9c5,0xff617d8b},new float[]{0,.55f,1},Shader.TileMode.CLAMP));p.setStyle(Paint.Style.FILL);c.drawPath(lamp,p);p.setShader(null);
   outline(c,lamp,running?0xfffff5ce:0xff607984,.9f);outline(c,headlightHighlight(),running?0xfffffdf1:0xffe3edf2,1.3f);
   outline(c,tail(),running?0xffeb747b:0xff92505b,2.8f);c.restore();
  }
  if(engine>=0)drawSymbol(c,R.drawable.ic_engine,160,37,running?SYMBOL_WARN:SYMBOL_IDLE,running);
  if("on".equals(lock)||"off".equals(lock)){boolean closed="off".equals(lock);drawSymbol(c,closed?R.drawable.ic_lock:R.drawable.ic_unlock,160,112,stale||lockOld?SYMBOL_IDLE:closed?SYMBOL_GOOD:SYMBOL_WARN,!stale&&!lockOld);}
  if("on".equals(guard)||"off".equals(guard)){boolean armed="on".equals(guard);drawSymbol(c,armed?R.drawable.ic_guard_status:R.drawable.ic_guard_status_off,160,145,stale||guardOld?SYMBOL_IDLE:armed?SYMBOL_GOOD:SYMBOL_WARN,!stale&&!guardOld);}
  c.restore();
 }
 boolean isOpen(int i){return !stale&&!doorOld[i]&&"on".equals(states[i]);}
 // A closed/unknown seam remains subdued; actual openings alone receive an amber border.
 int seam(int i){return !stale&&!doorOld[i]&&"off".equals(states[i])?0xff536975:0xff6d818c;}
 void fill(Canvas c,Path path,int color){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);c.drawPath(path,p);}
 void metal(Canvas c,Path path,int border,float width){p.setShader(new LinearGradient(119,0,201,0,new int[]{0xff536671,0xff879ca7,0xff768c98,0xff879ca7,0xff536671},new float[]{0,.25f,.5f,.75f,1},Shader.TileMode.CLAMP));p.setStyle(Paint.Style.FILL);c.drawPath(path,p);p.setShader(null);outline(c,path,border,width);}
 void glass(Canvas c,Path path,float top,float bottom){p.setShader(new LinearGradient(0,top,0,bottom,0xff304653,0xff172731,Shader.TileMode.CLAMP));p.setStyle(Paint.Style.FILL);c.drawPath(path,p);p.setShader(null);outline(c,path,0xff647b88,1);}
 private static Path body(){Path q=new Path();q.moveTo(160,12);q.cubicTo(135,12,119,23,119,49);q.quadTo(119,64,122,81);q.lineTo(122,153);q.quadTo(117,175,120,194);q.cubicTo(124,212,138,219,160,219);q.cubicTo(182,219,196,212,200,194);q.quadTo(203,175,198,153);q.lineTo(198,81);q.quadTo(201,64,201,49);q.cubicTo(201,23,185,12,160,12);q.close();return q;}
 private static Path mirror(){Path q=new Path();q.moveTo(125,74);q.lineTo(119,77);q.lineTo(115,77);q.quadTo(108,78,107,83);q.quadTo(106,87,113,88);q.lineTo(122,85);q.lineTo(125,80);q.close();return q;}
 private static Path mirrorHighlight(){Path q=new Path();q.moveTo(122,78);q.lineTo(115,81);q.lineTo(112,84);return q;}
 private static Path frontGlass(){Path q=new Path();q.moveTo(128,65);q.quadTo(160,48,192,65);q.lineTo(183,88);q.quadTo(160,79,137,88);q.close();return q;}
 private static Path rearGlass(){Path q=new Path();q.moveTo(139,159);q.quadTo(160,169,181,159);q.lineTo(192,183);q.quadTo(160,195,128,183);q.close();return q;}
 private static Path sideGlass(){Path q=new Path();q.moveTo(130,75);q.lineTo(136,92);q.lineTo(136,154);q.lineTo(130,169);q.quadTo(128,154,128,140);q.lineTo(127,96);q.close();return q;}
 private static Path roof(){Path q=new Path();q.moveTo(137,91);q.quadTo(160,84,183,91);q.lineTo(181,156);q.quadTo(160,165,139,156);q.close();return q;}
 private static Path hood(){Path q=new Path();q.moveTo(136,27);q.quadTo(160,20,184,27);q.lineTo(188,58);q.quadTo(160,47,132,58);q.close();return q;}
 private static Path hoodLid(){Path q=new Path();q.moveTo(134,47);q.quadTo(160,40,186,47);q.lineTo(188,58);q.quadTo(160,47,132,58);q.close();return q;}
 private static Path frontBay(){Path q=new Path();q.moveTo(122,88);q.lineTo(127,96);q.lineTo(128,121);q.lineTo(122,121);q.close();return q;}
 private static Path rearBay(){Path q=new Path();q.moveTo(122,125);q.lineTo(128,125);q.lineTo(129,149);q.lineTo(122,158);q.close();return q;}
 private static Path frontDoor(){Path q=new Path();q.moveTo(122,88);q.quadTo(127,91,132,97);q.lineTo(133,121);q.lineTo(122,121);q.close();return q;}
 private static Path rearDoor(){Path q=new Path();q.moveTo(122,125);q.lineTo(133,125);q.lineTo(134,149);q.lineTo(122,158);q.close();return q;}
 private static Path frontDoorGlass(){Path q=new Path();q.moveTo(126,94);q.lineTo(130,99);q.lineTo(130,115);q.lineTo(126,115);q.close();return q;}
 private static Path rearDoorGlass(){Path q=new Path();q.moveTo(126,130);q.lineTo(130,130);q.lineTo(130,148);q.lineTo(126,152);q.close();return q;}
 private static Path frontSeam(){Path q=new Path();q.moveTo(122.5f,88);q.lineTo(126,96);q.lineTo(126.8f,121);q.lineTo(122.5f,121);return q;}
 private static Path rearSeam(){Path q=new Path();q.moveTo(122.5f,125);q.lineTo(127,125);q.lineTo(128,149);q.lineTo(122.5f,158);return q;}
 private static Path trunk(){Path q=new Path();q.moveTo(139,195);q.quadTo(160,202,181,195);q.lineTo(179,207);q.quadTo(160,214,141,207);q.close();return q;}
 private static Path trunkLid(){Path q=new Path();q.moveTo(138,193);q.quadTo(160,200,182,193);q.lineTo(179,199);q.quadTo(160,206,141,199);q.close();return q;}
 private static Path headlight(){Path q=new Path();q.moveTo(123,40);q.quadTo(121,29,134,22);q.lineTo(131,36);q.quadTo(128,42,123,40);q.close();return q;}
 private static Path headlightHighlight(){Path q=new Path();q.moveTo(125,37);q.quadTo(125,30,130,27);return q;}
 private static Path tail(){Path q=new Path();q.moveTo(124,197);q.quadTo(128,207,137,209);return q;}

}
