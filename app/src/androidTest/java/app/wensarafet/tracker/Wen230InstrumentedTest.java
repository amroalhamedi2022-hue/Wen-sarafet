package app.wensarafet.tracker;

import android.content.Context;
import android.content.ContextWrapper;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

/** Exercises real Android SQLite and bounded drawable rendering on synthetic data only. */
@RunWith(AndroidJUnit4.class)
public final class Wen230InstrumentedTest {
    private Context target, isolated;
    private String name;
    private FinanceDbHelper db;
    private long account, earned, received, expense;
    @Before public void setup(){
        target=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("app.wensarafet.tracker.recovered.debug",target.getPackageName());
        name="wen230-"+UUID.randomUUID()+".db";
        isolated=new ContextWrapper(target){
            @Override public File getDatabasePath(String ignored){return target.getDatabasePath(name);}
            @Override public SQLiteDatabase openOrCreateDatabase(String ignored,int mode,SQLiteDatabase.CursorFactory factory){return target.openOrCreateDatabase(name,mode,factory);}
            @Override public SQLiteDatabase openOrCreateDatabase(String ignored,int mode,SQLiteDatabase.CursorFactory factory,DatabaseErrorHandler handler){return target.openOrCreateDatabase(name,mode,factory,handler);}
        };
        db=new FinanceDbHelper(isolated);
        for(Models.Account a:db.getAccounts())if("ILS".equals(a.currency)){account=a.id;break;}
        assertTrue(account>0);db.setAccountBalance(account,100000);
        earned=db.addCustomCategory("Synthetic earned income",FinanceRules.INCOME,"T");
        for(Models.Category c:db.getCategories(FinanceRules.INCOME))if("حوالة مستلمة".equals(c.name))received=c.id;
        for(Models.Category c:db.getCategories(FinanceRules.EXPENSE))if(!c.excludeFromExpense){expense=c.id;break;}
        assertTrue(earned>0&&received>0&&expense>0);
    }
    @After public void cleanup(){if(db!=null)db.close();if(target!=null&&name!=null)target.deleteDatabase(name);}
    private long scalar(String sql){try(Cursor c=db.getReadableDatabase().rawQuery(sql,null)){assertTrue(c.moveToFirst());return c.getLong(0);}}
    private long addExpense(long amount){return db.addTransaction(FinanceRules.EXPENSE,amount,"ILS",account,null,expense,"synthetic expense",Collections.emptyList(),true);}
    private List<Models.SplitInput> split(long first,long second){return Arrays.asList(new Models.SplitInput(earned,first),new Models.SplitInput(received,second));}
    @Test public void incomeSplitPostsOnlyOnceAndReportsExactly(){
        long id=db.addTransaction(FinanceRules.INCOME,10000,"ILS",account,null,null,"synthetic split",split(3500,6500),true);
        assertEquals(110000,db.getAccount(account).balanceMinor);
        assertEquals(3500,db.getIncomeTotal("ILS",0,Long.MAX_VALUE,false));
        assertEquals(6500,db.getIncomeTotal("ILS",0,Long.MAX_VALUE,true));
        assertEquals(1,db.getIncomeTransactions("ILS",0,Long.MAX_VALUE,false).size());
        assertEquals(id,db.getIncomeTransactions("ILS",0,Long.MAX_VALUE,false).get(0).id);
        assertEquals(Long.valueOf(3500),db.getIncomeTransactions("ILS",0,Long.MAX_VALUE,false).get(0).reportAmountMinor);
        db.reclassifyTransaction(id,FinanceRules.INCOME,account,null,null,split(2000,8000));
        assertEquals(110000,db.getAccount(account).balanceMinor);
        assertEquals(2000,db.getIncomeTotal("ILS",0,Long.MAX_VALUE,false));
        assertEquals(8000,db.getIncomeTotal("ILS",0,Long.MAX_VALUE,true));
        try{db.reclassifyTransaction(id,FinanceRules.INCOME,account,null,null,split(2000,7000));fail("Invalid split committed");}catch(IllegalArgumentException expected){}
        assertEquals(110000,db.getAccount(account).balanceMinor);
        assertEquals(10000,scalar("SELECT SUM(amount_minor) FROM transaction_splits WHERE transaction_id="+id));
    }
    @Test public void hideRestoreUndoAndRedoNeverChangeRealLedger(){
        long id=addExpense(1500);long balance=db.getAccount(account).balanceMinor;
        db.setTransactionRetained(id,true);
        assertTrue(db.isTransactionRetained(id));assertEquals(balance,db.getAccount(account).balanceMinor);
        assertEquals(1500,db.getExpenseTotal("ILS",0,Long.MAX_VALUE));
        assertEquals(0,db.getTransactions(10).size());
        assertEquals(id,db.getRetainedTransactions(10,0).get(0).id);
        assertEquals(1,scalar("SELECT COUNT(*) FROM transactions WHERE id="+id));
        long audit=scalar("SELECT MAX(audit_id) FROM undo_groups");
        db.replayAuditGroup(audit,false);
        assertFalse(db.isTransactionRetained(id));assertEquals(id,db.getTransactions(10).get(0).id);
        db.replayAuditGroup(audit,true);
        assertTrue(db.isTransactionRetained(id));assertEquals(balance,db.getAccount(account).balanceMinor);
        db.setTransactionRetained(id,false);
        assertFalse(db.isTransactionRetained(id));assertEquals(1500,db.getExpenseTotal("ILS",0,Long.MAX_VALUE));
        assertEquals(balance,db.getAccount(account).balanceMinor);
    }
    @Test public void additiveV16To17UpgradePreservesExistingAmountsAndAudit(){
        long id=addExpense(1234);long balance=db.getAccount(account).balanceMinor;
        long audits=scalar("SELECT COUNT(*) FROM undo_groups");
        SQLiteDatabase sql=db.getWritableDatabase();
        sql.execSQL("DROP TABLE retained_transactions");sql.setVersion(16);db.close();
        db=new FinanceDbHelper(isolated);
        assertEquals(17,db.getWritableDatabase().getVersion());
        assertEquals(balance,db.getAccount(account).balanceMinor);
        assertEquals(1234,db.getTransactionById(id).amountMinor);
        assertEquals(audits,scalar("SELECT COUNT(*) FROM undo_groups"));
        try(Cursor c=db.getReadableDatabase().rawQuery("PRAGMA foreign_key_check",null)){assertFalse(c.moveToFirst());}
        db.setTransactionRetained(id,true);
        assertEquals(balance,db.getAccount(account).balanceMinor);
        assertTrue(db.isTransactionRetained(id));
    }
    private static long date(int year,int month,int day){Calendar c=Calendar.getInstance();c.clear();c.set(year,month,day,12,0,0);return c.getTimeInMillis();}
    @Test public void monthApprovalDefersAndKeepsNewMonthAlreadyPosted(){
        target.getSharedPreferences("category_month_approval",Context.MODE_PRIVATE).edit().clear().commit();
        long dec=date(2026,Calendar.DECEMBER,25), jan=date(2027,Calendar.JANUARY,1), later=date(2027,Calendar.JANUARY,15);
        try{
            long one=addExpense(2000),two=addExpense(3000);
            db.getWritableDatabase().execSQL("UPDATE transactions SET created_at=? WHERE id=?",new Object[]{dec,one});
            db.getWritableDatabase().execSQL("UPDATE transactions SET created_at=? WHERE id=?",new Object[]{jan,two});
            assertFalse(CategoryMonthStore.pending(target,dec));
            assertTrue(CategoryMonthStore.shouldPrompt(target,jan));CategoryMonthStore.defer(target,jan);
            assertFalse(CategoryMonthStore.shouldPrompt(target,jan));assertTrue(CategoryMonthStore.pending(target,later));
            assertEquals(5000,db.getExpenseTotal("ILS",CategoryMonthStore.displayStart(target,later),Long.MAX_VALUE));
            assertEquals(3000,db.getExpenseTotal("ILS",CategoryMonthStore.realMonthStart(later),Long.MAX_VALUE));
            assertTrue(CategoryMonthStore.approve(target,later));
            assertEquals(3000,db.getExpenseTotal("ILS",CategoryMonthStore.displayStart(target,later),Long.MAX_VALUE));
            assertEquals(5000,db.getExpenseTotal("ILS",0,Long.MAX_VALUE));
            assertEquals(95000,db.getAccount(account).balanceMinor);
        } finally {target.getSharedPreferences("category_month_approval",Context.MODE_PRIVATE).edit().clear().commit();}
    }
    @Test public void fluidPressNeverPaintsOutsideBoundsAndKeepsClick(){
        AtomicReference<Throwable> failure=new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            try{
                TextView v=new TextView(target); ColorDrawable original=new ColorDrawable(Color.GRAY);
                v.setBackground(original);v.layout(0,0,120,60);AtomicInteger clicks=new AtomicInteger();
                v.setOnClickListener(w->clicks.incrementAndGet());v.setOnLongClickListener(w->true);
                WenTouchRipple.bind(v);Drawable d=v.getForeground();assertNotNull(d);assertSame(original,v.getBackground());
                d.setBounds(0,0,120,60);d.setState(new int[]{android.R.attr.state_enabled,android.R.attr.state_pressed});d.jumpToCurrentState();
                Bitmap b=Bitmap.createBitmap(160,100,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.translate(20,20);d.draw(c);
                assertEquals(0,Color.alpha(b.getPixel(5,5)));assertEquals(0,Color.alpha(b.getPixel(145,90)));
                // Even the center and rounded corners of the foreground must remain empty.
                int[] pixels=new int[160*100];b.getPixels(pixels,0,160,0,0,160,100);
                for(int pixel:pixels)assertEquals(0,Color.alpha(pixel));
                b.recycle();
                assertTrue(v.getScaleX()<=1f&&v.getScaleY()<=1f);
                assertTrue(v.performLongClick());
                d.setState(new int[]{android.R.attr.state_enabled});d.jumpToCurrentState();
                assertEquals(1f,v.getScaleX(),.001f);assertEquals(1f,v.getScaleY(),.001f);
                assertEquals(0f,v.getTranslationX(),.001f);assertEquals(0f,v.getTranslationY(),.001f);
                assertTrue(v.performClick());assertEquals(1,clicks.get());
            }catch(Throwable t){failure.set(t);}
        });
        if(failure.get()!=null)throw new AssertionError(failure.get());
    }

    @Test public void opticalShadersCompileOnAndroid() throws Exception {
        for (String[] spec : new String[][]{
            {"app.wensarafet.tracker.WenTouchRipple$FluidPress","WATER"},
            {"app.wensarafet.tracker.NavigationLiquidMaterial","TAB_LENS_AGSL"}}) {
            java.lang.reflect.Field field=Class.forName(spec[0]).getDeclaredField(spec[1]);
            field.setAccessible(true);
            android.graphics.RuntimeShader shader=new android.graphics.RuntimeShader((String)field.get(null));
            if(spec[1].equals("TAB_LENS_AGSL")){
                shader.setFloatUniform("uResolution",320f,64f);
                shader.setFloatUniform("uLensRect",160f,32f,40f,28f);
                shader.setFloatUniform("uActive",1f);shader.setFloatUniform("uIsDark",1f);
                shader.setFloatUniform("uMag",1.15f);shader.setFloatUniform("uDensity",2.625f);
            }else{
                shader.setFloatUniform("size",320f,64f);shader.setFloatUniform("center",.5f,.5f);
                shader.setFloatUniform("amount",1f);shader.setFloatUniform("shock",.5f);
                shader.setFloatUniform("fab",1f);shader.setFloatUniform("dark",1f);
            }
            assertNotNull(android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"src"));
        }
    }
    @Test public void contextualGlassSdfCompilesOnAndroid() {
        android.graphics.RuntimeShader shader = new android.graphics.RuntimeShader(WenContextualDialog.POPUP_SDF);
        shader.setFloatUniform("panel", 100f, 100f, 80f, 60f);
        shader.setFloatUniform("source", 100f, 28f);
        shader.setFloatUniform("radius", 18f);
        shader.setFloatUniform("bridge", .55f);
        shader.setFloatUniform("density", 1f);
        shader.setFloatUniform("opacity", .97f);
        shader.setColorUniform("tone", android.graphics.Color.DKGRAY);
        android.graphics.Paint paint = new android.graphics.Paint();
        paint.setShader(shader);
        assertSame(shader, paint.getShader());
    }

    @Test public void nativeClickAndHapticSettings(){
        final String file="liquid-test-"+UUID.randomUUID();
        Context context=new ContextWrapper(target){
            @Override public android.content.SharedPreferences getSharedPreferences(String ignored,int mode){
                return target.getSharedPreferences(file,mode);
            }
        };
        try {
            assertEquals(0,WenLiquidFeedback.strength(context));
            WenLiquidFeedback.prefs(context).edit().putInt(WenLiquidFeedback.STRENGTH,99).commit();
            assertEquals(2,WenLiquidFeedback.strength(context));
            assertEquals(0f,WenLiquidPhysics.spring(0,420,.56f,.39f),.001f);
            assertEquals(1f,WenLiquidPhysics.spring(1,420,.56f,.39f),.001f);
            for(int i=0;i<=100;i++){
                float v=WenLiquidPhysics.spring(i/100f,420,.56f,.39f);
                assertTrue(v>=0&&v<=1.12f);
            }
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
                TextView v=new TextView(target);v.setClickable(true);v.setSoundEffectsEnabled(true);
                WenTouchRipple.bind(v);v.setPressed(true);assertTrue(v.isSoundEffectsEnabled());
                v.setPressed(false);assertTrue(v.isSoundEffectsEnabled());
            });
        }finally{target.deleteSharedPreferences(file);}
    }

    @Test public void widgetRecipientHistoryPersistsAndSupportsSuffix() throws Exception {
        final String prefs="widget-test-"+UUID.randomUUID();
        Context context=new ContextWrapper(target){
            @Override public android.content.SharedPreferences getSharedPreferences(String ignored,int mode){
                return target.getSharedPreferences(prefs,mode);
            }
        };
        try {
            java.lang.reflect.Method read=QuickActionActivity.class.getDeclaredMethod("readHistory",Context.class);
            java.lang.reflect.Method save=QuickActionActivity.class.getDeclaredMethod("saveHistory",Context.class,java.util.LinkedHashMap.class);
            read.setAccessible(true);save.setAccessible(true);
            java.util.LinkedHashMap<String,WidgetPhoneSuggestions.Choice> history=new java.util.LinkedHashMap<>();
            WidgetPhoneSuggestions.remember(history,"0591234567",1);
            WidgetPhoneSuggestions.remember(history,"+970591234567",2);
            save.invoke(null,context,history);
            @SuppressWarnings("unchecked") java.util.LinkedHashMap<String,WidgetPhoneSuggestions.Choice> restored=
                (java.util.LinkedHashMap<String,WidgetPhoneSuggestions.Choice>)read.invoke(null,context);
            assertEquals(1,restored.size());
            assertEquals(2,restored.get("0591234567").uses);
            assertEquals("0591234567",WidgetPhoneSuggestions.match(restored.values(),"567").get(0).number);
            assertEquals("0591234567",WidgetPhoneSuggestions.match(restored.values(),"").get(0).number);
            restored.clear();save.invoke(null,context,restored);
            assertTrue(((java.util.Map<?,?>)read.invoke(null,context)).isEmpty());
        } finally {target.deleteSharedPreferences(prefs);}
    }

    // Dedicated debug-only UI host avoids production activation, notifications and
    // any startup worker competing with the synthetic window. The original app
    // activation flow is unchanged, and the host is absent from the release APK.
    private static TextView anchor(WenMotionTestHostActivity activity){
        TextView source=new TextView(activity);source.setText("Synthetic anchor");
        activity.addContentView(source,new android.widget.FrameLayout.LayoutParams(180,80));
        return source;
    }
    private static WenContextualDialog open(WenMotionTestHostActivity activity,TextView source){
        android.widget.ScrollView scroll=new android.widget.ScrollView(activity);
        TextView detail=new TextView(activity);detail.setText("Synthetic detail");scroll.addView(detail);
        WenContextualDialog panel=new WenContextualDialog(activity,source,scroll);panel.show();return panel;
    }
    @Test public void contextualPanelClosesOnce(){
        try(androidx.test.core.app.ActivityScenario<WenMotionTestHostActivity> scenario=
                androidx.test.core.app.ActivityScenario.launch(WenMotionTestHostActivity.class)){
            AtomicInteger callbacks=new AtomicInteger();
            AtomicReference<WenContextualDialog> panel=new AtomicReference<>();
            AtomicReference<TextView> source=new AtomicReference<>();
            scenario.onActivity(activity->source.set(anchor(activity)));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity->panel.set(open(activity,source.get())));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity->{panel.get().close(callbacks::incrementAndGet);panel.get().close(callbacks::incrementAndGet);});
            for(int i=0;i<35&&callbacks.get()==0;i++)android.os.SystemClock.sleep(100);
            assertEquals("Closing twice must not execute twice",1,callbacks.get());
        }
    }
    @Test public void contextualPanelNativeBackDismisses(){
        try(androidx.test.core.app.ActivityScenario<WenMotionTestHostActivity> scenario=
                androidx.test.core.app.ActivityScenario.launch(WenMotionTestHostActivity.class)){
            AtomicReference<Boolean> focused=new AtomicReference<>(false);
            AtomicReference<TextView> source=new AtomicReference<>();
            scenario.onActivity(activity->source.set(anchor(activity)));
            for(int i=0;i<100&&!focused.get();i++){
                scenario.onActivity(activity->focused.set(activity.getWindow().getDecorView().hasWindowFocus()));
                if(!focused.get())android.os.SystemClock.sleep(100);
            }
            assertTrue("Debug host window receives input",focused.get());
            AtomicReference<android.app.Dialog> platformDialog=new AtomicReference<>();
            scenario.onActivity(activity->{
                WenContextualDialog panel=open(activity,source.get());
                try{java.lang.reflect.Field f=WenContextualDialog.class.getDeclaredField("dialog");f.setAccessible(true);platformDialog.set((android.app.Dialog)f.get(panel));}
                catch(ReflectiveOperationException e){throw new AssertionError(e);}
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertNotNull(platformDialog.get());assertTrue(platformDialog.get().isShowing());focused.set(false);
            for(int i=0;i<100&&!focused.get();i++){
                scenario.onActivity(activity->focused.set(platformDialog.get().getWindow().getDecorView().hasWindowFocus()));
                if(!focused.get())android.os.SystemClock.sleep(100);
            }
            assertTrue("Contextual dialog receives input",focused.get());
            try(java.io.InputStream stream=new android.os.ParcelFileDescriptor.AutoCloseInputStream(
                    InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand("input keyevent 4"))){
                while(stream.read()!=-1){}
            }catch(java.io.IOException e){throw new AssertionError(e);}
            for(int i=0;i<35&&platformDialog.get().isShowing();i++)android.os.SystemClock.sleep(100);
            assertFalse("Platform Back must dismiss contextual panel",platformDialog.get().isShowing());
        }
    }
}
