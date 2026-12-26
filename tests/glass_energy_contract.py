#!/usr/bin/env python3
"""Contracts for the reusable visual-only, battery-aware Glass Engine pilot."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
engine = (root / "glass-engine/src/main/java/app/wensarafet/glass/WenGlassDrawable.java").read_text(encoding="utf-8")
ui = (root / "app/src/main/java/app/wensarafet/tracker/Ui.java").read_text(encoding="utf-8")
main = (root / "app/src/main/java/app/wensarafet/tracker/MainActivity.java").read_text(encoding="utf-8")

assert "package app.wensarafet.glass;" in engine
assert 'implementation project(":glass-engine")' in (root / "app/build.gradle").read_text(encoding="utf-8")
assert 'include(":app", ":license-generator", ":glass-engine")' in (root / "settings.gradle").read_text(encoding="utf-8")
assert not (root / "app/src/main/java/app/wensarafet/glass/WenGlassDrawable.java").exists(), "Engine must be sourced only from the reusable module"
assert "tracker." not in engine, "Engine must remain independent of finance app"
assert "power.isPowerSaveMode()" in engine
assert "activity.isLowRamDevice()" in engine
assert "if (lowPower)" in engine
assert "canvas.drawRoundRect(surface, radiusPx, radiusPx, fill);" in engine
assert "onBoundsChange" in engine and "new LinearGradient" in engine
draw = engine.split("@Override public void draw(Canvas canvas)", 1)[1].split("private void applyAlpha", 1)[0]
assert "new " not in draw, "Do not allocate objects in a drawable's hot path"
for forbidden in ["Handler", "Timer", "Thread", "Choreographer",
                  "ValueAnimator", "postDelayed", "while (true)", "RenderEffect"]:
    assert forbidden not in engine, f"Expensive or ongoing work found: {forbidden}"
assert engine.count("invalidateSelf()") == 2, "Only explicit alpha/filter changes may invalidate"
for entry in ["glassHeaderBackground", "glassSoftBackground", "glassAccentBackground"]:
    assert "public static android.graphics.drawable.Drawable " + entry in ui
for surface in ("glassHeaderBackground", "glassSoftBackground",
                "glassBalanceBackground", "glassChartBackground"):
    body = ui.split(surface + "(Context", 1)[1].split("\n    }", 1)[0]
    assert "new app.wensarafet.glass.WenGlassDrawable" in body
    assert "return layered" not in body, f"All retained themes use glass on {surface}"
assert "background.setBackground(Ui.glassChromeBackground(this, 24));" in main
assert "card.setBackground(Ui.glassBalanceBackground(this, 22));" in main
assert "chartCard.setBackground(Ui.glassChartBackground(this, 22));" in main
assert "card.setBackground(Ui.glassAccentBackground(this, 20));" in main

assert "nav.setBackground(Ui.glassChromeBackground(this, 30))" in main
assert main.count("primaryDockParams()") == 4, "All primary tabs share the same dock geometry"
assert main.count("mountPrimaryScroll(") == 4
assert "scroll.setClipToPadding(false);" in main
assert "updateHeaderGlass(topBarBackground, scrollY);" in main
assert "updateHeaderGlass(background, y);" in main
assert "fab.setBackground(Ui.glassFloatingAddBackground(this));" in main, "FAB must use colourless glass on all themes"
press = (root / "app/src/main/java/app/wensarafet/tracker/WenTouchRipple.java").read_text(encoding="utf-8")
assert "view.getBackground() instanceof app.wensarafet.glass.WenFabBubbleDrawable" in press
assert "new app.wensarafet.glass.WenFabBubbleDrawable(" in ui
assert "glassSelectedNavigationBackground(this, 18)" in main
assert "glassActionBackground(this, 16, primary)" in main
for block in [
    "card.setBackground(Ui.glassListBackground(this, 18));",
    "card.setBackground(Ui.glassListBackground(this,18));",
    "chartCard.setBackground(Ui.glassChartBackground(this, 22));",
    "layoutCard.setBackground(Ui.glassListBackground(this, 20));",
    "lockCard.setBackground(Ui.glassListBackground(this, 20));",
    "reminderCard.setBackground(Ui.glassListBackground(this, 20));",
]:
    assert block in main, f"Missing glass component: {block}"
for helper in ["glassListBackground", "glassNavigationBackground",
               "glassSelectedNavigationBackground", "glassActionBackground"]:
    assert " " + helper + "(" in ui
assert "new GradientDrawable(GradientDrawable.Orientation.TL_BR" in ui
assert "glassBalanceBackground(Context context" in ui
assert "glassChartBackground(Context context" in ui
assert "int first = mix(SURFACE, BRAND_SOFT, DARK ? .10f : .36f);" in ui
assert main.count("chartCard.setBackground(Ui.glassChartBackground(this, 22));") == 2
assert "return index >= 16 && index < THEMES.length;" in ui
assert "DARK = theme == 20 ||" in ui
for name in ["زجاج سائل أزرق", "فقاعات أكوا", "أورورا ليلية", "لؤلؤي متجمد"]:
    assert name in ui

# Optical parity contract for non-FAB surfaces; zero recurring redraw loop.
backdrop = (root / "glass-engine/src/main/java/app/wensarafet/glass/WenGlassBackdropDrawable.java").read_text(encoding="utf-8")
assert "new RadialGradient" in backdrop
assert "onBoundsChange" in backdrop
assert "if (!lowPower)" in backdrop
assert "if (!lowPower) {" in backdrop.split("@Override public void draw(Canvas canvas)",1)[1]
assert "new " not in backdrop.split("@Override public void draw(Canvas canvas)",1)[1].split("@Override public void setAlpha",1)[0]
assert "glassScreenBackground(this)" in main
assert main.count("setBackground(Ui.glassScreenBackground(this))") == 4
assert "new RadialGradient" in engine
assert "new LinearGradient" in engine
assert "innerBorder.set(surface)" in engine
assert "showLens = false;" in engine, "Sandbox cards must not render unrelated floating orbs"
assert "prismRim.setShader(new LinearGradient" in engine, "Restore fine optical rim"
assert "crown.setShader(new LinearGradient" in engine, "Restore pearly crown"
assert "final int bodyAlpha = strong ? (lowPower ? 206 : 190)" in engine, "Keep actual background visible through glass"
assert "canvas.drawCircle(lensX, lensY, lensRadius, bubble);" in engine
assert "canvas.drawRect(surface, ambient);" in engine
assert "if (!lowPower && strong)" in engine
assert "WenTouchRipple.bind(view)" in ui
assert "if (base.a <= 0.001) return base;" in press and "half3(base.a)), base.a)" in press
assert "@Override public void draw(Canvas canvas) {}" in press, "Never paint a rectangular overlay"
assert "ValueAnimator.areAnimatorsEnabled()" in press and "power.isPowerSaveMode()" in press
assert "WenFabBubbleDrawable(context, DARK)" in ui, "Restore circular original-Liquid FAB"
assert "liquid ? 2 : 4" in ui and "liquid ? 125 : 300" in ui, "Fast staged Liquid entrances"
assert "setDuration(115)" in ui, "Gentle sandbox-style screen reveal"
assert "if (isLiquidTheme(view.getContext()))" in ui
assert "if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return;" in ui
assert "ViewPropertyAnimator" not in engine
fab_bubble = (root / "glass-engine/src/main/java/app/wensarafet/glass/WenFabBubbleDrawable.java").read_text(encoding="utf-8")
assert "public float getPress()" in fab_bubble and "public void setPress(float fraction)" in fab_bubble
assert "new RadialGradient" not in fab_bubble, "FAB must not restore the rejected inner glow"
assert "Bitmap" not in fab_bubble and "RenderEffect" not in fab_bubble
assert "canvas.drawCircle" in fab_bubble, "FAB must remain a one-pass live translucent circle"
assert "Timer" not in fab_bubble and "postDelayed" not in fab_bubble
assert "setOnTouchListener" not in press and "setOnLongClickListener" not in press, "Leave click/hold listeners intact"

print("PASS: component-wide Liquid glass surfaces are passive; other themes retain fallbacks")
