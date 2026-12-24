package app.wensarafet.tracker;
import java.util.LinkedHashMap;
import java.util.List;
public final class WidgetPhoneSuggestionsTest {
    static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args){
        LinkedHashMap<String,WidgetPhoneSuggestions.Choice> choices=new LinkedHashMap<>();
        WidgetPhoneSuggestions.add(choices,"+970 59 123 4567","A");
        WidgetPhoneSuggestions.add(choices,"0591234567","duplicate");
        WidgetPhoneSuggestions.add(choices,"0561234567","B");
        WidgetPhoneSuggestions.add(choices,"123#","invalid");
        check(choices.size()==2);
        List<WidgetPhoneSuggestions.Choice> result=WidgetPhoneSuggestions.match(choices.values(),"٩١٢");
        check(result.size()==1&&result.get(0).number.equals("0591234567"));
        check(WidgetPhoneSuggestions.match(choices.values(),"").isEmpty());
        for(int i=0;i<20;i++)WidgetPhoneSuggestions.add(choices,String.format(java.util.Locale.ROOT,"059000%04d",i),"C");
        check(WidgetPhoneSuggestions.match(choices.values(),"9").size()==6);
        System.out.println("WidgetPhoneSuggestionsTest passed");
    }
}
