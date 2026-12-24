package app.wensarafet.tracker;
import java.util.Calendar;
/** Calendar month boundaries, using the device's local zone. */
final class CategoryMonthRules {
    private CategoryMonthRules(){}
    static int monthKey(long now){Calendar c=Calendar.getInstance();c.setTimeInMillis(now);return c.get(Calendar.YEAR)*12+c.get(Calendar.MONTH);}
    static long start(int key){Calendar c=Calendar.getInstance();c.clear();c.set(key/12,key%12,1);return c.getTimeInMillis();}
}
