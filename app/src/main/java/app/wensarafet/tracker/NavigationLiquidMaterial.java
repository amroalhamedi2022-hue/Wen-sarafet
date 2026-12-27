package app.wensarafet.tracker;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.os.PowerManager;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import app.wensarafet.glass.WenNavigationLensDrawable;
import app.wensarafet.glass.WenNavigationTrack;
import com.example.liquidglass.LiquidGlassView;

/**
 * Coherent single-pass Liquid Glass lens for the bottom navigation strip.
 *
 * Draw & optical order inside WenNavigationTrack (full 60dp dock bounds):
 *   0. Parent nav LinearLayout paints Ui.glassChromeBackground (light/dark/premium bar plate).
 *   1. lens FrameLayout (child 0 of track):
 *      - At rest (active <= 0.002): calm flat WenNavigationLensDrawable behind tabs;
 *        LiquidGlassView is INVISIBLE; track RenderEffect is null (sharp untouched text, 0 GPU loop).
 *      - On press/drag (active > 0.002): resting pill fades out (1 - active*1.4), while
 *        LiquidGlassView fades in gently inside the capsule to supply live pixels from the
 *        sibling PRIMARY_SCROLL_TAG underlay without recursion or conflicting heavy displacement.
 *   2. tabs LinearLayout (child 1 of track, padded 5dp all around): paints the 4 real RTL
 *      emoji + Arabic TextViews once (never duplicated).
 *   3. Single AGSL RenderEffect on WenNavigationTrack (TAB_LENS_AGSL): runs ABOVE both the
 *      live backdrop and real tab labels, refracting them together at 1.15x max magnification,
 *      0.135 edge bend, 0.0 chromatic aberration, crisp Fresnel rim + inner glass dome sheen +
 *      bar-masked drop shadow in strict premultiplied alpha.
 */
public final class NavigationLiquidMaterial {
    private NavigationLiquidMaterial() {}

