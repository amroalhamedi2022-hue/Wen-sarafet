package app.wensarafet.tracker;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.animation.ValueAnimator;
import android.graphics.Path;
import android.os.PowerManager;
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
        if(old instanceof FluidPress||old instanceof RippleLayer)return;
        if(view.getBackground() instanceof RippleDrawable)((RippleDrawable)view.getBackground().mutate()).setColor(ColorStateList.valueOf(Color.TRANSPARENT));
        if(old instanceof RippleDrawable)old=null;
        Drawable fluid=new FluidPress(view);
        view.setForeground(old==null?fluid:new RippleLayer(old,fluid));
    }
    private static final class RippleLayer extends android.graphics.drawable.LayerDrawable{
        RippleLayer(Drawable existing,Drawable ripple){super(new Drawable[]{existing,ripple});setPaddingMode(PADDING_MODE_STACK);}
    }
    private static final class FluidPress extends Drawable {
        private final View view;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Outline outline=new Outline();
        private final Rect rect=new Rect();
        private final RectF area=new RectF();
        private final Path clip=new Path();
        private final Path wave=new Path();
        private final Path rim=new Path();
        private final Path trace=new Path();
        private final android.graphics.PathMeasure measure=new android.graphics.PathMeasure();
        private ValueAnimator animation;
        private float progress;
        private boolean pressed;
        FluidPress(View view){this.view=view;paint.setColor(Color.WHITE);}
        @Override public boolean isStateful(){return true;}
        @Override protected boolean onStateChange(int[] state){
            boolean down=false,enabled=false;
            for(int value:state){if(value==android.R.attr.state_pressed)down=true;if(value==android.R.attr.state_enabled)enabled=true;}
            down=down&&enabled;if(down==pressed)return false;pressed=down;
            if(animation!=null)animation.cancel();
            PowerManager power=view.getContext().getSystemService(PowerManager.class);
            if(!ValueAnimator.areAnimatorsEnabled()||(power!=null&&power.isPowerSaveMode())){
                progress=down?.65f:0f;invalidateSelf();return true;
            }
            animation=ValueAnimator.ofFloat(progress,down?1f:0f);
            animation.setDuration(down?(view.isLongClickable()?android.view.ViewConfiguration.getLongPressTimeout():155):160);
            animation.setInterpolator(new android.view.animation.PathInterpolator(.2f,.7f,.25f,1f));
            animation.addUpdateListener(a->{progress=(float)a.getAnimatedValue();invalidateSelf();});animation.start();return true;
        }
        @Override public void jumpToCurrentState(){if(animation!=null)animation.cancel();progress=pressed?1f:0f;invalidateSelf();}

        @Override public void draw(Canvas canvas){
            if(progress<=0f)return;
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
            if(area.isEmpty())return;
            int save=canvas.save();clip.reset();clip.addRoundRect(area,radius,radius,Path.Direction.CW);canvas.clipPath(clip);
            // A small cohesive liquid highlight; never expands beyond its owner's outline.
            float y=area.bottom-area.height()*(.12f+.88f*progress);
            float amplitude=Math.min(area.height()*.085f,Ui.dp(view.getContext(),5))*(1f-progress);
            wave.reset();wave.moveTo(area.left,area.bottom);wave.lineTo(area.left,y);
            wave.cubicTo(area.left+area.width()*.30f,y-amplitude,area.left+area.width()*.65f,y+amplitude,area.right,y-amplitude*.3f);
            wave.lineTo(area.right,area.bottom);wave.close();
            paint.setStyle(Paint.Style.FILL);paint.setShader(null);
            paint.setColor(Ui.DARK?0x28FFFFFF:0x1A5879A4);
            canvas.drawPath(wave,paint);
            float stroke=Math.max(1f,view.getResources().getDisplayMetrics().density*1.25f);
            area.inset(stroke,stroke);
            if(!area.isEmpty()){
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);
                paint.setColor(Ui.DARK?0x99FFFFFF:0x806C84A8);
                paint.setAlpha((int)(130*progress));
                if(view.isLongClickable()){
                    rim.reset();trace.reset();rim.addRoundRect(area,Math.max(0,radius-stroke),Math.max(0,radius-stroke),Path.Direction.CW);
                    measure.setPath(rim,true);measure.getSegment(0,measure.getLength()*progress,trace,true);canvas.drawPath(trace,paint);
                }else canvas.drawRoundRect(area,Math.max(0,radius-stroke),Math.max(0,radius-stroke),paint);
            }
            paint.setStyle(Paint.Style.FILL);paint.setAlpha(255);canvas.restoreToCount(save);
        }
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
