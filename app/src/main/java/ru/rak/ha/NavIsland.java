package ru.rak.ha;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.view.animation.OvershootInterpolator;
import android.widget.*;
import java.util.ArrayList;

/** One continuous selection capsule, including across reconstructed Activity content. */
final class NavIsland extends FrameLayout {
 interface Select {void open(int index);}
 static final class Snapshot {
  final String signature;final float position;
  Snapshot(String s,float p){signature=s;position=p;}
 }
 final MainActivity a;boolean rail;final LinearLayout row;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 final ArrayList<Integer> tabs=new ArrayList<>();final ArrayList<Button> items=new ArrayList<>();
 String signature;final int target,selectionSurface;
 int itemHeight,itemWidth;
 float position,stretch;ValueAnimator animator;boolean firstLayout=true;
 NavIsland(MainActivity owner,boolean vertical,int selected,int previous,Snapshot old,Select select){
  super(owner);a=owner;rail=vertical;
  selectionSurface=AppPalette.statusSurface(MainActivity.PANEL,MainActivity.ACCENT,MainActivity.LIGHT?13:14);
  itemHeight=a.dp(58);itemWidth=a.dp(68);setWillNotDraw(false);setClipChildren(true);setClipToOutline(true);
  GradientDrawable panel=a.panel(MainActivity.PANEL,DesignTokens.NAV);panel.setStroke(a.dp(1),MainActivity.BORDER);setBackground(panel);setElevation(a.dp(MainActivity.LIGHT?3:5));
  setPadding(a.dp(5),a.dp(5),a.dp(5),a.dp(5));
  row=new LinearLayout(a);row.setOrientation(rail?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER);addView(row,new FrameLayout.LayoutParams(-1,rail?-2:-1));
  String[] names={"Автомобиль",VariantFeatures.COMPOSER?"Шаблоны SMS":"SMS-команды","Входящие SMS","Настройки"};String[] shortNames={"Авто","SMS","Входящие","Настройки"};int[] icons={R.drawable.ic_nav_car,R.drawable.ic_nav_sms,R.drawable.ic_nav_inbox,R.drawable.ic_nav_settings};
  for(int i=0;i<4;i++){if(i==0&&!a.haConfigured()||i==1&&(!(VariantFeatures.SMS||VariantFeatures.COMPOSER)||!a.smsConfigured())||i==2&&(!VariantFeatures.SMS||!a.smsConfigured()))continue;tabs.add(i);final int index=i;
   Button button=new IconLabelButton(a);button.setAllCaps(false);button.setText(shortNames[i]);button.setTextSize(10);button.setMaxLines(2);button.setGravity(Gravity.CENTER);button.setIncludeFontPadding(false);button.setPadding(0,a.dp(4),0,a.dp(4));button.setMinWidth(0);button.setMinimumWidth(0);button.setMinHeight(0);button.setMinimumHeight(0);button.setTextColor(i==selected?MainActivity.ACCENT:MainActivity.MUTED);Drawable glyph=a.getDrawable(icons[i]).mutate();int iconSize=a.dp(i==selected?24:22);glyph.setBounds(0,0,iconSize,iconSize);glyph.setTint(i==selected?MainActivity.ACCENT:MainActivity.MUTED);button.setCompoundDrawables(null,glyph,null,null);button.setCompoundDrawablePadding(a.dp(3));
   button.setContentDescription(names[i]);button.setSelected(i==selected);button.setFocusable(true);if(Build.VERSION.SDK_INT>=26)button.setTooltipText(names[i]);
   GradientDrawable mask=a.panel(0xffffffff,20);button.setBackground(new RippleDrawable(ColorStateList.valueOf(a.ripple()),null,mask));button.setStateListAnimator(null);
   itemHeight=Math.max(itemHeight,minimumItemHeight(button));
   itemWidth=Math.max(itemWidth,(int)Math.ceil(button.getPaint().measureText(shortNames[i]))+a.dp(18));
   row.addView(button,itemParams(button));items.add(button);
   button.setOnClickListener(v->{if(index!=selected||index==3&&!a.page.equals("settings"))select.open(index);else MotionUi.state(button);});
  }
  signature=tabs.toString()+":"+rail;target=Math.max(0,tabs.indexOf(selected));int from=tabs.indexOf(previous);
  position=old!=null&&signature.equals(old.signature)?old.position:from>=0?from:target;position=Math.max(-.15f,Math.min(items.size()-1+.15f,position));
  if(!MotionUi.enabled())position=target;
 }
 int minimumItemHeight(Button b){return Math.max(a.dp(DesignTokens.TOUCH),b.getCompoundPaddingTop()+b.getCompoundPaddingBottom()+2*b.getLineHeight());}
 private int railItemHeight(Button b){return Math.max(a.dp(62),minimumItemHeight(b));}
 private LinearLayout.LayoutParams itemParams(Button b){
  return rail?new LinearLayout.LayoutParams(-1,railItemHeight(b)):new LinearLayout.LayoutParams(0,-1,1);
 }
 int preferredRailHeight(){
  int height=getPaddingTop()+getPaddingBottom();
  for(Button b:items)height+=railItemHeight(b);
  return height;
 }
 void setRail(boolean vertical){
  if(rail==vertical)return;
  rail=vertical;signature=tabs.toString()+":"+rail;
  row.setOrientation(rail?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
  row.setLayoutParams(new FrameLayout.LayoutParams(-1,rail?-2:-1));
  for(Button b:items)b.setLayoutParams(itemParams(b));
  settle(); // Re-anchor the capsule to the selected tab instead of clamping a stale coordinate.
 }
 int preferredHeight(){return itemHeight+getPaddingTop()+getPaddingBottom();}
 int preferredWidth(){return Math.min(a.dp(128),itemWidth);}
 Snapshot snapshot(){return new Snapshot(signature,position);}
 float center(int n){View v=items.get(n);return rail?row.getTop()+v.getTop()+v.getHeight()/2f:row.getLeft()+v.getLeft()+v.getWidth()/2f;}
 float centerAt(float index){if(items.size()<2)return center(0);int lo=Math.max(0,Math.min(items.size()-2,(int)Math.floor(index)));return center(lo)+(center(lo+1)-center(lo))*(index-lo);}
 @Override protected void onLayout(boolean changed,int l,int t,int r,int b){super.onLayout(changed,l,t,r,b);if(firstLayout){firstLayout=false;if(Math.abs(position-target)>.001f&&MotionUi.enabled())post(()->{if(isAttachedToWindow())animateSelection();});else position=target;}invalidate();}
 void animateSelection(){
  if(animator!=null)animator.cancel();if(!MotionUi.enabled()){settle();return;}final float from=position;final float distance=target-from;
  if(Math.abs(distance)<.001f){settle();return;}
  ValueAnimator run=ValueAnimator.ofFloat(0f,1f);animator=run;run.setDuration(410);run.setInterpolator(new OvershootInterpolator(1.55f));
  run.addUpdateListener(v->{float f=(Float)v.getAnimatedValue();position=from+distance*f;stretch=(float)Math.sin(Math.PI*Math.min(1f,Math.max(0f,f)))*Math.min(1f,Math.abs(distance));invalidate();});
  run.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator animation){if(animator==run){animator=null;position=target;stretch=0;invalidate();}}});
  run.start();Button item=items.get(target);item.setScaleX(.88f);item.setScaleY(.88f);item.animate().scaleX(1).scaleY(1).setDuration(320).setInterpolator(new OvershootInterpolator(2f)).start();
 }
 void settle(){ValueAnimator old=animator;animator=null;if(old!=null)old.cancel();position=target;stretch=0;for(Button item:items)MotionUi.reset(item);invalidate();}
 @Override protected void onDetachedFromWindow(){settle();super.onDetachedFromWindow();}
 @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);if(items.isEmpty()||items.get(0).getWidth()==0)return;
  View item=items.get(target);float c=centerAt(position),inset=a.dp(2),half=(rail?item.getHeight():item.getWidth())/2f-inset;
  half=Math.max(1,half+a.dp(9)*stretch);
  float lower=rail?getPaddingTop():getPaddingLeft(),upper=rail?getHeight()-getPaddingBottom():getWidth()-getPaddingRight();
  half=Math.min(half,(upper-lower)/2f);c=Math.max(lower+half,Math.min(upper-half,c));RectF p=rail?new RectF(getPaddingLeft()+inset,c-half,getWidth()-getPaddingRight()-inset,c+half):new RectF(c-half,getPaddingTop()+inset,c+half,getHeight()-getPaddingBottom()-inset);
  int accent=MainActivity.ACCENT;float radius=Math.min(a.dp(20),Math.min(p.width(),p.height())/2f);
  paint.setStyle(Paint.Style.FILL);paint.setColor(selectionSurface);canvas.drawRoundRect(p,radius,radius,paint);
  paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(a.dp(1));paint.setColor((accent&0xffffff)|0x55000000);canvas.drawRoundRect(p,radius,radius,paint);paint.setStyle(Paint.Style.FILL);
 }
}
