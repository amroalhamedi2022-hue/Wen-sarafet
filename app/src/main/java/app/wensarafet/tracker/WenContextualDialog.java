package app.wensarafet.tracker;

import android.app.Activity;
import android.app.Dialog;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.graphics.Outline;
import android.view.ViewOutlineProvider;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

/** Shared-origin compact glass panel. Only the transient bridge deforms; the settled panel is clean. */
final class WenContextualDialog {
    private final Activity activity;
    private final View source;
    private final Dialog dialog;
    private final GlassRoot root;
    private final LinearLayout panel;
    private final ScrollView content;
    private final View footer;
    private final TextView title;
    private SpringAnimation animator;
    private float progress=0f,originX,originY,scaleX=.90f,scaleY=.90f;
    private final RectF anchor=new RectF();
    private final float[] adjacentEdges = {-1f, -1f};
    private boolean ready,closing,hasAnchor;
    private int targetX,targetY;
    private View blurredContent;
    private View initialAction, hoveredAction;
    private boolean slidingActions;
    private final int[] actionLocation = new int[2];
    WenContextualDialog(Activity activity,View source,ScrollView content){
        this(activity,source,"تفاصيل العملية",content,null);
    }
    WenContextualDialog(Activity activity,View source,String heading,ScrollView content,View footer){
        this.activity=activity;this.source=source;this.content=content;this.footer=footer;
        dialog=new Dialog(activity){
            @Override public void onBackPressed(){WenContextualDialog.this.close(null);}

            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                WenTouchRipple.followPointer(getWindow().getDecorView(), event);
                return routeActionSlide(event) || super.dispatchTouchEvent(event);
            }

            private boolean routeActionSlide(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    initialAction = actionAt(event.getRawX(), event.getRawY());
                    return false;
                }
                if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
                    boolean consumed = slidingActions;
                    clearActionSlide();
                    return consumed;
                }
                if (initialAction == null) return false;
                if (action == MotionEvent.ACTION_MOVE) {
                    View next = actionAt(event.getRawX(), event.getRawY());
                    long held = event.getEventTime() - event.getDownTime();
                    if (!slidingActions && next != null && next != initialAction && held >= 300) {
                        MotionEvent cancel = MotionEvent.obtain(event);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                        slidingActions = true;
                    }
                    if (slidingActions && hoveredAction != next) {
                        if (hoveredAction != null) hoveredAction.setPressed(false);
                        hoveredAction = next;
                        if (next != null) next.setPressed(true);
                    }
                    if (slidingActions && next != null) {
                        next.drawableHotspotChanged(event.getRawX() - actionLocation[0],
                                event.getRawY() - actionLocation[1]);
                    }
                    return slidingActions;
                }
                if (action == MotionEvent.ACTION_UP) {
                    boolean consumed = slidingActions;
                    View selected = consumed ? actionAt(event.getRawX(), event.getRawY()) : null;
                    clearActionSlide();
                    if (selected != null) selected.performClick();
                    return consumed;
                }
                return slidingActions;
            }
        };
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setOnKeyListener((d,key,event)->{
            if(key!=android.view.KeyEvent.KEYCODE_BACK)return false;
            if(event.getAction()==android.view.KeyEvent.ACTION_UP&&!event.isCanceled())close(null);
            return true;
        });
        root=new GlassRoot(activity);
        panel=Ui.column(activity);
        panel.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(22));
            }
        });
        panel.setClipToOutline(true);panel.setClickable(true);
        panel.setPadding(dp(12),dp(8),dp(12),dp(10));
        title=Ui.text(activity,heading,17,Ui.TEXT,true);
        title.setGravity(Gravity.CENTER);title.setMinHeight(dp(38));
        title.setPadding(0,dp(5),0,dp(5));
        panel.addView(title,new LinearLayout.LayoutParams(-1,-2));
        content.setFillViewport(false);
        content.setVerticalScrollBarEnabled(false);
        panel.addView(content,new LinearLayout.LayoutParams(-1,-2));
        if(footer!=null)panel.addView(footer,new LinearLayout.LayoutParams(-1,-2));
        panel.setAlpha(0f);
        root.addView(panel,new FrameLayout.LayoutParams(1,1,Gravity.TOP|Gravity.LEFT));
        root.setOnClickListener(v->close(null));
        dialog.setContentView(root);
        dialog.getWindow().setWindowAnimations(0);
        dialog.setOnCancelListener(d->stopAnimation());
        dialog.setOnDismissListener(d -> {
            stopAnimation();
            clearActionSlide();
            clearBlur();
        });
    }
    private int dp(int value){return Ui.dp(activity,value);}
    private boolean motionEnabled(){
        PowerManager power=activity.getSystemService(PowerManager.class);
        return ValueAnimator.areAnimatorsEnabled()&&(power==null||!power.isPowerSaveMode());
    }
    void show(){
        dialog.show();
        Window w=dialog.getWindow();if(w==null)return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setLayout(-1,-1);
        // Native cross-window background blur when hardware/system allows. A dim fallback
        // remains readable on unsupported GPUs or reduced-power settings.
        WindowManager wm=activity.getSystemService(WindowManager.class);
        boolean windowBlur = false;
        try{
            if(wm!=null&&wm.isCrossWindowBlurEnabled()&&motionEnabled()){
                WindowManager.LayoutParams a=w.getAttributes();
                a.flags|=WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                a.setBlurBehindRadius(dp(15));w.setAttributes(a);
                windowBlur = true;
            }
        }catch(RuntimeException unsupported){/* Keep the dim fallback. */}
        if (!windowBlur && motionEnabled()) {
            View hostContent = activity.findViewById(android.R.id.content);
            if (hostContent != null && hostContent.isHardwareAccelerated()) {
                hostContent.setRenderEffect(RenderEffect.createBlurEffect(dp(13), dp(13), Shader.TileMode.CLAMP));
                blurredContent = hostContent;
            }
        }
        WenTouchRipple.bindWindow(content);
        if(footer!=null)WenTouchRipple.bindWindow(footer);
        Runnable position=()->{
            if(!dialog.isShowing()||closing)return;
            int rw=root.getWidth(),rh=root.getHeight();
            if(rw<=0||rh<=0)return;
            int width=Math.max(1,Math.min(dp(340),rw-dp(28)));
            int[] r=new int[2];root.getLocationOnScreen(r);
            if(source!=null&&source.isAttachedToWindow()&&source.getWidth()>0&&source.getHeight()>0){
                int[] a=new int[2];source.getLocationOnScreen(a);
                anchor.set(a[0]-r[0],a[1]-r[1],a[0]-r[0]+source.getWidth(),a[1]-r[1]+source.getHeight());
                hasAnchor=true;
                findAdjacentEdges(r[1]);
            }
            float cx=hasAnchor?anchor.centerX():rw/2f,cy=hasAnchor?anchor.centerY():rh/2f;
            int inset = dp(15), gap = dp(4);
            boolean below = hasAnchor && cy < rh * .30f;
            boolean above = hasAnchor && cy > rh * .70f;
            float room = below ? rh - inset - anchor.bottom - gap
                    : above ? anchor.top - gap - inset
                    : 2f * Math.min(cy - inset, rh - inset - cy);
            int maxHeight=Math.max(1,Math.min(dp(490),Math.round(room)));
            int inner=Math.max(1,width-panel.getPaddingLeft()-panel.getPaddingRight());
            int exact=View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY);
            int free=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);
            title.measure(exact,free);
            if(footer!=null)footer.measure(exact,free);
            View child=content.getChildAt(0);
            if(child!=null)child.measure(exact,free);
            int chrome=panel.getPaddingTop()+panel.getPaddingBottom()+title.getMeasuredHeight()+(footer==null?0:footer.getMeasuredHeight());
            int scrollHeight=Math.max(1,Math.min(maxHeight-chrome,child==null?1:child.getMeasuredHeight()));
            content.setLayoutParams(new LinearLayout.LayoutParams(-1,scrollHeight));
            int height=Math.min(maxHeight,chrome+scrollHeight);
            targetX=clamp(Math.round(cx-width/2f),dp(14),rw-width-dp(14));
            float top=cy-height/2f;
            // Upper controls open downward; lower controls open upward; middle controls expand both ways.
            if(below)top=anchor.bottom+gap;
            else if(above)top=anchor.top-height-gap;
            targetY=clamp(Math.round(top),dp(15),rh-height-dp(15));
            FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(width,height,Gravity.TOP|Gravity.LEFT);
            p.leftMargin=targetX;p.topMargin=targetY;panel.setLayoutParams(p);
            if(hasAnchor){
                scaleX=Math.max(.12f,Math.min(1f,anchor.width()/width));
                scaleY=Math.max(.12f,Math.min(1f,anchor.height()/height));
                float joinY = below ? anchor.bottom : above ? anchor.top : cy;
                originX=cx-targetX-width/2f;originY=joinY-targetY-height/2f;
            }
            ready=true;apply(0f);animate(1f,null);
        };
        if(root.getWidth()>0&&root.getHeight()>0)root.post(position);
        else root.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener(){
            @Override public void onGlobalLayout(){
                if(root.getWidth()<=0||root.getHeight()<=0)return;
                root.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                position.run();
            }
        });
        if(Build.VERSION.SDK_INT>=34)w.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,new Gesture());
        else if(Build.VERSION.SDK_INT>=33)w.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,()->close(null));
    }
    private void findAdjacentEdges(int rootTop) {
        if (!(source.getParent() instanceof ViewGroup)) return;
        ViewGroup siblings = (ViewGroup) source.getParent();
        int[] position = new int[2];
        for (int i = 0; i < siblings.getChildCount(); i++) {
            View sibling = siblings.getChildAt(i);
            if (sibling == source || !sibling.isShown() || sibling.getHeight() == 0) continue;
            sibling.getLocationOnScreen(position);
            float top = position[1] - rootTop, bottom = top + sibling.getHeight();
            if (bottom <= anchor.top && bottom > adjacentEdges[0]) adjacentEdges[0] = bottom;
            if (top >= anchor.bottom && (adjacentEdges[1] < 0f || top < adjacentEdges[1]))
                adjacentEdges[1] = top;
        }
    }
    private View actionAt(float x, float y) {
        if (!(footer instanceof LinearLayout) || !ready || closing || progress < .96f) return null;
        LinearLayout actions = (LinearLayout) footer;
        for (int i = 0; i < actions.getChildCount(); i++) {
            View child = actions.getChildAt(i);
            if (!child.isShown() || !child.isEnabled() || !child.isClickable()) continue;
            child.getLocationOnScreen(actionLocation);
            if (x >= actionLocation[0] && x < actionLocation[0] + child.getWidth()
                    && y >= actionLocation[1] && y < actionLocation[1] + child.getHeight()) return child;
        }
        return null;
    }

    private void clearBlur() {
        if (blurredContent == null) return;
        blurredContent.setRenderEffect(null);
        blurredContent = null;
    }

    private void clearActionSlide() {
        if (hoveredAction != null) hoveredAction.setPressed(false);
        hoveredAction = null;
        initialAction = null;
        slidingActions = false;
    }

    private static int clamp(int value,int min,int max){return Math.max(min,Math.min(Math.max(min,max),value));}
    private void apply(float value){
        progress=value;
        float v=Math.max(0f,Math.min(1f,value));
        panel.setScaleX(scaleX+(1f-scaleX)*value);panel.setScaleY(scaleY+(1f-scaleY)*value);
        panel.setTranslationX(originX*(1f-v));panel.setTranslationY(originY*(1f-v));
        panel.setAlpha(Math.min(1f,Math.max(0f,(v-.34f)*2.5f)));
        root.setBackgroundColor(Color.argb((int)(65*v),0,0,0));root.invalidate();
    }
    private void stopAnimation(){
        SpringAnimation running = animator;
        animator = null;
        if (running != null) running.cancel();
    }
    private void animate(float target,Runnable done){
        stopAnimation();
        if(!ready||!motionEnabled()){apply(target);if(done!=null)done.run();return;}
        SpringAnimation running = new SpringAnimation(new FloatValueHolder(progress));
        animator = running;
        running.setMinimumVisibleChange(.002f);
        running.setSpring(new SpringForce(target)
                .setStiffness(340f).setDampingRatio(.72f));
        running.addUpdateListener((animation, value, velocity) -> {
            if (animator == running) apply(Math.max(0f, Math.min(1.06f, value)));
        });
        running.addEndListener((animation, canceled, value, velocity) -> {
            if (animator != running || canceled) return;
            animator = null;
            apply(target);
            if (done != null) done.run();
        });
        running.start();
    }
    void close(Runnable after){
        if(closing)return;closing=true;
        animate(0f, () -> {
            clearBlur();
            dialog.dismiss();
            if (after != null) after.run();
        });
    }
    // The surface and its connector share one signed-distance boundary.
    static final String POPUP_SDF =
            "uniform float4 panel; uniform float2 source; uniform float radius; " +
            "uniform float bridge; uniform float density; uniform float opacity; uniform float2 neighbors; " +
            "layout(color) uniform half4 tone; " +
            "float rounded(float2 p, float2 h, float r) {" +
            "  float2 q = abs(p) - h + r;" +
            "  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;" +
            "} " +
            "float smoothUnion(float a, float b, float k) {" +
            "  float gap = max(k - abs(a - b), 0.0) / k;" +
            "  return min(a, b) - k * gap * gap * 0.25;" +
            "} " +
            "half4 main(float2 p) {" +
            "  float2 offset = p - panel.xy;" +
            "  float d = rounded(offset, panel.zw, radius);" +
            "  if (bridge > 0.01) {" +
            "    float2 delta = panel.xy - source;" +
            "    float t = clamp(dot(p-source,delta) / max(dot(delta,delta),1.0),0.0,1.0);" +
            "    float neckWidth = (3.0 + 6.0 * abs(2.0*t-1.0))*density*bridge;" +
            "    float neck = length(p-source-t*delta) - neckWidth;" +
            "    d = smoothUnion(d, neck, max(0.1, 15.0*density*bridge));" +
            "  }" +
            "  float edge = 1.0 - smoothstep(-0.65*density, 0.65*density,d);" +
            "  float rim = smoothstep(-2.0*density, 0.0,d);" +
            "  float topside = 1.0 - clamp((offset.y / max(panel.w,1.0)+1.0)*0.5,0.0,1.0);" +
            "  float nearest = min(neighbors.x < 0.0 ? 9999.0 : abs(p.y-neighbors.x)," +
            "                      neighbors.y < 0.0 ? 9999.0 : abs(p.y-neighbors.y));" +
            "  float contact = bridge * (1.0-smoothstep(0.0,22.0*density,nearest));" +
            "  half3 color = mix(tone.rgb, half3(1.0), half(rim*(0.09+0.22*topside+0.13*contact)));" +
            "  half a = half(edge*opacity);" +
            "  return half4(color*a,a);" +
            "}";

    private final class GlassRoot extends FrameLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private RuntimeShader shader;
        private boolean shaderUnavailable;

        GlassRoot(Activity host) {
            super(host);
            setWillNotDraw(false);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!ready || progress <= 0f || panel.getWidth() <= 1) return;
            float normalized = Math.min(1f, progress);
            float density = getResources().getDisplayMetrics().density;
            float cx = panel.getX() + panel.getWidth() * .5f;
            float cy = panel.getY() + panel.getHeight() * .5f;
            float halfWidth = panel.getWidth() * panel.getScaleX() * .5f;
            float halfHeight = panel.getHeight() * panel.getScaleY() * .5f;
            float radius = Math.min(dp(22), Math.min(halfWidth, halfHeight));
            float neck = hasAnchor && normalized < .80f
                    ? (float) Math.sin(Math.PI * normalized / .80f) : 0f;
            float alpha = Math.min(1f, normalized * 4f) * .97f;
            int tone = Ui.SURFACE | 0xff000000;
            bounds.set(cx-halfWidth, cy-halfHeight, cx+halfWidth, cy+halfHeight);
            if (canvas.isHardwareAccelerated() && !shaderUnavailable) {
                try {
                    if (shader == null) shader = new RuntimeShader(POPUP_SDF);
                    shader.setFloatUniform("panel", cx, cy, halfWidth, halfHeight);
                    shader.setFloatUniform("source", anchor.centerX(), anchor.centerY());
                    shader.setFloatUniform("radius", radius);
                    shader.setFloatUniform("bridge", neck);
                    shader.setFloatUniform("density", density);
                    shader.setFloatUniform("opacity", alpha);
                    shader.setFloatUniform("neighbors", adjacentEdges);
                    shader.setColorUniform("tone", tone);
                    paint.setColor(Color.WHITE);
                    paint.setShader(shader);
                    float bleed = dp(18);
                    canvas.drawRect(
                            (neck > 0f ? Math.min(bounds.left, anchor.centerX()) : bounds.left) - bleed,
                            (neck > 0f ? Math.min(bounds.top, anchor.centerY()) : bounds.top) - bleed,
                            (neck > 0f ? Math.max(bounds.right, anchor.centerX()) : bounds.right) + bleed,
                            (neck > 0f ? Math.max(bounds.bottom, anchor.centerY()) : bounds.bottom) + bleed,
                            paint);
                    paint.setShader(null);
                    return;
                } catch (RuntimeException unsupported) {
                    paint.setShader(null);
                    shaderUnavailable = true;
                }
            }
            paint.setColor(tone);
            paint.setAlpha(Math.round(alpha * 255));
            canvas.drawRoundRect(bounds, radius, radius, paint);
        }
    }
    @android.annotation.TargetApi(34)
    private final class Gesture implements android.window.OnBackAnimationCallback {
        @Override public void onBackStarted(android.window.BackEvent e){if(!closing)stopAnimation();}
        @Override public void onBackProgressed(android.window.BackEvent e){if(!closing&&ready&&motionEnabled())apply(1f-e.getProgress());}
        @Override public void onBackCancelled(){if(!closing)animate(1f,null);}
        @Override public void onBackInvoked(){close(null);}
    }
}
