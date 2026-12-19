package ru.rak.ha;

/** Puts added statuses near the car without moving the primary controls below extra tall text. */
final class AutostartLayout {
 enum Mode { ROW,SIDE,SHELF }
 static Mode mode(int widthDp,float fontScale){
  if(widthDp<300||fontScale>1.2f)return Mode.SHELF;
  return widthDp>=525?Mode.SIDE:Mode.ROW;
 }
 static int height(Mode mode,int controlsDp,int windowDp){
  int original=Math.max(150,Math.min(280,(int)(controlsDp*.68f)));
  int diagram=mode==Mode.ROW?Math.min(208,original):original;
  return windowDp<=0?diagram:Math.min(diagram,Math.max(110,(int)(windowDp*.56f)));
 }
}
