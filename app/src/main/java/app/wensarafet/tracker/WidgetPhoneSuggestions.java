package app.wensarafet.tracker;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pure local matching. Keep only normalized payable numbers; no address book storage. */
final class WidgetPhoneSuggestions {
    static final int MAX_RESULTS=6;
    static final class Choice {
        final String number,name;
        Choice(String number,String name){this.number=number;this.name=name==null?"":name.trim();}
        @Override public String toString(){return name.isEmpty()?number:name+"   •   "+number;}
    }
    private WidgetPhoneSuggestions(){}
    static void add(Map<String,Choice> choices,String raw,String name){
        String number=PalestinianMobileNumber.normalize(raw);
        if(number!=null && (!choices.containsKey(number)||choices.get(number).name.isEmpty()))
            choices.put(number,new Choice(number,name));
    }
    static String digits(String text){
        StringBuilder out=new StringBuilder();
        if(text!=null)for(int i=0;i<text.length();i++){
            int d=Character.digit(text.charAt(i),10);
            if(d<0)return "";
            out.append((char)('0'+d));
        }
        return out.toString();
    }
    static List<Choice> match(Iterable<Choice> choices,String typedTail){
        String tail=digits(typedTail);
        List<Choice> result=new ArrayList<>();
        if(tail.isEmpty()||tail.length()>=8)return result;
        String prefix="05"+tail;
        for(Choice choice:choices){
            if(choice.number.startsWith(prefix)){
                result.add(choice);
                if(result.size()>=MAX_RESULTS)break;
            }
        }
        return result;
    }
}
