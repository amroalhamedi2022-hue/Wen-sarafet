import subprocess as sp, xml.etree.ElementTree as ET, re,time,json,traceback,sqlite3
from pathlib import Path
P='app.wensarafet.tracker'; E=Path('evidence'); E.mkdir(exist_ok=True); R=[]
def adb(*a,check=True): return sp.run(['adb',*a],check=check,stdout=sp.PIPE,stderr=sp.STDOUT).stdout.decode('utf-8','replace')
def pause(t=.8): time.sleep(t)
def dump(name):
    adb('shell','uiautomator','dump','/sdcard/qa.xml')
    raw=adb('shell','cat','/sdcard/qa.xml'); root=ET.fromstring(raw); (E/(name+'.xml')).write_text(raw,encoding='utf-8')
    png=sp.check_output(['adb','exec-out','screencap','-p']); assert png[:8]==b'\x89PNG\r\n\x1a\n'; (E/(name+'.png')).write_bytes(png)
    return list(root.iter('node'))
def norm(s):return ' '.join(s.split())
def find(nodes,labels,contains=False):
    for n in nodes:
        for k in ('text','content-desc'):
            s=n.get(k,''); candidates=[norm(s),norm(s.split('\n')[-1])]
            for x in labels:
                if any(norm(x) in c if contains else norm(x)==c for c in candidates):return n
    return None
