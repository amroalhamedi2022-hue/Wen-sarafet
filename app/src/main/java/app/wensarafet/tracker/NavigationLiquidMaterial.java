package app.wensarafet.tracker;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.PowerManager;
import android.view.View;
import android.widget.FrameLayout;

import app.wensarafet.glass.WenNavigationLensDrawable;
import app.wensarafet.glass.WenNavigationTrack;
import com.example.liquidglass.LiquidGlassView;

/** Live refraction behind the tab labels, with a neutral optical rim above them. */
public final class NavigationLiquidMaterial {
    private NavigationLiquidMaterial() {}

    // Final optical pass on the actual tab content, after text and icons have
    // been composed. A capsule distance field limits refraction to the lens.
    private static final String INK =
        "uniform shader src; uniform float2 center; uniform float2 radius; uniform float2 drag;"+
        "half4 main(float2 p){ float2 d=p-center;"+
        " float cap=max(radius.x-radius.y,0.0);"+
        " float2 n=float2(d.x-clamp(d.x,-cap,cap),d.y)/radius.y;"+
        " float r=length(n); if(r>=1.0)return src.eval(p);"+
        " float w=1.0-smoothstep(0.58,1.0,r);"+
        " float lens=(0.046+0.085*drag.x)*w;"+
        " float2 offset=d*lens+n*radius.y*0.055*sin(r*3.14159)*drag.x;"+
        " offset.x+=drag.y*w*radius.y*0.075;"+
        " return src.eval(p-offset); }";

