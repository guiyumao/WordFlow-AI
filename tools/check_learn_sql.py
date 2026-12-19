"""Exercise Room-generated Learn SQL against the exported schema, with no app data."""
from pathlib import Path
import json, re, sqlite3

root = Path(__file__).resolve().parents[1] / "app"
schema = json.loads(next((root / "schemas").rglob("14.json")).read_text(encoding="utf8"))
db = sqlite3.connect(":memory:")
for entity in schema["database"]["entities"]:
    table = entity["tableName"]
    for item in [entity, *entity.get("indices", [])]:
        db.execute(item["createSql"].replace("${TABLE_NAME}", table))

def insert(table, **values):
    for _, key, kind, required, default, _ in db.execute("pragma table_info("+table+")"):
        if required and default is None:
            values.setdefault(key, "" if kind=="TEXT" else 0)
    db.execute(f"INSERT INTO {table} ({','.join(values)}) VALUES ({','.join('?' for _ in values)})",list(values.values()))

def query(dao, prefix, **args):
    path=next((root/"build/generated/ap_generated_sources/debug").rglob(dao+"Dao_Impl.java"))
    text=path.read_text(encoding="utf8").split('final String _sql = "'+prefix,1)[1]
    sql=prefix+text.split('";',1)[0]
    names=re.findall(r'bind(?:Long|String)\(_argIndex, (\w+)\)',text)[:sql.count("?")]
    return db.execute(sql,[args[n] for n in names]).fetchall()

insert("vocabulary_pack",id="TEST",code="TEST")
for i,word,meaning in [(1,"transport","运输"),(2,"take","拿取"),(3,"test","待补充释义")]:
    insert("word",id=i,word=word,root_affix="trans- + port" if i==1 else "")
    insert("word_sense",id=i,word_id=i,meaning_zh=meaning,collocations_json='["take into account"]' if i==2 else "[]")
    insert("pack_word",id=i,pack_id="TEST",word_id=i)

def new():
    return query("UserWordProgress","SELECT word_id FROM (SELECT * FROM",packId="TEST",limit=10)

assert new()==[(1,),(2,)]
for term,word in [("transpo","transport"),("运输","transport"),("port","transport"),("take into account","take")]:
    rows=query("Word","WITH candidates",query=term,packId="",mode="all",pos="",cefr="",onlyWordbook=0,
               onlyFavorite=0,now=100,day=1,limit=10,offset=0)
    assert [r[1] for r in rows]==[word]
insert("study_event",id="park",event_type="LEARN_PARKED",resource_ref="TEST|1|运输",is_formal=0,idempotency_key="park")
def parked(pack):
    return query("StudyEvent","SELECT DISTINCT w.id",pack=pack)
assert parked("TEST")==[(1,)] and parked("OTHER")==[]
insert("user_word_progress",id="progress",word_id=1,pack_id="TEST",fsrs_state=1)
assert not parked("TEST") and new()==[(2,)]
insert("review_log",id="rating",progress_id="progress",reviewed_at=20,state_before=0,rating=2)
counts=query("UserWordProgress","SELECT min((SELECT COUNT",packId="TEST",startOfDay=1,now=25,newLimit=1,reviewLimit=10)
assert counts[0][0]==0 and counts[0][-1]==1, counts
assert db.execute("SELECT COUNT(*) FROM study_event WHERE is_formal=1").fetchone()[0]==0
print("PASS: Room 14 candidates, 4 dictionary searches, parked isolation, FSRS exclusion, quota and formal count")
