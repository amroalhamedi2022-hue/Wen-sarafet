package app.wensarafet.tracker;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Calendar;

/** The approval changes only the category display window; financial rows are never edited. */
final class CategoryMonthStore {
    private static final String FILE="category_month_approval";
    static int monthKey(long now){return CategoryMonthRules.monthKey(now);}
    static long start(int key){return CategoryMonthRules.start(key);}
    static long realMonthStart(long now){return start(monthKey(now));}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(FILE,Context.MODE_PRIVATE);}
    private static int approved(Context c,long now){
        SharedPreferences p=prefs(c);int current=monthKey(now);
        if(!p.contains("approved"))p.edit().putInt("approved",current).commit();
        return Math.min(current,p.getInt("approved",current));
    }
    static boolean pending(Context c,long now){return approved(c,now)<monthKey(now);}
    static long displayStart(Context c,long now){return start(approved(c,now));}
    private static int day(long now){Calendar c=Calendar.getInstance();c.setTimeInMillis(now);return c.get(Calendar.YEAR)*1000+c.get(Calendar.DAY_OF_YEAR);}
    static boolean shouldPrompt(Context c,long now){return pending(c,now)&&prefs(c).getInt("deferred_day",-1)!=day(now);}
    static void defer(Context c,long now){prefs(c).edit().putInt("deferred_day",day(now)).apply();}
    static boolean approve(Context c,long now){return prefs(c).edit().putInt("approved",monthKey(now)).remove("deferred_day").commit();}
}
