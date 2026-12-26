#!/usr/bin/env python3
"""Verify C7 detail rows exactly reconcile to earned/received analytics totals."""
import json
import re
import sqlite3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
db = (ROOT / "app/src/main/java/app/wensarafet/tracker/FinanceDbHelper.java").read_text()
ui = (ROOT / "app/src/main/java/app/wensarafet/tracker/MainActivity.java").read_text()

def literals(s):
    return "".join(json.loads(x) for x in re.findall(r'"(?:\\.|[^"\\])*"', s))

def income_items(only):
    method=db.split("private static String incomeReportItemsSql(boolean receivedOnly)",1)[1].split("private static String[] incomeReportArgs",1)[0]
    pred=literals(method.split("String predicate=",1)[1].split("(receivedOnly?",1)[0])
    choices=re.findall(r'"(?:\\.|[^"\\])*"',method.split("(receivedOnly?",1)[1].split(";",1)[0])
    parts=method.split("return ",1)[1].split(";",1)[0].split("predicate")
    return (pred+json.loads(choices[0 if only else 1])).join(literals(part) for part in parts)

total_method=db.split("public long getIncomeTotal(",1)[1].split("public List<Models.Transaction> getIncomeTransactions(",1)[0]
detail_method=db.split("public List<Models.Transaction> getIncomeTransactions(",1)[1].split("public long getExpenseTotal(",1)[0]
assert "incomeReportItemsSql(receivedOnly)" in total_method and "incomeReportItemsSql(receivedOnly)" in detail_method
total_parts=total_method.split("String sql=",1)[1].split(";",1)[0].split("incomeReportItemsSql(receivedOnly)")
detail_parts=detail_method.split("String sql=",1)[1].split(";",1)[0].split("incomeReportItemsSql(receivedOnly)")
def exact(parts,only):return income_items(only).join(literals(part) for part in parts)

conn = sqlite3.connect(":memory:")
conn.executescript("""
CREATE TABLE accounts(id INTEGER PRIMARY KEY,name TEXT);
CREATE TABLE categories(id INTEGER PRIMARY KEY,name TEXT,emoji TEXT);
CREATE TABLE transaction_splits(transaction_id INTEGER,category_id INTEGER,amount_minor INTEGER,special_kind TEXT);
CREATE TABLE transactions(id INTEGER PRIMARY KEY,type TEXT,amount_minor INTEGER,currency TEXT,
 account_id INTEGER,destination_account_id INTEGER,category_id INTEGER,
 note TEXT,raw_text TEXT,needs_review INTEGER,created_at INTEGER,affects_balance INTEGER,special_kind TEXT);
INSERT INTO accounts VALUES(1,'نقدي'),(2,'البنك');
INSERT INTO categories VALUES(1,'راتب','💼'),(2,'حوالة مستلمة','↙️'),(3,'هدية','🎁');
INSERT INTO transactions VALUES
(1,'INCOME',100,'ILS',1,NULL,1,'راتب',NULL,0,101,1,NULL),
(2,'INCOME',200,'ILS',1,NULL,2,'حوالة',NULL,0,102,1,NULL),
(3,'INCOME',350,'ILS',2,NULL,3,'هدية',NULL,0,103,0,NULL),
(4,'INCOME',900,'ILS',1,NULL,NULL,'دين',NULL,0,104,1,'DEBT'),
(5,'TRANSFER',9000,'ILS',1,2,NULL,'نقل',NULL,0,105,1,NULL),
(6,'EXPENSE',1000,'ILS',1,NULL,1,'شراء',NULL,0,106,1,NULL),
(7,'INCOME',800,'USD',1,NULL,2,'عملة أخرى',NULL,0,107,1,NULL),
(8,'INCOME',700,'ILS',1,NULL,2,'خارج الفترة',NULL,0,9999,1,NULL),
(9,'INCOME',999,'ILS',1,NULL,NULL,'غير مصنفة',NULL,1,108,1,NULL),
(10,'INCOME',500,'ILS',1,NULL,NULL,'مقسمة',NULL,0,109,1,NULL);
INSERT INTO transaction_splits VALUES(10,1,300,NULL),(10,2,200,NULL);
""")
for only, expected_ids, expected_sum in [(False, [10, 3, 1], 750), (True, [10, 2], 400)]:
    condition = ("AND c.name='حوالة مستلمة'" if only else "AND c.name!='حوالة مستلمة'")
    args = ("INCOME", "ILS", "100", "200")*2
    total = conn.execute(exact(total_parts,only), args).fetchone()[0]
    detail_sql = exact(detail_parts,only)
    items = conn.execute(detail_sql, args).fetchall()
    assert [x[0] for x in items] == expected_ids, (only, items)
    assert sum(x[16] for x in items) == total == expected_sum, (only, total, items)

assert "earnedIncomeCard.setOnClickListener" in ui
assert "receivedIncomeCard.setOnClickListener" in ui
assert "db.getIncomeTransactions(currency, startInclusive, endExclusive, receivedOnly)" in ui
print("IncomeDrilldownContract passed: detail totals match income/received, excluding debt, transfers, unclassified, wrong currency and dates.")