    public static boolean attach(FrameLayout lens, WenNavigationTrack track) {
        PowerManager power = lens.getContext().getSystemService(PowerManager.class);
        if (power != null && power.isPowerSaveMode()) return false;
        try {
            LiquidGlassView glass = new LiquidGlassView(lens.getContext());
            float density = lens.getResources().getDisplayMetrics().density;
            glass.setClickable(false);
            glass.setFocusable(false);
            glass.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            glass.setUseShaderPipeline(true);
            glass.setEnableDynamicBackground(false);
            glass.setVisibility(View.INVISIBLE);
            glass.setEnablePressEffect(false);
            glass.setEnableBackdropBlur(true);
            glass.setBlurAmount(.045f);
            glass.setEnableChromaticAberration(false);
            glass.setDispersionStrength(0f);
            glass.setAberrationIntensity(0f);
            glass.setSaturation(100f);
            glass.setEnableShadow(false);
            glass.setEnableEdgeHighlight(false);
            glass.setCornerRadius(999f);
            glass.setBevelWidth(8f * density);
            glass.setRefractionFalloff(2.15f);
            glass.setRefractionHeight(11f * density);
            glass.setDisplacementScale(16f);
            glass.setEdgeSoftness(1.6f * density);
            glass.setGlassTint(Color.WHITE, 0f);
            // The native renderer samples the page. Blend that sample over the
            // live scene so it cannot form an opaque selected tab.
            glass.setAlpha(.52f);
            FrameLayout.LayoutParams opticalBounds = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            int inset = Ui.dp(lens.getContext(), 2);
            opticalBounds.setMargins(inset, inset, inset, inset);
            lens.addView(glass, opticalBounds);

            WenNavigationLensDrawable rim = new WenNavigationLensDrawable(lens.getContext(), false, true);
            track.setGlassGestureBridge(new WenNavigationTrack.GlassGestureBridge() {
                private float press;
                private View ink;
                private android.graphics.RuntimeShader shader;
                private boolean failed;
                private float lastInkX=Float.NaN,lastHeat,lastLean;
                private void refractInk(float heat){
                    if(failed||!track.isHardwareAccelerated()||lens.getHeight()<2||lens.getWidth()<2)return;
                    if(ink==null)ink=track.findViewWithTag("wen_glass_tab_content");
                    if(ink==null)return;
                    if(heat<=.001f){
                        if(!Float.isNaN(lastInkX))ink.setRenderEffect(null);
                        lastInkX=Float.NaN;return;
                    }
                    float x=lens.getX()+lens.getWidth()*.5f+glass.getTranslationX()-ink.getLeft();
                    if(lastInkX==x&&lastHeat==heat&&lastLean==lean)return;
                    try{
                        if(shader==null)shader=new android.graphics.RuntimeShader(INK);
                        shader.setFloatUniform("center",x,lens.getY()+lens.getHeight()*.5f-ink.getTop());
                        shader.setFloatUniform("radius",Math.max(1f,lens.getWidth()*.5f*glass.getScaleX()-2f*density),
                                Math.max(1f,lens.getHeight()*.5f*glass.getScaleY()-2f*density));
                        shader.setFloatUniform("drag",heat,lean);
                        ink.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"src"));
                        lastInkX=x;lastHeat=heat;lastLean=lean;
                    }catch(RuntimeException unavailable){failed=true;ink.setRenderEffect(null);}
                }
                private float last=Float.NaN, stretch, lean;
                private float blur=.045f;
                private int optics=-1;
                private final Runnable relax=new Runnable(){
                    @Override public void run(){
                        if(!glass.isAttachedToWindow())return;
                        stretch*=.62f;lean*=.62f;
                        if(stretch<.012f){stretch=lean=0f;last=Float.NaN;}
                        render();
                        if(stretch>0f)glass.postOnAnimation(this);
                    }
                };
                private void render(){
                    float heat=Math.min(1f,.64f*press+.78f*stretch);
                    float nextBlur=.045f+.035f*heat;
                    int step=Math.round(heat*14);
                    if(optics!=step){
                        optics=step;
                        float strength=step/14f;
                        blur=nextBlur;
                        glass.setBlurAmount(blur);
                        glass.setBevelWidth((8f+4f*strength)*density);
                        glass.setRefractionHeight((11f+10f*strength)*density);
                        glass.setDisplacementScale(16f+17f*strength);
                        glass.setAlpha(.52f+.16f*strength);
                    }
                    // Compress inside the pill. Keep touch geometry, tab glyphs
                    // and their existing swipe/selection choreography unchanged.
                    glass.setScaleX(1f-.055f*press*(1f-stretch));
                    glass.setScaleY(1f-.115f*stretch-.028f*press);
                    glass.setTranslationX(lean*1.4f*density);
                    refractInk(heat);
                    rim.setMorph(heat);
                    glass.invalidate();track.invalidate();
                }
                @Override public void positionChanged(){
                    float x=lens.getTranslationX();
                    if(!Float.isNaN(last)&&ValueAnimator.areAnimatorsEnabled()){
                        float dx=x-last;
                        if(Math.abs(dx)>.15f*density){
                            float weight=Math.min(1f,Math.abs(dx)/(7f*density));
                            stretch=Math.max(stretch*.8f,weight);
                            lean=.55f*lean+.45f*Math.copySign(weight,dx);
                            glass.removeCallbacks(relax);
                            glass.postOnAnimation(relax);
                        }
                    }
                    last=x;
                    render();
                }
                @Override public void morph(float fraction){
                    press=ValueAnimator.areAnimatorsEnabled()?Math.max(0f,Math.min(1f,fraction)):0f;
                    render();
                }
                @Override public void follow(float pointerX){
                    if(Float.isNaN(last))last=lens.getTranslationX();
                }
                @Override public void reset(){
                    glass.removeCallbacks(relax);last=Float.NaN;
                    press=stretch=lean=0f;render();
                }

                @Override public void drawForeground(Canvas canvas) {
                    if (lens.getWidth() <= 0 || lens.getHeight() <= 0) return;
                    rim.setBounds(0, 0, lens.getWidth(), lens.getHeight());
                    int saved = canvas.save();
                    canvas.translate(lens.getX(), lens.getY());
                    canvas.translate(glass.getTranslationX(),0f);
                    canvas.scale(glass.getScaleX(),glass.getScaleY(),lens.getWidth()*.5f,lens.getHeight()*.5f);
                    rim.draw(canvas);
                    canvas.restoreToCount(saved);
                }
            });

            track.post(() -> {
                if (!track.isAttachedToWindow() || !(track.getParent() instanceof View)) return;
                View dock = (View) track.getParent();
                if (!(dock.getParent() instanceof View)) return;
                // A sibling source keeps the dock and glyphs out of the
                // capture entirely, including when the page is translated.
                View underlay = ((View) dock.getParent())
                        .findViewWithTag(WenScreenVisualMotion.PRIMARY_SCROLL_TAG);
                if (underlay == null) return;
                glass.setBackdropSource(underlay);
                glass.setVisibility(View.VISIBLE);
                android.util.Log.i("WenGlassProbe",
                        "MIT_VIEW_GLASS_BACKDROP_BOUND source=primary-scroll");
            });
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            lens.removeAllViews();
            track.setGlassGestureBridge(null);
            return false;
        }
    }
}
