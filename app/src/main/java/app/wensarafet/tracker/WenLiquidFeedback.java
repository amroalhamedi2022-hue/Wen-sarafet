package app.wensarafet.tracker;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** Haptics only. Native View clicks retain the device's default sound and settings. */
final class WenLiquidFeedback {
    static final String PREFS="liquid_interaction";
    static final String HAPTIC="haptic", STRENGTH="strength";
    private static long lastHaptic=-1000;
    private WenLiquidFeedback(){}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREFS,Context.MODE_PRIVATE);}
    static int strength(Context c){return Math.max(0,Math.min(2,prefs(c).getInt(STRENGTH,0)));}
    static void tap(View v){event(v,false);}
    static void navStart(View v){event(v,false);}
    static void navCross(View v){event(v,false);}
    static void holdPulse(View v,int step){event(v,false);}
    static void holdComplete(View v){event(v,true);}
    static void switchToggle(View v,boolean on){event(v,false);}
    static void fab(View v,boolean opening){event(v,false);}
    private static void event(View v,boolean confirm){
        if(v==null||!v.isAttachedToWindow()||!v.isShown()||!v.hasWindowFocus())return;
        Context c=v.getContext(); long now=SystemClock.uptimeMillis();
        if(prefs(c).getBoolean(HAPTIC,true)&&now-lastHaptic>=35){
            int level=strength(c);
            int effect=level==0?HapticFeedbackConstants.CLOCK_TICK:
                level==1?HapticFeedbackConstants.CONTEXT_CLICK:HapticFeedbackConstants.CONFIRM;
            if(confirm&&level>0)effect=HapticFeedbackConstants.CONFIRM;
            v.performHapticFeedback(effect);lastHaptic=now;
        }
    }
}
