package app.wensarafet.tracker;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.os.PowerManager;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

/**
 * Liquid press & hold visual/tactile feedback bound cleanly via View foreground Drawable.
 * Preserves all existing OnTouchListener, OnClickListener, OnLongClickListener, scroll,
 * touch targets, accessibility actions, and unrelated RenderEffects.
 */
final class WenTouchRipple {
    private WenTouchRipple() {}
    private static final java.util.WeakHashMap<View, Boolean> BOUND_WINDOWS = new java.util.WeakHashMap<>();

    /** Native dialog builder: preserves callbacks and platform layout, adds the same
     * press material to buttons and list items after the window is shown. */
    static final class DialogBuilder extends android.app.AlertDialog.Builder {
        DialogBuilder(android.content.Context context){super(context);}
        @Override public android.app.AlertDialog show(){
            android.app.AlertDialog dialog=super.show();
            if(dialog.getWindow()!=null)bindWindow(dialog.getWindow().getDecorView());
            return dialog;
        }
    }

    static void bindWindow(View root) {
        if (root == null) return;
        bindTree(root);
        if (BOUND_WINDOWS.containsKey(root)) return;
        BOUND_WINDOWS.put(root, Boolean.TRUE);
        final android.view.ViewTreeObserver.OnGlobalLayoutListener layout = () -> bindTree(root);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private android.view.ViewTreeObserver observer;
            private void attach() {
                observer = root.getViewTreeObserver();
                if (observer.isAlive()) observer.addOnGlobalLayoutListener(layout);
            }
            @Override public void onViewAttachedToWindow(View v) { attach(); bindTree(v); }
            @Override public void onViewDetachedFromWindow(View v) {
                if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(layout);
                observer = null;
            }
            { if (root.isAttachedToWindow()) attach(); }
        });
    }

    static void bindTree(View root) {
        if (root == null) return;
        bind(root);
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) bindTree(group.getChildAt(i));
        }
    }

    static void bind(View view) {
        if (view == null || (!view.isClickable() && !view.isLongClickable()
                    && !(view.getParent() instanceof android.widget.AbsListView))
                || view instanceof EditText || view instanceof android.widget.SeekBar
                || view instanceof android.widget.AdapterView
                || view instanceof app.wensarafet.glass.WenNavigationTrack
                || view instanceof com.example.liquidglass.LiquidGlassView
                || Boolean.TRUE.equals(view.getTag())
                || (view.getParent() instanceof View
                    && "wen_glass_tab_content".equals(((View) view.getParent()).getTag()))) return;
        Drawable old = view.getForeground();
        if (old instanceof FluidPress || old instanceof RippleLayer) return;
        if (view.getBackground() instanceof RippleDrawable) {
            ((RippleDrawable) view.getBackground().mutate()).setColor(ColorStateList.valueOf(Color.TRANSPARENT));
        }
        if (old instanceof RippleDrawable) old = null;
        FluidPress fluid = new FluidPress(view);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { fluid.reset(); }
        });
        view.setForeground(old == null ? fluid : new RippleLayer(old, fluid));
    }

    private static final class RippleLayer extends android.graphics.drawable.LayerDrawable {
        RippleLayer(Drawable existing, Drawable ripple) {
            super(new Drawable[]{existing, ripple});
            setPaddingMode(PADDING_MODE_STACK);
        }
    }

    private static final class FluidPress extends Drawable implements Choreographer.FrameCallback {
        private final View view;
        private final float density;

        // Silhouette-locked liquid press AGSL (Mali-G52 safe, premultiplied-alpha exact).
        // Always preserves base.a: transparent pixels around icons stay 100% transparent,
        // so tiny icons never show a rectangular box, circle fill, or external spill.
        private static final String WATER =
            "uniform shader src;\n" +
            "uniform float2 size;\n" +
            "uniform float amount;\n" +
            "uniform float2 center;\n" +
            "uniform float shock;\n" +
            "uniform float fab;\n" +
            "uniform float dark;\n" +
            "float smin(float a, float b, float k) {\n" +
            "    float h = max(k - abs(a - b), 0.0) / k;\n" +
            "    return min(a, b) - h * h * k * 0.25;\n" +
            "}\n" +
            "half4 main(float2 xy) {\n" +
            "    half4 base = src.eval(xy);\n" +
            "    if (base.a <= 0.001) return base;\n" +
            "    float2 origin = center * size;\n" +
            "    float minDim = max(min(size.x, size.y), 1.0);\n" +
            "    float maxDim = max(max(size.x, size.y), 1.0);\n" +
            "    float spotRadius = max(minDim * 0.85, maxDim * 0.42);\n" +
            "    float2 delta = xy - origin;\n" +
            "    float rIso = length(delta) / spotRadius;\n" +
            "    float dome = 1.0 - smoothstep(0.04, 0.92, rIso);\n" +
            "    float mag = mix(1.0, 1.15, amount * dome);\n" +
            "    float2 sampleAt = origin + delta / mag;\n" +
            "    float ring = 0.0;\n" +
            "    if (shock > 0.001 && shock < 0.999) {\n" +
            "        float dist = length(delta);\n" +
            "        float band = max(3.0, minDim * 0.24);\n" +
            "        float gap = dist - shock * length(size) * 0.65;\n" +
            "        ring = exp(-(gap * gap) / (band * band)) * (1.0 - shock);\n" +
            "        sampleAt -= (delta / max(0.001, dist)) * ring * min(14.0, 0.16 * minDim);\n" +
            "    }\n" +
            "    half4 wet = src.eval(clamp(sampleAt, float2(0.5), size - float2(0.5)));\n" +
            "    half safeWetA = max(wet.a, half(0.001));\n" +
            "    half3 wetMatched = clamp(wet.rgb / safeWetA, half3(0.0), half3(1.0)) * base.a;\n" +
            "    float refrMix = clamp(0.62 * amount * dome, 0.0, 0.72) * float(wet.a);\n" +
            "    half3 rgb = mix(base.rgb, wetMatched, half(refrMix));\n" +
            "    float spotlight = exp(-rIso * rIso * 3.4);\n" +
            "    float edgeSheen = pow(max(1.0 - dome, 0.0001), 2.2);\n" +
            "    float2 qNorm = delta / minDim;\n" +
            "    float droplet = smin(length(qNorm) - 0.24, length(qNorm - float2(0.14, -0.11) * amount) - 0.15, 0.14);\n" +
            "    float fusion = (1.0 - smoothstep(-0.03, 0.07, droplet)) * fab * amount;\n" +
            "    float spotGain = dark > 0.5 ? 0.34 : 0.24;\n" +
            "    float edgeGain = dark > 0.5 ? 0.11 : 0.08;\n" +
            "    float glint = clamp((spotGain * spotlight + edgeGain * edgeSheen) * amount + 0.24 * ring + 0.12 * fusion, 0.0, 0.65);\n" +
            "    half g = half(glint);\n" +
            "    half3 outRgb = rgb * (half(1.0) - g) + half3(g) * base.a;\n" +
            "    return half4(clamp(outRgb, half3(0.0), half3(base.a)), base.a);\n" +
            "}\n";

        // Single spare shader reused across serial taps; simultaneous presses never share uniforms.
        private static RuntimeShader spare;
        private static boolean unsupported;

        private final float cBtn = WenLiquidPhysics.dampingCoeff(
                WenLiquidPhysics.BUTTON_STIFFNESS, WenLiquidPhysics.BUTTON_DAMPING);
        private final float cMag = WenLiquidPhysics.dampingCoeff(
                WenLiquidPhysics.MAGNETIC_STIFFNESS, WenLiquidPhysics.MAGNETIC_DAMPING);
        private final float cOpt = WenLiquidPhysics.dampingCoeff(
                WenLiquidPhysics.NAV_STIFFNESS, WenLiquidPhysics.NAV_DAMPING);

        private RuntimeShader water;
        private boolean installed;
        private boolean ownsScale, ownsShift, ownsTilt;
        private float origCameraDistance;

        private float curScaleX = 1f, velScaleX;
        private float curScaleY = 1f, velScaleY;
        private float curShiftX, velShiftX;
        private float curShiftY, velShiftY;
        private float curRotX, velRotX;
        private float curRotY, velRotY;
        private float curOpt, velOpt;

        private float pressScaleX = 1f;
        private float pressScaleY = WenLiquidPhysics.PRESS_SCALE_Y;
        private float maxShiftX, maxShiftY, maxTiltDeg;

        private float touchX = .5f, touchY = .5f;
        private float shock;
        private boolean pressed, checkedAtDown, animRunning;
        private long lastFrameNanos;
        private int holdStep;
        private ValueAnimator shockAnimation;

        private final Runnable holdPulse = new Runnable() {
            @Override public void run() {
                if (!pressed || !view.isAttachedToWindow() || !view.hasWindowFocus()) return;
                if (++holdStep <= 5) {
                    WenLiquidFeedback.holdPulse(view, holdStep);
                    view.postDelayed(this, 192L);
                } else {
                    // Optical/audio feedback only; NEVER calls performClick or confirms an action.
                    WenLiquidFeedback.holdComplete(view);
                    if (motionEnabled()) {
                        if (shockAnimation != null) shockAnimation.cancel();
                        shockAnimation = ValueAnimator.ofFloat(.01f, 1f);
                        shockAnimation.setDuration(520L);
                        shockAnimation.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
                        shockAnimation.addUpdateListener(a -> {
                            shock = (float) a.getAnimatedValue();
                            applyOptics(Math.max(0f, Math.min(1f, curOpt)));
                        });
                        shockAnimation.addListener(new android.animation.AnimatorListenerAdapter() {
                            @Override public void onAnimationEnd(android.animation.Animator a) {
                                shock = 0f;
                                applyOptics(Math.max(0f, Math.min(1f, curOpt)));
                            }
                        });
                        shockAnimation.start();
                    }
                }
            }
        };

        FluidPress(View view) {
            this.view = view;
            this.density = view.getResources().getDisplayMetrics().density;
        }

        private void releaseWater() {
            if (installed) {
                view.setRenderEffect(null);
                installed = false;
            }
            if (water != null && !unsupported && spare == null) spare = water;
            water = null;
        }

        private void computeSafePressBudget() {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w < 2 || h < 2) {
                pressScaleX = 1f;
                pressScaleY = WenLiquidPhysics.PRESS_SCALE_Y;
                maxShiftX = maxShiftY = maxTiltDeg = 0f;
                return;
            }
            float availX = 0f, availY = 0f;
            ViewGroup.LayoutParams lp = view.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                availX = Math.min(mlp.leftMargin, mlp.rightMargin);
                availY = Math.min(mlp.topMargin, mlp.bottomMargin);
            }
            if (view.getParent() instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) view.getParent();
                if (parent.getChildCount() == 1) {
                    availX += Math.min(parent.getPaddingLeft(), parent.getPaddingRight());
                    availY += Math.min(parent.getPaddingTop(), parent.getPaddingBottom());
                }
            }

            // Margin-aware liquid bulge: reaches Kit's 1.038x when margins allow,
            // stays strictly <= 1.00x on zero-margin tight icons (zero spill).
            float maxExpand = availX > 0f
                    ? Math.min(WenLiquidPhysics.PRESS_SCALE_X - 1f, (availX * 1.4f) / w)
                    : 0f;
            pressScaleX = availX > 0f ? 1f + maxExpand : .962f;
            pressScaleY = h > Ui.dp(view.getContext(),160) ? .97f : WenLiquidPhysics.PRESS_SCALE_Y;

            // Finger-directed magnetic pull bounded cleanly within available visual slack.
            float kitMaxPx = WenLiquidPhysics.MAX_MAGNETIC_DP * density;
            float usedBulgePx = Math.max(0f, (pressScaleX - 1f) * w * .5f);
            float slackX = Math.max(0f, availX * .72f - usedBulgePx) + (1f - Math.min(1f, pressScaleX)) * w * .5f;
            float slackY = (1f - pressScaleY) * h * .5f + availY * .65f;
            maxShiftX = Math.min(kitMaxPx, slackX);
            maxShiftY = Math.min(kitMaxPx * .8f, slackY);

            // In-place 3D tilt (zero layout jump): Kit's 6.5deg on compact buttons/icons,
            // scaled down gently on wider cards for clean perspective depth.
            float maxDimDp = Math.max(w, h) / Math.max(1f, density);
            if (maxDimDp <= 96f) {
                maxTiltDeg = WenLiquidPhysics.MAX_TILT_DEG;
            } else if (maxDimDp <= 220f) {
                float t = (maxDimDp - 96f) / 124f;
                maxTiltDeg = WenLiquidPhysics.MAX_TILT_DEG - t * 2.3f;
            } else {
                maxTiltDeg = 3.4f;
            }
        }

        private void claimTransformOwnership() {
            if (view.getHeight() <= 0
                    || Math.abs(view.getPivotX() - view.getWidth() * .5f) > 1.5f
                    || Math.abs(view.getPivotY() - view.getHeight() * .5f) > 1.5f
                    || (view.getParent() instanceof View
                        && "wen_glass_tab_content".equals(((View) view.getParent()).getTag()))) {
                return;
            }
            computeSafePressBudget();
            if (!ownsScale && view.getScaleX() == 1f && view.getScaleY() == 1f) {
                ownsScale = true;
                curScaleX = 1f;
                curScaleY = 1f;
            }
            if (!ownsShift && view.getTranslationX() == 0f && view.getTranslationY() == 0f) {
                ownsShift = true;
                curShiftX = 0f;
                curShiftY = 0f;
            }
            if (!ownsTilt && view.getRotationX() == 0f && view.getRotationY() == 0f) {
                ownsTilt = true;
                origCameraDistance = view.getCameraDistance();
                view.setCameraDistance(8000f * density);
                curRotX = 0f;
                curRotY = 0f;
            }
        }

        private void restoreTransforms() {
            if (ownsScale) {
                if (Math.abs(view.getScaleX() - curScaleX) <= .001f) view.setScaleX(1f);
                if (Math.abs(view.getScaleY() - curScaleY) <= .001f) view.setScaleY(1f);
                ownsScale = false;
            }
            if (ownsShift) {
                if (Math.abs(view.getTranslationX() - curShiftX) <= .5f) view.setTranslationX(0f);
                if (Math.abs(view.getTranslationY() - curShiftY) <= .5f) view.setTranslationY(0f);
                ownsShift = false;
            }
            if (ownsTilt) {
                if (Math.abs(view.getRotationX() - curRotX) <= .1f) view.setRotationX(0f);
                if (Math.abs(view.getRotationY() - curRotY) <= .1f) view.setRotationY(0f);
                if (origCameraDistance > 0f) view.setCameraDistance(origCameraDistance);
                ownsTilt = false;
            }
            curScaleX = curScaleY = 1f;
            velScaleX = velScaleY = 0f;
            curShiftX = curShiftY = velShiftX = velShiftY = 0f;
            curRotX = curRotY = velRotX = velRotY = 0f;
            curOpt = velOpt = 0f;
        }

        private void applyOptics(float clampedOpt) {
            if (view.getBackground() instanceof app.wensarafet.glass.WenFabBubbleDrawable) {
                ((app.wensarafet.glass.WenFabBubbleDrawable) view.getBackground()).setPress(clampedOpt);
            }
            int w = view.getWidth(), h = view.getHeight();
            boolean activeOptics = clampedOpt > .002f || shock > .001f;
            if (activeOptics && !unsupported && view.isHardwareAccelerated()
                    && w > 1 && h > 1
                    && h <= Ui.dp(view.getContext(), 160)
                    && w * (long) h <= 650000L) {
                // Dedicated effect-owning screen, track and glass views are excluded by bind().
                try {
                    if (water == null) {
                        water = spare;
                        spare = null;
                        if (water == null) water = new RuntimeShader(WATER);
                    }
                    water.setFloatUniform("size", (float) w, (float) h);
                    water.setFloatUniform("center", touchX, touchY);
                    water.setFloatUniform("amount", clampedOpt);
                    water.setFloatUniform("shock", shock);
                    water.setFloatUniform("fab", "wen_intro_fab".equals(view.getTag()) ? 1f : 0f);
                    water.setFloatUniform("dark", Ui.DARK ? 1f : 0f);
                    view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(water, "src"));
                    installed = true;
                } catch (RuntimeException unavailable) {
                    unsupported = true;
                    releaseWater();
                }
            } else if (installed) {
                releaseWater();
            }
            invalidateSelf();
        }

        private void startLoop() {
            if (!animRunning) {
                animRunning = true;
                lastFrameNanos = System.nanoTime();
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        private void stopLoop() {
            if (animRunning) {
                animRunning = false;
                Choreographer.getInstance().removeFrameCallback(this);
            }
        }

        @Override public void doFrame(long frameTimeNanos) {
            if (!animRunning) return;
            if (!view.isAttachedToWindow() || !motionEnabled()) {
                reset();
                return;
            }
            float dt = (frameTimeNanos - lastFrameNanos) / 1_000_000_000f;
            lastFrameNanos = frameTimeNanos;
            if (dt <= 0f) dt = 0.016f;
            else if (dt > 0.033f) dt = 0.033f;

            if (ownsScale && (Math.abs(view.getScaleX() - curScaleX) > .001f
                    || Math.abs(view.getScaleY() - curScaleY) > .001f)) {
                ownsScale = false;
            }
            if (ownsShift && (Math.abs(view.getTranslationX() - curShiftX) > .5f
                    || Math.abs(view.getTranslationY() - curShiftY) > .5f)) {
                ownsShift = false;
            }
            if (ownsTilt && (Math.abs(view.getRotationX() - curRotX) > .1f
                    || Math.abs(view.getRotationY() - curRotY) > .1f)) {
                ownsTilt = false;
            }

            float nx = Math.max(-1f, Math.min(1f, (touchX - .5f) * 2f));
            float ny = Math.max(-1f, Math.min(1f, (touchY - .5f) * 2f));

            float targetSX = pressed ? pressScaleX : 1f;
            float targetSY = pressed ? pressScaleY : 1f;
            float targetTX = pressed ? nx * maxShiftX : 0f;
            float targetTY = pressed ? ny * maxShiftY : 0f;
            float targetRX = pressed ? -ny * maxTiltDeg : 0f;
            float targetRY = pressed ? nx * maxTiltDeg : 0f;
            float targetOpt = pressed ? 1f : 0f;

            // Squash & stretch spring (k = 420, damping = 0.56) — allows crisp elastic rebound.
            velScaleX += ((targetSX - curScaleX) * WenLiquidPhysics.BUTTON_STIFFNESS - velScaleX * cBtn) * dt;
            curScaleX = Math.max(.82f, Math.min(pressScaleX < 1f ? 1f : 1.08f, curScaleX + velScaleX * dt));

            velScaleY += ((targetSY - curScaleY) * WenLiquidPhysics.BUTTON_STIFFNESS - velScaleY * cBtn) * dt;
            curScaleY = Math.max(.82f, Math.min(1.08f, curScaleY + velScaleY * dt));

            // Magnetic pull & 3D tilt spring (k = 310, damping = 0.66).
            velShiftX += ((targetTX - curShiftX) * WenLiquidPhysics.MAGNETIC_STIFFNESS - velShiftX * cMag) * dt;
            curShiftX += velShiftX * dt;
            if (pressScaleX < 1f) {
                float slack = Math.max(0f, (1f - curScaleX) * view.getWidth() * .5f);
                curShiftX = Math.max(-slack, Math.min(slack, curShiftX));
            }

            velShiftY += ((targetTY - curShiftY) * WenLiquidPhysics.MAGNETIC_STIFFNESS - velShiftY * cMag) * dt;
            curShiftY += velShiftY * dt;

            velRotX += ((targetRX - curRotX) * WenLiquidPhysics.MAGNETIC_STIFFNESS - velRotX * cMag) * dt;
            curRotX += velRotX * dt;

            velRotY += ((targetRY - curRotY) * WenLiquidPhysics.MAGNETIC_STIFFNESS - velRotY * cMag) * dt;
            curRotY += velRotY * dt;

            // Optical activation spring (k = 460, damping = 0.74).
            velOpt += ((targetOpt - curOpt) * WenLiquidPhysics.NAV_STIFFNESS - velOpt * cOpt) * dt;
            curOpt = Math.max(0f, Math.min(1.06f, curOpt + velOpt * dt));

            if (ownsScale) {
                view.setScaleX(curScaleX);
                view.setScaleY(curScaleY);
            }
            if (ownsShift) {
                view.setTranslationX(curShiftX);
                view.setTranslationY(curShiftY);
            }
            if (ownsTilt) {
                view.setRotationX(curRotX);
                view.setRotationY(curRotY);
            }
            applyOptics(Math.max(0f, Math.min(1f, curOpt)));

            boolean settled = Math.abs(targetSX - curScaleX) < .0015f && Math.abs(velScaleX) < .015f
                    && Math.abs(targetSY - curScaleY) < .0015f && Math.abs(velScaleY) < .015f
                    && Math.abs(targetTX - curShiftX) < .2f && Math.abs(velShiftX) < 1.2f
                    && Math.abs(targetTY - curShiftY) < .2f && Math.abs(velShiftY) < 1.2f
                    && Math.abs(targetRX - curRotX) < .08f && Math.abs(velRotX) < .5f
                    && Math.abs(targetRY - curRotY) < .08f && Math.abs(velRotY) < .5f
                    && Math.abs(targetOpt - curOpt) < .003f && Math.abs(velOpt) < .02f;

            if (settled) {
                stopLoop();
                if (!pressed) {
                    restoreTransforms();
                    applyOptics(0f);
                } else {
                    curScaleX = targetSX; curScaleY = targetSY;
                    curShiftX = targetTX; curShiftY = targetTY;
                    curRotX = targetRX; curRotY = targetRY;
                    curOpt = targetOpt;
                    velScaleX = velScaleY = velShiftX = velShiftY = velRotX = velRotY = velOpt = 0f;
                    if (ownsScale) { view.setScaleX(curScaleX); view.setScaleY(curScaleY); }
                    if (ownsShift) { view.setTranslationX(curShiftX); view.setTranslationY(curShiftY); }
                    if (ownsTilt) { view.setRotationX(curRotX); view.setRotationY(curRotY); }
                    applyOptics(1f);
                }
            } else {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        @Override public void setHotspot(float x, float y) {
            if (view.getWidth() > 0 && view.getHeight() > 0) {
                float nextX = .5f + .92f * (Math.max(0f, Math.min(1f, x / view.getWidth())) - .5f);
                float nextY = .5f + .92f * (Math.max(0f, Math.min(1f, y / view.getHeight())) - .5f);
                if (Math.abs(nextX - touchX) + Math.abs(nextY - touchY) > .002f) {
                    touchX = nextX;
                    touchY = nextY;
                    if (pressed && motionEnabled()) {
                        startLoop();
                    }
                }
            }
        }

        private void cancelHold() {
            view.removeCallbacks(holdPulse);
            if (shockAnimation != null) {
                shockAnimation.cancel();
                shockAnimation = null;
            }
            shock = 0f;
        }

        void reset() {
            cancelHold();
            stopLoop();
            pressed = false;
            restoreTransforms();
            if (view.getBackground() instanceof app.wensarafet.glass.WenFabBubbleDrawable) {
                ((app.wensarafet.glass.WenFabBubbleDrawable) view.getBackground()).setPress(0f);
            }
            releaseWater();
        }

        @Override public boolean setVisible(boolean visible, boolean restart) {
            if (!visible && (pressed || animRunning || installed || ownsScale || ownsShift || ownsTilt)) {
                reset();
            }
            return super.setVisible(visible, restart);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean down = false, enabled = false;
            for (int value : state) {
                if (value == android.R.attr.state_pressed) down = true;
                if (value == android.R.attr.state_enabled) enabled = true;
            }
            down = down && enabled;
            if (down == pressed) return false;
            pressed = down;
            cancelHold();
            if (down) {
                if (view instanceof android.widget.CompoundButton) {
                    checkedAtDown = ((android.widget.CompoundButton) view).isChecked();
                } else if (!"wen_intro_fab".equals(view.getTag())) {
                    WenLiquidFeedback.tap(view);
                }
                if (view.isAttachedToWindow()) {
                    holdStep = 0;
                    view.postDelayed(holdPulse, 192L);
                }
            } else if (view instanceof android.widget.CompoundButton) {
                final boolean before = checkedAtDown;
                view.post(() -> {
                    if (view.isAttachedToWindow()) {
                        boolean now = ((android.widget.CompoundButton) view).isChecked();
                        if (now != before) WenLiquidFeedback.switchToggle(view, now);
                    }
                });
            }
            if (!motionEnabled()) {
                stopLoop();
                restoreTransforms();
                applyOptics(0f);
                return true;
            }
            if (down) {
                claimTransformOwnership();
            }
            startLoop();
            return true;
        }

        private boolean motionEnabled() {
            PowerManager power = view.getContext().getSystemService(PowerManager.class);
            return ValueAnimator.areAnimatorsEnabled() && (power == null || !power.isPowerSaveMode());
        }

        @Override public void jumpToCurrentState() {
            if (!pressed) {
                stopLoop();
                restoreTransforms();
                applyOptics(0f);
            }
        }

        // Never paint a rectangle/circle over the hit box; all optics stay clipped to base.a.
        @Override public void draw(Canvas canvas) {}
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
