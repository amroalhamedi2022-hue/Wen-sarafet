package app.wensarafet.tracker;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.animation.ValueAnimator;
import android.graphics.RuntimeShader;
import android.graphics.RenderEffect;
import android.os.PowerManager;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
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
        WenLiquidFeedback.prepare(root.getContext());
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
        if(view==null||(!view.isClickable()&&!view.isLongClickable())||view instanceof EditText||view instanceof android.widget.SeekBar
                ||view.getParent() instanceof View&&"wen_glass_tab_content".equals(((View)view.getParent()).getTag()))return;
        Drawable old=view.getForeground();
        if(old instanceof FluidPress||old instanceof RippleLayer)return;
        if(view.getBackground() instanceof RippleDrawable)((RippleDrawable)view.getBackground().mutate()).setColor(ColorStateList.valueOf(Color.TRANSPARENT));
        if(old instanceof RippleDrawable)old=null;
        FluidPress fluid=new FluidPress(view);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View v){}
            @Override public void onViewDetachedFromWindow(View v){fluid.reset();}
        });
        view.setForeground(old==null?fluid:new RippleLayer(old,fluid));
    }
    private static final class RippleLayer extends android.graphics.drawable.LayerDrawable{
        RippleLayer(Drawable existing,Drawable ripple){super(new Drawable[]{existing,ripple});setPaddingMode(PADDING_MODE_STACK);}
    }
    private static final class FluidPress extends Drawable {
        private final View view;
        // The output alpha always comes from the original pixel, including
        // antialiasing, cutouts and transparent icon padding. Never fill the hit box.
        // Kit magnification, directional specular spotlight and optical shockwave.
        // Preserve source alpha and clamp all RGB to premultiplied alpha.
        private static final String WATER =
            "uniform shader src; uniform float2 size; uniform float amount; uniform float2 center; uniform float shock; uniform float fab;"+
            "float smin(float a,float b,float k){float h=max(k-abs(a-b),0.0)/k;return min(a,b)-h*h*k*0.25;}"+
            "half4 main(float2 xy){"+
            " half4 base=src.eval(xy); if(base.a<=0.0)return base;"+
            " float2 q=(xy/size-center);float r=length(q);float dome=1.0-smoothstep(0.03,0.72,r);"+
            " float2 origin=center*size;float mag=mix(1.0,1.15,amount*dome);"+
            " float2 sampleAt=origin+(xy-origin)/mag;"+
            " float ring=0.0;if(shock>0.001&&shock<0.999){"+
            " float2 delta=xy-origin;float dist=length(delta);float band=max(3.0,min(size.x,size.y)*0.24);"+
            " float gap=dist-shock*length(size)*0.65;ring=exp(-gap*gap/(band*band))*(1.0-shock);"+
            " sampleAt-=delta/max(0.001,dist)*ring*min(14.0,0.16*min(size.x,size.y));}"+
            " half4 wet=src.eval(clamp(sampleAt,float2(0.5),size-0.5));"+
            " float spotlight=exp(-r*r*9.0);float edge=pow(1.0-dome,2.35);"+
            " half3 rgb=mix(base.rgb,wet.rgb*(base.a/max(wet.a,half(0.001))),half(0.65*amount)*wet.a);"+
            " float droplet=smin(length(q)-0.24,length(q-float2(0.16,-0.12)*amount)-0.15,0.14);"+
            " float fusion=(1.0-smoothstep(-0.03,0.07,droplet))*fab*amount;"+
            " float glint=(0.20*spotlight+0.10*edge)*amount+0.23*ring+0.10*fusion;"+
            " return half4(clamp(rgb+half3(1.0)*half(glint)*base.a,half3(0.0),half3(base.a)),base.a);}";
        // Single spare for serial taps. Simultaneous presses never share uniforms.
        private static RuntimeShader spare;
        private RuntimeShader water;
        private void releaseWater(){
            if(installed){view.setRenderEffect(null);installed=false;}
            if(water!=null&&!unsupported&&spare==null)spare=water;
            water=null;
        }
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
            float squeeze=t*(1f-t);
            lastX=1f-.025f*t;
            lastY=1f-.088f*t-.020f*squeeze;
            view.setScaleX(lastX);view.setScaleY(lastY);
            if(ownsShift){
                // Keep the shift below the extra margin created by compression.
                shiftX=(touchX-.5f)*(1f-lastX)*view.getWidth();
                shiftY=(touchY-.5f)*(1f-lastY)*view.getHeight();
                view.setTranslationX(shiftX);view.setTranslationY(shiftY);
            }
            if(t==0f)ownsScale=false;
        }
        private float touchX=.5f,touchY=.5f;
        @Override public void setHotspot(float x,float y){
            if(view.getWidth()>0&&view.getHeight()>0){
                float oldX=touchX,oldY=touchY;
                touchX=.5f+.88f*(Math.max(0f,Math.min(1f,x/view.getWidth()))-.5f);
                touchY=.5f+.88f*(Math.max(0f,Math.min(1f,y/view.getHeight()))-.5f);
                if(pressed&&progress>0f&&(animation==null||!animation.isRunning())
                        &&(Math.abs(oldX-touchX)+Math.abs(oldY-touchY)>.003f))update(progress);
            }
        }
        private void update(float value){
            progress=Math.max(0f,Math.min(1f,value));
            value=progress;
            if(view.getBackground() instanceof app.wensarafet.glass.WenFabBubbleDrawable)
                ((app.wensarafet.glass.WenFabBubbleDrawable)view.getBackground()).setPress(value);
            compress(value);
            int w=view.getWidth(),h=view.getHeight();
            if(value>0f&&!unsupported&&view.isHardwareAccelerated()&&w>1&&h>1
                    &&h<=Ui.dp(view.getContext(),160)&&w*(long)h<=650000L){
                try{
                    if(water==null){water=spare;spare=null;if(water==null)water=new RuntimeShader(WATER);}
                    water.setFloatUniform("size",(float)w,(float)h);
                    water.setFloatUniform("center",touchX,touchY);
                    water.setFloatUniform("amount",value);
                    water.setFloatUniform("shock",shock);
                    water.setFloatUniform("fab","wen_intro_fab".equals(view.getTag())?1f:0f);
                    view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(water,"src"));
                    installed=true;
                }catch(RuntimeException unavailable){unsupported=true;}
            }
            if(installed&&(value<=0f||unsupported||!view.isAttachedToWindow())){
                releaseWater();
            }
            invalidateSelf();
        }

        private ValueAnimator animation,shockAnimation;
        private float progress,shock;
        private boolean pressed,checkedAtDown;
        private int holdStep;
        private final boolean defaultSound;
        private final Runnable holdPulse=new Runnable(){
            @Override public void run(){
                if(!pressed||!view.isAttachedToWindow()||!view.hasWindowFocus())return;
                if(++holdStep<=5){WenLiquidFeedback.holdPulse(view,holdStep);view.postDelayed(this,192L);}
                else {
                    WenLiquidFeedback.holdComplete(view); // sound/optics only, never performClick or confirm an operation
                    if(motionEnabled()){
                        shockAnimation=ValueAnimator.ofFloat(.01f,1f);shockAnimation.setDuration(520L);
                        shockAnimation.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
                        shockAnimation.addUpdateListener(a->{shock=(float)a.getAnimatedValue();update(progress);});
                        shockAnimation.start();
                    }
                }
            }
        };
        FluidPress(View view){this.view=view;defaultSound=view.isSoundEffectsEnabled();}
        private void cancelHold(){
            view.removeCallbacks(holdPulse);
            if(shockAnimation!=null){shockAnimation.cancel();shockAnimation=null;}
            shock=0f;
        }
        void reset(){
            cancelHold();if(animation!=null){animation.cancel();animation=null;}
            pressed=false;update(0f);releaseWater();view.setSoundEffectsEnabled(defaultSound);
        }
        @Override public boolean setVisible(boolean visible,boolean restart){
            if(!visible&&(pressed||progress!=0f||installed))reset();
            return super.setVisible(visible,restart);
        }
        @Override public boolean isStateful(){return true;}
        @Override protected boolean onStateChange(int[] state){
            boolean down=false,enabled=false;
            for(int value:state){if(value==android.R.attr.state_pressed)down=true;if(value==android.R.attr.state_enabled)enabled=true;}
            down=down&&enabled;if(down==pressed)return false;pressed=down;
            if(animation!=null)animation.cancel();
            cancelHold();
            if(down){
                view.setSoundEffectsEnabled(defaultSound&&!WenLiquidFeedback.soundEnabled(view.getContext()));
                if(view instanceof android.widget.CompoundButton){
                    checkedAtDown=((android.widget.CompoundButton)view).isChecked();
                }else if(!"wen_intro_fab".equals(view.getTag()))WenLiquidFeedback.tap(view);
                if(view.isAttachedToWindow()){holdStep=0;view.postDelayed(holdPulse,192L);}
            }else if(view instanceof android.widget.CompoundButton){
                final boolean before=checkedAtDown;
                view.post(()->{if(view.isAttachedToWindow()){
                    boolean now=((android.widget.CompoundButton)view).isChecked();
                    if(now!=before)WenLiquidFeedback.switchToggle(view,now);
                }});
            }
            if(!motionEnabled()){update(0f);return true;}
            // Finite Kit spring, same stateful native press path; no new touch or long-click listener.
            animation=ValueAnimator.ofFloat(progress,down?1f:0f);
            animation.setDuration(down?355L:310L);
            animation.setInterpolator(f->WenLiquidPhysics.spring(f,WenLiquidPhysics.BUTTON_STIFFNESS,WenLiquidPhysics.BUTTON_DAMPING,.39f));
            animation.addUpdateListener(a->update((float)a.getAnimatedValue()));
            animation.start();return true;
        }
        private boolean motionEnabled(){
            PowerManager power=view.getContext().getSystemService(PowerManager.class);
            return ValueAnimator.areAnimatorsEnabled()&&(power==null||!power.isPowerSaveMode());
        }
        @Override public void jumpToCurrentState(){
            if(animation!=null)animation.cancel();
            update(pressed&&motionEnabled()?1f:0f);
        }
        // No overlay geometry, even on software Canvas. Unsupported devices
        // keep only the deformation of the original view and its existing alpha.
        @Override public void draw(Canvas canvas){}
        @Override public void setAlpha(int alpha){}
        @Override public void setColorFilter(ColorFilter filter){}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
