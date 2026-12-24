package app.wensarafet.tracker;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Local atomic undo/redo journal. Records complete typed row images, not the
 * human-readable audit text. A group owns all dependent row changes of one
 * financial action. Conservative state matching prevents stale restoration.
 */
final class UndoJournal {
    private UndoJournal() {}
    private static final class Table {
        final String name; final String[] columns; final String text;
        Table(String name,String columns,String text){
            this.name=name;this.columns=columns.split(" ");this.text=" "+text+" ";
        }
        boolean isText(String column){return text.contains(" "+column+" ");}
        String image(String prefix){
            StringBuilder sql=new StringBuilder();
            for(String col:columns){
                if(sql.length()>0)sql.append("||'|'||");
                String ref=prefix+col;
                sql.append("CASE WHEN ").append(ref).append(" IS NULL THEN 'N' ELSE ");
                if(isText(col))sql.append("'T'||hex(CAST(").append(ref).append(" AS BLOB))");
                else sql.append("'I'||CAST(").append(ref).append(" AS TEXT)");
                sql.append(" END");
            }
            return sql.toString();
        }
    }
    // Parent-first order; removals run in reverse order. These names and
    // column types are constants, never derived from a user's audit text.
    private static final Table[] TABLES={
        new Table("accounts","id name currency balance_minor built_in position active","name currency"),
        new Table("categories","id name kind emoji position exclude_from_expense archived","name kind emoji"),
        new Table("debt_people","id name active created_at","name"),
        new Table("transactions","id type amount_minor currency account_id destination_account_id category_id note raw_text needs_review created_at source affects_balance base_affects_balance balance_impact_minor special_kind debt_person_id debt_direction destination_amount_minor exchange_rate exchange_rate_source exchange_rate_checked_at","type currency note raw_text source special_kind debt_direction exchange_rate exchange_rate_source"),
        new Table("debts","id person_id direction currency created_at updated_at closed_at manual_closed note","direction currency note"),
        new Table("transaction_splits","id transaction_id category_id amount_minor special_kind debt_person_id debt_direction","special_kind debt_direction"),
        new Table("debt_movements","id debt_id transaction_id kind amount_minor created_at note","kind note"),
        new Table("capture_inbox","id provider channel sender raw_text amount_minor currency inferred_type confidence counterparty balance_minor status fingerprint received_at transaction_id","provider channel sender raw_text currency inferred_type counterparty status fingerprint"),
        new Table("retained_transactions","id hidden_at","")
    };
    private static Table table(String name){
        for(Table t:TABLES)if(t.name.equals(name))return t;
        throw new IllegalStateException("جدول استرجاع غير مدعوم");
    }
    static void create(SQLiteDatabase db){
        db.execSQL("CREATE TABLE IF NOT EXISTS undo_groups(id INTEGER PRIMARY KEY AUTOINCREMENT,label TEXT NOT NULL,audit_id INTEGER UNIQUE,applied INTEGER NOT NULL DEFAULT 1,started_after INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS undo_context(id INTEGER PRIMARY KEY CHECK(id=1),group_id INTEGER NOT NULL REFERENCES undo_groups(id) ON DELETE CASCADE)");
        db.execSQL("CREATE TABLE IF NOT EXISTS undo_rows(group_id INTEGER NOT NULL REFERENCES undo_groups(id) ON DELETE CASCADE,table_name TEXT NOT NULL,row_id INTEGER NOT NULL,before_state TEXT,after_state TEXT,PRIMARY KEY(group_id,table_name,row_id))");
        db.execSQL("CREATE TABLE IF NOT EXISTS undo_ranges(group_id INTEGER NOT NULL REFERENCES undo_groups(id) ON DELETE CASCADE,first_id INTEGER NOT NULL,last_id INTEGER NOT NULL,PRIMARY KEY(group_id,first_id))");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_undo_ranges ON undo_ranges(first_id,last_id)");
        for(Table t:TABLES){
            createTrigger(db,t,"INSERT","NEW.id","NULL",t.image("NEW."));
            createTrigger(db,t,"UPDATE","NEW.id",t.image("OLD."),t.image("NEW."));
            createTrigger(db,t,"DELETE","OLD.id",t.image("OLD."),"NULL");
        }
    }
    private static void createTrigger(SQLiteDatabase db,Table t,String op,String id,String before,String after){
        String name="wen_journal_"+t.name+"_"+op.toLowerCase(java.util.Locale.ROOT);
        db.execSQL("CREATE TRIGGER IF NOT EXISTS "+name+" AFTER "+op+" ON "+t.name+
                " WHEN EXISTS(SELECT 1 FROM undo_context WHERE id=1) BEGIN "+
                "INSERT INTO undo_rows(group_id,table_name,row_id,before_state,after_state) "+
                "SELECT group_id,'"+t.name+"',"+id+","+before+","+after+" FROM undo_context WHERE id=1 "+
                "ON CONFLICT(group_id,table_name,row_id) DO UPDATE SET after_state=excluded.after_state; END");
    }
    private static long scalar(SQLiteDatabase db,String sql,String... args){
        try(Cursor c=db.rawQuery(sql,args)){return c.moveToFirst()?c.getLong(0):0L;}
    }
    static long begin(SQLiteDatabase db,String label){
        if(!db.inTransaction())throw new IllegalStateException("Undo journal requires transaction");
        if(scalar(db,"SELECT COUNT(*) FROM undo_context")!=0)return 0L; // nested operation
        ContentValues v=new ContentValues();v.put("label",label);
        v.put("started_after",scalar(db,"SELECT COALESCE(MAX(id),0) FROM change_history"));
        long id=db.insertOrThrow("undo_groups",null,v);
        v.clear();v.put("id",1);v.put("group_id",id);db.insertOrThrow("undo_context",null,v);
        return id;
    }
    private static final class Row {
        final Table table;final long id;final String before,after;
        Row(Table t,long id,String before,String after){this.table=t;this.id=id;this.before=before;this.after=after;}
        String expected(boolean redo){return redo?before:after;}
        String desired(boolean redo){return redo?after:before;}
        boolean changed(){return !Objects.equals(before,after);}
    }
    private static String key(Table t,long id){return t.name+":"+id;}
    private static Map<String,Row> rows(SQLiteDatabase db,long group){
        Map<String,Row> out=new LinkedHashMap<>();
        try(Cursor c=db.rawQuery("SELECT table_name,row_id,before_state,after_state FROM undo_rows WHERE group_id=? ORDER BY table_name,row_id",
                new String[]{String.valueOf(group)})){
            while(c.moveToNext()){
                Table t=table(c.getString(0));long id=c.getLong(1);
                Row r=new Row(t,id,c.isNull(2)?null:c.getString(2),c.isNull(3)?null:c.getString(3));
                out.put(key(t,id),r);
            }
        }
        return out;
    }
    private static String current(SQLiteDatabase db,Table t,long id){
        try(Cursor c=db.rawQuery("SELECT "+t.image("")+" FROM "+t.name+" WHERE id=?",new String[]{String.valueOf(id)})){
            return c.moveToFirst()?c.getString(0):null;
        }
    }
    private static String[] parts(Table t,String image){
        String[] p=image.split("\\|",-1);
        if(p.length!=t.columns.length)throw new IllegalStateException("بيانات الاسترجاع غير مكتملة");
        return p;
    }
    private static String utf8(String hex){
        if((hex.length()&1)!=0)throw new IllegalStateException("Invalid journal text");
        byte[] b=new byte[hex.length()/2];
        for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);
        return new String(b,StandardCharsets.UTF_8);
    }
    private static ContentValues decode(Table t,String image){
        String[] p=parts(t,image);ContentValues v=new ContentValues();
        for(int i=0;i<p.length;i++){
            String k=t.columns[i],s=p[i];
            if("N".equals(s))v.putNull(k);
            else if(t.isText(k)&&s.startsWith("T"))v.put(k,utf8(s.substring(1)));
            else if(!t.isText(k)&&s.startsWith("I"))v.put(k,Long.parseLong(s.substring(1)));
            else throw new IllegalStateException("Invalid journal column");
        }
        return v;
    }
    private static void addGuard(SQLiteDatabase db,long group,Map<String,Row> rows,Table t,long id){
        String k=key(t,id);if(rows.containsKey(k))return;
        String image=current(db,t,id);if(image==null)return;
        ContentValues v=new ContentValues();v.put("group_id",group);v.put("table_name",t.name);v.put("row_id",id);
        v.put("before_state",image);v.put("after_state",image);
        db.insertOrThrow("undo_rows",null,v);rows.put(k,new Row(t,id,image,image));
    }
    private static Set<Long> childIds(SQLiteDatabase db,Table child,String column,long parent){
        Set<Long> out=new LinkedHashSet<>();
        try(Cursor c=db.rawQuery("SELECT id FROM "+child.name+" WHERE "+column+"=?",new String[]{String.valueOf(parent)})){
            while(c.moveToNext())out.add(c.getLong(0));
        }
        return out;
    }
    private static void guardChildren(SQLiteDatabase db,long group,Map<String,Row> all,Table child,String column,long id){
        for(long childId:childIds(db,child,column,id))addGuard(db,group,all,child,childId);
    }
    private static void collectParents(Map<String,Row> all,Set<Long> txs,Set<Long> debts){
        for(Row r:all.values()){
            if((r.table.name.equals("transactions")||r.table.name.equals("retained_transactions"))&&r.changed())txs.add(r.id);
            if(r.table.name.equals("debts")&&r.changed())debts.add(r.id);
            if(!r.changed())continue;
            if(r.table.name.equals("debt_movements")||r.table.name.equals("transaction_splits")||r.table.name.equals("capture_inbox")){
                for(String image:new String[]{r.before,r.after}){
                    if(image==null)continue;
                    ContentValues v=decode(r.table,image);
                    Long tx=v.getAsLong("transaction_id");if(tx!=null)txs.add(tx);
                    Long debt=v.getAsLong("debt_id");if(debt!=null)debts.add(debt);
                }
            }
        }
    }
    private static void addDependencyGuards(SQLiteDatabase db,long group,Map<String,Row> all){
        Set<Long> txs=new LinkedHashSet<>(),debts=new LinkedHashSet<>();collectParents(all,txs,debts);
        for(long id:txs){
            addGuard(db,group,all,table("transactions"),id);
            guardChildren(db,group,all,table("transaction_splits"),"transaction_id",id);
            guardChildren(db,group,all,table("retained_transactions"),"id",id);
            guardChildren(db,group,all,table("debt_movements"),"transaction_id",id);
            guardChildren(db,group,all,table("capture_inbox"),"transaction_id",id);
        }
        for(long id:debts){
            addGuard(db,group,all,table("debts"),id);
            guardChildren(db,group,all,table("debt_movements"),"debt_id",id);
        }
    }
    private static void addRange(SQLiteDatabase db,long group,long first,long last){
        if(first>last)return;
        ContentValues v=new ContentValues();v.put("group_id",group);v.put("first_id",first);v.put("last_id",last);
        db.insertOrThrow("undo_ranges",null,v);
    }
    private static long event(SQLiteDatabase db,long group,String label,String action){
        ContentValues v=new ContentValues();v.put("table_name","undo_group");v.put("record_id",group);
        v.put("action",action);v.put("current",label);v.put("created_at",System.currentTimeMillis());
        return db.insertOrThrow("change_history",null,v);
    }
    static void finish(SQLiteDatabase db,long group){
        if(group==0)return;
        if(db.delete("undo_context","id=1 AND group_id=?",new String[]{String.valueOf(group)})!=1)
            throw new IllegalStateException("Undo context lost");
        Map<String,Row> all=rows(db,group);
        boolean changed=false;for(Row r:all.values())if(r.changed()){changed=true;break;}
        if(!changed){db.delete("undo_groups","id=?",new String[]{String.valueOf(group)});return;}
        addDependencyGuards(db,group,all);
        long first=scalar(db,"SELECT started_after FROM undo_groups WHERE id=?",String.valueOf(group))+1;
        long last=scalar(db,"SELECT COALESCE(MAX(id),0) FROM change_history");
        addRange(db,group,first,last);
        String label;
        try(Cursor c=db.rawQuery("SELECT label FROM undo_groups WHERE id=?",new String[]{String.valueOf(group)})){
            if(!c.moveToFirst())throw new IllegalStateException("Undo group missing");label=c.getString(0);
        }
        long audit=event(db,group,label,"GROUP");
        ContentValues v=new ContentValues();v.put("audit_id",audit);
        if(db.update("undo_groups",v,"id=?",new String[]{String.valueOf(group)})!=1)
            throw new IllegalStateException("Undo group could not be finalized");
    }
    private static String displayValue(ContentValues v,String column){
        if(v==null)return "غير موجود";
        String result=v.getAsString(column);return result==null?"—":result;
    }
    private static String movementType(String kind){
        if("EXPENSE".equals(kind))return "مصروف";
        if("INCOME".equals(kind))return "دخل";
        if("TRANSFER".equals(kind))return "تحويل";
        if("OPEN".equals(kind))return "أصل دين";
        if("PAYMENT".equals(kind)||"MANUAL_PAYMENT".equals(kind))return "سداد دين";
        return kind==null?"—":kind;
    }
    static List<String> details(SQLiteDatabase db,long auditId){
        List<String> result=new ArrayList<>();
        long group=scalar(db,"SELECT id FROM undo_groups WHERE audit_id=?",String.valueOf(auditId));
        if(group==0)return result;
        for(Row r:rows(db,group).values()){
            if(!r.changed())continue;
            ContentValues before=r.before==null?null:decode(r.table,r.before);
            ContentValues after=r.after==null?null:decode(r.table,r.after);
            ContentValues available=after==null?before:after;
            String currency=available.getAsString("currency");
            if(r.table.name.equals("accounts")){
                String a=before==null?"غير موجود":Money.format(before.getAsLong("balance_minor"),currency);
                String b=after==null?"غير موجود":Money.format(after.getAsLong("balance_minor"),currency);
                if(!a.equals(b))result.add("رصيد "+available.getAsString("name")+": قبل "+a+" • بعد "+b);
                if(!Objects.equals(displayValue(before,"position"),displayValue(after,"position")))
                    result.add("ترتيب "+available.getAsString("name")+": قبل "+displayValue(before,"position")+" • بعد "+displayValue(after,"position"));
                if(!Objects.equals(displayValue(before,"active"),displayValue(after,"active")))
                    result.add("حالة الحساب: قبل "+activeLabel(before,"active")+" • بعد "+activeLabel(after,"active"));
            }else if(r.table.name.equals("categories")){
                result.add("التصنيف: قبل "+displayValue(before,"name")+" • بعد "+displayValue(after,"name"));
                if(!Objects.equals(displayValue(before,"emoji"),displayValue(after,"emoji")))
                    result.add("الرمز: قبل "+displayValue(before,"emoji")+" • بعد "+displayValue(after,"emoji"));
                if(!Objects.equals(displayValue(before,"archived"),displayValue(after,"archived")))
                    result.add("الأرشفة: قبل "+activeLabel(before,"archived")+" • بعد "+activeLabel(after,"archived"));
            }else if(r.table.name.equals("debt_people")){
                result.add("الشخص: قبل "+displayValue(before,"name")+" • بعد "+displayValue(after,"name"));
            }else if(r.table.name.equals("transactions")){
                String a=before==null?"غير موجود":movementType(before.getAsString("type"))+" "+Money.format(before.getAsLong("amount_minor"),currency);
                String b=after==null?"غير موجود":movementType(after.getAsString("type"))+" "+Money.format(after.getAsLong("amount_minor"),currency);
                result.add("عملية #"+r.id+": "+a+" ← "+b);
                if(!Objects.equals(displayValue(before,"special_kind"),displayValue(after,"special_kind")))
                    result.add("نوع ارتباط الدين: "+displayValue(before,"special_kind")+" ← "+displayValue(after,"special_kind"));
                if(before!=null&&after!=null&&!Objects.equals(before.getAsString("note"),after.getAsString("note")))
                    result.add("الملاحظة: "+displayValue(before,"note")+" ← "+displayValue(after,"note"));
                if(before!=null&&after!=null&&!Objects.equals(before.getAsLong("category_id"),after.getAsLong("category_id"))){
                    result.add("التصنيف: "+categoryName(db,before.getAsLong("category_id"))+" ← "+categoryName(db,after.getAsLong("category_id")));
                }
            }else if(r.table.name.equals("debt_movements")){
                result.add(movementType(available.getAsString("kind"))+" #"+r.id+": "+
                        "قبل "+debtAmount(db,before)+" • بعد "+debtAmount(db,after));
            }else if(r.table.name.equals("debts")){
                result.add((before==null?"إنشاء":after==null?"حذف":"تعديل")+" سجل دين #"+r.id);
            }else if(r.table.name.equals("capture_inbox")){
                result.add("رسالة "+available.getAsString("provider")+": قبل "+captureStatus(before)+" • بعد "+captureStatus(after));
            }else if(r.table.name.equals("transaction_splits")){
                result.add("جزء عملية #"+r.id+": "+displayValue(before,"amount_minor")+" ← "+displayValue(after,"amount_minor"));
            }else if(r.table.name.equals("retained_transactions")){
                result.add("العملية #"+r.id+(after==null?" — ظاهرة في السجل":" — مخفية من السجل مع بقاء الأثر المالي"));
            }
        }
        if(result.isEmpty())result.add("تغيير موثّق في البيانات المرتبطة");
        return result;
    }
    private static String activeLabel(ContentValues v,String key){
        return v==null?"غير موجود":v.getAsInteger(key)==1?"نعم":"لا";
    }
    private static String captureStatus(ContentValues v){
        if(v==null)return "غير موجود";
        String status=v.getAsString("status");
        if("PENDING".equals(status))return "بانتظار المراجعة";
        if("IMPORTED".equals(status))return "مسجلة";
        if("IGNORED".equals(status))return "متجاهلة";
        return status;
    }
    private static String debtAmount(SQLiteDatabase db,ContentValues v){
        if(v==null)return "غير موجود";
        try(Cursor c=db.rawQuery("SELECT currency FROM debts WHERE id=?",new String[]{v.getAsString("debt_id")})){
            if(c.moveToFirst())return Money.format(v.getAsLong("amount_minor"),c.getString(0));
        }
        return java.math.BigDecimal.valueOf(v.getAsLong("amount_minor"),2).toPlainString()+" (العملة غير متاحة)";
    }
    private static String categoryName(SQLiteDatabase db,Long id){
        if(id==null)return "غير مصنف";
        try(Cursor c=db.rawQuery("SELECT name FROM categories WHERE id=?",new String[]{String.valueOf(id)})){
            return c.moveToFirst()?c.getString(0):"#"+id;
        }
    }

    static boolean isMember(SQLiteDatabase db,long auditId){
        return scalar(db,"SELECT COUNT(*) FROM undo_ranges WHERE ? BETWEEN first_id AND last_id",String.valueOf(auditId))!=0;
    }
    private static void checkChildren(SQLiteDatabase db,Map<String,Row> all,Table child,String column,long parent,boolean redo){
        Set<Long> expected=new LinkedHashSet<>();
        for(Row r:all.values()){
            if(r.table!=child||r.expected(redo)==null)continue;
            Long value=decode(child,r.expected(redo)).getAsLong(column);
            if(value!=null&&value==parent)expected.add(r.id);
        }
        if(!expected.equals(childIds(db,child,column,parent)))
            throw new IllegalArgumentException("توجد حركات مرتبطة أحدث؛ تراجع عنها أولًا");
    }
    static String preview(SQLiteDatabase db,long auditId,boolean redo){
        try{validate(db,auditId,redo);return null;}
        catch(RuntimeException error){return error.getMessage()==null?"التراجع غير آمن حاليًا":error.getMessage();}
    }
    private static final class Plan {
        long id;String label;Map<String,Row> rows;
    }
    private static Plan validate(SQLiteDatabase db,long auditId,boolean redo){
        Plan p=new Plan();
        try(Cursor c=db.rawQuery("SELECT id,label,applied FROM undo_groups WHERE audit_id=?",
                new String[]{String.valueOf(auditId)})){
            if(!c.moveToFirst()||c.getInt(2)!=(redo?0:1))
                throw new IllegalArgumentException("هذه الحركة غير متاحة أو تم تنفيذها مسبقًا");
            p.id=c.getLong(0);p.label=c.getString(1);
        }
        p.rows=rows(db,p.id);
        if(p.rows.isEmpty())throw new IllegalArgumentException("لا توجد بيانات استرجاع كافية");
        // Full row comparison is intentionally conservative. No old absolute
        // balance is written over a later account update, even on the same day.
        for(Row r:p.rows.values()){
            if(!Objects.equals(r.expected(redo),current(db,r.table,r.id)))
                throw new IllegalArgumentException(r.table.name.equals("accounts")?
                        "تغيّر رصيد الحساب بعد هذا الحدث؛ تراجع عن الحركة الأحدث أولًا":
                        "تغيّرت بيانات مرتبطة بعد هذا الحدث؛ تراجع عن الحركة الأحدث أولًا");
            if(r.table.name.equals("accounts")&&r.desired(redo)!=null)
                NonNegativeBalanceRules.requireNonNegative(decode(r.table,r.desired(redo)).getAsLong("balance_minor"));
        }
        // Deleting a referenced parent is allowed only if every reference is
        // removed by the same replay. Check here, not only after mutation.
        for(Row r:p.rows.values()){
            if(!r.changed()||r.desired(redo)!=null)continue;
            if(r.table.name.equals("categories")){
                checkRemovableReferences(db,p.rows,table("transactions"),"category_id",r.id,redo);
                checkRemovableReferences(db,p.rows,table("transaction_splits"),"category_id",r.id,redo);
            }else if(r.table.name.equals("accounts")){
                checkRemovableReferences(db,p.rows,table("transactions"),"account_id",r.id,redo);
                checkRemovableReferences(db,p.rows,table("transactions"),"destination_account_id",r.id,redo);
            }else if(r.table.name.equals("debt_people")){
                checkRemovableReferences(db,p.rows,table("debts"),"person_id",r.id,redo);
                checkRemovableReferences(db,p.rows,table("transactions"),"debt_person_id",r.id,redo);
                checkRemovableReferences(db,p.rows,table("transaction_splits"),"debt_person_id",r.id,redo);
            }
        }
        Set<Long> txs=new LinkedHashSet<>(),debts=new LinkedHashSet<>();collectParents(p.rows,txs,debts);
        for(long id:txs){
            checkChildren(db,p.rows,table("transaction_splits"),"transaction_id",id,redo);
            checkChildren(db,p.rows,table("retained_transactions"),"id",id,redo);
            checkChildren(db,p.rows,table("debt_movements"),"transaction_id",id,redo);
            checkChildren(db,p.rows,table("capture_inbox"),"transaction_id",id,redo);
        }
        for(long id:debts)checkChildren(db,p.rows,table("debt_movements"),"debt_id",id,redo);
        return p;
    }
    private static void checkRemovableReferences(SQLiteDatabase db,Map<String,Row> rows,Table child,String column,long parent,boolean redo){
        for(long id:childIds(db,child,column,parent)){
            Row row=rows.get(key(child,id));
            if(row==null)throw new IllegalArgumentException("توجد عملية أحدث تستخدم هذا السجل؛ تراجع عنها أولًا");
            String desired=row.desired(redo);
            if(desired!=null){
                Long next=decode(child,desired).getAsLong(column);
                if(next!=null&&next==parent)throw new IllegalArgumentException("توجد بيانات مرتبطة لا يمكن فصلها بأمان");
            }
        }
    }
    static void replay(SQLiteDatabase db,long auditId,boolean redo){
        db.beginTransaction();
        try{
            if(scalar(db,"SELECT COUNT(*) FROM undo_context")!=0)throw new IllegalStateException("Another financial action is active");
            Plan p=validate(db,auditId,redo);
            long first=scalar(db,"SELECT COALESCE(MAX(id),0) FROM change_history")+1;
            for(int i=TABLES.length-1;i>=0;i--){
                Table t=TABLES[i];
                for(Row r:p.rows.values())if(r.table==t&&r.changed()&&r.desired(redo)==null){
                    if(db.delete(t.name,"id=?",new String[]{String.valueOf(r.id)})!=1)
                        throw new IllegalStateException("تعذّر حذف صف أثناء التراجع");
                }
            }
            for(Table t:TABLES){
                for(Row r:p.rows.values())if(r.table==t&&r.changed()&&r.desired(redo)!=null){
                    ContentValues v=decode(t,r.desired(redo));
                    if(r.expected(redo)==null)db.insertOrThrow(t.name,null,v);
                    else if(db.update(t.name,v,"id=?",new String[]{String.valueOf(r.id)})!=1)
                        throw new IllegalStateException("تعذّر استعادة صف أثناء التراجع");
                }
            }
            // Recheck the resulting row images and relations before committing.
            for(Row r:p.rows.values())if(!Objects.equals(r.desired(redo),current(db,r.table,r.id)))
                throw new IllegalStateException("فشل التحقق من الاستعادة؛ أُلغيت جميع التغييرات");
            Set<Long> txs=new LinkedHashSet<>(),debts=new LinkedHashSet<>();collectParents(p.rows,txs,debts);
            for(long id:txs){
                checkChildren(db,p.rows,table("transaction_splits"),"transaction_id",id,!redo);
                checkChildren(db,p.rows,table("retained_transactions"),"id",id,!redo);
                checkChildren(db,p.rows,table("debt_movements"),"transaction_id",id,!redo);
                checkChildren(db,p.rows,table("capture_inbox"),"transaction_id",id,!redo);
            }
            for(long id:debts)checkChildren(db,p.rows,table("debt_movements"),"debt_id",id,!redo);
            try(Cursor c=db.rawQuery("PRAGMA foreign_key_check",null)){
                if(c.moveToFirst())throw new IllegalStateException("تعارض العلاقات المالية؛ أُلغيت الاستعادة");
            }
            long last=scalar(db,"SELECT COALESCE(MAX(id),0) FROM change_history");
            addRange(db,p.id,first,last);
            ContentValues v=new ContentValues();v.put("applied",redo?1:0);
            if(db.update("undo_groups",v,"id=? AND applied=?",new String[]{String.valueOf(p.id),redo?"0":"1"})!=1)
                throw new IllegalStateException("تغيّرت حالة التراجع");
            v.clear();v.put("undone",redo?0:1);
            if(db.update("change_history",v,"id=?",new String[]{String.valueOf(auditId)})!=1)
                throw new IllegalStateException("تعذّر توثيق التراجع");
            event(db,p.id,p.label,redo?"GROUP_REDO":"GROUP_UNDO");
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
}
