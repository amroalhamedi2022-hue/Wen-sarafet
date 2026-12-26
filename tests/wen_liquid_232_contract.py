"""Freeze the exact scope of the owner-approved visual-only Android 14 release."""
from pathlib import Path
import subprocess,wave,struct,math
root=Path(__file__).resolve().parents[1]
base="cbcaa83a6f4deb8836e9a28cf511093496fdced0"
prefix="app/src/main/java/app/wensarafet/tracker/"
clips={"tap":34,"tab":22,"confirm":240,"switch_on":46,"switch_off":44,"fab_open":58,"fab_close":52}
clips.update({"hold_"+str(i):24 for i in range(1,6)})
allowed={prefix+x+".java" for x in ["MainActivity","QuickActionActivity","NavigationLiquidMaterial","WenTouchRipple","WenLiquidFeedback","WenLiquidSettings","WenLiquidPhysics"]}
allowed.update("app/src/main/res/raw/wen_liquid_"+x+".wav" for x in clips)
allowed.update(["glass-engine/src/main/java/app/wensarafet/glass/GlassMotion.java","app/src/androidTest/java/app/wensarafet/tracker/Wen230InstrumentedTest.java"])
changed=set(subprocess.check_output(["git","diff","--name-only",base,"--","app/src","glass-engine"],cwd=root,text=True).splitlines())
assert changed<=allowed,changed-allowed
assert "minSdk 34" in (root/"app/build.gradle").read_text()
def text(name):return (root/(prefix+name+".java")).read_text()
def before(name):return subprocess.check_output(["git","show",base+":"+prefix+name+".java"],cwd=root,text=True)
main=text("MainActivity")
# Exactly these insertions and no finance/navigation action changes in activity.
for addition in [
"        WenLiquidFeedback.prepare(this);\n",
"        WenLiquidFeedback.release();\n",
"            WenLiquidFeedback.fab(v,true);\n",
"            if(addScreenVisible&&activeScreen!=null)WenLiquidFeedback.fab(activeScreen,false);\n",
'        content.addView(sectionTitle("الحركة والصوت واللمس", "المؤثرات الزجاجية داخل التطبيق"));\n        content.addView(WenLiquidSettings.build(this));\n']:
 assert main.count(addition)==1,addition
 main=main.replace(addition,"")
assert main==before("MainActivity")
quick=text("QuickActionActivity")
assert quick.replace("    @Override protected void onStop(){\n        WenLiquidFeedback.release();\n        super.onStop();\n    }\n\n","")==before("QuickActionActivity")
for key,ms in clips.items():
 p=root/"app/src/main/res/raw"/("wen_liquid_"+key+".wav")
 with wave.open(str(p)) as w:
  assert (w.getframerate(),w.getnchannels(),w.getsampwidth(),w.getnframes())==(44100,1,2,44100*ms//1000)
  samples=struct.unpack("<"+"h"*w.getnframes(),w.readframes(w.getnframes()))
  assert 0<max(map(abs,samples))<32767
press=text("WenTouchRipple")
assert "setOnTouchListener" not in press and "setOnLongClickListener" not in press
assert "base.a);}" in press and "cancelHold()" in press
assert "setRenderEffect(null)" in press
nav=text("NavigationLiquidMaterial")
assert "mix(1.0,1.15,active)" in nav and "setRenderEffect(null)" in nav
assert "setEnableChromaticAberration(false)" in nav
feedback=text("WenLiquidFeedback")
assert "setMaxStreams(1)" in feedback and "INTERRUPTION_FILTER_ALL" in feedback
assert "getInt(VOLUME,25)" in feedback and "pool.release()" in feedback
assert "new AudioTrack" not in feedback and "new Thread" not in feedback
print("PASS: Android 14 visual-only scope; financial/widget callbacks byte-identical; 12 bounded PCM clips; no new touch listeners")
