package app.wensarafet.tracker;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.database.Cursor;
import android.provider.ContactsContract;
import android.widget.Button;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.AutoCompleteTextView;
import android.widget.ArrayAdapter;
import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.graphics.Typeface;
import org.json.JSONArray;
import org.json.JSONObject;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public final class QuickActionActivity extends Activity {
    private static final int CONTACT_PICK_REQUEST=421;
    private static final int CONTACT_SUGGEST_PERMISSION=422;
    private final Handler suggestionsHandler=new Handler(Looper.getMainLooper());
    private ExecutorService suggestionsWorker;
    // Worker-thread-only in-memory index (never written to disk).
    private List<WidgetPhoneSuggestions.Choice> numberIndex;
    private int suggestionGeneration;
    private Runnable pendingSuggestion;
    private Button enableSuggestions;
    private PhoneField pendingContactPhone;
    private boolean selectingSuggestion;
    private static final String HISTORY="widget_recipient_history";
    private static LinkedHashMap<String,WidgetPhoneSuggestions.Choice> readHistory(Context c){
        LinkedHashMap<String,WidgetPhoneSuggestions.Choice> map=new LinkedHashMap<>();
        try{
            JSONArray a=new JSONArray(c.getSharedPreferences(HISTORY,MODE_PRIVATE).getString("numbers","[]"));
            for(int i=0;i<Math.min(a.length(),WidgetPhoneSuggestions.MAX_HISTORY);i++){
                JSONObject row=a.optJSONObject(i);if(row==null)continue;
                String n=PalestinianMobileNumber.normalize(row.optString("number"));
                if(n!=null)map.put(n,new WidgetPhoneSuggestions.Choice(n,"",
                        Math.min(1000000,Math.max(1,row.optInt("uses",1))),row.optLong("last")));
            }
        }catch(Exception ignored){}
        return map;
    }
    private static void saveHistory(Context c,LinkedHashMap<String,WidgetPhoneSuggestions.Choice> map){
        JSONArray a=new JSONArray();
        try{
            for(WidgetPhoneSuggestions.Choice row:map.values()){
                JSONObject j=new JSONObject();j.put("number",row.number);j.put("uses",row.uses);j.put("last",row.lastUsed);a.put(j);
            }
            c.getSharedPreferences(HISTORY,MODE_PRIVATE).edit().putString("numbers",a.toString()).apply();
        }catch(Exception ignored){}
    }
    private void rememberRecipient(String number){
        LinkedHashMap<String,WidgetPhoneSuggestions.Choice> map=readHistory(this);
        WidgetPhoneSuggestions.remember(map,number,System.currentTimeMillis());saveHistory(this,map);
    }
    private void removeRecipient(String number){
        LinkedHashMap<String,WidgetPhoneSuggestions.Choice> map=readHistory(this);
        map.remove(number);saveHistory(this,map);
        scheduleSuggestions();
    }
    private final class RecipientAdapter extends ArrayAdapter<WidgetPhoneSuggestions.Choice>{
        private final String query;
        RecipientAdapter(List<WidgetPhoneSuggestions.Choice> rows,String query){
            super(QuickActionActivity.this,android.R.layout.simple_dropdown_item_1line,rows);this.query=query;
        }
        @Override public View getView(int position,View reused,ViewGroup parent){
            WidgetPhoneSuggestions.Choice choice=getItem(position);
            LinearLayout outer=new LinearLayout(QuickActionActivity.this);
            outer.setPadding(Ui.dp(QuickActionActivity.this,5),Ui.dp(QuickActionActivity.this,3),Ui.dp(QuickActionActivity.this,5),Ui.dp(QuickActionActivity.this,3));
            LinearLayout row=Ui.row(QuickActionActivity.this);
            row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(Ui.dp(QuickActionActivity.this,10),Ui.dp(QuickActionActivity.this,7),Ui.dp(QuickActionActivity.this,10),Ui.dp(QuickActionActivity.this,7));
            row.setBackground(Ui.outlined(Ui.SURFACE,Ui.BRAND_SOFT,16,QuickActionActivity.this));
            TextView symbol=Ui.text(QuickActionActivity.this,choice.uses>0?"↗":"•",19,Ui.BRAND,true);
            symbol.setGravity(Gravity.CENTER);
            row.addView(symbol,new LinearLayout.LayoutParams(Ui.dp(QuickActionActivity.this,34),-1));
            LinearLayout body=Ui.column(QuickActionActivity.this);
            TextView name=Ui.text(QuickActionActivity.this,choice.name.isEmpty()?(choice.uses>0?"مستلم سابق":"جهة اتصال"):choice.name,13,Ui.TEXT,true);
            name.setSingleLine(true);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            body.addView(name);
            TextView number=Ui.text(QuickActionActivity.this,choice.number,14,Ui.TEXT,false);
            number.setTextDirection(View.TEXT_DIRECTION_LTR);
            number.setTypeface(Typeface.MONOSPACE);
            SpannableString span=new SpannableString(choice.number);
            int start=WidgetPhoneSuggestions.matchStart(choice,query);
            if(start>=0)span.setSpan(new ForegroundColorSpan(Ui.BRAND),start,start+query.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            number.setText(span);body.addView(number);
            row.addView(body,new LinearLayout.LayoutParams(0,-2,1));
            if(choice.uses>0){
                TextView remove=Ui.text(QuickActionActivity.this,"×",20,Ui.MUTED,true);
                remove.setContentDescription("حذف الرقم من ذاكرة المستلمين");
                remove.setGravity(Gravity.CENTER);
                remove.setOnClickListener(v->removeRecipient(choice.number));
                remove.setFocusable(false);row.addView(remove,new LinearLayout.LayoutParams(Ui.dp(QuickActionActivity.this,42),Ui.dp(QuickActionActivity.this,42)));
            }
            outer.addView(row,new LinearLayout.LayoutParams(-1,-2));return outer;
        }
    }
    private static final class PhoneField extends AutoCompleteTextView {
        PhoneField(android.content.Context context){super(context);}
        @Override protected void performFiltering(CharSequence text,int keyCode) { /* async, bounded local lookup */ }
        @Override protected void replaceText(CharSequence text) { /* only the picked normalized number enters the input */ }
    }
    private TextView selectedContactLabel;
    @Override protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this);
        if (Ui.DARK) setTheme(android.R.style.Theme_Material_NoActionBar);
        super.onCreate(savedInstanceState);
        if (!LicenseManager.isActivated(this)) {
            startActivity(new Intent(this, MainActivity.class)); finish(); return;
        }
        String action = getIntent().getStringExtra("action");
        if ("bop".equals(action)) {
            String pin = SecurePinStore.read(this, "bop_pin");
            if (pin == null) missingPin("بنك فلسطين"); else dial(UssdCodes.bankOfPalestine(pin));
            return;
        }
        boolean jawwal = "jawwal_friend".equals(action) || "jawwal_merchant".equals(action);
        if (jawwal && SecurePinStore.read(this, "jawwal_pin") == null) { missingPin("جوال باي"); return; }
        showForm(action);
    }

    private void showForm(String action) {
        LinearLayout form = Ui.column(this);
        form.setPadding(Ui.dp(this, 22), Ui.dp(this, 8), Ui.dp(this, 22), 0);
        TextView phoneLabel = Ui.text(this, "رقم الجوال — 10 خانات", 13, Ui.TEXT, true); form.addView(phoneLabel);
        LinearLayout phoneRow = new LinearLayout(this); phoneRow.setOrientation(LinearLayout.HORIZONTAL); phoneRow.setGravity(Gravity.CENTER_VERTICAL); phoneRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        TextView prefix = Ui.text(this, "05", 18, Ui.BRAND, true); prefix.setGravity(Gravity.CENTER); prefix.setTextDirection(View.TEXT_DIRECTION_LTR);
        PhoneField phone=new PhoneField(this);
        styleField(phone,"اكتب أي جزء من الرقم",InputType.TYPE_CLASS_PHONE);
        phone.setThreshold(1);
        phone.setDropDownBackgroundDrawable(Ui.outlined(Ui.SURFACE,Ui.BRAND_SOFT,18,this));
        phone.setOnFocusChangeListener((v,focus)->{if(focus)scheduleSuggestions();else ++suggestionGeneration;});
        phone.setDropDownHeight(Ui.dp(this,Math.min(280,66*WidgetPhoneSuggestions.MAX_RESULTS))); phone.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)}); phone.setTextDirection(View.TEXT_DIRECTION_LTR);
        phoneRow.addView(prefix, new LinearLayout.LayoutParams(Ui.dp(this, 58), ViewGroup.LayoutParams.MATCH_PARENT)); phoneRow.addView(phone, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        EditText amount = field("المبلغ", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        LinearLayout contactPickerRow=Ui.row(this);
        Button chooseContact=new Button(this);
        chooseContact.setText("👤 من جهات الاتصال");
        chooseContact.setTextSize(12);
        chooseContact.setAllCaps(false);
        chooseContact.setOnClickListener(v->openContactPicker());
        contactPickerRow.addView(chooseContact,
                new LinearLayout.LayoutParams(0,Ui.dp(this,42),1));
        enableSuggestions=new Button(this);
        enableSuggestions.setText("إضافة الأسماء للاقتراحات");
        enableSuggestions.setTextSize(12); enableSuggestions.setAllCaps(false);
        enableSuggestions.setVisibility(hasContactPermission()?View.GONE:View.VISIBLE);
        enableSuggestions.setOnClickListener(v->requestPermissions(
                new String[]{android.Manifest.permission.READ_CONTACTS},CONTACT_SUGGEST_PERMISSION));
        contactPickerRow.addView(enableSuggestions,new LinearLayout.LayoutParams(0,Ui.dp(this,42),1));
        selectedContactLabel=Ui.text(this,"",12,Ui.MUTED,false);
        selectedContactLabel.setVisibility(View.GONE);
        form.addView(phoneRow,params());
        form.addView(contactPickerRow,params());
        form.addView(selectedContactLabel,params());
        form.addView(amount, params());
        pendingContactPhone=phone;
        phone.post(()->{if(phone.hasFocus())scheduleSuggestions();});
        phone.setOnItemClickListener((parent,view,index,id)->{
            ++suggestionGeneration;
            Object item=parent.getItemAtPosition(index);
            if(item instanceof WidgetPhoneSuggestions.Choice){
                WidgetPhoneSuggestions.Choice choice=(WidgetPhoneSuggestions.Choice)item;
                selectingSuggestion=true;
                phone.setText(choice.number.substring(2),false);
                phone.setSelection(phone.length()); phone.dismissDropDown();
                selectingSuggestion=false;
                selectedContactLabel.setText("✓ "+choice);
                selectedContactLabel.setVisibility(View.VISIBLE);
            }
        });
        phone.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){
                if(!selectingSuggestion){selectedContactLabel.setVisibility(View.GONE);scheduleSuggestions();}
            }
            @Override public void afterTextChanged(Editable s){}
        });
        String title = "jawwal_friend".equals(action) ? "دفع لصديق" : "jawwal_merchant".equals(action) ? "دفع لتاجر" : "تحويل PalPay";
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(form)
                .setNegativeButton("إلغاء", (d, w) -> finish()).setPositiveButton("فتح الهاتف", null).create();
        dialog.setOnCancelListener(d -> finish());
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String tail=phone.getText().toString().trim();
            String mobile=PalestinianMobileNumber.normalize("05"+tail);
            String money = amount.getText().toString().trim().replace(',', '.');
            if (mobile==null) { phone.setError("اختر رقم جوال فلسطيني صالح (059 أو 056)"); return; }
            Long minor = Money.parseMinor(money);
            if (minor == null || minor <= 0) { amount.setError("اكتب مبلغًا صحيحًا"); return; }
            String code;
            if ("jawwal_friend".equals(action)) code = UssdCodes.jawwalFriend(SecurePinStore.read(this, "jawwal_pin"), mobile, money);
            else if ("jawwal_merchant".equals(action)) code = UssdCodes.jawwalMerchant(SecurePinStore.read(this, "jawwal_pin"), mobile, money);
            else code = UssdCodes.palPay(mobile, money);
            dialog.dismiss(); dial(code,mobile);
        }));
        dialog.show();
        if(dialog.getWindow()!=null)WenTouchRipple.bindWindow(dialog.getWindow().getDecorView());
        if(getIntent().getBooleanExtra("pick_contact",false))
            phone.post(this::openContactPicker);
    }

    private void openContactPicker() {
        if(pendingContactPhone==null || isFinishing() || isDestroyed())return;
        Intent[] choices=new Intent[] {
                new Intent(Intent.ACTION_PICK)
                        .setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE),
                new Intent(Intent.ACTION_GET_CONTENT)
                        .setType(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE),
                new Intent(Intent.ACTION_PICK,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI),
                new Intent(Intent.ACTION_GET_CONTENT)
                        .setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)
        };
        for(int i=0;i<choices.length;i++) {
            Intent choice=choices[i];
            choice.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivityForResult(choice,CONTACT_PICK_REQUEST);
                return;
            } catch(RuntimeException error) {
                // Another OEM system picker may support the next method.
                android.util.Log.w("WenContactPicker",
                        "Phone picker option "+i+" unavailable: "+error.getClass().getSimpleName());
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("تعذّر فتح جهات الاتصال")
                .setMessage("هذا الجهاز لا يوفّر حاليًا نافذة متوافقة لاختيار رقم من جهات الاتصال. افتح تطبيق جهات الاتصال أو فعّله ثم جرّب مرة ثانية، أو أدخل الرقم يدويًا. لا يحتاج وين صرفت إلى إذن قراءة كل الأسماء.")
                .setPositiveButton("حسنًا",null)
                .show();
    }

    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=CONTACT_PICK_REQUEST || resultCode!=RESULT_OK ||
                data==null || data.getData()==null || pendingContactPhone==null)return;
        try(Cursor c=getContentResolver().query(data.getData(),null,null,null,null)) {
            if(c==null || !c.moveToFirst())
                throw new IllegalArgumentException("الجهة المختارة لا تحتوي رقم هاتف");
            // OEM pickers may omit DISPLAY_NAME or return a different projection.
            // Query only the ONE URI selected by the user, not their address book.
            int numberIndex=c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
            if(numberIndex<0)
                throw new IllegalArgumentException("لم يرجع تطبيق جهات الاتصال رقمًا");
            String mobile=PalestinianMobileNumber.normalize(c.getString(numberIndex));
            if(mobile==null)throw new IllegalArgumentException(
                    "الرقم المختار ليس جوالًا فلسطينيًا صالحًا (059 أو 056)");
            selectingSuggestion=true;
            pendingContactPhone.setText(mobile.substring(2),false);
            pendingContactPhone.setSelection(pendingContactPhone.length());
            pendingContactPhone.dismissDropDown();
            selectingSuggestion=false;
            if(selectedContactLabel!=null) {
                int nameIndex=c.getColumnIndex(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
                String displayName=nameIndex>=0?c.getString(nameIndex):null;
                selectedContactLabel.setText("✓ "+
                        (displayName==null || displayName.trim().isEmpty()?
                                "الجهة المختارة":displayName)+"  •  "+mobile);
                selectedContactLabel.setVisibility(View.VISIBLE);
            }
        } catch(Exception error) {
            android.util.Log.w("WenContactPicker",
                    "Selected phone could not be read: "+error.getClass().getSimpleName());
            Toast.makeText(this,error instanceof IllegalArgumentException?
                            error.getMessage():"تعذّر قراءة الرقم المختار. جرّب جهة اتصال أخرى.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private boolean hasContactPermission(){
        return checkSelfPermission(android.Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED;
    }

    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grantResults){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults);
        if(requestCode!=CONTACT_SUGGEST_PERMISSION)return;
        if(hasContactPermission()){
            if(enableSuggestions!=null)enableSuggestions.setVisibility(View.GONE);
            scheduleSuggestions();
        }else Toast.makeText(this,"يمكنك كتابة الرقم أو اختياره يدويًا",Toast.LENGTH_SHORT).show();
    }

    private void scheduleSuggestions(){
        final PhoneField phone=pendingContactPhone;
        final int token=++suggestionGeneration;
        if(pendingSuggestion!=null)suggestionsHandler.removeCallbacks(pendingSuggestion);
        if(phone==null)return;
        phone.dismissDropDown();
        final String text=WidgetPhoneSuggestions.digits(phone.getText().toString());
        if(text.length()>=8)return;
        pendingSuggestion=()->{
            if(token!=suggestionGeneration||isFinishing()||isDestroyed())return;
            if(suggestionsWorker==null)suggestionsWorker=Executors.newSingleThreadExecutor();
            suggestionsWorker.execute(()->{
                List<WidgetPhoneSuggestions.Choice> found;
                try{
                    LinkedHashMap<String,WidgetPhoneSuggestions.Choice> merged=readHistory(this);
                    if(hasContactPermission()&&numberIndex==null){
                        LinkedHashMap<String,WidgetPhoneSuggestions.Choice> unique=new LinkedHashMap<>();
                        String[] projection={ContactsContract.CommonDataKinds.Phone.NUMBER,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME};
                        try(Cursor c=getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                                projection,null,null,null)){
                            if(c!=null)while(c.moveToNext()){
                                if(Thread.currentThread().isInterrupted())return;
                                WidgetPhoneSuggestions.add(unique,c.getString(0),c.getString(1));
                            }
                        }
                        numberIndex=new ArrayList<>(unique.values());
                    }
                    if(hasContactPermission()&&numberIndex!=null)
                        for(WidgetPhoneSuggestions.Choice c:numberIndex)WidgetPhoneSuggestions.add(merged,c.number,c.name);
                    found=WidgetPhoneSuggestions.match(merged.values(),text);
                }catch(RuntimeException deniedOrUnavailable){
                    found=WidgetPhoneSuggestions.match(readHistory(this).values(),text);
                }
                final List<WidgetPhoneSuggestions.Choice> results=found;
                suggestionsHandler.post(()->{
                    if(token!=suggestionGeneration||isFinishing()||isDestroyed()
                            ||!phone.hasFocus()||phone.getWindowToken()==null
                            ||!text.equals(WidgetPhoneSuggestions.digits(phone.getText().toString())))return;
                    if(results.isEmpty()){phone.dismissDropDown();return;}
                    phone.setAdapter(new RecipientAdapter(results,text));
                    phone.showDropDown();
                });
            });
        };
        suggestionsHandler.postDelayed(pendingSuggestion,90L);
    }

    @Override protected void onStop(){
        WenLiquidFeedback.release();
        super.onStop();
    }

    @Override protected void onDestroy(){
        ++suggestionGeneration;
        suggestionsHandler.removeCallbacksAndMessages(null);
        if(suggestionsWorker!=null)suggestionsWorker.shutdownNow();
        super.onDestroy();
    }

    private EditText field(String hint, int type) {
        EditText field = new EditText(this);
        styleField(field,hint,type);
        return field;
    }

    private void styleField(EditText field,String hint,int type) {
        field.setHint(hint); field.setInputType(type); field.setTextColor(Ui.TEXT); field.setHintTextColor(Ui.MUTED);
        field.setBackground(Ui.outlined(Ui.SURFACE, Ui.BRAND_SOFT, 14, this)); field.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
    }

    private LinearLayout.LayoutParams params() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56));
        p.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 6)); return p;
    }

    private void missingPin(String service) {
        new AlertDialog.Builder(this).setTitle("PIN غير محفوظ")
                .setMessage("افتح إعدادات وين صرفت؟ واحفظ رمز " + service + " المكوّن من 4 أرقام أولًا.")
                .setPositiveButton("فتح التطبيق", (d, w) -> { startActivity(new Intent(this, MainActivity.class)); finish(); })
                .setNegativeButton("إلغاء", (d, w) -> finish()).setOnCancelListener(d -> finish()).show();
    }

    private void dial(String code){dial(code,null);}
    private void dial(String code,String recipient) {
        try {
            Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(code)));
            startActivity(intent);
            if(recipient!=null)rememberRecipient(recipient);
        } catch (Exception error) {
            Toast.makeText(this, "تعذر فتح تطبيق الهاتف", Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
