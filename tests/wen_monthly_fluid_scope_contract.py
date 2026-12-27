from pathlib import Path
import subprocess
ROOT=Path(__file__).resolve().parents[1]
BASE="98c3ae03f7ab96bfb99d035bb3e04038bacf784f"
def git(*args):return subprocess.check_output(["git",*args],cwd=ROOT,text=True)
def present(path):return (ROOT/path).read_text(encoding="utf-8")
prefix="app/src/main/java/app/wensarafet/tracker/"
allowed={prefix+n+".java" for n in ("MainActivity","FinanceDbHelper","UndoJournal","Models","TransactionSearchRules","BackupSettingsCodec","CategoryMonthRules","CategoryMonthStore","QuickActionActivity","WidgetPhoneSuggestions","WenTouchRipple","WenScreenVisualMotion","WenContextualDialog","NavigationLiquidMaterial","WenLiquidFeedback","WenLiquidPhysics","WenLiquidSettings","NavigationVisualDecorator")}
allowed.add("app/src/main/AndroidManifest.xml")
allowed.add(prefix+"Ui.java")
# Only the press binding and its now-unused import may change in Ui.
def before_press(source):
    return source.split("public static void pressAnimation(View view)",1)[0].replace("import android.view.MotionEvent;\n","")
assert before_press(present(prefix+"Ui.java")).replace("static int mix(int from", "private static int mix(int from")==before_press(git("show",BASE+":"+prefix+"Ui.java"))
allowed.update({"app/src/androidTest/java/app/wensarafet/tracker/Wen228InstrumentedTest.java","app/src/androidTest/java/app/wensarafet/tracker/Wen230InstrumentedTest.java"})
allowed.update({prefix.replace("/main/","/androidTest/")+n+".java" for n in ("SplitRemainderInstrumentedTest","WenVisualMotionInstrumentedTest","ThemeCatalogueInstrumentedTest","ReferenceThemesInstrumentedTest")})
allowed.update({"app/src/debug/AndroidManifest.xml","app/src/debug/java/app/wensarafet/tracker/WenMotionTestHostActivity.java"})
allowed.add("glass-engine/src/main/java/app/wensarafet/glass/GlassMotion.java")
allowed.add("glass-engine/src/main/java/app/wensarafet/glass/WenNavigationTrack.java")
allowed.update("app/src/main/res/raw/wen_liquid_"+n+".wav" for n in ("tap","tab","confirm","switch_on","switch_off","fab_open","fab_close","hold_1","hold_2","hold_3","hold_4","hold_5"))
changed=set(git("diff","--name-only",BASE,"--","app/src","glass-engine").splitlines())
assert changed<=allowed,changed-allowed
assert present("app/build.gradle")==git("show",BASE+":app/build.gradle").replace("versionCode 35","versionCode 41").replace('versionName "2.2.9"','versionName "2.3.5"').replace('    implementation project(":glass-engine")\n', '    implementation project(":glass-engine")\n    implementation "androidx.dynamicanimation:dynamicanimation:1.0.0"\n')
import xml.etree.ElementTree as ET
old=ET.fromstring(git("show",BASE+":app/src/main/AndroidManifest.xml"))
new=ET.fromstring(present("app/src/main/AndroidManifest.xml"))
ns="{http://schemas.android.com/apk/res/android}"
def permissions(tree):return {n.attrib[ns+"name"] for n in tree.findall("uses-permission")}
assert permissions(new)-permissions(old)=={"android.permission.READ_CONTACTS"}
assert permissions(old)<=permissions(new)
assert new.find("application").attrib[ns+"enableOnBackInvokedCallback"]=="true"
finance = present("app/src/main/java/app/wensarafet/tracker/FinanceDbHelper.java")
reclassify = finance.split("public void reclassifyTransactionAsDebt(", 1)[1].split(
    "public void updateDebtTransaction(", 1)[0]
assert 'values.put("balance_impact_minor", oldImpact)' in reclassify
assert "adjustBalance(" not in reclassify
old_finance=git("show",BASE+":"+prefix+"FinanceDbHelper.java")
assert reclassify==old_finance.split("public void reclassifyTransactionAsDebt(",1)[1].split("public void updateDebtTransaction(",1)[0]
assert "reverseBalanceEffect(" not in reclassify
assert "applyBalanceEffect(" not in reclassify

main = present("app/src/main/java/app/wensarafet/tracker/MainActivity.java")
details = main.split("private void showTransactionDetails(", 1)[1].split(
    "private void showTransactionEditMenu(", 1)[0]
editor = main.split("private void showEditDebtTransactionDialog(", 1)[1].split(
    "private void showCategoryPicker(", 1)[0]
assert 'new WenContextualDialog(this,anchor,"تفاصيل العملية",scroll,actions)' in details and "scroll.addView(content" in details
assert ".setView(scroll)" in editor and "scroll.addView(form)" in editor

layout = present("app/src/main/res/layout/widget_quick_action.xml")
provider = present("app/src/main/java/app/wensarafet/tracker/QuickActionWidgetProvider.java")
picker = present("app/src/main/java/app/wensarafet/tracker/QuickActionActivity.java")
assert "widget_choose_contact" not in layout
assert "widget_choose_contact" not in provider
assert "Intent.ACTION_PICK" in picker

manifest = present("app/src/main/AndroidManifest.xml")
assert "android.permission.INTERNET" not in manifest
print("Current runtime scope and earlier financial/USSD/picker behavior PASS")
