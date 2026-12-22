package ru.rak.ha;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;

/** Theme-aware launch cover, bounded by the initial data attempt and measured layout. */
final class StartupCover extends View {
 static final long CYCLE_MS=1200,FADE_MS=280,LAYOUT_STABLE_MS=120;
 static final long MAX_WAIT_MS=6000;
 static final float COMPOSITION_SCALE=1.30f;
 final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 final Drawable shield,glass,ink,accent;
 final View hiddenContent;final FoldPanes panes;final int previousAccessibility;
 ViewTreeObserver observedTree;long layoutStamp,stableSince;
 final ViewTreeObserver.OnPreDrawListener layoutObserver=()->{sampleLayout(SystemClock.uptimeMillis());return true;};
 long started;boolean ready,resolved,closing,disposed;float progress;String stage="Подготовка экрана";
 final Runnable tick=new Runnable(){@Override public void run(){
  if(disposed||closing||!isAttachedToWindow())return;
  long now=SystemClock.uptimeMillis(),elapsed=now-started;
  if(canClose(elapsed,resolved,resolved&&layoutReady(now),MotionUi.enabled())){finish();return;}
  progress=(elapsed%CYCLE_MS)/(float)CYCLE_MS;
  invalidate();if(MotionUi.enabled())postOnAnimation(this);else postDelayed(this,50);
 }};
 // A fast or cached launch still shows one complete animation when motion is enabled.
 static boolean canClose(long elapsed,boolean resolved,boolean stable,boolean motion){
  return elapsed>=MAX_WAIT_MS||resolved&&stable&&(!motion||elapsed>=CYCLE_MS);
 }
 StartupCover(MainActivity a,View content,FoldPanes dashboard){
  super(a);hiddenContent=content;panes=dashboard;previousAccessibility=content.getImportantForAccessibility();content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
  shield=layer(R.drawable.ic_brand_fill,DesignTokens.tint(MainActivity.PANEL,MainActivity.ACCENT,8));
  glass=layer(R.drawable.ic_brand_glass,DesignTokens.tint(MainActivity.BG,MainActivity.ACCENT,22));
  ink=layer(R.drawable.ic_brand_text,MainActivity.TEXT);accent=layer(R.drawable.ic_brand_accent,MainActivity.ACCENT);
  setBackgroundColor(MainActivity.BG);setClickable(true);setFocusable(true);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
  setContentDescription(a.getString(R.string.app_name)+". Загрузка главного экрана");
 }
 static Drawable layer(android.content.Context c,int id,int color){Drawable d=c.getDrawable(id).mutate();d.setTint(color);return d;}
 Drawable layer(int id,int color){return layer(getContext(),id,color);}
 static Drawable brandDrawable(android.content.Context c){
  AppPalette p=AppPalette.read(c);
  return new android.graphics.drawable.LayerDrawable(new Drawable[]{layer(c,R.drawable.ic_brand_fill,DesignTokens.tint(p.panel,p.accent,8)),layer(c,R.drawable.ic_brand_glass,DesignTokens.tint(p.bg,p.accent,22)),layer(c,R.drawable.ic_brand_text,p.text),layer(c,R.drawable.ic_brand_accent,p.accent)});
 }
 // Data resolution means snapshot, cached display or a real terminal/error state, not vehicle availability.
 void rendered(boolean initialResolved,String currentStage){ready=true;resolved=initialResolved;stage=currentStage;setContentDescription(getContext().getString(R.string.app_name)+(stage.isEmpty()?"":". "+stage));invalidate();}
 boolean measured(){
  return ready&&hiddenContent.isAttachedToWindow()&&hiddenContent.isLaidOut()&&!hiddenContent.isLayoutRequested()
    &&panes.isAttachedToWindow()&&panes.isLaidOut()&&!panes.isLayoutRequested()&&!panes.layoutKey.isEmpty()
    &&panes.getWidth()>0&&panes.getHeight()>0&&panes.controls.getWidth()>0&&panes.controls.getHeight()>0
    &&panes.sensors.getWidth()>0&&panes.sensors.getHeight()>0;
 }
 static long geometry(View v,long hash){
  hash=31*hash+v.getVisibility();if(v.getVisibility()!=View.VISIBLE)return hash;
  hash=31*hash+v.getLeft();hash=31*hash+v.getTop();hash=31*hash+v.getRight();hash=31*hash+v.getBottom();
  if(v instanceof ViewGroup){ViewGroup group=(ViewGroup)v;hash=31*hash+group.getChildCount();for(int i=0;i<group.getChildCount();i++)hash=geometry(group.getChildAt(i),hash);}
  return hash;
 }
 void sampleLayout(long now){
  if(closing||disposed||!measured()){stableSince=0;return;}
  long next=geometry(hiddenContent,17);
  if(stableSince==0||layoutStamp!=next){layoutStamp=next;stableSince=now;}
 }
 boolean layoutReady(long now){sampleLayout(now);return stableSince>0&&now-stableSince>=LAYOUT_STABLE_MS;}
 void removeLayoutObserver(){if(observedTree!=null&&observedTree.isAlive())observedTree.removeOnPreDrawListener(layoutObserver);observedTree=null;}

