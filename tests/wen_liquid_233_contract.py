"""Owner-approved UI-only patch: retain base financial side effects, gestures and security.
The previous 2.3.2 release contract is run on its historical tree, not weakened."""
from pathlib import Path
import subprocess,re
root=Path(__file__).resolve().parents[1]
base="4babef2a524ee7e75f8dfe4222d1ef18dfaadaff"
prefix="app/src/main/java/app/wensarafet/tracker/"
def git(*args):return subprocess.check_output(["git",*args],cwd=root,text=True)
def read(n):return (root/(prefix+n+".java")).read_text()
def old(n):return git("show",base+":"+prefix+n+".java")
allowed={prefix+n+".java" for n in (
 "MainActivity","QuickActionActivity","NavigationLiquidMaterial","NavigationVisualDecorator",
 "WenLiquidPhysics","WenTouchRipple","WenContextualDialog","WenLiquidFeedback","WenLiquidSettings")}
allowed|={"glass-engine/src/main/java/app/wensarafet/glass/"+n+".java" for n in ("GlassMotion","WenNavigationTrack")}
allowed|={"app/src/androidTest/java/app/wensarafet/tracker/Wen230InstrumentedTest.java"}
allowed|={"app/src/main/res/raw/wen_liquid_"+n+".wav" for n in ("tap","tab","confirm","switch_on","switch_off","fab_open","fab_close","hold_1","hold_2","hold_3","hold_4","hold_5")}
changed=set(git("diff","--name-only",base,"--","app/src","glass-engine").splitlines())
assert changed<=allowed,changed-allowed
main=read("MainActivity")
baseline=old("MainActivity")
def normalize(s):
    s=s.replace("new WenTouchRipple.DialogBuilder(this)","new AlertDialog.Builder(this)")
    s=s.replace("showRippleDialog(historyDialog[0]);","historyDialog[0].show();")
    s=s.replace("time.setOnClickListener(v -> showRippleDialog(new TimePickerDialog(this,","time.setOnClickListener(v -> new TimePickerDialog(this,").replace("chosenTime[0], chosenTime[1], true)));","chosenTime[0], chosenTime[1], true).show());")
    s=s.replace('sectionTitle("الحركة واللمس", "المؤثرات الزجاجية داخل التطبيق")','sectionTitle("الحركة والصوت واللمس", "المؤثرات الزجاجية داخل التطبيق")')
    for line in ("        WenLiquidFeedback.prepare(this);\n","        WenLiquidFeedback.release();\n"):s=s.replace(line,"")
    # Only two explicitly redesigned visual method regions are excluded from exact comparison.
    start=s.index("    private void showTransactionDetails(Models.Transaction tx,View anchor)")
    end=s.index("    private void showSimpleManualTransactionEditDialog",start)
    s=s[:start]+s[end:]
    start=s.index("    private View detailLine(")
    end=s.index("    private View emptyCard(",start)
    return s[:start]+s[end:]
assert normalize(main)==normalize(baseline),"MainActivity changed outside approved visual scope"
quick=read("QuickActionActivity").replace("new WenTouchRipple.DialogBuilder(this)","new AlertDialog.Builder(this)")
assert quick==old("QuickActionActivity").replace("    @Override protected void onStop(){\n        WenLiquidFeedback.release();\n        super.onStop();\n    }\n\n","")
details=main.split("private void showTransactionDetails(Models.Transaction tx,View anchor)",1)[1].split("private void showTransactionEditMenu(",1)[0]
assert 'actionButton("حذف", false)' in details and '"تعديل / تقسيم"' in details
assert '"إغلاق"' not in details and "scroll.addView(content" in details
assert "confirmDeleteTransaction(tx)" in details and "db.setTransactionRetained(tx.id,false)" in details
menu=main.split("private void showTransactionEditMenu(",1)[1].split("private void showSimpleManualTransactionEditDialog",1)[0]
for action in ("showCategoryPicker(tx, FinanceRules.EXPENSE)","showCategoryPicker(tx, FinanceRules.INCOME)","showSplitTransactionDialog(tx)","showTransactionTransferDialog(tx)","showDebtClassificationDialog(tx, FinanceRules.SPECIAL_DEBT)","showDebtClassificationDialog(tx, FinanceRules.SPECIAL_DEBT_PAYMENT)","showEditDebtTransactionDialog(tx)"):
    assert action in menu,action
popup=read("WenContextualDialog")
assert 'root.setOnClickListener(v->close(null))' in popup
assert 'v>=.82f' in popup and 'FLAG_BLUR_BEHIND' in popup and 'if(closing)return' in popup
assert 'Button close' not in popup
press=read("WenTouchRipple")
assert 'setOnTouchListener' not in press and 'setOnLongClickListener' not in press
assert 'half3(base.a)), base.a)' in press and 'setRenderEffect(null)' in press
assert 'setSoundEffectsEnabled' not in press and 'DialogBuilder' in press
assert 'getRenderEffect()' not in press
nav=read("NavigationLiquidMaterial")
assert 'TAB_LENS_AGSL' in nav and 'setEnableChromaticAberration(false)' in nav
assert 'setFloatUniform("uMag", WenLiquidPhysics.MAGNIFICATION)' in nav
assert 'MAGNIFICATION = 1.15f' in read("WenLiquidPhysics")
assert '0.135 * edgeFactor' in nav
assert 'SoundPool' not in read("WenLiquidFeedback") and 'performHapticFeedback' in read("WenLiquidFeedback")
assert not list((root/"app/src/main/res/raw").glob("wen_liquid_*.wav"))
assert "minSdk 33" in (root/"app/build.gradle").read_text()
assert "versionCode 39" in (root/"app/build.gradle").read_text()
print("PASS: 2.3.3 visual-only scope, original action dispatch, native sound, two-action popup, Android 13 floor")
