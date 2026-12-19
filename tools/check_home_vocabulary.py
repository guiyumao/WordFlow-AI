"""Exercise the actual WordDao projection with isolated cross-pack fixtures."""
import sqlite3
import re
from pathlib import Path

source = next(Path("app/src/main").rglob("WordDao.java")).read_text(encoding="utf8")
query = "".join(re.findall(r'"([^"]*)"', source[source.index('@Query("WITH candidates'):]))
db = sqlite3.connect(":memory:")
db.row_factory = sqlite3.Row
db.executescript("""
CREATE TABLE word(id INTEGER, word TEXT, us_phonetic TEXT, cefr_level TEXT, frequency_rank INTEGER);
CREATE TABLE pack_word(pack_id TEXT, word_id INTEGER);
CREATE TABLE user_word_progress(pack_id TEXT,word_id INTEGER,is_in_wordbook INTEGER,
 is_favorite INTEGER,fsrs_state INTEGER,last_review_at INTEGER,due_at INTEGER,lapses INTEGER,mastery_level INTEGER);
CREATE TABLE word_sense(word_id INTEGER,pos TEXT,meaning_zh TEXT,sense_order INTEGER);
INSERT INTO word VALUES (1,'tree','','B1',1),(2,'leaf','','A1',2),(3,'sea','','A1',3);
INSERT INTO word_sense VALUES (1,'n.','树',1);
INSERT INTO pack_word VALUES ('A',1),('B',1),('A',2),('A',3);
INSERT INTO user_word_progress VALUES
 ('A',1,0,0,2,10,200,0,2),('B',1,1,1,3,30,100,3,1),('A',2,0,0,2,20,99,1,3);
""")

def rows(mode, **kw):
    args = dict(packId="", query="", pos="", cefr="", onlyWordbook=0,
                onlyFavorite=0, mode=mode, now=100, day=100, limit=31, offset=0)
    args.update(kw)
    return [(r["word"], r["pack_id"], r["is_favorite"]) for r in db.execute(query,args)]

tree = ("tree","B",1)
leaf = ("leaf","A",0)
assert rows("learned") == [tree,leaf]
assert rows("due") == [leaf,tree]
assert rows("due", now=99) == [leaf]
assert rows("due", now=98) == []
assert rows("weak") == [tree,leaf]
assert rows("weak",packId="A") == [leaf]
assert rows("daily",packId="A")[0] == leaf
assert rows("all",onlyWordbook=1) == [tree]
assert rows("all",onlyFavorite=1) == [tree]
assert rows("all",query="树",cefr="B1",pos="n.") == [("tree","A",0)]
assert rows("all",offset=1,limit=1) == [leaf]
assert len(rows("all")) == 3
print("12 SQLite assertions passed")

source = next(Path("app/src/main").rglob("UserWordProgressDao.java")).read_text(encoding="utf8")
parts = {name: "".join(re.findall(r'"([^"]*)"', value))
         for name, value in re.findall(r'String (\w+) = ([^;]+);',source)}
statement = source.split('@Query("SELECT min((',1)[1].split('\n    LiveData<DailyQueueCounts>',1)[0].rstrip()[:-2]
statement = '"SELECT min((' + statement + '"'
sql = "".join(literal or parts.get(key, "") for literal,key in
              re.findall(r'"([^"]*)"|([A-Z_]+)',statement))
db.executescript("""
ALTER TABLE pack_word ADD importance INTEGER;
ALTER TABLE pack_word ADD id INTEGER;
ALTER TABLE user_word_progress ADD id INTEGER;
UPDATE user_word_progress SET id=rowid;
CREATE TABLE review_log(progress_id INTEGER, reviewed_at INTEGER, voided_at INTEGER, state_before INTEGER);
INSERT INTO review_log VALUES (1,110,0,0),(1,115,0,0),(2,111,0,2),(3,99,0,2),(3,113,1,2),(3,117,0,1);
""")

def progress(pack, limit=10):
    return db.execute(sql, dict(packId=pack,newLimit=limit,reviewLimit=limit,now=120,startOfDay=100)).fetchone()

assert progress("A")["goalDone"] == 1
assert progress("A")["ratedToday"] == 4
assert progress("B")["goalDone"] == 1
assert progress("C")["goalDone"] == 0
db.execute("INSERT INTO review_log VALUES (3,120,0,2)")
assert progress("A")["goalDone"] == 2
assert progress("A",0)["goalDone"] == 0
print("6 daily goal assertions passed")