    // Kit-faithful single-pass capsule lens AGSL (API 34+).
    // Mali-G52 safe: all pow() inputs clamped >= 0.0001; all smoothstep() have edge0 < edge1;
    // strict premultiplied alpha (Porter-Duff SrcOver) with zero chromatic aberration.
    private static final String TAB_LENS_AGSL =
        "uniform shader src;\n" +
        "uniform float2 uResolution;\n" +
        "uniform float4 uLensRect;\n" +
        "uniform float uActive;\n" +
        "uniform float uMag;\n" +
        "uniform float uIsDark;\n" +
        "uniform float uDensity;\n" +
        "\n" +
        "float sdRoundedBox(float2 p, float2 b, float r) {\n" +
        "    float2 q = abs(p) - b + float2(r);\n" +
        "    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;\n" +
        "}\n" +
        "\n" +
        "half4 main(float2 fragCoord) {\n" +
        "    half4 orig = src.eval(fragCoord);\n" +
        "    if (uActive <= 0.001) {\n" +
        "        return orig;\n" +
        "    }\n" +
        "\n" +
        "    float2 center = uLensRect.xy;\n" +
        "    float2 halfSize = max(uLensRect.zw, float2(1.0));\n" +
        "    float2 p = fragCoord - center;\n" +
        "    float r = min(halfSize.x, halfSize.y);\n" +
        "    float d = sdRoundedBox(p, halfSize, r);\n" +
        "    float pxScale = clamp(uDensity / 2.625, 0.75, 1.35);\n" +
        "\n" +
        "    float2 barHalf = max(uResolution * 0.5, float2(1.0));\n" +
        "    float barD = sdRoundedBox(fragCoord - barHalf, barHalf, min(barHalf.x, barHalf.y));\n" +
        "    float barMask = 1.0 - smoothstep(-1.5 * pxScale, 0.0, barD);\n" +
        "\n" +
        "    float shadowDist = sdRoundedBox(p - float2(0.0, 4.8 * pxScale * uActive), halfSize, r);\n" +
        "    float shadow = exp(-max(shadowDist, 0.0) * (0.14 / pxScale)) * 0.20 * uActive * barMask;\n" +
        "    float sA = shadow * (uIsDark > 0.5 ? 0.75 : 0.38);\n" +
        "    half4 outside = half4(orig.rgb * half(1.0 - sA), orig.a + (half(1.0) - orig.a) * half(sA));\n" +
        "\n" +
        "    if (d > 0.5 * pxScale) {\n" +
        "        return outside;\n" +
        "    }\n" +
        "\n" +
        "    float minDim = max(r, 1.0);\n" +
        "    float normDepth = clamp(-d / minDim, 0.0, 1.0);\n" +
        "    float edgeFactor = pow(max(1.0 - normDepth, 0.0001), 2.35);\n" +
        "\n" +
        "    float mag = mix(1.0, uMag, uActive);\n" +
        "    float bendScale = 1.0 - (0.135 * edgeFactor * uActive);\n" +
        "    float2 sampleCoord = clamp(center + (p / mag) * bendScale, float2(0.5), uResolution - float2(0.5));\n" +
        "    half4 c = src.eval(sampleCoord);\n" +
        "\n" +
        // Composite a neutral plate below refracted glyphs. Without this alpha
        // floor, bright scroll content remains visible even with a neutral source.
        "    half plate = half(0.82 * uActive);\n" +
        "    half shade = half(uIsDark > 0.5 ? 0.14 : 0.78);\n" +
        "    half3 baseRgb = c.rgb + half3(shade * plate * (1.0 - c.a));\n" +
        "    half baseAlpha = c.a + (1.0 - c.a) * plate;\n" +
        "    float fillA = (uIsDark > 0.5 ? 0.09 : 0.14) * uActive * (0.55 + 0.45 * edgeFactor);\n" +
        "    half3 rgb = baseRgb * half(1.0 - fillA) + half3(half(fillA));\n" +
        "    half alpha = baseAlpha + (half(1.0) - baseAlpha) * half(fillA);\n" +
        "\n" +
        "    float2 scaled = p / halfSize;\n" +
        "    float gLen = max(length(scaled), 0.0001);\n" +
        "    float2 gradDir = scaled / gLen;\n" +
        "    float topLight = clamp(dot(gradDir, normalize(float2(-0.55, -0.83))), 0.0, 1.0);\n" +
        "    float botLight = clamp(dot(gradDir, normalize(float2(0.55, 0.83))), 0.0, 1.0);\n" +
        "\n" +
        "    float rimMask = smoothstep(-5.2 * pxScale, -0.5 * pxScale, d);\n" +
        "    float innerHighlight = smoothstep(-13.5 * pxScale, -1.5 * pxScale, d) * (1.0 - rimMask);\n" +
        "\n" +
        "    float specular = (0.26 + 0.56 * pow(max(topLight, 0.0001), 1.8) + 0.26 * pow(max(botLight, 0.0001), 2.2)) * rimMask;\n" +
        "    specular += (0.11 * topLight) * innerHighlight;\n" +
        "    specular *= uActive;\n" +
        "\n" +
        "    float specA = clamp(specular * (uIsDark > 0.5 ? 0.80 : 0.88), 0.0, 0.90);\n" +
        "    rgb = rgb * half(1.0 - specA) + half3(half(specA));\n" +
        "    alpha = alpha + (half(1.0) - alpha) * half(specA);\n" +
        "\n" +
        "    half4 inside = half4(clamp(rgb, half3(0.0), half3(alpha)), clamp(alpha, half(0.0), half(1.0)));\n" +
        "    float aa = 1.0 - smoothstep(-1.5 * pxScale, 0.5 * pxScale, d);\n" +
        "    return mix(outside, inside, half(aa));\n" +
        "}\n";

