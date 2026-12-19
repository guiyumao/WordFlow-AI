"""Build the bundled offline vocabulary from the pinned ECDICT base CSV and its LICENSE."""
import csv, hashlib, json, re, sys
from pathlib import Path
from collections import defaultdict

ROOT=Path(__file__).resolve().parents[1]
OUT=ROOT/'app/src/main/assets/lexicon'
SEED=ROOT/'app/src/main/java/com/myapp/myapplication/data/local/db'
REV='39cfb9672c0906b63569e0453c2e6abfb9ab182a'
SHA='d1ecbdf9ee2b920afb6f430ca6b6bb9f559588cf0dff86e04bd255f9390843cc'
TARGET={'CET4':4500,'CET6':6000,'KAOYAN_1':6000,'KAOYAN_2':6000,'DAILY':3500,'IELTS':6000}
TAG={'CET4':'cet4','CET6':'cet6','KAOYAN_1':'ky','KAOYAN_2':'ky','DAILY':'','IELTS':'ielts'}

def seed():
    original=(SEED/'VocabularySeedData.java').read_text(encoding='utf8')
    words=dict(re.findall(r'long (w\w+) = insertWordWithDetails\(wordDao,\s*new WordEntity\("([^"]+)"',original))
    packs=defaultdict(set)
    for pack,key in re.findall(r'new PackWordEntity\("([^"]+)", (w\w+),',original):
        packs[pack].add(words[key])
    for line in (SEED/'LearnSeed.java').read_text(encoding='utf8').splitlines():
        if line.strip().startswith('{"'):
            row=re.findall(r'"([^"]*)"',line)
            for pack in row[5].split(): packs[pack].add(row[0])
    return packs

def meanings(r):
    result=[]
    for line in r['translation'].replace('\\r','').split('\\n'):
        line=' '.join(line.split()).strip()
        m=re.match(r'^([a-z.]+\.)\s*(.+)$',line)
        pos,body=m.groups() if m else ('',line)
        if not re.search('[一-鿿]',body) or body.startswith('['):continue
        if re.search(r'的(复数|现在分词|过去式|过去分词|比较级|最高级|第三人称单数)',body) and not pos:continue
        pos={'a.':'adj.','interj.':'int.'}.get(pos,pos)
        body=re.sub(r'[,;，；]\s*','；',body).strip('；')
        if len(body)>180 or '�' in body:continue
        if [pos,body] not in result:result.append([pos,body])
    if r['word']=='a':return [['art.','一；一个（用于辅音音素前）']]
    if r['word']=='the':return [['art.','这；那（用于特指）']]
    if r['word']=='I':return [['pron.','我']]
    if r['word']=='internet':return [['n.','互联网；因特网']]
    return result

def build(folder):
    path=folder/'ecdict.csv'
    assert hashlib.sha256(path.read_bytes()).hexdigest()==SHA
    packs=seed()
    original=set.union(*packs.values())
    rows={}
    with path.open(encoding='utf8',newline='') as f:
        for r in csv.DictReader(f):
            w=r['word']
            if not r['tag'] and w not in original and w!='I':continue
            if not re.fullmatch('[a-z]+|I',w) or (len(w)==1 and w not in ['a','I']):continue
            m=meanings(r)
            if not m:continue
            rank=int(r['frq'] or 0) or int(r['bnc'] or 0) or 0
            ipa=r['phonetic'].strip().replace('ә','ə').replace("'",'ˈ').replace(':','ː')
            if not ipa or re.search(r'[\t\r\n一-鿿]',ipa):ipa=''
            rows[w]=(rank,ipa,m,set(r['tag'].split()))
    assert original<=rows.keys(),original-rows.keys()
    def freq(w):return (rows[w][0] or 999999,w)
    common=sorted([w for w in rows if rows[w][0] and (rows[w][3]&{'gk','zk','cet4','cet6','ielts'} or w=='I')],key=freq)
    groups={}
    shared=packs['KAOYAN_1']|packs['KAOYAN_2']
    for pack,n in TARGET.items():
        tagged={w for w,r in rows.items() if TAG[pack] in r[3]}
        chosen=set(shared if pack.startswith('KAOYAN') else packs[pack])|tagged
        for w in common:
            if len(chosen)>=n:break
            chosen.add(w)
        assert len(chosen)==n
        groups[pack]=chosen
    assert groups['KAOYAN_1']==groups['KAOYAN_2']
    union=sorted(set.union(original,*groups.values()),key=freq)
    words=[[w,*rows[w][:3]] for w in union]
    links=[]
    stats={}
    for pack,chosen in groups.items():
        def kind(w):
            if TAG[pack] in rows[w][3]:return 'tag'
            if w in packs[pack]:return 'seed'
            return 'common'
        ordered=sorted(chosen,key=lambda w:(kind(w)!='tag',freq(w)))
        if pack=='IELTS':
            intro='academic campus lecture accommodation research survey evidence education technology environment pollution transport impact benefit address compromise feasible ambiguous subtle mitigate'.split()
            ordered.sort(key=lambda w:intro.index(w) if w in intro else len(intro))
        for i,w in enumerate(ordered):
            links.append([pack,w,kind(w),1+i//100])
        stats[pack]={'total':len(chosen),'tagged':sum(kind(w)=='tag' for w in chosen),
                     'ipa':sum(bool(rows[w][1]) for w in chosen)}
    OUT.mkdir(parents=True,exist_ok=True)
    for filename,records in [('words',words),('links',links)]:
        data=''.join(json.dumps(row,ensure_ascii=False,separators=(',',':'))+'\n' for row in records).encode()
        (OUT/(filename+'.jsonl')).write_bytes(data)
    (OUT/'LICENSE.txt').write_bytes((folder/'LICENSE').read_bytes())
    meta={'source':'https://github.com/skywind3000/ECDICT/tree/'+REV,'csv_sha256':SHA,'license':'MIT',
          'unique':len(union),'links':len(links),'senses_in_asset':sum(len(row[3]) for row in words),
          'packs':stats,'policy':'ECDICT 标签词与常用基础词，非官方考纲。日常英语按词频筛选。考研一、二共享选词，进度独立。'}
    (OUT/'manifest.json').write_text(json.dumps(meta,ensure_ascii=False,indent=2)+'\n',encoding='utf8')
    print(meta)

if __name__=='__main__':build(Path(sys.argv[1]))
