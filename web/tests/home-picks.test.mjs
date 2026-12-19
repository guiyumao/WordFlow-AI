import test from 'node:test';
import assert from 'node:assert/strict';
import {homePicks} from '../src/home-picks.mjs';
const make=(target,phrase)=>({id:phrase,content:{target,phrase}});
test('home picks prefer real curated lessons and use distinct words',()=>{
  const items=[make('bread','slice the bread'),make('wind','strong wind'),make('wind','wind the usb cable'),make('dog','walk the dog')];
  assert.deepEqual(homePicks(items).map(it=>it.id),['walk the dog','wind the usb cable','slice the bread']);
});
test('home picks safely falls back without fabricated results',()=>{
  assert.deepEqual(homePicks([]),[]);
  assert.deepEqual(homePicks([make(' run ','run fast'),make('Run','run home')]).map(it=>it.id),['run fast']);
});
