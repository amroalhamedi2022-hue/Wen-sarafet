package app.wensarafet.tracker;
import java.util.Calendar;
import java.util.TimeZone;
public final class CategoryMonthRulesTest {
    static long date(int year,int month,int day){Calendar c=Calendar.getInstance();c.clear();c.set(year,month-1,day);return c.getTimeInMillis();}
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jerusalem"));
        long dec=date(2026,12,31),jan=date(2027,1,15);
        int approved=CategoryMonthRules.monthKey(dec),current=CategoryMonthRules.monthKey(jan);
        check(current==approved+1);
        check(CategoryMonthRules.start(approved)==date(2026,12,1));
        check(CategoryMonthRules.start(current)==date(2027,1,1));
        check(date(2027,1,3)>=CategoryMonthRules.start(current));
        check(dec<CategoryMonthRules.start(current));
        System.out.println("CategoryMonthRulesTest passed");
    }
}
