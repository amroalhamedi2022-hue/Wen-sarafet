"""Execute actual SQL literals extracted from Java against SQLite; no user data."""
import sqlite3,re,json
from pathlib import Path
root=Path(__file__).resolve().parents[1]
db=(root/'app/src/main/java/app/wensarafet/tracker/FinanceDbHelper.java').read_text()
def lits(s):return ''.join(json.loads(x) for x in re.findall(r'"(?:\\.|[^"\\])*"',s))
method=db.split('private static String incomeReportItemsSql(boolean receivedOnly)',1)[1].split('private static String[] incomeReportArgs',1)[0]
pred=lits(method.split('String predicate=',1)[1].split('(receivedOnly?',1)[0])
conditions=re.findall(r'"(?:\\.|[^"\\])*"',method.split('(receivedOnly?',1)[1].split(';',1)[0])
parts=method.split('return ',1)[1].split(';',1)[0].split('predicate')
schema=re.search(r'db.execSQL\("(CREATE TABLE IF NOT EXISTS retained_transactions[^"]+)"\)',db)[1]
c=sqlite3.connect(':memory:');c.execute('PRAGMA foreign_keys=ON')
c.executescript('''
CREATE TABLE transactions(id INTEGER PRIMARY KEY, type TEXT, amount_minor INTEGER,currency TEXT, special_kind TEXT,created_at INTEGER,category_id INTEGER);
CREATE TABLE categories(id INTEGER PRIMARY KEY,name TEXT);
CREATE TABLE transaction_splits(transaction_id INTEGER,category_id INTEGER,amount_minor INTEGER,special_kind TEXT);
INSERT INTO categories VALUES(1,'Salary'),(2,'حوالة مستلمة');
INSERT INTO transactions VALUES(1,'INCOME',1000,'ILS',NULL,20,NULL),(2,'INCOME',400,'ILS',NULL,20,1),(3,'INCOME',900,'ILS','DEBT_PAYMENT',20,1),(4,'INCOME',100,'ILS',NULL,3,1);
INSERT INTO transaction_splits VALUES(1,1,600,NULL),(1,2,400,NULL);
''')
c.execute(schema)
args=('INCOME','ILS',10,30)*2
def items(received):return (pred+json.loads(conditions[0 if received else 1])).join(lits(x) for x in parts)
def total(received):return c.execute('SELECT COALESCE(SUM(value),0) FROM ('+items(received)+')',args).fetchone()[0]
assert total(False)==1000 and total(True)==400
assert c.execute('SELECT transaction_id,SUM(value) FROM ('+items(False)+') GROUP BY transaction_id',args).fetchall()==[(1,600),(2,400)]
before=c.execute('SELECT * FROM transactions').fetchall()
c.execute('INSERT INTO retained_transactions VALUES(1,22)')
assert c.execute('SELECT id FROM transactions t WHERE NOT EXISTS(SELECT 1 FROM retained_transactions h WHERE h.id=t.id) ORDER BY id').fetchall()==[(2,),(3,),(4,)]
assert total(False)==1000 and total(True)==400 and c.execute('SELECT * FROM transactions').fetchall()==before
c.execute('DELETE FROM retained_transactions WHERE id=1')
assert c.execute('SELECT * FROM transactions').fetchall()==before
c.execute('INSERT INTO retained_transactions VALUES(1,22)')
c.execute('DELETE FROM transactions WHERE id=1')
assert c.execute('SELECT COUNT(*) FROM retained_transactions').fetchone()[0]==0
print('Income report splits + retention schema: PASS')