def click(n):
    assert n is not None,'target not found'; x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds',''))); assert x2>x1 and y2>y1
    adb('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));pause()
def choose(labels,name,scroll=False,contains=False):
    for i in range(7 if scroll else 1):
        n=find(dump(name+'_before_'+str(i)),labels,contains)
        if n is not None:click(n);return
        adb('shell','input','swipe','500','1900','500','650','400');pause()
    raise AssertionError('missing visible target: '+repr(labels))
def shown(labels,name,contains=False):
    assert find(dump(name),labels,contains) is not None,'expected visible '+repr(labels)
def go():
    adb('shell','am','force-stop',P); adb('shell','am','start','-W','-n',P+'/.MainActivity');pause(2)
def back():adb('shell','input','keyevent','4');pause()
def type_ascii(value):adb('shell','input','text',value);pause(.3)
def test(name,f):
    try:f();R.append([name,'PASS'])
    except Exception as ex:R.append([name,'FAIL_OR_BLOCKED',str(ex)]);traceback.print_exc()
def nav(labels,name,heading):
    go();choose(labels,name);shown(heading,name+'_actual_screen',True)
def open_settings():
    go();choose(['الإعدادات','Settings'],'open_settings',True);shown(['مظهر التطبيق','اللغة والخطوط','Language and fonts'],'settings_screen',True)
def snapshot(name):
    adb('shell','am','force-stop',P); pause()
    path='/data/user/0/'+P+'/databases/wen_sarafet.db'; dst=E/(name+'.db')
    payload=sp.check_output(['adb','exec-out','cat',path]);assert payload[:16]==b'SQLite format 3\0','cannot read app SQLite. No financial assert.'
    dst.write_bytes(payload)
    for ext in ('-wal','-shm'):
        try:
            if adb('shell','test','-f',path+ext,check=False)=='': 
                q=sp.run(['adb','exec-out','cat',path+ext],stdout=sp.PIPE,stderr=sp.DEVNULL)
                if q.returncode==0 and q.stdout:(E/(name+'.db'+ext)).write_bytes(q.stdout)
        except Exception:pass
    return sqlite3.connect(dst)
def seed_tx(note,amount,kind):
    go();choose(['+','إضافة عملية','Add transaction'],'add_'+note)
    shown(['إضافة عملية','Add transaction'],'tx_form_'+note)
    if kind=='INCOME':choose(['دخل'],'kind_'+note)
    nodes=dump('tx_fields_'+note); edit=[n for n in nodes if n.get('class')=='android.widget.EditText'];assert edit,'amount field missing'
    click(edit[0]);type_ascii(amount);back()
    choose(['ملاحظة اختيارية'],'note_'+note,True);type_ascii(note);back()
    choose(['حفظ العملية'],'save_'+note,True)
    pause(1);dump('after_save_'+note)
def financial():
    assert adb('shell','id').startswith('uid=0'), 'ADB root unavailable for SQLite independent assertion'
    before=snapshot('before_seed')
    initial=dict(before.execute('select id,balance_minor from accounts'));before.close()
    seed_tx('QA240IN','1000','INCOME');seed_tx('QA240OUT','120','EXPENSE')
    db=snapshot('after_seed');rows=db.execute("select type,amount_minor,account_id,category_id,note from transactions where note like 'QA240%' order by id").fetchall()
    assert [(r[0],r[1],r[4]) for r in rows]==[('INCOME',100000,'QA240IN'),('EXPENSE',12000,'QA240OUT')],rows
    balances=dict(db.execute('select id,balance_minor from accounts'));expected=dict(initial)
    for t,m,a,c,n in rows:expected[a]+=m if t=='INCOME' else -m
    assert balances==expected, (balances,expected)
    cat=db.execute('select name from categories where id=?',(rows[1][3],)).fetchone();assert cat;db.close()
    go();choose(['العمليات','Transactions'],'transactions_after_seed');shown(['QA240OUT'],'persisted_seed_in_ui',True)
    (E/'financial_assertion.json').write_text(json.dumps({'transactions':rows,'balances':balances,'category':cat[0]},ensure_ascii=False))
def person_and_split():
    go();choose(['الديون','Debts'],'debt_tab');choose(['الأشخاص'],'people',True,True);choose(['إضافة شخص'],'add_person',True,True)
    ed=[n for n in dump('person_form') if n.get('class')=='android.widget.EditText'];assert ed;click(ed[0]);type_ascii('QA240Person');back();choose(['إضافة'],'save_person')
    shown(['QA240Person'],'person_saved',True);back()
    db=snapshot('before_split');cat=db.execute("select c.name from transactions t join categories c on c.id=t.category_id where t.note='QA240OUT'").fetchone();assert cat;tx=db.execute('select count(*),sum(amount_minor) from transactions').fetchone();balances=db.execute('select id,balance_minor from accounts order by id').fetchall();db.close()
    go();choose(['التحليل','Analytics'],'analytics_for_split');choose([cat[0]],'category_to_split',True,True)
    choose(['تقسيم مصروف الفترة','Split period spending'],'split_entry',True)
    choose(['أنا','Me'],'me_check');choose(['QA240Person'],'person_check');choose(['عرض الحصص','Preview shares'],'preview_shares')
    shown(['مراجعة الحصص','Review shares'],'preview_screen');shown(['QA240Person'],'person_share_visible',True)
    choose(['رحّل الآن','Post now'],'post_now');pause(1);dump('after_post')
    db=snapshot('after_split');person=db.execute("select id from debt_people where name='QA240Person'").fetchone();assert person
    total=db.execute("select coalesce(sum(m.amount_minor),0) from debt_movements m join debts d on d.id=m.debt_id where d.person_id=? and m.kind='OPEN'",person).fetchone()[0]
    assert total==6000,total
    assert db.execute('select count(*),sum(amount_minor) from transactions').fetchone()==tx
    assert db.execute('select id,balance_minor from accounts order by id').fetchall()==balances
    assert db.execute('select count(*) from wen_category_split_batches').fetchone()[0]==1
    db.close();go();choose(['الديون','Debts'],'debts_after_split');shown(['QA240Person'],'debt_visible',True)
def lang():
    open_settings();choose(['اللغة والخطوط','Language and fonts'],'language_menu',True);nodes=dump('language_font_dialog')
    spin=[n for n in nodes if n.get('class')=='android.widget.Spinner'];assert len(spin)>=3,'three controls absent';click(spin[0]);choose(['English'],'language_dropdown');choose(['حفظ','Save'],'language_save');pause(2);go();shown(['Home','Transactions','Analytics'],'english_home');open_settings();choose(['Language and fonts','اللغة والخطوط'],'english_settings',True);shown(['Language and fonts'],'english_dialog')
def themes():
    open_settings();choose(['ثيمات HyperGet'],'themes_entry',True,True);labels=['HyperGet · Midnight','HyperGet · Frost','Light','Obsidian','Deep Ocean','Black','Light Gray']
    seen=set()
    for i in range(3):
        for n in dump('theme_menu_'+str(i)):
            if n.get('text'):seen.add(norm(n.get('text').replace('✓','')))
        adb('shell','input','swipe','500','1450','500','850','500');pause()
    assert all(x in seen for x in labels), 'theme list incomplete: '+str(seen)
    for theme in ['Black','Light']:
        open_settings();choose(['ثيمات HyperGet'],'theme_menu_'+theme,True,True);choose([theme],theme+'_pick',True)
        pause(2);go();dump(theme+'_home');open_settings();choose(['ثيمات HyperGet'],'theme_reopen_'+theme,True,True)
        assert any(norm(n.get('text',''))==theme+' ✓' for n in dump('theme_saved_'+theme)),'theme selection not persisted'
def main():
    adb('root',check=False);adb('wait-for-device')
    adb('shell','wm','size','1080x2408');adb('shell','wm','density','400');adb('logcat','-c')
    (E/'device.txt').write_text(adb('shell','getprop')+'\n'+adb('shell','wm','size')+adb('shell','wm','density'))
    out=adb('install','wen-2.4.apk');assert 'Success' in out,out
    pkg=adb('shell','dumpsys','package',P);(E/'package.txt').write_text(pkg);assert 'versionCode=49' in pkg and 'versionName=2.4' in pkg
    go();shown(['الرئيسية','Home'],'initial_home',True);R.append(['debug-resigned APK install/version/launch','PASS'])
    for labels,name,heading in [(['العمليات','Transactions'],'transactions',['بحث محلي وفلاتر','كل العمليات','Transactions this period']),(['الديون','Debts'],'debts',['دفتر الديون','أرصدة الديون']),(['التحليل','Analytics'],'analytics',['تحليل المصروفات','اختر عملة التحليل'])]: test(name,lambda l=labels,n=name,h=heading:nav(l,n,h))
    test('synthetic income/expense UI and SQLite balances',financial);test('category split with synthetic person and exact debt ledger assertion',person_and_split)
    test('theme_menu_and_black_light',themes);test('language_switch_and_font_controls',lang)
    for name in ('monthly posting/undo/idempotence','upgrade preservation','widgets','hold/lens/jank','human visual review'):R.append([name,'NOT_VERIFIED','Requires additional scenario-specific UI actions or screenshot review'])
try:main()
except Exception as e:R.append(['main','FAIL_OR_BLOCKED',str(e)]);traceback.print_exc()
finally:
    (E/'logcat.txt').write_text(adb('logcat','-d',check=False),encoding='utf-8');(E/'results.json').write_text(json.dumps(R,ensure_ascii=False,indent=2),encoding='utf-8');print(json.dumps(R,ensure_ascii=False,indent=2))
    if any(x[1]!='PASS' for x in R):raise SystemExit(1)
