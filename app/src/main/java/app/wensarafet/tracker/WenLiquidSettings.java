package app.wensarafet.tracker;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

/** New settings are isolated from existing notification channels, financial and backup preferences. */
final class WenLiquidSettings {
    private WenLiquidSettings(){}
    static View build(Context c){
        SharedPreferences prefs=WenLiquidFeedback.prefs(c);
        LinearLayout card=Ui.column(c);
        card.setPadding(Ui.dp(c,14),Ui.dp(c,12),Ui.dp(c,14),Ui.dp(c,12));
        card.setBackground(Ui.glassListBackground(c,20));
        toggle(card,"الأصوات الزجاجية",WenLiquidFeedback.SOUND);
        TextView volume=Ui.text(c,"مستوى الصوت: "+WenLiquidFeedback.volume(c)+"%",14,Ui.TEXT,true);
        card.addView(volume);
        SeekBar slider=new SeekBar(c);slider.setMax(100);slider.setProgress(WenLiquidFeedback.volume(c));
        slider.setProgressTintList(ColorStateList.valueOf(Ui.BRAND));
        slider.setContentDescription("مستوى أصوات اللمس");
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int value,boolean fromUser){
                volume.setText("مستوى الصوت: "+value+"%");
                if(fromUser){prefs.edit().putInt(WenLiquidFeedback.VOLUME,value).apply();WenLiquidFeedback.settingsChanged(c);}
            }
            @Override public void onStartTrackingTouch(SeekBar bar){}
            @Override public void onStopTrackingTouch(SeekBar bar){}
        });
        card.addView(slider,new LinearLayout.LayoutParams(-1,Ui.dp(c,48)));
        toggle(card,"صوت الضغط",WenLiquidFeedback.TAP);
        toggle(card,"صوت العدسة والتنقل",WenLiquidFeedback.NAV);
        toggle(card,"صوت الضغط المطوّل",WenLiquidFeedback.HOLD);
        toggle(card,"صوت زر الإضافة",WenLiquidFeedback.FAB);
        toggle(card,"صوت مفاتيح التبديل",WenLiquidFeedback.SWITCH);
        toggle(card,"الاهتزاز اللمسي",WenLiquidFeedback.HAPTIC);
        RadioGroup group=new RadioGroup(c);group.setOrientation(RadioGroup.HORIZONTAL);
        String[] levels={"خفيف","متوسط","قوي"};
        for(int i=0;i<levels.length;i++){
            RadioButton radio=new RadioButton(c);radio.setId(View.generateViewId());radio.setText(levels[i]);radio.setTextColor(Ui.TEXT);
            group.addView(radio,new RadioGroup.LayoutParams(0,Ui.dp(c,48),1));
            if(i==WenLiquidFeedback.strength(c))radio.setChecked(true);
        }
        group.setOnCheckedChangeListener((g,id)->{
            for(int i=0;i<g.getChildCount();i++)if(g.getChildAt(i).getId()==id)prefs.edit().putInt(WenLiquidFeedback.STRENGTH,i).apply();
        });
        card.addView(group);
        Spinner picker=new Spinner(c);String[] sounds={"ضغط","انتقال العدسة","اكتمال الهولد","مفتاح تشغيل","مفتاح إيقاف","فتح الإضافة","إغلاق الإضافة","نبضة هولد 1","نبضة هولد 2","نبضة هولد 3","نبضة هولد 4","نبضة هولد 5"};
        ArrayAdapter<String> adapter=new ArrayAdapter<>(c,android.R.layout.simple_spinner_dropdown_item,sounds);picker.setAdapter(adapter);
        picker.setContentDescription("اختيار صوت للتجربة");
        LinearLayout row=Ui.row(c);row.addView(picker,new LinearLayout.LayoutParams(0,Ui.dp(c,48),1));
        Button test=new Button(c);test.setText("استماع");test.setAllCaps(false);
        test.setOnClickListener(v->WenLiquidFeedback.preview(v,picker.getSelectedItemPosition()));
        row.addView(test,new LinearLayout.LayoutParams(Ui.dp(c,100),Ui.dp(c,48)));
        card.addView(row);
        card.addView(Ui.text(c,"أصوات اللمس مستقلة عن الإشعارات وتحترم الوضع الصامت.",12,Ui.MUTED,false));
        return card;
    }
    private static void toggle(LinearLayout parent,String title,String key){
        Context c=parent.getContext();LinearLayout row=Ui.row(c);row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label=Ui.text(c,title,14,Ui.TEXT,false);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        // Native Switch = original accessibility and cancellation semantics. A rounded glass track/thumb replaces only its skin.
        Switch sw=new Switch(c);sw.setShowText(false);sw.setContentDescription(title);sw.setSwitchMinWidth(Ui.dp(c,54));
        sw.setTrackDrawable(track(c));sw.setThumbDrawable(thumb(c));
        sw.setChecked(WenLiquidFeedback.prefs(c).getBoolean(key,true));
        sw.setOnCheckedChangeListener((button,checked)->{
            WenLiquidFeedback.prefs(c).edit().putBoolean(key,checked).apply();
            if(WenLiquidFeedback.SOUND.equals(key))WenLiquidFeedback.settingsChanged(c);
        });
        row.addView(sw,new LinearLayout.LayoutParams(Ui.dp(c,64),Ui.dp(c,48)));
        parent.addView(row,new LinearLayout.LayoutParams(-1,Ui.dp(c,48)));
    }
    private static GradientDrawable capsule(Context c,int color,int w,int h,int stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(Ui.dp(c,h)/2f);
        d.setSize(Ui.dp(c,w),Ui.dp(c,h));d.setStroke(Ui.dp(c,1),stroke);return d;
    }
    private static StateListDrawable track(Context c){
        StateListDrawable d=new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_checked},capsule(c,Ui.BRAND,54,34,Ui.BRAND_DARK));
        d.addState(new int[]{},capsule(c,Ui.DARK?0x885D6470:0x887C8796,54,34,0x44FFFFFF));return d;
    }
    private static StateListDrawable thumb(Context c){
        StateListDrawable d=new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed},capsule(c,0xC8FFFFFF,29,29,0xF0FFFFFF));
        d.addState(new int[]{},capsule(c,Color.WHITE,27,27,0x66FFFFFF));return d;
    }
}
