package app.wensarafet.tracker;

import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;
import java.util.HashSet;

/** UI-only. Original Kit waveforms rendered to tiny local PCM clips; no queued audio jobs. */
final class WenLiquidFeedback {
    static final String PREFS="liquid_interaction";
    static final String SOUND="sound", VOLUME="volume", HAPTIC="haptic", STRENGTH="strength";
    static final String TAP="tap", NAV="nav", HOLD="hold", FAB="fab", SWITCH="switch";
    static final int[] CLIPS={R.raw.wen_liquid_tap,R.raw.wen_liquid_tab,R.raw.wen_liquid_confirm,
        R.raw.wen_liquid_switch_on,R.raw.wen_liquid_switch_off,R.raw.wen_liquid_fab_open,R.raw.wen_liquid_fab_close,
        R.raw.wen_liquid_hold_1,R.raw.wen_liquid_hold_2,R.raw.wen_liquid_hold_3,R.raw.wen_liquid_hold_4,R.raw.wen_liquid_hold_5};
    private static SoundPool pool;
    private static final int[] samples=new int[CLIPS.length];
    private static final HashSet<Integer> ready=new HashSet<>();
    private static int stream;
    private static long lastAudio=-1000,lastHaptic=-1000;
    private WenLiquidFeedback(){}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREFS,Context.MODE_PRIVATE);}
    static int volume(Context c){return Math.max(0,Math.min(100,prefs(c).getInt(VOLUME,25)));}
    static boolean soundEnabled(Context c){return prefs(c).getBoolean(SOUND,true)&&volume(c)>0;}
    static boolean category(Context c,String key){return prefs(c).getBoolean(key,true);}
    static int strength(Context c){return Math.max(0,Math.min(2,prefs(c).getInt(STRENGTH,0)));}
    static boolean audible(Context c){
        if(!soundEnabled(c))return false;
        try{
            AudioManager a=c.getSystemService(AudioManager.class);
            if(a==null||a.getRingerMode()!=AudioManager.RINGER_MODE_NORMAL)return false;
            NotificationManager n=c.getSystemService(NotificationManager.class);
            return n==null||n.getCurrentInterruptionFilter()==NotificationManager.INTERRUPTION_FILTER_ALL;
        }catch(RuntimeException unavailable){return false;}
    }
    // Main-thread API. Asynchronous native SoundPool decoding, one bounded stream.
    static void prepare(Context c){
        if(!soundEnabled(c)||pool!=null)return;
        try{
            SoundPool next=new SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
            pool=next;ready.clear();
            next.setOnLoadCompleteListener((p,id,status)->{if(pool==p&&status==0)ready.add(id);});
            for(int i=0;i<CLIPS.length;i++)samples[i]=next.load(c.getApplicationContext(),CLIPS[i],1);
        }catch(RuntimeException failure){release();}
    }
    static void release(){
        if(pool!=null){try{pool.release();}catch(RuntimeException ignored){}pool=null;}
        ready.clear();stream=0;
    }
    static void settingsChanged(Context c){
        if(!soundEnabled(c)){release();return;}
        prepare(c);
        if(pool!=null&&stream!=0)try{pool.setVolume(stream,volume(c)/100f,volume(c)/100f);}catch(RuntimeException ignored){}
    }
    static void tap(View v){event(v,TAP,0,false);}
    static void navStart(View v){event(v,NAV,0,false);}
    static void navCross(View v){event(v,NAV,1,false);}
    static void holdPulse(View v,int step){event(v,HOLD,6+Math.max(1,Math.min(5,step)),false);}
    // A visual long-hold ending is not a financial confirmation.
    static void holdComplete(View v){event(v,HOLD,2,true);}
    static void switchToggle(View v,boolean on){event(v,SWITCH,on?3:4,false);}
    static void fab(View v,boolean opening){event(v,FAB,opening?5:6,false);}
    static void preview(View v,int clip){event(v,clip==1?NAV:clip==2||clip>=7?HOLD:clip==3||clip==4?SWITCH:clip>=5?FAB:TAP,clip,clip==2);}
    private static void event(View v,String key,int clip,boolean confirm){
        if(v==null||!v.isAttachedToWindow()||!v.isShown()||!v.hasWindowFocus())return;
        Context c=v.getContext(); long now=SystemClock.uptimeMillis();
        if(category(c,key)&&audible(c)&&now-lastAudio>=24){
            prepare(c);
            if(pool!=null&&clip>=0&&clip<samples.length&&ready.contains(samples[clip])){
                try{if(stream!=0)pool.stop(stream);float g=volume(c)/100f;
                    stream=pool.play(samples[clip],g,g,1,0,1f);lastAudio=now;
                }catch(RuntimeException ignored){}
            }
        }
        if(prefs(c).getBoolean(HAPTIC,true)&&now-lastHaptic>=35){
            int level=strength(c);
            int effect=level==0?HapticFeedbackConstants.CLOCK_TICK:
                level==1?HapticFeedbackConstants.CONTEXT_CLICK:HapticFeedbackConstants.CONFIRM;
            if(confirm&&level>0)effect=HapticFeedbackConstants.CONFIRM;
            v.performHapticFeedback(effect);lastHaptic=now; // honors system/View settings; no VIBRATE permission
        }
    }
}
