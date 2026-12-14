package app.wensarafet.tracker;

import android.content.Context;
import android.content.ContextWrapper;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class OwnerSplitReclassificationTest {
    private Context target;
    private String name;
    private FinanceDbHelper db;
    private long account, category1, category2, person;
    @Before public void setup() {
        target=InstrumentationRegistry.getInstrumentation().getTargetContext();
        name="owner-split-test-"+java.util.UUID.randomUUID()+".db";
        Context isolated=new ContextWrapper(target) {
            @Override public File getDatabasePath(String ignored){return target.getDatabasePath(name);}
            @Override public SQLiteDatabase openOrCreateDatabase(String ignored,int mode,SQLiteDatabase.CursorFactory factory){
                return target.openOrCreateDatabase(name,mode,factory);
            }
            @Override public SQLiteDatabase openOrCreateDatabase(String ignored,int mode,SQLiteDatabase.CursorFactory factory,DatabaseErrorHandler handler){
                return target.openOrCreateDatabase(name,mode,factory,handler);
            }
        };
        db=new FinanceDbHelper(isolated);
        for(Models.Account a:db.getAccounts())if("ILS".equals(a.currency)){account=a.id;break;}
        assertTrue(account>0);
        db.setAccountBalance(account,100000);
        List<Models.Category> cats=db.getCategories(FinanceRules.EXPENSE);
        assertTrue(cats.size()>=2);
        category1=cats.get(0).id;category2=cats.get(1).id;
        person=db.addDebtPerson("Regression Test Person");
    }
    @After public void cleanup(){if(db!=null)db.close();if(target!=null&&name!=null)target.deleteDatabase(name);}
    private List<Models.SplitInput> parts(long category,long debtAmount,String special,String direction) {
        return Arrays.asList(Models.SplitInput.debt(debtAmount,special,person,direction),new Models.SplitInput(category,6300-debtAmount));
    }
    private long scalar(String sql,long id) {
        try(Cursor c=db.getReadableDatabase().rawQuery(sql,new String[]{String.valueOf(id)})){
            assertTrue(c.moveToFirst());return c.getLong(0);
        }
    }
    private void update(long id,List<Models.SplitInput> parts) {
        db.reclassifyTransaction(id,FinanceRules.EXPENSE,account,null,null,parts);
    }
    private long createSplit(long category,long amount,String special,String direction){
        return db.addTransaction(FinanceRules.EXPENSE,6300,"ILS",account,null,null,"owner split regression",
                parts(category,amount,special,direction),true);
    }
    @Test public void exactReportedPaymentSplitCanBeRecategorizedAndEdited() {
        long debt=db.createManualDebt(person,FinanceRules.DEBT_PAYABLE,"ILS",5000,"opening");
        long tx=createSplit(category1,3250,FinanceRules.SPECIAL_DEBT_PAYMENT,FinanceRules.DEBT_PAYABLE);
        long balance=db.getAccount(account).balanceMinor;
        long movement=scalar("SELECT id FROM debt_movements WHERE transaction_id=?",tx);
        long date=scalar("SELECT created_at FROM debt_movements WHERE transaction_id=?",tx);
        update(tx,parts(category2,3250,FinanceRules.SPECIAL_DEBT_PAYMENT,FinanceRules.DEBT_PAYABLE));
        assertEquals(balance,db.getAccount(account).balanceMinor);
        assertEquals(movement,scalar("SELECT id FROM debt_movements WHERE transaction_id=?",tx));
        assertEquals(date,scalar("SELECT created_at FROM debt_movements WHERE transaction_id=?",tx));
        assertEquals(category2,scalar("SELECT category_id FROM transaction_splits WHERE transaction_id=? AND special_kind IS NULL",tx));
        update(tx,parts(category2,2000,FinanceRules.SPECIAL_DEBT_PAYMENT,FinanceRules.DEBT_PAYABLE));
        assertEquals(balance,db.getAccount(account).balanceMinor);
        assertEquals(2000,scalar("SELECT SUM(amount_minor) FROM debt_movements WHERE transaction_id=?",tx));
        try {
            update(tx,parts(category2,6000,FinanceRules.SPECIAL_DEBT_PAYMENT,FinanceRules.DEBT_PAYABLE));
            fail("Overpayment should roll back");
        } catch(IllegalArgumentException expected){}
        assertEquals(balance,db.getAccount(account).balanceMinor);
        assertEquals(2000,scalar("SELECT SUM(amount_minor) FROM debt_movements WHERE transaction_id=?",tx));
        assertEquals(6300,scalar("SELECT SUM(amount_minor) FROM transaction_splits WHERE transaction_id=?",tx));
        assertEquals(3000,scalar("SELECT SUM(CASE WHEN kind='OPEN' THEN amount_minor ELSE -amount_minor END) FROM debt_movements WHERE debt_id=?",debt));
        db.reclassifyTransaction(tx,FinanceRules.EXPENSE,account,null,category2,new java.util.ArrayList<>());
        assertEquals(balance,db.getAccount(account).balanceMinor);
        assertEquals(0,scalar("SELECT COUNT(*) FROM debt_movements WHERE transaction_id=?",tx));
        assertEquals(5000,scalar("SELECT SUM(CASE WHEN kind='OPEN' THEN amount_minor ELSE -amount_minor END) FROM debt_movements WHERE debt_id=?",debt));
    }
    @Test public void openingWithDependentPaymentAllowsOrdinaryCategoryChange() {
        long tx=createSplit(category1,3250,FinanceRules.SPECIAL_DEBT,FinanceRules.DEBT_RECEIVABLE);
        long debt=scalar("SELECT debt_id FROM debt_movements WHERE transaction_id=?",tx);
        db.addDebtPaymentToExactDebt(debt,1000,account,"payment");
        long balance=db.getAccount(account).balanceMinor;
        long movement=scalar("SELECT id FROM debt_movements WHERE transaction_id=?",tx);
        update(tx,parts(category2,3250,FinanceRules.SPECIAL_DEBT,FinanceRules.DEBT_RECEIVABLE));
        assertEquals(balance,db.getAccount(account).balanceMinor);
        assertEquals(movement,scalar("SELECT id FROM debt_movements WHERE transaction_id=?",tx));
        assertEquals(2250,scalar("SELECT SUM(CASE WHEN kind='OPEN' THEN amount_minor ELSE -amount_minor END) FROM debt_movements WHERE debt_id=?",debt));
    }
}
