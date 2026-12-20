package ru.rak.ha;

import android.view.View;
import android.widget.FrameLayout;

/** Chooses the same navigation tabs' placement using the actual space below the header. */
final class NavigationPane extends FrameLayout {
    private final MainActivity owner;
    private final View content;
    private final NavIsland navigation;

    NavigationPane(MainActivity owner,View content,NavIsland navigation) {
        super(owner);
        this.owner=owner;this.content=content;this.navigation=navigation;
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // Keep the landscape rail on the right.
        addView(content);addView(navigation);
    }

    private static int exact(int size){return MeasureSpec.makeMeasureSpec(Math.max(0,size),MeasureSpec.EXACTLY);}

    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int width=MeasureSpec.getSize(widthSpec),height=MeasureSpec.getSize(heightSpec);
        int railHeight=navigation.preferredRailHeight();
        boolean rail=owner.wide()&&height>=railHeight;
        navigation.setRail(rail);
        if(rail){
            int navWidth=Math.min(width,navigation.preferredWidth());
            content.measure(exact(width-navWidth-owner.dp(12)),exact(height));
            navigation.measure(exact(navWidth),exact(railHeight));
        }else{
            int navHeight=Math.min(height,navigation.preferredHeight());
            content.measure(exact(width),exact(height-navHeight-owner.dp(8)));
            navigation.measure(exact(width),exact(navHeight));
        }
        setMeasuredDimension(width,height);
    }

    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
        int width=right-left,height=bottom-top;
        content.layout(0,0,content.getMeasuredWidth(),content.getMeasuredHeight());
        int navWidth=navigation.getMeasuredWidth(),navHeight=navigation.getMeasuredHeight();
        int x=width-navWidth,y=navigation.rail?(height-navHeight)/2:height-navHeight;
        navigation.layout(x,y,x+navWidth,y+navHeight);
    }
}
