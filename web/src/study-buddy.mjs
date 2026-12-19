// Offline, read-only helper for the currently selected WordFlow lesson.
// Does not answer from general knowledge, perform network requests or write progress.
export const STUDY_BUDDY_LABEL = '离线学习教练';
export const STUDY_BUDDY_PROMPTS = [
  { label: '给个提示', question: '给个提示' },
  { label: '讲解当前场景', question: '讲解当前场景' },
  { label: '怎么复习', question: '怎么复习' },
];

const chooseLesson = '先打开一条场景练习，再来问这道题的提示或讲解。';
const tryAgain = '先看题面的中文句意，判断空格表示动作、人物还是事物。答完或主动查看答案后，我再讲解这道题。';
const safeHints = {
  first: '这一轮只填词头，不用把整条搭配写进去。用中文句意缩小范围，再检查空格前后的词，看需要什么词性。',
  second: '这一轮要填完整搭配。先找句子里的核心意思，再检查搭配中需要保留的小词，最后一起检查词序。',
};

function classify(question) {
  const q = typeof question === 'string' ? question.trim().slice(0, 180).toLowerCase() : '';
  // Route by what the learner is requesting, not arbitrary word content in the lesson.
  if (/提示|线索|卡住|hint\b|clue\b/.test(q)) return 'hint';
  if (/复习|巩固|记住|排程|到期|掌握|进度|统计|review\b|progress\b|stats\b/.test(q)) return 'review';
  if (/讲解|解析|解释|释义|意思|例句|翻译|答案|搭配|用法|explain\b|meaning\b|example\b|collocation\b|answer\b/.test(q)) return 'explain';
  return 'unsupported';
}

function getText(value) {
  return typeof value === 'string' ? value.trim() : '';
}

function formatReview(stats) {
  const counts = [
    ['已跟踪', stats?.tracked, '词'],
    ['已掌握', stats?.mastered, '词'],
    ['累计复习', stats?.total_reviews, '次'],
    ['待复习', stats?.due, '项'],
  ].filter(([, value]) => Number.isSafeInteger(value) && value >= 0)
    .map(([label, value, unit]) => `${label} ${value} ${unit}`);
  const status = counts.length
    ? `已载入的学习记录：${counts.join('，')}。`
    : '暂未取得学习统计，不按零次计算。';
  const plan = Number.isSafeInteger(stats?.due) && stats.due > 0
    ? '先处理待复习项目，再做新场景。'
    : '可以先遮住答案练两轮：回忆词头，再回忆完整搭配。仍卡住的内容，休息后隔一段时间重试。';
  return `${status}\n${plan} 这里不给自动排程，也不改写复习进度。`;
}

/**
 * Returns plain text, scoped to the lesson supplied by the caller. Until explicitly
 * unlocked, no curated scene field (including translations and tips) is interpolated:
 * those fields are authored content and any one of them can contain a solution.
 * @param {{question?:string,scene?:object|null,stage?:'first'|'second',blank?:'target'|'phrase',attempted?:boolean,stats?:object|null}} input
 * @returns {{intent:'hint'|'review'|'explain'|'unsupported',text:string}}
 */
export function studyBuddy(input = {}) {
  const { question, scene, stage, blank, attempted, stats } = input ?? {};
  const intent = classify(question);
  if (intent === 'review') return { intent, text: formatReview(stats) };
  if (intent === 'unsupported') return {
    intent,
    text: '我只按本页练习和已载入的学习记录回答，不是通用聊天模型。可以问：给个提示、讲解当前场景、或者怎么复习。',
  };

  const round = blank === 'phrase' || (blank !== 'target' && stage === 'second') ? 'second' : 'first';
  if (!scene || typeof scene !== 'object') return { intent, text: chooseLesson };
  if (attempted !== true) return { intent, text: intent === 'hint' ? safeHints[round] : tryAgain };

  // Callers may pass a Scene wrapper or its Content.
  const content = scene.content ?? scene;
  const target = getText(content.target);
  const phrase = getText(content.phrase);
  const meaning = getText(content.meaning);
  const example = getText(content[round]);
  const translation = getText(content[round === 'first' ? 'firstZh' : 'secondZh']);
  const tip = getText(content.tip);
  const heading = getText(content.scene);
  const answer = round === 'first' ? target : phrase;

  if (intent === 'hint') {
    return { intent, text: tip ? `本题学习提示：${tip}\n试着离开题面，再完整回忆一次。` : safeHints[round] };
  }
  const lines = [
    heading && `当前场景：${heading}`,
    answer && `本轮答案：${answer}`,
    phrase && phrase !== answer && `固定搭配：${phrase}`,
    meaning && `此处词义：${meaning}`,
    example && `本轮例句：${example}`,
    translation && `例句译文：${translation}`,
    tip && `用法提示：${tip}`,
  ].filter(Boolean);
  return { intent, text: lines.join('\n') || '这条练习的讲解资料暂不完整，可以换一个场景。' };
}
