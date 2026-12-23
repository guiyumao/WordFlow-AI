import test from 'node:test';
import assert from 'node:assert/strict';
import {isStaff,isLearner,landingFor} from '../src/admin-gate.mjs';

const PATHS=['/','/login','/admin','/learn'];
const MATRIX=[
  ['',['login','login','login','login']],
  ['student',['learn','learn','learn','learn']],
  ['content_editor',['admin','admin','admin','admin']],
  ['reviewer',['admin','admin','admin','admin']],
  ['admin',['admin','admin','admin','admin']],
  ['wizard',['denied','denied','denied','denied']],
];

test('four roles plus student, unknown role and guest across known paths',()=>{
  for(const [role,expected] of MATRIX){
    PATHS.forEach((path,i)=>assert.equal(landingFor(role,path),expected[i],`${role||'guest'} @ ${path}`));
    assert.equal(landingFor(role,'/no-such-page'),'not-found',`${role||'guest'} @ unknown`);
  }
});

test('only the three editorial roles are staff',()=>{
  assert.equal(isStaff('content_editor'),true);
  assert.equal(isStaff('reviewer'),true);
  assert.equal(isStaff('admin'),true);
  for(const role of ['student','wizard','','ADMINISTRATOR',undefined,null,0,{}])assert.equal(isStaff(role),false,String(role));
});

test('only student is a learner; staff and unknown roles never land in the learner portal',()=>{
  assert.equal(isLearner('student'),true);
  assert.equal(isLearner(' STUDENT '),true);
  for(const role of ['content_editor','reviewer','admin','wizard','',undefined,null,0,{}])assert.equal(isLearner(role),false,String(role));
  for(const role of ['content_editor','reviewer','admin','wizard','',undefined,null,0,{}]){
    for(const path of PATHS)assert.notEqual(landingFor(role,path),'learn',`${String(role)} @ ${path}`);
  }
});

test('missing, non-string and illegal roles never land in the admin console or learner portal',()=>{
  for(const role of [undefined,null,0,{},'superuser','ADMINISTRATOR','student ']){
    for(const path of PATHS){
      const outcome=landingFor(role,path);
      assert.notEqual(outcome,'admin',`${String(role)} @ ${path}`);
      assert.ok(['login','denied','learn'].includes(outcome),`${String(role)} @ ${path}`);
    }
  }
});

test('case, whitespace, trailing slash, query and hash are robust',()=>{
  assert.equal(landingFor(' ADMIN ','/ADMIN/?from=learn#top'),'admin');
  assert.equal(landingFor('Reviewer',' /LEARN/ '),'admin');
  assert.equal(landingFor('Content_Editor','/login/?next=/admin'),'admin');
  assert.equal(landingFor('','/LOGIN/?x=1'),'login');
  assert.equal(landingFor('STUDENT','/learn/?x=1'),'learn');
  assert.equal(landingFor('Student','/admin'),'learn');
  assert.equal(landingFor('admin','/Nope/'),'not-found');
  assert.equal(landingFor('admin','admin/'),'admin');
  assert.equal(landingFor('',''),'login');
  assert.equal(landingFor('admin',undefined),'admin');
});