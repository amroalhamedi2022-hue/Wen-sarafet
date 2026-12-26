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
    // Kit capsule SDF, 1.15x center optics, pure edge bend, premultiplied light.
    // Only the original tab ink is sampled; the separate native material samples the page.
    private static final String INK =
        "uniform shader src; uniform float2 size; uniform float2 center; uniform float2 radius; uniform float active; uniform float dark;"+
        "float box(float2 p,float2 b,float r){float2 q=abs(p)-b+float2(r);return min(max(q.x,q.y),0.0)+length(max(q,0.0))-r;}"+
        "half4 main(float2 p){float2 q=p-center;float2 h=max(radius,float2(1.0));float r=min(h.x,h.y);"+
        "float d=box(q,h,r);half4 original=src.eval(p);if(active<=0.001||d>0.0)return original;"+
        "float depth=clamp(-d/r,0.0,1.0);float edge=pow(1.0-depth,2.35);"+
        "float mag=mix(1.0,1.15,active);float bend=1.0-0.135*edge*active;"+
        "half4 c=src.eval(clamp(center+q/mag*bend,float2(0.5),size-0.5));"+
        "float2 normal=normalize(q/h+float2(0.0001));float top=clamp(dot(normal,normalize(float2(-0.55,-0.83))),0.0,1.0);"+
        "float bottom=clamp(dot(normal,normalize(float2(0.55,0.83))),0.0,1.0);"+
        "float rim=smoothstep(-5.5,-0.5,d);float aa=1.0-smoothstep(-1.5,0.0,d);"+
        "float light=active*((dark>0.5?0.10:0.18)*(0.55+0.45*edge)+(0.28+0.58*pow(top,1.8)+0.28*pow(bottom,2.2))*rim);"+
        "half a=half(clamp(light*0.55,0.0,0.75));half4 lit=half4(c.rgb*(1.0-a)+half3(a),c.a+(1.0-c.a)*a);"+
        "return mix(original,lit,half(aa));}";

    public static boolean attach(FrameLayout lens, WenNavigationTrack track) {
        PowerManager power = lens.getContext().getSystemService(PowerManager.class);
        final boolean lowPower = power != null && power.isPowerSaveMode();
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
                private float lastInkX=Float.NaN,lastHeat,lastWidth,lastHeight;
                
                private int hovered=-1;
                private void refractInk(float heat){
                    if(ink==null)ink=track.findViewWithTag("wen_glass_tab_content");
                    if(ink==null)return;
                    if(heat<=.002f){
                        if(!Float.isNaN(lastInkX))ink.setRenderEffect(null);
                        lastInkX=Float.NaN;return;
                    }
                    if(failed||!track.isHardwareAccelerated()||lens.getHeight()<2||lens.getWidth()<2)return;
                    float x=lens.getX()+lens.getWidth()*.5f+glass.getTranslationX()-ink.getLeft();
                    float halfW=Math.max(1f,lens.getWidth()*.5f*glass.getScaleX()-2f*density);
                    float halfH=Math.max(1f,lens.getHeight()*.5f*glass.getScaleY()-2f*density);
                    if(lastInkX==x&&lastHeat==heat&&lastWidth==halfW&&lastHeight==halfH)return;
                    try{
                        if(shader==null)shader=new android.graphics.RuntimeShader(INK);
                        shader.setFloatUniform("center",x,lens.getY()+lens.getHeight()*.5f-ink.getTop());
                        shader.setFloatUniform("radius",halfW,halfH);
                        shader.setFloatUniform("size",Math.max(1f,ink.getWidth()),Math.max(1f,ink.getHeight()));
                        shader.setFloatUniform("active",heat);
                        shader.setFloatUniform("dark",Ui.DARK?1f:0f);
                        ink.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"src"));
                        lastInkX=x;lastHeat=heat;lastWidth=halfW;lastHeight=halfH;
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
                    float heat=lowPower?0f:Math.min(1f,press);
                    if(!ValueAnimator.areAnimatorsEnabled())heat=0f;
                    boolean visible=heat>.002f&&glass.getTag()!=null&&track.isAttachedToWindow();
                    int visibility=visible?View.VISIBLE:View.INVISIBLE;
                    if(glass.getVisibility()!=visibility)glass.setVisibility(visibility);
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
                    float wide=1f+.09f*heat+.18f*stretch*heat;
                    glass.setScaleX(wide);
                    glass.setScaleY((1f+.09f*heat)/(float)Math.sqrt(1f+.18f*stretch*heat));
                    glass.setTranslationX(0f);
                    refractInk(heat);
                    rim.setMorph(heat);
                    glass.invalidate();track.invalidate();
                }
                @Override public void positionChanged(){
                    float x=lens.getTranslationX();
                    if(press>.002f&&!Float.isNaN(last)&&ValueAnimator.areAnimatorsEnabled()&&!lowPower){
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
                    if(press<=.002f){glass.removeCallbacks(relax);stretch=lean=0f;hovered=-1;}
                    render();
                }
                @Override public void follow(float pointerX){
                    if(Float.isNaN(last))last=lens.getTranslationX();
                    View content=track.findViewWithTag("wen_glass_tab_content");
                    if(content instanceof android.view.ViewGroup){
                        android.view.ViewGroup tabs=(android.view.ViewGroup)content;
                        int nearest=-1;float distance=Float.MAX_VALUE;
                        for(int i=0;i<tabs.getChildCount();i++){
                            View item=tabs.getChildAt(i);
                            float diff=Math.abs(pointerX-(item.getLeft()+item.getWidth()*.5f));
                            if(diff<distance){distance=diff;nearest=i;}
                        }
                        if(nearest>=0&&nearest!=hovered){
                            if(hovered<0)WenLiquidFeedback.navStart(track);else WenLiquidFeedback.navCross(track);
                            hovered=nearest;
                        }
                    }
                }
                @Override public void reset(){
                    glass.removeCallbacks(relax);last=Float.NaN;
                    press=stretch=lean=0f;hovered=-1;render();
                }

                @Override public void drawForeground(Canvas canvas) {
                    if (lens.getWidth() <= 0 || lens.getHeight() <= 0 || (press>.002f&&!failed&&!lowPower)) return;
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
                glass.setTag(Boolean.TRUE); // marked ready; remains invisible until touch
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
