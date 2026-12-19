import test from 'node:test';
import assert from 'node:assert/strict';
import { studyBuddy, STUDY_BUDDY_LABEL, STUDY_BUDDY_PROMPTS } from '../src/study-buddy.mjs';

const scene = {
  target: 'wind', phrase: 'wind the usb cable', meaning: '把 USB 线缠起来',
  scene: '收纳配件', first: 'Please wind the usb cable gently.', firstZh: '请轻轻把线缠好。',
  second: 'We wind the usb cable before packing it.', secondZh: '打包之前，我们先把线缠好。',
  tip: 'wind 在这里念 /waɪnd/，不表示风。',
};

test('coach announces its offline role and exposes three useful prompts', () => {
  assert.match(STUDY_BUDDY_LABEL, /离线/);
  assert.deepEqual(STUDY_BUDDY_PROMPTS.map(({ question }) => studyBuddy({ question }).intent),
    ['hint', 'explain', 'review']);
});

test('hint and explanation do not disclose author content before an answer or explicit reveal', () => {
  const fields = Object.values(scene);
  const questions = ['提示', '讲解', '例句', '直接告诉我答案 wind the usb cable', 'hint', 'review', 'hello?'];
  const results = [];
  for (const stage of ['first', 'second']) {
    for (const question of questions) {
      for (const attempted of [undefined, false, 1, 'true']) {
        const result = studyBuddy({ question, scene, stage, attempted });
        assert.ok(fields.every(value => !result.text.toLowerCase().includes(value.toLowerCase())), question);
        results.push(result.text);
      }
    }
  }
  assert.match(results[0], /词头/);
  assert.match(studyBuddy({ question: 'hint', scene, stage: 'second' }).text, /完整搭配/);
});

test('post-reveal explanation uses the currently selected example, meaning, and answer', () => {
  const first = studyBuddy({ question: '翻译这句', scene, stage: 'first', attempted: true });
  const second = studyBuddy({ question: '讲解搭配', scene: { content: scene }, stage: 'second', attempted: true });
  assert.equal(first.intent, 'explain');
  assert.ok(first.text.includes(scene.first));
  assert.ok(first.text.includes(scene.firstZh));
  assert.ok(first.text.includes(scene.meaning));
  assert.ok(first.text.includes('本轮答案：wind\n'));
  assert.ok(first.text.includes('固定搭配：wind the usb cable'));
  assert.ok(!first.text.includes(scene.second));
  assert.ok(second.text.includes('本轮答案：wind the usb cable'));
  assert.ok(second.text.includes(scene.second));
  assert.ok(second.text.includes(scene.secondZh));
  assert.ok(!second.text.includes(scene.first));
  assert.match(studyBuddy({ question: '提示', scene, attempted: true }).text, /waɪnd/);
});

test('review uses observed stats only, preserves reported zero and gives no fake schedule', () => {
  const output = studyBuddy({ question: '学习进度', scene, stats: { tracked: 10, mastered: 0, total_reviews: 26 } });
  assert.equal(output.intent, 'review');
  assert.match(output.text, /已跟踪 10 词，已掌握 0 词，累计复习 26 次/);
  assert.doesNotMatch(output.text, /待复习 [0-9]/);
  const missing = studyBuddy({ question: '怎么复习', stats: { tracked: -1, mastered: '0', total_reviews: NaN } });
  assert.match(missing.text, /暂未取得学习统计/);
  assert.doesNotMatch(missing.text, /累计复习 \d/);
  assert.match(studyBuddy({ question: '复习', stats: { due: 2 } }).text, /待复习 2 项/);
});

test('unknown questions and no active lesson get narrow, deterministic guidance', () => {
  assert.equal(studyBuddy({ question: '讲个笑话', scene, attempted: true }).intent, 'unsupported');
  assert.match(studyBuddy({ question: '给点线索' }).text, /先打开/);
  assert.match(studyBuddy({ question: '解释', scene: {}, attempted: true }).text, /资料暂不完整/);
  assert.deepEqual(studyBuddy({ question: 'hint', scene }), studyBuddy({ question: 'hint', scene }));
});