 @Override protected void onAttachedToWindow(){super.onAttachedToWindow();stableSince=0;observedTree=getViewTreeObserver();observedTree.addOnPreDrawListener(layoutObserver);started=SystemClock.uptimeMillis();progress=0;if(MotionUi.enabled())postOnAnimation(tick);else postDelayed(tick,50);}
 @Override protected void onDetachedFromWindow(){disposed=true;removeCallbacks(tick);removeLayoutObserver();animate().cancel();hiddenContent.setImportantForAccessibility(previousAccessibility);super.onDetachedFromWindow();}
 void finish(){if(closing||disposed)return;closing=true;removeCallbacks(tick);removeLayoutObserver();if(!MotionUi.enabled()){stop();return;}animate().alpha(0f).setDuration(FADE_MS).setInterpolator(new DecelerateInterpolator()).withEndAction(this::stop).start();}
 void stop(){if(disposed)return;disposed=true;removeCallbacks(tick);animate().cancel();hiddenContent.setImportantForAccessibility(previousAccessibility);if(getParent() instanceof ViewGroup)((ViewGroup)getParent()).removeView(this);}
 void fill(int color){paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setColor(color);}
 void label(Canvas c,String s,float size,float y,int color,boolean bold){
  fill(color);paint.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));paint.setTextSize(size);paint.setTextAlign(Paint.Align.CENTER);c.drawText(s,0,y,paint);
 }
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);float scale=Math.min(getResources().getDisplayMetrics().density*COMPOSITION_SCALE,Math.min(getWidth()/272f,getHeight()/340f));if(scale<=0)return;
  // The cover has the same composition on small phones and wide windows.
  c.save();c.translate(getWidth()/2f,getHeight()/2f-4*scale);c.scale(scale,scale);
  int bg=MainActivity.BG,panel=MainActivity.PANEL,tone=MainActivity.ACCENT;
  RectF tile=new RectF(-64,-148,64,-20);
  paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(-64,-148,64,-20,DesignTokens.tint(panel,tone,15),bg,Shader.TileMode.CLAMP));c.drawRoundRect(tile,29,29,paint);paint.setShader(null);
  paint.setColor(DesignTokens.tint(MainActivity.BORDER,tone,25));paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1);c.drawRoundRect(tile,29,29,paint);paint.setStyle(Paint.Style.FILL);
  for(Drawable d:new Drawable[]{shield,glass,ink,accent}){d.setBounds(-68,-152,68,-16);d.draw(c);}
  fill(MainActivity.TEXT);paint.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));paint.setTextSize(34);paint.setTextAlign(Paint.Align.LEFT);
  float x=-(paint.measureText("RAK ")+paint.measureText("HA"))/2f;c.drawText("RAK ",x,24,paint);x+=paint.measureText("RAK ");paint.setColor(tone);c.drawText("HA",x,24,paint);
  label(c,getContext().getString(R.string.brand_expansion),13,48,MainActivity.MUTED,false);
  label(c,getContext().getString(R.string.brand_ha),13,67,MainActivity.MUTED,false);
  RectF bar=new RectF(-108,114,108,119);fill(DesignTokens.tint(panel,tone,13));c.drawRoundRect(bar,2.5f,2.5f,paint);
  float p=MotionUi.enabled()?progress:.5f,segment=94,left=-108-segment+(216+segment)*p;
  c.save();Path clip=new Path();clip.addRoundRect(bar,2.5f,2.5f,Path.Direction.CW);c.clipPath(clip);
  paint.setShader(new LinearGradient(left,0,left+segment,0,new int[]{tone&0xffffff,tone,tone&0xffffff},new float[]{0,.58f,1},Shader.TileMode.CLAMP));
  c.drawRect(left,114,left+segment,119,paint);paint.setShader(null);c.restore();
  label(c,stage,13,145,MainActivity.MUTED,false);c.restore();
 }
}