    public static boolean attach(FrameLayout lens, WenNavigationTrack track) {
        PowerManager power = lens.getContext().getSystemService(PowerManager.class);
        try {
            final LiquidGlassView glass = new LiquidGlassView(lens.getContext());
            final float density = lens.getResources().getDisplayMetrics().density;
            glass.setClickable(false);
            glass.setFocusable(false);
            glass.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            glass.setUseShaderPipeline(true);
            glass.setEnableDynamicBackground(false);
            glass.setVisibility(View.INVISIBLE);
            glass.setEnablePressEffect(false);
            glass.setEnableBackdropBlur(true);
            glass.setBlurAmount(.030f);
            glass.setEnableChromaticAberration(false);
            glass.setDispersionStrength(0f);
            glass.setAberrationIntensity(0f);
            glass.setSaturation(0f);
            glass.setEnableShadow(false);
            glass.setEnableEdgeHighlight(false);
            glass.setCornerRadius(999f);
            // Keep library displacement gentle so TAB_LENS_AGSL is the single coherent optical lens.
            glass.setBevelWidth(2.5f * density);
            glass.setRefractionFalloff(2.15f);
            glass.setRefractionHeight(3.0f * density);
            glass.setDisplacementScale(4.0f);
            glass.setEdgeSoftness(2.4f * density);
            glass.setGlassTint(Color.WHITE, 0f);
            glass.setAlpha(0f);

            FrameLayout.LayoutParams opticalBounds = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            int inset = Ui.dp(lens.getContext(), 2);
            opticalBounds.setMargins(inset, inset, inset, inset);
            lens.addView(glass, opticalBounds);

            final WenNavigationLensDrawable fallbackRim =
                    new WenNavigationLensDrawable(lens.getContext(), false, true);

            track.setGlassGestureBridge(new WenNavigationTrack.GlassGestureBridge() {
                private RuntimeShader shader;
                private boolean shaderFailed;
                private boolean effectInstalled;

                // 3-channel Kit spring state (runs ONLY while moving/settling; stops even during static hold)
                private float lensX, lensVelX, targetLensX;
                private float activeVal, activeVel, targetActive;
                private float stretchX = 1f, stretchVel;
                private boolean initializedPos;
                private boolean dragging;
                private boolean animRunning;
                private boolean updatingFromBridge;
                private long lastFrameNanos;

                private int hovered = -1;
                private int lastGlassStep = -1;
                private float lastCx = Float.NaN, lastCy, lastHalfW, lastHalfH, lastActive;

                private final float cPos = WenLiquidPhysics.dampingCoeff(
                        WenLiquidPhysics.TAB_POS_STIFFNESS, WenLiquidPhysics.TAB_POS_DAMPING);
                private final float cAct = WenLiquidPhysics.dampingCoeff(
                        WenLiquidPhysics.NAV_STIFFNESS, WenLiquidPhysics.NAV_DAMPING);

                private boolean motionAllowed() {
                    return (power == null || !power.isPowerSaveMode()) && ValueAnimator.areAnimatorsEnabled() && track.isAttachedToWindow();
                }

                private ViewGroup findTabs() {
                    View content = track.findViewWithTag("wen_glass_tab_content");
                    return content instanceof ViewGroup ? (ViewGroup) content : null;
                }

                private float clampTabCenterX(float rawX) {
                    ViewGroup tabs = findTabs();
                    if (tabs != null && tabs.getChildCount() > 0) {
                        float minC = Float.MAX_VALUE, maxC = -Float.MAX_VALUE;
                        for (int i = 0; i < tabs.getChildCount(); i++) {
                            View item = tabs.getChildAt(i);
                            if (item.getWidth() > 0) {
                                float c = item.getLeft() + item.getWidth() * .5f;
                                if (c < minC) minC = c;
                                if (c > maxC) maxC = c;
                            }
                        }
                        if (minC <= maxC) {
                            return Math.max(minC, Math.min(maxC, rawX));
                        }
                    }
                    float half = Math.max(1f, lens.getWidth() * .5f);
                    float max = Math.max(half, track.getWidth() - half);
                    return Math.max(half, Math.min(max, rawX));
                }

                private void updateHoveredFeedback(float pointerX, boolean isStart) {
                    ViewGroup tabs = findTabs();
                    if (tabs == null) return;
                    int nearest = -1;
                    float distance = Float.MAX_VALUE;
                    for (int i = 0; i < tabs.getChildCount(); i++) {
                        View item = tabs.getChildAt(i);
                        float diff = Math.abs(pointerX - (item.getLeft() + item.getWidth() * .5f));
                        if (diff < distance) {
                            distance = diff;
                            nearest = i;
                        }
                    }
                    if (nearest >= 0 && (isStart || nearest != hovered)) {
                        if (isStart || hovered < 0) WenLiquidFeedback.navStart(track);
                        else WenLiquidFeedback.navCross(track);
                        hovered = nearest;
                    }
                }

                private void syncFromLensView() {
                    if (lens.getWidth() > 0) {
                        lensX = lens.getX() + lens.getWidth() * .5f;
                        if (!initializedPos) {
                            targetLensX = lensX;
                            initializedPos = true;
                        }
                    }
                }

                private void clearTrackShader() {
                    if (effectInstalled) {
                        track.setRenderEffect(null);
                        effectInstalled = false;
                    }
                    lastCx = Float.NaN;
                }

                private void applyRestingDrawableAlpha(float clampedActive) {
                    Drawable bg = lens.getBackground();
                    if (bg != null) {
                        int a = shaderFailed || !track.isHardwareAccelerated() ? 255 : Math.round(255f * Math.max(0f, 1.0f - clampedActive * 1.4f));
                        bg.setAlpha(a);
                    }
                }

                private void applyTrackOptics(float cx, float cy, float halfW, float halfH, float clampedActive) {
                    if (clampedActive <= .002f) {
                        clearTrackShader();
                        return;
                    }
                    if (shaderFailed || !track.isHardwareAccelerated()
                            || track.getWidth() < 2 || track.getHeight() < 2) {
                        return;
                    }
                    if (lastCx == cx && lastCy == cy && lastHalfW == halfW
                            && lastHalfH == halfH && lastActive == clampedActive) {
                        return;
                    }
                    try {
                        if (shader == null) shader = new RuntimeShader(TAB_LENS_AGSL);
                        shader.setFloatUniform("uResolution", (float) track.getWidth(), (float) track.getHeight());
                        shader.setFloatUniform("uLensRect", cx, cy, halfW, halfH);
                        shader.setFloatUniform("uActive", clampedActive);
                        shader.setFloatUniform("uMag", WenLiquidPhysics.MAGNIFICATION);
                        shader.setFloatUniform("uIsDark", Ui.DARK ? 1f : 0f);
                        shader.setFloatUniform("uDensity", density);
                        track.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "src"));
                        effectInstalled = true;
                        lastCx = cx;
                        lastCy = cy;
                        lastHalfW = halfW;
                        lastHalfH = halfH;
                        lastActive = clampedActive;
                    } catch (RuntimeException unavailable) {
                        shaderFailed = true;
                        clearTrackShader();
                    }
                }

                private void renderFrame() {
                    if (!track.isAttachedToWindow()) return;
                    final boolean enabled = motionAllowed();
                    final float clampedActive = enabled ? Math.max(0f, Math.min(1f, activeVal)) : 0f;

                    if (lens.getWidth() > 0 && initializedPos) {
                        updatingFromBridge = true;
                        lens.setTranslationX(lensX - lens.getWidth() * .5f);
                        updatingFromBridge = false;
                    }

                    applyRestingDrawableAlpha(clampedActive);

                    if (clampedActive <= .002f || lens.getWidth() < 2 || lens.getHeight() < 2) {
                        if (glass.getVisibility() != View.INVISIBLE) glass.setVisibility(View.INVISIBLE);
                        glass.setAlpha(0f);
                        glass.setScaleX(1f);
                        glass.setScaleY(1f);
                        glass.setTranslationX(0f);
                        clearTrackShader();
                        fallbackRim.setMorph(0f);
                        track.invalidate();
                        return;
                    }

                    float trackW = Math.max(1f, track.getWidth());
                    float trackH = Math.max(1f, track.getHeight());
                    float baseHalfW = lens.getWidth() * .46f;
                    float baseHalfH = lens.getHeight() * .46f;
                    float grow = 1.0f + .09f * Math.max(0f, Math.min(1.12f, activeVal));
                    float safeStretch = Math.max(.88f, Math.min(1.22f, stretchX));
                    float halfW = Math.max(1f, baseHalfW * grow * safeStretch);
                    float halfH = Math.max(1f, baseHalfH * grow / (float) Math.sqrt(safeStretch));

                    float edgePad = 1.5f * density;
                    float maxHalfH = Math.max(1f, trackH * .5f - edgePad);
                    if (halfH > maxHalfH) halfH = maxHalfH;
                    float maxHalfW = Math.max(1f, trackW * .5f - edgePad);
                    if (halfW > maxHalfW) halfW = maxHalfW;

                    float cx = Math.max(halfW + edgePad, Math.min(trackW - halfW - edgePad, lensX));
                    float cy = trackH * .5f;

                    // Configure LiquidGlassView as a gentle live underlay inside the capsule,
                    // never overwriting its own RenderEffect.
                    boolean backdropVisible = glass.getTag() != null && !shaderFailed;
                    int vis = backdropVisible ? View.VISIBLE : View.INVISIBLE;
                    if (glass.getVisibility() != vis) glass.setVisibility(vis);
                    if (backdropVisible) {
                        int step = Math.round(clampedActive * 10f);
                        if (lastGlassStep != step) {
                            lastGlassStep = step;
                            float s = step / 10f;
                            glass.setBlurAmount(.030f + .025f * s);
                            glass.setBevelWidth((2.5f + 1.5f * s) * density);
                            glass.setRefractionHeight((3.0f + 2.5f * s) * density);
                            glass.setDisplacementScale(4.0f + 4.0f * s);
                        }
                        float maxAlpha = Ui.DARK ? .12f : .10f;
                        glass.setAlpha(clampedActive * maxAlpha);
                        glass.setTranslationX(cx - lensX);
                        float gw = Math.max(1f, glass.getWidth());
                        float gh = Math.max(1f, glass.getHeight());
                        glass.setScaleX(Math.max(.5f, (halfW * 2f - 2.5f * density) / gw));
                        glass.setScaleY(Math.max(.5f, (halfH * 2f - 2.5f * density) / gh));
                    }

                    applyTrackOptics(cx, cy, halfW, halfH, clampedActive);
                    fallbackRim.setMorph(clampedActive);
                    track.invalidate();
                }

                private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
                    @Override public void doFrame(long frameTimeNanos) {
                        if (!animRunning) return;
                        if (!motionAllowed()) {
                            stopLoopAndSnap();
                            return;
                        }
                        float dt = (frameTimeNanos - lastFrameNanos) / 1_000_000_000f;
                        lastFrameNanos = frameTimeNanos;
                        if (dt <= 0f) dt = 0.016f;
                        else if (dt > 0.033f) dt = 0.033f;

                        // 1. Position spring (k = 340, damping = 0.68)
                        float accX = (targetLensX - lensX) * WenLiquidPhysics.TAB_POS_STIFFNESS
                                - lensVelX * cPos;
                        lensVelX += accX * dt;
                        lensX += lensVelX * dt;
                        float clampedPos = clampTabCenterX(lensX);
                        if (clampedPos != lensX) {
                            lensX = clampedPos;
                            lensVelX *= .35f;
                        }

                        // 2. Activation spring (k = 460, damping = 0.74)
                        float accA = (targetActive - activeVal) * WenLiquidPhysics.NAV_STIFFNESS
                                - activeVel * cAct;
                        activeVel += accA * dt;
                        activeVal = Math.max(0f, Math.min(1.12f, activeVal + activeVel * dt));

                        // 3. Velocity-coupled liquid stretch spring (k = 280, c = 24)
                        float velDp = Math.abs(lensVelX) / Math.max(1f, density);
                        float targetStretch = 1.0f + Math.min(.18f, velDp * .00048f);
                        float accS = (targetStretch - stretchX) * WenLiquidPhysics.STRETCH_STIFFNESS
                                - stretchVel * WenLiquidPhysics.STRETCH_DAMPING_COEFF;
                        stretchVel += accS * dt;
                        stretchX = Math.max(.88f, Math.min(1.22f, stretchX + stretchVel * dt));

                        renderFrame();

                        boolean settled = Math.abs(targetLensX - lensX) < .35f
                                && Math.abs(lensVelX) < 1.5f
                                && Math.abs(targetActive - activeVal) < .003f
                                && Math.abs(activeVel) < .02f
                                && Math.abs(1.0f - stretchX) < .003f
                                && Math.abs(stretchVel) < .02f;

                        if (settled) {
                            lensX = targetLensX;
                            lensVelX = 0f;
                            activeVal = targetActive;
                            activeVel = 0f;
                            stretchX = 1f;
                            stretchVel = 0f;
                            animRunning = false;
                            renderFrame();
                        } else {
                            Choreographer.getInstance().postFrameCallback(this);
                        }
                    }
                };

                private void startLoop() {
                    if (!motionAllowed()) {
                        stopLoopAndSnap();
                        return;
                    }
                    if (!animRunning) {
                        animRunning = true;
                        lastFrameNanos = System.nanoTime();
                        Choreographer.getInstance().postFrameCallback(frameCallback);
                    }
                }

                private void stopLoop() {
                    if (animRunning) {
                        animRunning = false;
                        Choreographer.getInstance().removeFrameCallback(frameCallback);
                    }
                }

                private void stopLoopAndSnap() {
                    stopLoop();
                    dragging = false;
                    lensX = targetLensX;
                    lensVelX = 0f;
                    activeVal = 0f;
                    activeVel = 0f;
                    targetActive = 0f;
                    stretchX = 1f;
                    stretchVel = 0f;
                    renderFrame();
                }

                @Override public void beginGesture(float pointerX, float selectedCenterX) {
                    if (!initializedPos) {
                        syncFromLensView();
                        if (!initializedPos) {
                            lensX = selectedCenterX;
                            initializedPos = true;
                        }
                    } else if (!animRunning && activeVal <= .002f && lens.getWidth() > 0) {
                        lensX = lens.getX() + lens.getWidth() * .5f;
                    }
                    dragging = true;
                    targetLensX = clampTabCenterX(pointerX);
                    targetActive = motionAllowed() ? 1.0f : 0f;
                    hovered = -1;
                    updateHoveredFeedback(pointerX, true);
                    if (motionAllowed()) {
                        startLoop();
                    } else {
                        lensX = targetLensX;
                        activeVal = 0f;
                        renderFrame();
                    }
                }

                @Override public void follow(float pointerX) {
                    if (!initializedPos) syncFromLensView();
                    float nextTarget = clampTabCenterX(pointerX);
                    boolean moved = Math.abs(nextTarget - targetLensX) > .25f;
                    targetLensX = nextTarget;
                    updateHoveredFeedback(pointerX, false);
                    if (motionAllowed()) {
                        if (moved || !animRunning && Math.abs(targetActive - activeVal) > .003f) {
                            startLoop();
                        }
                    } else {
                        lensX = targetLensX;
                        renderFrame();
                    }
                }

                @Override public void releaseTo(float targetCenterX) {
                    dragging = false;
                    hovered = -1;
                    targetLensX = clampTabCenterX(targetCenterX);
                    targetActive = 0f;
                    if (motionAllowed()) {
                        startLoop();
                    } else {
                        stopLoopAndSnap();
                    }
                }

                @Override public void handoffSettle(float targetCenterX) {
                    dragging = false;
                    hovered = -1;
                    lensX = targetLensX = clampTabCenterX(targetCenterX);
                    initializedPos = true;
                    lensVelX = 0f;
                    stretchX = 1f;
                    stretchVel = 0f;
                    if (!motionAllowed()) {
                        stopLoopAndSnap();
                        return;
                    }
                    activeVal = 1.0f;
                    activeVel = 0f;
                    targetActive = 0f;
                    renderFrame();
                    startLoop();
                }

                @Override public void positionChanged() {
                    if (updatingFromBridge || dragging || animRunning) return;
                    syncFromLensView();
                    targetLensX = lensX;
                }

                @Override public void morph(float fraction) {
                    targetActive = motionAllowed() ? Math.max(0f, Math.min(1f, fraction)) : 0f;
                    if (targetActive <= .002f && !dragging) {
                        hovered = -1;
                    }
                    if (motionAllowed()) startLoop();
                    else stopLoopAndSnap();
                }

                @Override public void reset() {
                    stopLoop();
                    dragging = false;
                    hovered = -1;
                    lensVelX = 0f;
                    activeVal = activeVel = targetActive = 0f;
                    stretchX = 1f;
                    stretchVel = 0f;
                    clearTrackShader();
                    applyRestingDrawableAlpha(0f);
                    if (glass.getVisibility() != View.INVISIBLE) glass.setVisibility(View.INVISIBLE);
                    glass.setAlpha(0f);
                    glass.setScaleX(1f);
                    glass.setScaleY(1f);
                    glass.setTranslationX(0f);
                    fallbackRim.setMorph(0f);
                }

                @Override public void drawForeground(Canvas canvas) {
                    // When the AGSL lens is active on track, TAB_LENS_AGSL already draws the
                    // unified Fresnel rim above both backdrop and glyphs; only paint the fallback
                    // rim when shader compilation failed or hardware acceleration is unavailable.
                    if (!shaderFailed || activeVal <= .002f || lens.getWidth() <= 0 || lens.getHeight() <= 0) {
                        return;
                    }
                    fallbackRim.setBounds(0, 0, lens.getWidth(), lens.getHeight());
                    int saved = canvas.save();
                    canvas.translate(lens.getX(), lens.getY());
                    fallbackRim.draw(canvas);
                    canvas.restoreToCount(saved);
                }
            });

            track.post(() -> {
                if (!track.isAttachedToWindow() || !(track.getParent() instanceof View)) return;
                View dock = (View) track.getParent();
                if (!(dock.getParent() instanceof View)) return;
                // A sibling source keeps the dock and glyphs out of the capture entirely,
                // avoiding recursive feedback even when the page translates during swipe.
                // Sample only the dock material, never a live account icon.
                // A dedicated sibling tile avoids capture of the glass view itself.
                View plate = new View(dock.getContext());
                plate.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                plate.setBackground(Ui.glassChromeBackground(dock.getContext(), 18));
                if (!(dock instanceof ViewGroup)) return;
                ViewGroup group = (ViewGroup) dock;
                if (group.getWidth() <= 0 || group.getHeight() <= 0) return;
                plate.measure(View.MeasureSpec.makeMeasureSpec(group.getWidth(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(group.getHeight(), View.MeasureSpec.EXACTLY));
                plate.layout(0, 0, group.getWidth(), group.getHeight());
                try {
                    glass.setBackdropSource(plate);
                    glass.setTag(Boolean.TRUE);
                    android.util.Log.i("WenGlassProbe",
                            "MIT_VIEW_GLASS_BACKDROP_BOUND source=neutral-dock");
                } catch (RuntimeException unsupported) {
                    glass.setVisibility(View.INVISIBLE);
                }
            });
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            lens.removeAllViews();
            track.setGlassGestureBridge(null);
            return false;
        }
    }
}
