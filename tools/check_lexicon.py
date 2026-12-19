"""Check the actual APK resources, including pack membership and source provenance."""
import json, sys, zipfile
from collections import defaultdict, Counter
from pathlib import Path

with zipfile.ZipFile(sys.argv[1]) as apk:
    def asset(filename):
        data=apk.read('assets/lexicon/'+filename)
        assert data==(Path('app/src/main/assets/lexicon')/filename).read_bytes(),filename
        return data
    meta=json.loads(asset('manifest.json'))
    assert b'MIT License' in asset('LICENSE.txt')
    words=set()
    for w,rank,ipa,senses in map(json.loads,asset('words.jsonl').splitlines()):
        assert w and w.lower() not in words and senses and all(m.strip() for _,m in senses),w
        words.add(w.lower())
    packs=defaultdict(set)
    tags=Counter()
    for pack,w,source,unit in map(json.loads,asset('links.jsonl').splitlines()):
        assert w.lower() in words and w not in packs[pack] and unit==len(packs[pack])//100+1
        packs[pack].add(w)
        tags[pack]+=int(source=='tag')
    assert packs['KAOYAN_1']==packs['KAOYAN_2']
    assert len(words)==meta['unique']==8231 and sum(map(len,packs.values()))==meta['links']==32000
    assert {k:len(v) for k,v in packs.items()}==dict(CET4=4500,CET6=6000,KAOYAN_1=6000,KAOYAN_2=6000,DAILY=3500,IELTS=6000)
    assert all(tags[k]==meta['packs'][k]['tagged'] for k in packs)
    print('PASS: 8231 entries with definitions, 32000 memberships, six-book union',len(set.union(*packs.values())),dict(tags))
