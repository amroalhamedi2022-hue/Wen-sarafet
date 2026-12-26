package app.wensarafet.tracker;

import static org.junit.Assert.*;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.*;
import org.junit.runner.RunWith;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public class Wen228InstrumentedTest {
    private Context ctx;
    private FinanceDbHelper db;
    private long bank,wallet,serial;
    @Before public void setup(){
        ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("app.wensarafet.tracker.recovered.debug",ctx.getPackageName());
        ctx.deleteDatabase("wen_sarafet.db");
        db=new FinanceDbHelper(ctx);
        SQLiteDatabase sql=db.getWritableDatabase();
        bank=scalar("SELECT id FROM accounts WHERE name='بنك فلسطين' AND currency='ILS'");
        wallet=scalar("SELECT id FROM accounts WHERE name='Jawwal Pay' AND currency='ILS'");
        assertTrue(bank>0&&wallet>0&&bank!=wallet);
        sql.execSQL("UPDATE accounts SET balance_minor=10000 WHERE id="+bank);
        sql.execSQL("UPDATE accounts SET balance_minor=2000 WHERE id="+wallet);
    }
    @After public void cleanup(){if(db!=null)db.close();if(ctx!=null&&ctx.getPackageName().endsWith(".debug"))ctx.deleteDatabase("wen_sarafet.db");}
    private long scalar(String sql){
        try(Cursor c=db.getReadableDatabase().rawQuery(sql,null)){assertTrue(c.moveToFirst());return c.getLong(0);}
    }
    private long capture(String provider,String kind,long balance){
        TransactionParser.Result parsed=new TransactionParser.Result();
        parsed.amountMinor=1000L;parsed.balanceMinor=balance;parsed.currency="ILS";parsed.type=kind;parsed.confidence=100;parsed.counterparty="synthetic";
        long seq=++serial;
        long id=db.insertCapture(provider,"SMS","synthetic","synthetic receipt "+seq,parsed,"test-"+seq,System.currentTimeMillis()+seq);
        assertTrue(id>0);return id;
    }
    private void balances(long b,long w){assertEquals(b,db.getAccount(bank).balanceMinor);assertEquals(w,db.getAccount(wallet).balanceMinor);}
    private long group(){return scalar("SELECT MAX(audit_id) FROM undo_groups");}
    private void linked(long tx){assertEquals(2,scalar("SELECT COUNT(*) FROM capture_inbox WHERE transaction_id="+tx+" AND status='IMPORTED'"));assertEquals(1,scalar("SELECT COUNT(*) FROM transactions WHERE type='TRANSFER'"));balances(9000,3000);}
    @Test public void debitFirstAndUndoRedo(){
        long a=capture("BOP","EXPENSE",9000),tx=db.importCapture(a,"EXPENSE");
        assertTrue(tx>0);balances(9000,2000);
        long b=capture("JAWAL","TRANSFER",3000);
        assertEquals(tx,db.transferLinkCandidates(b,bank,wallet).get(0).id);
        assertEquals(tx,db.linkCapturedTransfer(b,bank,wallet,tx));linked(tx);
        long g=group();db.replayAuditGroup(g,false);
        balances(9000,2000);assertEquals(1,scalar("SELECT COUNT(*) FROM transactions WHERE type='EXPENSE'"));
        assertEquals(1,scalar("SELECT COUNT(*) FROM capture_inbox WHERE id="+b+" AND status='PENDING'"));
        db.replayAuditGroup(g,true);linked(tx);
        try{db.linkCapturedTransfer(b,bank,wallet,tx);fail("Duplicate link accepted");}catch(IllegalArgumentException expected){}
        linked(tx);
    }
    @Test public void creditFirst(){
        long a=capture("JAWAL","INCOME",3000),tx=db.importCapture(a,"INCOME");
        balances(10000,3000);
        long b=capture("BOP","EXPENSE",9000);
        assertEquals(tx,db.transferLinkCandidates(b,bank,wallet).get(0).id);
        linked(db.linkCapturedTransfer(b,bank,wallet,tx));
    }
    @Test public void bothAlreadyPosted(){
        long a=db.importCapture(capture("BOP","EXPENSE",9000),"EXPENSE");
        long b=db.importCapture(capture("JAWAL","INCOME",3000),"INCOME");
        balances(9000,3000);
        assertEquals(b,db.postedTransferCandidates(a,bank,wallet).get(0).id);
        linked(db.linkPostedTransfer(a,bank,wallet,b));
        long g=group();db.replayAuditGroup(g,false);
        balances(9000,3000);assertEquals(2,scalar("SELECT COUNT(*) FROM transactions"));
        db.replayAuditGroup(g,true);linked(a);
    }
    @Test public void lateBankReceipt(){
        long a=capture("JAWAL","TRANSFER",3000);
        long tx=db.importCaptureTransfer(a,bank,wallet);balances(9000,3000);
        long b=capture("BOP","EXPENSE",9000);
        assertEquals(tx,db.existingTransferCandidates(b).get(0).id);
        db.linkLateTransferCapture(b,tx);linked(tx);
    }
    @Test public void debtClassificationPreservesSignedPosting(){
        db.getWritableDatabase().execSQL("UPDATE accounts SET balance_minor=5000 WHERE id="+bank);
        long tx=db.importCapture(capture("BOP","EXPENSE",7000),"EXPENSE");
        assertEquals(-2000,scalar("SELECT balance_impact_minor FROM transactions WHERE id="+tx));
        long p=db.addDebtPerson("Synthetic debt");
        db.reclassifyTransactionAsDebt(tx,FinanceRules.SPECIAL_DEBT,p,FinanceRules.DEBT_RECEIVABLE);
        balances(7000,2000);assertEquals(-2000,scalar("SELECT balance_impact_minor FROM transactions WHERE id="+tx));
        assertEquals(1,scalar("SELECT COUNT(*) FROM debt_movements WHERE transaction_id="+tx));
        long g=group();db.replayAuditGroup(g,false);balances(7000,2000);
        assertEquals(0,scalar("SELECT COUNT(*) FROM debt_movements WHERE transaction_id="+tx));
        db.replayAuditGroup(g,true);balances(7000,2000);
        assertEquals(1,scalar("SELECT COUNT(*) FROM debt_movements WHERE transaction_id="+tx));
    }
    @Test public void staleUndoRejected(){
        db.importCapture(capture("BOP","EXPENSE",9000),"EXPENSE");long g=group();
        db.importCapture(capture("BOP","EXPENSE",8000),"EXPENSE");
        try{db.replayAuditGroup(g,false);fail("Stale undo allowed");}catch(RuntimeException expected){}
        balances(8000,2000);
    }
    @Test public void migrationRetainsData(){
        long tx=db.importCapture(capture("BOP","EXPENSE",9000),"EXPENSE");
        SQLiteDatabase sql=db.getWritableDatabase();
        ArrayList<String> names=new ArrayList<>();
        try(Cursor c=sql.rawQuery("SELECT name FROM sqlite_master WHERE type='trigger' AND name LIKE 'wen_journal_%'",null)){while(c.moveToNext())names.add(c.getString(0));}
        for(String name:names)sql.execSQL("DROP TRIGGER "+name);
        sql.execSQL("DROP TABLE undo_context");sql.execSQL("DROP TABLE undo_ranges");sql.execSQL("DROP TABLE undo_rows");sql.execSQL("DROP TABLE undo_groups");
        sql.setVersion(15);db.close();db=new FinanceDbHelper(ctx);
        assertEquals(17,db.getWritableDatabase().getVersion());balances(9000,2000);
        assertEquals(1000,scalar("SELECT balance_impact_minor FROM transactions WHERE id="+tx));
        assertEquals(1,scalar("SELECT COUNT(*) FROM capture_inbox WHERE transaction_id="+tx));
    }
    @Test public void ripplePreservesOriginalClickAndBackground(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            TextView view=new TextView(ctx);ColorDrawable bg=new ColorDrawable(0xffcccccc);
            view.setBackground(bg);AtomicInteger clicks=new AtomicInteger();view.setOnClickListener(v->clicks.incrementAndGet());
            WenTouchRipple.bindTree(view);assertNotNull(view.getForeground());assertFalse(view.getForeground() instanceof RippleDrawable);
            assertSame(bg,view.getBackground());view.performClick();assertEquals(1,clicks.get());
        });
    }
    @Test public void childEventOpensCompleteAuditActionAndRedo(){
        long tx=db.importCapture(capture("BOP","EXPENSE",9000),"EXPENSE");
        long audit=group();
        long child=scalar("SELECT h.id FROM change_history h WHERE h.table_name='transactions' AND h.record_id="+tx+" ORDER BY h.id DESC LIMIT 1");
        FinanceDbHelper.AuditEntry action=db.auditActionForEvent(child);
        assertNotNull(action);assertEquals(audit,action.id);assertNull(action.blockedReason);assertTrue(action.undoable);
        assertTrue(db.recentAvailableAuditActions().stream().anyMatch(a->a.id==audit));
        db.replayAuditGroup(audit,false);balances(10000,2000);
        action=db.auditActionForEvent(child);assertTrue(action.redoable);assertNull(action.blockedReason);
        db.replayAuditGroup(audit,true);balances(9000,2000);
    }
    @Test public void categoryAccountAndPersonJournal(){
        long category=db.addCustomCategory("Synthetic category",FinanceRules.EXPENSE,"T");
        long audit=group();
        assertNull(db.auditActionForEvent(audit).blockedReason);
        db.renameCategory(category,"Synthetic renamed");long rename=group();
        db.replayAuditGroup(rename,false);
        assertEquals(1,scalar("SELECT COUNT(*) FROM categories WHERE name='Synthetic category'"));
        db.replayAuditGroup(rename,true);
        db.setCategoryIcon(category,"X");long icon=group();db.replayAuditGroup(icon,false);
        assertEquals(1,scalar("SELECT COUNT(*) FROM categories WHERE id="+category+" AND emoji='T'"));
        db.replayAuditGroup(icon,true);
        long account=db.addCustomAccount("Synthetic wallet","ILS");long accountAudit=group();
        db.replayAuditGroup(accountAudit,false);assertNull(db.getAccount(account));
        db.replayAuditGroup(accountAudit,true);assertNotNull(db.getAccount(account));
        long person=db.addDebtPerson("Synthetic person");long personAudit=group();
        db.replayAuditGroup(personAudit,false);assertEquals(0,scalar("SELECT COUNT(*) FROM debt_people WHERE id="+person));
        db.replayAuditGroup(personAudit,true);assertEquals(1,scalar("SELECT COUNT(*) FROM debt_people WHERE id="+person));
    }
    @Test public void referencedCategoryCannotBeUndone(){
        long category=db.addCustomCategory("Synthetic protected",FinanceRules.EXPENSE,"T");long audit=group();
        db.addTransaction(FinanceRules.EXPENSE,1000,"ILS",bank,null,category,"test",new ArrayList<>(),true);
        assertNotNull(db.auditActionForEvent(audit).blockedReason);
        try{db.replayAuditGroup(audit,false);fail("Referenced category deleted");}catch(RuntimeException expected){}
        balances(9000,2000);
    }
    @Test public void ignoreReceiptCanBeUndoneAndRedone(){
        long capture=capture("BOP","EXPENSE",9000);db.ignoreCapture(capture);long audit=group();
        assertEquals(1,scalar("SELECT COUNT(*) FROM capture_inbox WHERE id="+capture+" AND status='IGNORED'"));
        db.replayAuditGroup(audit,false);balances(10000,2000);
        assertEquals(1,scalar("SELECT COUNT(*) FROM capture_inbox WHERE id="+capture+" AND status='PENDING'"));
        db.replayAuditGroup(audit,true);balances(10000,2000);
        assertEquals(1,scalar("SELECT COUNT(*) FROM capture_inbox WHERE id="+capture+" AND status='IGNORED'"));
    }
    @Test public void ripplePreservesExistingOpticalForeground(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            TextView v=new TextView(ctx);ColorDrawable old=new ColorDrawable(0x2200ff00);
            v.setForeground(old);v.setOnClickListener(x->{});
            WenTouchRipple.bindTree(v);
            assertTrue(v.getForeground() instanceof android.graphics.drawable.LayerDrawable);
            android.graphics.drawable.LayerDrawable layers=(android.graphics.drawable.LayerDrawable)v.getForeground();
            assertSame(old,layers.getDrawable(0));assertTrue(layers.getDrawable(1).isStateful());assertFalse(layers.getDrawable(1) instanceof RippleDrawable);
            WenTouchRipple.bindTree(v);assertSame(layers,v.getForeground());
        });
    }
    private static android.widget.Button findButton(android.view.View root,String text){
        if(root instanceof android.widget.Button&&text.contentEquals(((android.widget.Button)root).getText()))
            return (android.widget.Button)root;
        if(root instanceof android.view.ViewGroup){
            android.view.ViewGroup group=(android.view.ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                android.widget.Button found=findButton(group.getChildAt(i),text);if(found!=null)return found;
            }
        }
        return null;
    }
    private static Object readField(Object target,String name){
        try{java.lang.reflect.Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);}
        catch(Exception e){throw new AssertionError(e);}
    }
    @Test public void realAuditScreenShowsUndoAndRedoControls(){
        long tx=db.importCapture(capture("BOP","EXPENSE",9000),"EXPENSE");long audit=group();
        // Only the isolated debug test package may open the private view builder.
        // This does not change production activation logic or create a license.
        try(androidx.test.core.app.ActivityScenario<MainActivity> scenario=
                androidx.test.core.app.ActivityScenario.launch(MainActivity.class)){
            java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
            for(int i=0;i<100&&!ready.get();i++){
                scenario.onActivity(a->ready.set(Boolean.TRUE.equals(readField(a,"startupResolved"))));
                if(!ready.get())android.os.SystemClock.sleep(100);
            }
            assertTrue("Startup did not finish",ready.get());
            scenario.onActivity(a->{
                try{
                    assertEquals("app.wensarafet.tracker.recovered.debug",a.getPackageName());
                    java.lang.reflect.Field field=MainActivity.class.getDeclaredField("db");field.setAccessible(true);field.set(a,db);
                    java.lang.reflect.Method history=MainActivity.class.getDeclaredMethod("showAuditHistory");history.setAccessible(true);history.invoke(a);
                    android.view.View root=(android.view.View)readField(a,"activeScreen");
                    android.widget.Button undo=findButton(root,"تراجع");assertNotNull("Audit screen has no visible Undo control",undo);
                    assertTrue(undo.isEnabled());assertTrue(undo.hasOnClickListeners());
                    assertNotNull(findButton(root,"الإجراءات المترابطة"));
                    assertNotNull(findButton(root,"السجل الكامل"));
                }catch(Exception e){throw new AssertionError(e);}
            });
            db.replayAuditGroup(audit,false);balances(10000,2000);
            scenario.onActivity(a->{
                try{
                    java.lang.reflect.Method history=MainActivity.class.getDeclaredMethod("showAuditHistory");history.setAccessible(true);history.invoke(a);
                    android.view.View root=(android.view.View)readField(a,"activeScreen");
                    android.widget.Button redo=findButton(root,"إعادة التنفيذ");
                    assertNotNull("Audit screen has no Redo control after Undo",redo);
                    assertTrue(redo.isEnabled());assertTrue(redo.hasOnClickListeners());
                }catch(Exception e){throw new AssertionError(e);}
            });
            db.replayAuditGroup(audit,true);balances(9000,2000);
        }
    }
}
