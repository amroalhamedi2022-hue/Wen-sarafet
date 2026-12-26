package app.wensarafet.tracker;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.animation.ValueAnimator;
import android.graphics.RuntimeShader;
import android.graphics.RenderEffect;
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

/** Press state only. Leave touch delegates, hit targets and actions intact. */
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
        // The output alpha always comes from the original pixel, including
        // antialiasing, cutouts and transparent icon padding. Never fill the hit box.
        private static final String WATER =
            "uniform shader src; uniform float2 size; uniform float amount; uniform float2 center;"+
            "half4 main(float2 xy){"+
            " half4 base=src.eval(xy); if(base.a<=0.0)return base;"+
            " float2 uv=xy/size; float2 q=uv-center; float r=length(q);"+
            " float dome=1.0-smoothstep(0.02,0.69,r);"+
            " float wave=sin(11.0*r-amount*4.0)*dome;"+
            " float2 sampleAt=clamp(xy-q*size*(0.12*dome+0.045*wave)*amount,float2(0.5),size-0.5);"+
            " half4 wet=src.eval(sampleAt);"+
            " float shine=1.0-smoothstep(0.0,0.14,abs(q.y+0.24+q.x*0.26+q.x*q.x*0.7));"+
            " half3 rgb=mix(base.rgb,wet.rgb*(base.a/max(wet.a,half(0.001))),half(0.65*amount)*wet.a);"+
            " float glint=(0.045+0.21*shine+0.085*wave)*amount*dome;"+
            " return half4(clamp(rgb+half3(0.72,0.91,1.0)*half(glint)*base.a,half3(0.0),half3(base.a)),base.a);}";
        private RuntimeShader water;
        private static boolean unsupported;
        private boolean installed,ownsScale;
        private float lastX=1f,lastY=1f,shiftX,shiftY;
        private boolean ownsShift;
        private void compress(float t){
            if(ownsShift&&(view.getTranslationX()!=shiftX||view.getTranslationY()!=shiftY))ownsShift=false;
            if(ownsShift&&t==0f){
                view.setTranslationX(0f);view.setTranslationY(0f);ownsShift=false;
            }
            if(ownsScale&&(view.getScaleX()!=lastX||view.getScaleY()!=lastY))ownsScale=false;
            if(!ownsScale){
                if(t==0f||view.getScaleX()!=1f||view.getScaleY()!=1f
                        ||view.getHeight()>Ui.dp(view.getContext(),160)
                        ||Math.abs(view.getPivotX()-view.getWidth()*.5f)>1f||Math.abs(view.getPivotY()-view.getHeight()*.5f)>1f
                        ||view.getParent() instanceof View&&"wen_glass_tab_content".equals(((View)view.getParent()).getTag()))return;
                ownsScale=true;
                ownsShift=view.getTranslationX()==0f&&view.getTranslationY()==0f;
            }
            // Asymmetric compression keeps the control inside its resting bounds.
            lastX=1f-.047f*t;lastY=1f-.065f*t;
            view.setScaleX(lastX);view.setScaleY(lastY);
            if(ownsShift){
                // Keep the shift below the extra margin created by compression.
                shiftX=(touchX-.5f)*(1f-lastX)*view.getWidth();
                shiftY=(touchY-.36f)*(1f-lastY)*view.getHeight();
                view.setTranslationX(shiftX);view.setTranslationY(shiftY);
            }
            if(t==0f)ownsScale=false;
        }
        private float touchX=.5f,touchY=.5f;
        @Override public void setHotspot(float x,float y){
            if(view.getWidth()>0&&view.getHeight()>0){
                touchX=.5f+.46f*(Math.max(0f,Math.min(1f,x/view.getWidth()))-.5f);
                touchY=.5f+.46f*(Math.max(0f,Math.min(1f,y/view.getHeight()))-.5f);
            }
        }
        private void update(float value){
            progress=value;
            compress(value);
            int w=view.getWidth(),h=view.getHeight();
            if(value>0f&&!unsupported&&view.isHardwareAccelerated()&&w>1&&h>1
                    &&h<=Ui.dp(view.getContext(),160)&&w*(long)h<=650000L){
                try{
                    if(water==null)water=new RuntimeShader(WATER);
                    water.setFloatUniform("size",(float)w,(float)h);
                    water.setFloatUniform("center",touchX,touchY);
                    water.setFloatUniform("amount",value);
                    view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(water,"src"));
                    installed=true;
                }catch(RuntimeException unavailable){unsupported=true;}
            }
            if(installed&&(value<=0f||unsupported||!view.isAttachedToWindow())){
                view.setRenderEffect(null);installed=false;water=null;
            }
            invalidateSelf();
        }

        private ValueAnimator animation;
        private float progress;
        private boolean pressed;
        FluidPress(View view){this.view=view;}
        @Override public boolean setVisible(boolean visible,boolean restart){
            if(!visible&&(pressed||progress!=0f||installed)){if(animation!=null)animation.cancel();pressed=false;update(0f);}
            return super.setVisible(visible,restart);
        }
        @Override public boolean isStateful(){return true;}
        @Override protected boolean onStateChange(int[] state){
            boolean down=false,enabled=false;
            for(int value:state){if(value==android.R.attr.state_pressed)down=true;if(value==android.R.attr.state_enabled)enabled=true;}
            down=down&&enabled;if(down==pressed)return false;pressed=down;
            if(animation!=null)animation.cancel();
            PowerManager power=view.getContext().getSystemService(PowerManager.class);
            if(!ValueAnimator.areAnimatorsEnabled()||(power!=null&&power.isPowerSaveMode())){
                compress(0f);progress=down?.65f:0f;if(installed){view.setRenderEffect(null);installed=false;water=null;}invalidateSelf();return true;
            }
            animation=ValueAnimator.ofFloat(progress,down?1f:0f);
            animation.setDuration(down?(view.isLongClickable()?Math.min(360,android.view.ViewConfiguration.getLongPressTimeout()):155):210);
            animation.setInterpolator(down?new android.view.animation.PathInterpolator(.18f,.84f,.18f,1f)
                    :new android.view.animation.PathInterpolator(.2f,.95f,.24f,1f));
            animation.addUpdateListener(a->update((float)a.getAnimatedValue()));animation.start();return true;
        }
        @Override public void jumpToCurrentState(){if(animation!=null)animation.cancel();update(pressed?1f:0f);}

        @Override public void draw(Canvas canvas){
            if(progress<=0f||installed)return;
            // Software fallback: draw only inside a proven round rect. Unknown
            // contours and transparent icons must never get a rectangular plate.
            Drawable bg=view.getBackground();
            if(bg==null||view.getOutlineProvider()==null)return;
            outline.setEmpty();
            view.getOutlineProvider().getOutline(view,outline);
            if(!outline.getRect(rect)||rect.isEmpty()||!rect.intersect(getBounds()))return;
            float radius=outline.getRadius();
            if(radius<=0f){
                if(!(bg instanceof android.graphics.drawable.ColorDrawable)
                        ||Color.alpha(((android.graphics.drawable.ColorDrawable)bg).getColor())==0)return;
                radius=Math.min(rect.width(),rect.height())*.5f;
            }
            area.set(rect);
            float inset=Math.max(1f,Math.min(area.width(),area.height())*.075f);
            area.inset(inset,inset);
            if(area.isEmpty())return;
            float r=Math.max(0f,radius-inset);
            paint.setColor(Color.argb((int)(32*progress),112,198,235));
            canvas.drawRoundRect(area,r,r,paint);
        }
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
        @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
