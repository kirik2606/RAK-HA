package ru.rak.ha;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.widget.EditText;

/** Resolve the same colors for an activity, canvas or remote widget without mutating Activity state. */
final class AppPalette {
 final boolean light,amoled;
 final int bg,panel,text,muted,border,good,warn,accent;
 private AppPalette(boolean l,boolean a,int raw){
  light=l;amoled=a;bg=l?0xfff1f4f7:a?0xff000000:0xff101923;panel=l?0xffffffff:a?0xff141719:0xff1d2b38;
  text=l?0xff172732:0xffedf4f9;muted=l?0xff546471:0xffa8bac9;border=l?0xffd5dfe6:a?0xff353b3e:0xff304453;warn=l?0xffa64d10:0xffffc477;
  accent=accessibleAccent(raw,l,bg,panel);good=accent;
 }
 static AppPalette read(Context c){
  SharedPreferences p=c.getSharedPreferences("settings",0);String mode=p.getString("theme_mode","system");
  boolean light="light".equals(mode)||("system".equals(mode)&&(c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)!=Configuration.UI_MODE_NIGHT_YES);
  int i=Math.max(0,Math.min(MainActivity.PALETTE_NAMES.length-1,p.getInt("accent_index",0)));
  int raw=p.getBoolean("custom_accent",false)?p.getInt("custom_color",0xff609fff):(light?MainActivity.LIGHT_ACCENTS:MainActivity.DARK_ACCENTS)[i];
  return new AppPalette(light,"amoled".equals(mode),raw);
 }
 static int accessibleAccent(int color,boolean light,int bg,int panel){
  float[] hsv=new float[3];Color.colorToHSV(color,hsv);int result=Color.HSVToColor(hsv);
  for(int n=0;n<40&&(MainActivity.contrast(result,bg)<4.5||MainActivity.contrast(result,panel)<4.5);n++){
   if(light)hsv[2]=Math.max(0,hsv[2]-.035f);else{hsv[2]=Math.min(1,hsv[2]+.035f);hsv[1]=Math.max(0,hsv[1]-.025f);}result=Color.HSVToColor(hsv);
  }return result;
 }
 /** Decorative text on a tinted surface must still meet the text contrast target. */
 static int statusSurface(int base,int foreground){
  return statusSurface(base,foreground,10);
 }
 static int statusSurface(int base,int foreground,int tint){
  for(int n=tint;n>=0;n--){int surface=DesignTokens.tint(base,foreground,n);if(MainActivity.contrast(surface,foreground)>=4.5)return surface;}
  return base;
 }
 static void tintInput(EditText e,int accent){
  e.setHighlightColor((accent&0xffffff)|0x44000000);e.setLinkTextColor(accent);
  Drawable cursor=e.getTextCursorDrawable();if(cursor!=null){cursor=cursor.mutate();cursor.setTint(accent);e.setTextCursorDrawable(cursor);}
  Drawable left=e.getTextSelectHandleLeft(),right=e.getTextSelectHandleRight(),handle=e.getTextSelectHandle();
  if(left!=null){left=left.mutate();left.setTint(accent);e.setTextSelectHandleLeft(left);}
  if(right!=null){right=right.mutate();right.setTint(accent);e.setTextSelectHandleRight(right);}
  if(handle!=null){handle=handle.mutate();handle.setTint(accent);e.setTextSelectHandle(handle);}
 }
}
