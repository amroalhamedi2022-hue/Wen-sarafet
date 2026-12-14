#!/usr/bin/env python3
"""Check the exact SQL used for FX protection and linked debt equality."""
from pathlib import Path
import re,json,sqlite3
root=Path(__file__).resolve().parents[1]
source=(root/"app/src/main/java/app/wensarafet/tracker/FinanceDbHelper.java").read_text()
method=source.split("private void reclassifyTransactionInternal(",1)[1].split("public long addDebtPerson(",1)[0]
assert method.index("writable.beginTransaction()") < method.index("SELECT 1 FROM transactions")
guard=method.split("fx=writable.rawQuery(",1)[1].split("new String[]{String.valueOf(transactionId)}",1)[0]
sql="".join(json.loads(x) for x in re.findall(r'"(?:\\.|[^"\\])*"',guard))
db=sqlite3.connect(":memory:")
db.executescript("""
CREATE TABLE transactions(id INTEGER PRIMARY KEY,destination_amount_minor INTEGER,
 exchange_rate TEXT,exchange_rate_source TEXT,exchange_rate_checked_at INTEGER,
 special_kind TEXT,debt_person_id INTEGER,debt_direction TEXT);
INSERT INTO transactions(id) VALUES (1),(2),(3),(4),(5),(6),(7),(8);
UPDATE transactions SET destination_amount_minor=500 WHERE id=2;
UPDATE transactions SET exchange_rate='3.14' WHERE id=3;
UPDATE transactions SET special_kind='DEBT' WHERE id=4;
UPDATE transactions SET debt_person_id=9 WHERE id=5;
UPDATE transactions SET debt_direction='RECEIVABLE' WHERE id=6;
UPDATE transactions SET exchange_rate_source='MANUAL' WHERE id=7;
UPDATE transactions SET exchange_rate_checked_at=123 WHERE id=8;
CREATE TABLE debts(id INTEGER PRIMARY KEY,direction TEXT,person_id INTEGER);
CREATE TABLE debt_movements(id INTEGER PRIMARY KEY,transaction_id INTEGER,debt_id INTEGER,kind TEXT,amount_minor INTEGER);
INSERT INTO debts VALUES(1,'PAYABLE',9),(2,'PAYABLE',9),(3,'RECEIVABLE',9);
INSERT INTO debt_movements VALUES(1,4,1,'PAYMENT',1000),(2,4,2,'PAYMENT',2250),(3,5,3,'OPEN',3250);
""")
for txid in range(1,9):
    assert bool(db.execute(sql,(txid,)).fetchone())==(txid in (2,3,7,8)),txid
query=method.split('try(Cursor c=db.rawQuery("SELECT m.kind',1)[1].split('",new String[]',1)[0]
query="SELECT m.kind"+query
def actual(txid):
    return {f"{kind}:{direction}:{person}":amount for kind,direction,person,amount in db.execute(query,(txid,))}
assert actual(4)=={"PAYMENT:PAYABLE:9":3250}
assert actual(5)=={"OPEN:RECEIVABLE:9":3250}
assert actual(1)=={}
assert "return actual.equals(requested)" in method
assert "if (!preserveDebtLedger) ensureDebtOpeningCanBeRemoved" in method
assert "preserveDebtLedger ? new ArrayList<>() : removeDebtMovementsForTransaction" in method
assert "if (!preserveDebtLedger) for (int stage" in method
assert "java.util.Objects.equals(oldDestinationId,destinationId)" in method
assert "writable.setTransactionSuccessful()" in method
print("PASS: FX stays protected, existing debt movements remain editable, exact ledger aggregation and atomic guard verified.")
