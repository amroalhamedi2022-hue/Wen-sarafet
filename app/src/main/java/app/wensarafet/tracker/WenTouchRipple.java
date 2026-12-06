package app.wensarafet.tracker;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

/** Foreground only: never replaces glass materials, touch handlers or business actions. */
final class WenTouchRipple {
    private WenTouchRipple() {}
    private static final java.util.WeakHashMap<View,Boolean> BOUND_WINDOWS=new java.util.WeakHashMap<>();

    static void bindWindow(View root){
        if(root==null)return;
        bindTree(root);
        if(BOUND_WINDOWS.containsKey(root))return;
        BOUND_WINDOWS.put(root,Boolean.TRUE);
        final android.view.ViewTreeObserver.OnGlobalLayoutListener layout=()->bindTree(root);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            private android.view.ViewTreeObserver observer;
            private void attach(){
                observer=root.getViewTreeObserver();
                if(observer.isAlive())observer.addOnGlobalLayoutListener(layout);
            }
            @Override public void onViewAttachedToWindow(View v){attach();bindTree(v);}
            @Override public void onViewDetachedFromWindow(View v){
                if(observer!=null&&observer.isAlive())observer.removeOnGlobalLayoutListener(layout);
                observer=null;
            }
            {if(root.isAttachedToWindow())attach();}
        });
    }

    static void bindTree(View root) {
        if(root==null)return;
        bind(root);
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++)bindTree(group.getChildAt(i));
        }
    }
    static void bind(View view){
        if(view==null||(!view.isClickable()&&!view.isLongClickable())||view instanceof EditText)return;
        Drawable old=view.getForeground();
        if(old instanceof RippleDrawable||old instanceof RippleLayer||view.getBackground() instanceof RippleDrawable)return;
        int tint=Ui.DARK?0x42FFFFFF:0x26000000;
        RippleDrawable ripple=new RippleDrawable(ColorStateList.valueOf(tint),null,new Mask(view));
        // Preserve optical crown, custom icons, and existing foreground effects.
        view.setForeground(old==null?ripple:new RippleLayer(old,ripple));
    }
    private static final class RippleLayer extends android.graphics.drawable.LayerDrawable{
        RippleLayer(Drawable existing,Drawable ripple){super(new Drawable[]{existing,ripple});setPaddingMode(PADDING_MODE_STACK);}
    }
    private static final class Mask extends Drawable {
        private final View view;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Outline outline=new Outline();
        private final Rect rect=new Rect();
        private final RectF area=new RectF();
        Mask(View view){this.view=view;paint.setColor(Color.WHITE);}
        @Override public void draw(Canvas canvas){
            Rect bounds=getBounds();
            area.set(bounds);
            float radius=Math.min(Ui.dp(view.getContext(),16),Math.min(bounds.width(),bounds.height())*.5f);
            Drawable background=view.getBackground();
            if(background!=null||view.getOutlineProvider()!=null){
                outline.setEmpty();
                try{
                    if(view.getOutlineProvider()!=null)view.getOutlineProvider().getOutline(view,outline);
                    if(outline.isEmpty()&&background!=null)background.getOutline(outline);
                    if(outline.getRect(rect)&&!rect.isEmpty()){
                        area.set(rect);float r=outline.getRadius();
                        if(r>=0)radius=r;
                    }
                }catch(RuntimeException ignored){}
            }
            canvas.drawRoundRect(area,radius,radius,paint);
        }
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
