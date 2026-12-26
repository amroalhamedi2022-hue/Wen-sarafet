package app.wensarafet.tracker;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Local, bounded matching. History stores numbers only, never PINs or amounts. */
final class WidgetPhoneSuggestions {
    static final int MAX_RESULTS=6, MAX_HISTORY=100;
    static final class Choice {
        final String number,name;
        final int uses;
        final long lastUsed;
        Choice(String number,String name,int uses,long lastUsed){
            this.number=number;this.name=name==null?"":name.trim();
            this.uses=Math.max(0,uses);this.lastUsed=lastUsed;
        }
        @Override public String toString(){return name.isEmpty()?number:name+"   •   "+number;}
    }
    private WidgetPhoneSuggestions(){}
    static void add(Map<String,Choice> choices,String raw,String name){
        String number=PalestinianMobileNumber.normalize(raw);
        if(number==null)return;
        Choice old=choices.get(number);
        if(old==null||old.name.isEmpty())
            choices.put(number,new Choice(number,name,old==null?0:old.uses,old==null?0:old.lastUsed));
    }
    static void remember(Map<String,Choice> choices,String raw,long now){
        String number=PalestinianMobileNumber.normalize(raw);
        if(number==null)return;
        Choice old=choices.get(number);
        choices.put(number,new Choice(number,"",old==null?1:Math.min(1000000,old.uses+1),now));
        if(choices.size()>MAX_HISTORY){
            Choice oldest=null;
            for(Choice c:choices.values())if(oldest==null||c.lastUsed<oldest.lastUsed)oldest=c;
            if(oldest!=null)choices.remove(oldest.number);
        }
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
    static int matchStart(Choice c,String typed){
        String q=digits(typed);
        if(q.isEmpty())return -1;
        int tail=c.number.substring(2).indexOf(q);
        return tail>=0?tail+2:c.number.indexOf(q);
    }
    static List<Choice> match(Iterable<Choice> choices,String typedTail){
        String q=digits(typedTail);
        List<Choice> result=new ArrayList<>();
        // Empty input offers recent recipients only.
        if(q.length()>=8)return result;
        Comparator<Choice> order=Comparator.<Choice>comparingInt(c->c.uses>0?0:1)
                .thenComparing(Comparator.comparingInt((Choice c)->c.uses).reversed())
                .thenComparing(Comparator.comparingLong((Choice c)->c.lastUsed).reversed())
                .thenComparingInt(c->matchStart(c,q)==2?0:1).thenComparing(c->c.number);
        for(Choice c:choices){
            if(q.isEmpty()?c.uses==0:matchStart(c,q)<0)continue;
            int i=0;while(i<result.size()&&order.compare(result.get(i),c)<=0)i++;
            if(i<MAX_RESULTS){result.add(i,c);if(result.size()>MAX_RESULTS)result.remove(MAX_RESULTS);}
        }
        return result;
    }
}
