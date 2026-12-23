import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { createHash } from 'node:crypto';
import ts from 'typescript';
const dir = new URL('../public/scene-photos/', import.meta.url);
const android = new URL('../../app/src/main/assets/scene_photos/', import.meta.url);
const raw = readFileSync(new URL('manifest.json', dir));
const rows = JSON.parse(raw);
const lessons = new Map();
for (const file of ['memory_lessons','learn_phrases','scene_photo_lessons','scene_cloud_lessons']) {
  for(const row of JSON.parse(readFileSync(new URL('../../app/src/main/res/raw/'+file+'.json', import.meta.url)))) {
    if (!lessons.has(row.phrase)) lessons.set(row.phrase,row);
  }
}
const source = readFileSync(new URL('../src/sceneCatalog.ts', import.meta.url), 'utf8');
const js = ts.transpileModule(source, {compilerOptions:{module:ts.ModuleKind.ESNext,target:ts.ScriptTarget.ES2022}}).outputText;
const {matchRoundPhoto,matchScenePhoto} = await import('data:text/javascript;base64,'+Buffer.from(js).toString('base64'));
test('93 photos, 80 headwords, byte-identical native/Web files and attribution', () => {
 assert.deepEqual(raw,readFileSync(new URL('manifest.json',android)));
 assert.equal(rows.length,93);
 assert.equal(new Set(rows.map(e=>e.file)).size,93);
 assert.equal(new Set(rows.map(e=>lessons.get(e.phrase).target)).size,80);
 assert.equal(readdirSync(dir).filter(p=>p.endsWith('.jpg')).length,93);
 const credits=readFileSync(new URL('ATTRIBUTION.md',dir),'utf8');
 const hashes=new Set();
 for(const e of rows) {
  const b=readFileSync(new URL(e.file,dir));
  assert.deepEqual(b,readFileSync(new URL(e.file,android)));
  hashes.add(createHash('sha256').update(b).digest('hex'));
  assert.ok(credits.includes(e.file) && credits.includes(e.source));
  assert.equal(matchRoundPhoto(lessons.get(e.phrase),rows,e.stage).photo.file,e.file);
 }
 assert.equal(hashes.size,93);
});
test('station vs airport stages; no station photo on exhibition admission',()=>{
 const f=(phrase,round)=>matchRoundPhoto(lessons.get(phrase),rows,round).photo?.file;
 assert.equal(f('depart from','first'),'p10_train_platform_six.jpg');
 assert.equal(f('depart from','second'),'p10_terminal_two.jpg');
 assert.equal(f('purchase a ticket','first'),'p10_train_ticket_machine.jpg');
 assert.equal(f('purchase a ticket','second'),undefined);
 assert.equal(matchScenePhoto({...lessons.get('purchase a ticket'), first:'Changed context',second:'Changed context'},rows).photo,null);
});
