import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {matching,hiddenLine,creditPhoto,checkAnswer,linkURL} from '../src/scene-utils.mjs';
const read=(n)=>JSON.parse(fs.readFileSync(new URL('../public/baseline/'+n,import.meta.url)));
const {items,headwords,exercises,photos:count,version}=read('scenes.json'),photos=read('photos.json');
const androidDir=new URL('../../app/src/main/assets/scene_photos/',import.meta.url);
const androidManifest=JSON.parse(fs.readFileSync(new URL('manifest.json',androidDir)));
test('pinned Android baseline with unique exercise ids',()=>{assert.deepEqual([headwords,exercises],[819,846]);assert.equal(items.length,846);assert.equal(new Set(items.map(s=>s.id)).size,846)});
test('Chinese/English search and matching stage answer',()=>{const dog=matching(items,' 遛狗 ')[0].content;assert.equal(dog.phrase,'walk the dog');assert.ok(checkAnswer('Dog',dog,'first'));assert.ok(!checkAnswer('dog',dog,'second'));assert.ok(checkAnswer(' WALK   THE Dog ',dog,'second'))});
test('each baseline exercise obscures both stage answers',()=>{for(const {content:c} of items){for(const s of ['first','second']){assert.ok(hiddenLine(c,s).includes('________'),c.phrase+':'+s)}}});
test('wind sense, stage, and literal sentence must match the image',()=>{const w=matching(items,'wind').filter(x=>x.content.target==='wind');const m=w.find(x=>x.content.phrase==='strong wind').content;const v=w.find(x=>x.content.phrase==='wind the usb cable').content;assert.equal(creditPhoto(photos,m,'first').file,'wind_windsock.jpg');assert.equal(creditPhoto(photos,v,'first').file,'wind_coil_usb.jpg');assert.equal(creditPhoto(photos,{...m,first:'Different sentence'},'first'),undefined);assert.equal(creditPhoto(photos,v,'second'),undefined)});
test('external attributions are https only',()=>{assert.equal(linkURL('javascript:alert(1)'),undefined);assert.equal(linkURL('https://example.org/'), 'https://example.org/')});
test('Web exports the exact Android image bytes and credits',()=>{
  assert.equal(count,androidManifest.length);
  assert.equal(version,`android-${headwords}-${exercises}-${count}`);
  assert.deepEqual(photos,androidManifest);
  for(const {file} of photos){
    assert.deepEqual(fs.readFileSync(new URL('../public/baseline/photos/'+file,import.meta.url)),
      fs.readFileSync(new URL(file,androidDir)),file);
  }
});
test('P8 images match the correct round and never leak to unrelated contexts',()=>{
  const get=(phrase)=>items.find(x=>x.content.phrase===phrase).content;
  const generate=get('generate electricity'),indicate=get('indicate the direction'),link=get('link the two');
  assert.equal(creditPhoto(photos,generate,'first')?.file,'p8_solar_close.jpg');
  assert.equal(creditPhoto(photos,generate,'second')?.file,'p8_hydro_turbines.jpg');
  assert.equal(creditPhoto(photos,indicate,'first')?.file,'p8_exit_arrow.jpg');
  assert.equal(creditPhoto(photos,indicate,'second')?.file,'p8_compass_rose.jpg');
  assert.equal(creditPhoto(photos,link,'first')?.file,'p8_bridge_exterior.jpg');
  assert.equal(creditPhoto(photos,link,'second'),undefined);
  assert.equal(creditPhoto(photos,{...generate,first:'Wind turbines can generate electricity.'},'first'),undefined);
});
test('P10 uses separate cards for different contexts and never borrows an image for round two',()=>{
  const get=(phrase)=>items.find(x=>x.content.phrase===phrase).content;
  const departure=get('depart from'),grinder=get('grind coffee beans'),ticket=get('purchase a ticket');
  assert.equal(creditPhoto(photos,departure,'first')?.file,'p10_train_platform_six.jpg');
  assert.equal(creditPhoto(photos,departure,'second')?.file,'p10_terminal_two.jpg');
  assert.equal(creditPhoto(photos,grinder,'first')?.file,'p10_cafe_grinder_alt.jpg');
  assert.equal(creditPhoto(photos,grinder,'second')?.file,'p10_hand_grinder.jpg');
  assert.equal(creditPhoto(photos,ticket,'first')?.file,'p10_train_ticket_machine.jpg');
  assert.equal(creditPhoto(photos,ticket,'second'),undefined);
});
