package ru.rak.ha;
import android.view.View;
import android.widget.*;
import android.content.res.ColorStateList;
final class ConnectionProgress {
 static ProgressBar add(MainActivity a){
  ProgressBar p=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
  p.setIndeterminate(true);p.setIndeterminateTintList(ColorStateList.valueOf(MainActivity.ACCENT));
  p.setContentDescription("Выполняется проверка подключения");p.setVisibility(View.GONE);
  a.root.addView(p,new LinearLayout.LayoutParams(-1,a.dp(6)));return p;
 }
 static void set(ProgressBar p,boolean busy){p.setVisibility(busy?View.VISIBLE:View.GONE);}
}
