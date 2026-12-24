package ru.rak.ha;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.ScrollView;

/** Theme-aware pull to refresh, only when the gesture starts at the top. */
final class RefreshScroll extends ScrollView {
 final MainActivity a;final Runnable refresh;final Paint paint=new Paint(3);final java.util.function.BooleanSupplier repeatAllowed;
 float startX,startY,pull;int pointer=-1;boolean eligible,dragging,busy;final int slop;
 static final long ROTATION_MS=900, FADE_MS=180;
 long spinStart,finishAt;boolean spinner;
 RefreshScroll(MainActivity a,Runnable action){this(a,action,()->false);}
 RefreshScroll(MainActivity a,Runnable action,java.util.function.BooleanSupplier repeat){super(a);this.a=a;refresh=action;repeatAllowed=repeat;slop=ViewConfiguration.get(a).getScaledTouchSlop();}
 boolean acceptsPull(){return !busy||repeatAllowed.getAsBoolean();}
 void setRefreshing(boolean on){
  long now=SystemClock.uptimeMillis();
  if(on&&!busy){spinner=true;spinStart=now;finishAt=0;}
  else if(!on&&busy&&spinner){long elapsed=Math.max(0,now-spinStart);finishAt=spinStart+Math.max(1,(elapsed+ROTATION_MS-1)/ROTATION_MS)*ROTATION_MS;}
  busy=on;pull=0;invalidate();
 }
 void cancelPull(){eligible=false;dragging=false;pointer=-1;pull=0;invalidate();}
 @Override public boolean onInterceptTouchEvent(MotionEvent e){
  switch(e.getActionMasked()){
   case MotionEvent.ACTION_DOWN:cancelPull();pointer=e.getPointerId(0);startX=e.getX();startY=e.getY();eligible=acceptsPull()&&!canScrollVertically(-1);break;
   case MotionEvent.ACTION_MOVE:
    if(eligible){int i=e.findPointerIndex(pointer);if(i<0){cancelPull();break;}float dx=e.getX(i)-startX,dy=e.getY(i)-startY;
     if(Math.abs(dx)>slop&&Math.abs(dx)>=Math.abs(dy)||dy< -slop){eligible=false;break;}
     if(dy>slop&&dy>Math.abs(dx)*1.3f&&!canScrollVertically(-1)){dragging=true;if(!busy){spinner=false;finishAt=0;}pull=Math.min(a.dp(110),dy*.55f);a.cancelHolds(this);invalidate();return true;}}
    break;
   case MotionEvent.ACTION_POINTER_DOWN:case MotionEvent.ACTION_CANCEL:case MotionEvent.ACTION_UP:cancelPull();break;
  }
  return super.onInterceptTouchEvent(e);
 }
 @Override public boolean onTouchEvent(MotionEvent e){
  if(!dragging){int action=e.getActionMasked();if(action==MotionEvent.ACTION_DOWN){cancelPull();pointer=e.getPointerId(0);startX=e.getX();startY=e.getY();eligible=acceptsPull()&&!canScrollVertically(-1);return super.onTouchEvent(e);}if(action==MotionEvent.ACTION_MOVE&&eligible){int i=e.findPointerIndex(pointer);if(i<0){cancelPull();return super.onTouchEvent(e);}float dx=e.getX(i)-startX,dy=e.getY(i)-startY;if((Math.abs(dx)>slop&&Math.abs(dx)>=Math.abs(dy))||dy< -slop)eligible=false;else if(dy>slop&&dy>Math.abs(dx)*1.3f&&!canScrollVertically(-1)){MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);super.onTouchEvent(cancel);cancel.recycle();dragging=true;if(!busy){spinner=false;finishAt=0;}pull=Math.min(a.dp(110),dy*.55f);a.cancelHolds(this);invalidate();return true;}}if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP)cancelPull();return super.onTouchEvent(e);}
  switch(e.getActionMasked()){
   case MotionEvent.ACTION_MOVE:int i=e.findPointerIndex(pointer);if(i<0){cancelPull();return true;}pull=Math.max(0,Math.min(a.dp(110),(e.getY(i)-startY)*.55f));invalidate();return true;
   case MotionEvent.ACTION_UP:boolean trigger=pull>=a.dp(64)&&acceptsPull();cancelPull();if(trigger){performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);refresh.run();}return true;
   case MotionEvent.ACTION_POINTER_DOWN:case MotionEvent.ACTION_POINTER_UP:case MotionEvent.ACTION_CANCEL:cancelPull();return true;
   default:return true;
  }
 }
 @Override protected void onDetachedFromWindow(){cancelPull();spinner=false;finishAt=0;super.onDetachedFromWindow();}
 @Override protected void dispatchDraw(Canvas canvas){super.dispatchDraw(canvas);long now=SystemClock.uptimeMillis();if(spinner&&!busy&&finishAt>0&&now>=finishAt+FADE_MS){spinner=false;finishAt=0;}if(!spinner&&pull<=0)return;float fade=spinner&&!busy&&finishAt>0?Math.max(0f,Math.min(1f,(finishAt+FADE_MS-now)/(float)FADE_MS)):1f;float d=getResources().getDisplayMetrics().density,progress=Math.min(1,pull/(64*d));float x=getWidth()/2f,y=getScrollY()+(spinner?27*d:Math.max(18*d,Math.min(48*d,pull*.7f)));float radius=17*d;
  int layer=canvas.save();if(fade<1f){canvas.scale(.85f+.15f*fade,.85f+.15f*fade,x,y);canvas.saveLayerAlpha(x-19*d,y-19*d,x+19*d,y+19*d,Math.round(255*fade));}
  paint.setStyle(Paint.Style.FILL);paint.setColor(MainActivity.PANEL);canvas.drawCircle(x,y,radius,paint);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1*d);paint.setColor(MainActivity.BORDER);canvas.drawCircle(x,y,radius,paint);
  paint.setColor(MainActivity.ACCENT);paint.setStrokeWidth(2.5f*d);paint.setStrokeCap(Paint.Cap.ROUND);float angle=spinner?-90+((Math.min(now,finishAt>0?finishAt:now)-spinStart)%ROTATION_MS)*.4f:-90;float sweep=spinner?105:Math.max(10,progress*320);canvas.drawArc(x-9*d,y-9*d,x+9*d,y+9*d,angle,sweep,false,paint);paint.setStyle(Paint.Style.FILL);
  canvas.restoreToCount(layer);
  if(spinner&&isShown())postInvalidateOnAnimation();
 }
}
