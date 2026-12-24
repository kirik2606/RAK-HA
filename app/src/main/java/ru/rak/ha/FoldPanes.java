package ru.rak.ha;
import android.graphics.Rect;
import android.view.*;
import android.widget.*;

/** Two independent scroll regions on expanded and separating-fold windows. */
final class FoldPanes extends FrameLayout {
 private static final int SCROLL_TOP_DP=3;
 final MainActivity a;final LinearLayout controls,sensors,stack;final RefreshScroll single,first,second;String layoutKey="";java.util.function.BooleanSupplier repeatRefresh=()->false;Runnable onRefresh;boolean refreshing;
 FoldPanes(MainActivity owner){super(owner);a=owner;controls=a.vertical();sensors=a.vertical();stack=a.vertical();single=scroll();first=scroll();second=scroll();single.addView(stack);stack.addView(controls,new LinearLayout.LayoutParams(-1,-2));stack.addView(sensors,new LinearLayout.LayoutParams(-1,-2));addView(single,new FrameLayout.LayoutParams(-1,-1));}
 RefreshScroll scroll(){RefreshScroll s=new RefreshScroll(a,()->{if(onRefresh!=null)onRefresh.run();},()->repeatRefresh.getAsBoolean());s.setFillViewport(false);s.setClipToPadding(false);s.setPadding(0,a.dp(SCROLL_TOP_DP),0,a.dp(4));return s;}
 // Only the left/combined scroll owns Auto's primary row. Preserve all bottom
 // and side insets, including the independent sensors pane.
 void tightPrimaryInset(boolean tight){
  int top=a.dp(tight?0:SCROLL_TOP_DP);
  setScrollTop(single,top);setScrollTop(first,top);
 }
 private static void setScrollTop(RefreshScroll s,int top){
  if(s.getPaddingTop()!=top)s.setPadding(s.getPaddingLeft(),top,s.getPaddingRight(),s.getPaddingBottom());
 }
 void refreshing(boolean on){refreshing=on;single.setRefreshing(on);first.setRefreshing(on);second.setRefreshing(on);}
 static void detach(View v){if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);}
 @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){super.onSizeChanged(w,h,oldW,oldH);post(()->arrange());}
 void arrange(){
  if(!isAttachedToWindow()||getWidth()==0||getHeight()==0)return;int w=getWidth(),h=getHeight(),gap=a.dp(DesignTokens.GAP),min=a.dp(180);
  int[] origin=new int[2];getLocationInWindow(origin);Rect hinge=a.hinge;
  Rect left=new Rect(0,0,w,h),right=null;boolean horizontal=false;
  if(hinge!=null){int start=a.hingeHorizontal?hinge.top-origin[1]:hinge.left-origin[0],end=a.hingeHorizontal?hinge.bottom-origin[1]:hinge.right-origin[0],total=a.hingeHorizontal?h:w;
   if(start>0&&end<total){int before=start-gap/2,after=end+gap/2;if(before>=min&&total-after>=min&&(a.hingeHorizontal||a.wide())){if(a.hingeHorizontal){horizontal=true;left.bottom=before;right=new Rect(0,after,w,h);}else{left.right=before;right=new Rect(after,0,w,h);}}
    else if(a.hingeHorizontal){if(before>=total-after)left.bottom=Math.max(1,before);else left.top=Math.min(h-1,after);}else{if(before>=total-after)left.right=Math.max(1,before);else left.left=Math.min(w-1,after);}}
  }else if(a.wide()&&w>=a.dp(560)){left.right=Math.max(a.dp(260),Math.min(a.dp(460),(int)((w-gap)*.43f)));right=new Rect(left.right+gap,0,w,h);}
  String key=left.toString()+"|"+(right==null?"single":right.toString());if(key.equals(layoutKey))return;layoutKey=key;
  a.cancelHolds(controls);single.cancelPull();first.cancelPull();second.cancelPull();detach(controls);detach(sensors);removeAllViews();
  if(right==null){int width=Math.min(left.width(),a.dp(600));int inset=(left.width()-width)/2;Rect centered=new Rect(left.left+inset,left.top,left.left+inset+width,left.bottom);stack.addView(controls,new LinearLayout.LayoutParams(-1,-2));stack.addView(sensors,new LinearLayout.LayoutParams(-1,-2));addView(single,params(centered));}
  else{first.addView(controls);second.addView(sensors);addView(first,params(left));addView(second,params(right));}
 }
 FrameLayout.LayoutParams params(Rect r){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(Math.max(1,r.width()),Math.max(1,r.height()));p.gravity=Gravity.TOP|Gravity.LEFT;p.leftMargin=r.left;p.topMargin=r.top;return p;}
}
