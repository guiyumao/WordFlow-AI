/**
 * Licensed scene-photo catalogue + browse-category mapping for the learner portal.
 *
 * The ONLY image source is `/scene-photos/manifest.json`, a verbatim copy of
 * `app/src/main/assets/scene_photos/manifest.json` (93 Wikimedia Commons photos with
 * author, licence, licence URL, source URL and change notes).
 *
 * Matching rule (deliberately strict, so no scene ever borrows an unrelated picture):
 *  1. `manifest.phrase` must equal `scene.content.phrase` after whitespace/case normalisation.
 *  2. If the manifest has several entries for that exact phrase (e.g. "book a room" has a
 *     first-stage and a second-stage picture), the scene sentence (`content.first` /
 *     `content.second`) must equal one entry's `sentence` exactly.
 *  3. A phrase with exactly one manifest entry may use it without a sentence match.
 *  4. Everything else is a placeholder: no random picture, no guessed stage.
 *
 * The browse categories below are front-end labels only. They never alter scene data and
 * are derived from keywords in the published scene's own phrase / title / meaning.
 */

export interface SceneContentLike {
  target: string;
  phrase: string;
  meaning: string;
  scene: string;
  first: string;
  firstZh: string;
  second: string;
  secondZh: string;
  tip: string;
}

export interface PhotoCredit {
  phrase: string;
  stage: 'first' | 'second';
  sentence: string;
  file: string;
  caption: string;
  title: string;
  author: string;
  license: string;
  licenseUrl: string;
  source: string;
  changes: string;
}

export type PhotoReason =
  | 'matched_sentence'
  | 'matched_unique_phrase'
  | 'no_phrase'
  | 'ambiguous_phrase'
  | 'manifest_unavailable';

export interface PhotoMatch {
  photo: PhotoCredit | null;
  reason: PhotoReason;
}

export const PHOTO_DIR = '/scene-photos/';
export const MANIFEST_URL = PHOTO_DIR + 'manifest.json';

const FILE_PATTERN = /^[a-z0-9_]{1,64}\.jpg$/;

function normalize(value: unknown): string {
  return String(value ?? '')
    .normalize('NFKC')
    .replace(/’/g, "'")
    .trim()
    .toLowerCase()
    .replace(/\s+/g, ' ');
}

function validEntry(value: unknown): PhotoCredit | null {
  if (!value || typeof value !== 'object') return null;
  const v = value as Record<string, unknown>;
  const strings = ['phrase', 'stage', 'sentence', 'file', 'caption', 'title', 'author', 'license', 'licenseUrl', 'source', 'changes'];
  for (const key of strings) {
    if (typeof v[key] !== 'string' || !(v[key] as string).trim()) return null;
  }
  if (v.stage !== 'first' && v.stage !== 'second') return null;
  if (!FILE_PATTERN.test(v.file as string)) return null;
  if (!(v.source as string).startsWith('https://commons.wikimedia.org/wiki/File:')) return null;
  if (!(v.licenseUrl as string).startsWith('https://creativecommons.org/')) return null;
  return v as unknown as PhotoCredit;
}

let manifestPromise: Promise<PhotoCredit[]> | null = null;

/** Load and validate the photo manifest once per page session. */
export function loadManifest(): Promise<PhotoCredit[]> {
  if (!manifestPromise) {
    manifestPromise = fetch(MANIFEST_URL, {cache: 'no-cache'})
      .then(async response => {
        if (!response.ok) throw new Error(`场景图清单加载失败（HTTP ${response.status}）`);
        const raw: unknown = await response.json();
        if (!Array.isArray(raw)) throw new Error('场景图清单格式异常');
        return raw.map(validEntry).filter((item): item is PhotoCredit => item !== null);
      })
      .catch(error => {
        manifestPromise = null;
        throw error;
      });
  }
  return manifestPromise;
}

export function photoUrl(file: string): string {
  return PHOTO_DIR + encodeURIComponent(file);
}

/** Exact-phrase match with a strict sentence tie-breaker and explicit ambiguity fallback. */
export function matchScenePhoto(content: SceneContentLike, manifest: PhotoCredit[]): PhotoMatch {
  const phrase = normalize(content.phrase);
  if (!phrase) return {photo: null, reason: 'no_phrase'};
  const entries = manifest.filter(entry => normalize(entry.phrase) === phrase);
  if (!entries.length) return {photo: null, reason: 'no_phrase'};
  const exact = matchRoundPhoto(content, manifest, 'first').photo ?? matchRoundPhoto(content, manifest, 'second').photo;
  if (exact) return {photo: exact, reason: 'matched_sentence'};
  // Several licensed photos exist for one phrase but none matches either sentence:
  // refuse to guess which stage the scene means.
  return {photo: null, reason: 'ambiguous_phrase'};
}

/** Exact phrase, stage and sentence. No cross-round image fallback. */
export function matchRoundPhoto(content: SceneContentLike, manifest: PhotoCredit[], stage: 'first' | 'second'): PhotoMatch {
  const phrase = normalize(content.phrase);
  const sentence = normalize(content[stage]);
  if (!phrase || !sentence) return {photo: null, reason: 'no_phrase'};
  const exact = manifest.find(entry => entry.stage === stage && normalize(entry.phrase) === phrase && normalize(entry.sentence) === sentence);
  return exact ? {photo: exact, reason: 'matched_sentence'} : {photo: null, reason: 'no_phrase'};
}

export const SCENE_CATEGORIES = ['全部', '日常', '旅行', '校园', '职场', '自然', '文化', '其他'] as const;
export type SceneCategory = (typeof SCENE_CATEGORIES)[number];

type NamedCategory = Exclude<SceneCategory, '全部' | '其他'>;

/**
 * Deterministic keyword rules, evaluated top to bottom against
 * `phrase + scene title + meaning + target` (lower-cased). First hit wins; no hit → 其他.
 * Kept in sceneCatalog.ts so every view agrees on a scene's browse label.
 */
const CATEGORY_RULES: {category: NamedCategory; keywords: string[]}[] = [
  {
    category: '校园',
    keywords: ['library', 'reading room', 'dormitory', 'laboratory', 'research', 'chemistry', 'orchestra', 'student', 'campus', 'university', '图书馆', '宿舍', '实验室', '校园', '乐团', '学生'],
  },
  {
    category: '职场',
    keywords: ['meeting', 'warehouse', 'business', 'office', 'studio', 'bakery', 'interview', '会议', '仓库', '职场', '工作室', '面包', '生意'],
  },
  {
    category: '文化',
    keywords: ['art', 'cultural', 'tradition', 'museum', 'porcelain', 'lantern', 'festival', 'kandinsky', '艺术', '文化', '传统', '博物馆', '陶瓷', '灯笼', '节'],
  },
  {
    category: '自然',
    keywords: ['glacier', 'river', 'wind', 'environment', 'tree', 'crop', 'harvest', 'electricity', 'solar', 'hydro', 'turbine', 'weather', 'nature', 'mountain', 'altitude', '冰川', '河流', '风', '环境', '树', '庄稼', '电', '自然', '高原', '海拔'],
  },
  {
    category: '旅行',
    keywords: ['suitcase', 'hotel', 'book a room', 'ferry', 'pharmacy', 'passenger', 'seat', 'public transport', 'bus', 'metro', 'compass', 'direction', 'travel', 'trip', '旅行', '酒店', '药房', '行李', '渡轮', '公交', '地铁', '行李', '方向'],
  },
  {
    category: '日常',
    keywords: ['coffee', 'apple', 'fruit', 'bowl', 'pencil', 'keyboard', 'envelope', 'notebook', 'kettle', 'wallet', 'cable', 'scarf', 'knot', 'insulation', 'camera', 'bread', 'tea', 'shop', 'flowers', 'flower', 'bicycle', 'bike', 'dentist', '咖啡', '苹果', '水果', '铅笔', '键盘', '信封', '笔记本', '水壶', '钱包', '相机', '面包', '自行车', '牙医', '日常'],
  },
];

export function classifyScene(content: Pick<SceneContentLike, 'phrase' | 'scene' | 'meaning' | 'target'>): SceneCategory {
  const haystack = normalize([content.phrase, content.scene, content.meaning, content.target].join(' '));
  for (const rule of CATEGORY_RULES) {
    if (rule.keywords.some(keyword => haystack.includes(keyword))) return rule.category;
  }
  return '其他';
}

/** Promise-free helper for callers that already hold the manifest. */
export function findScenePhoto(content: SceneContentLike, manifest: PhotoCredit[] | null | undefined): PhotoMatch {
  if (!manifest) return {photo: null, reason: 'manifest_unavailable'};
  return matchScenePhoto(content, manifest);
}

/** Reason text shown in placeholders so the UI never blames the learner. */
export function photoReasonText(reason: PhotoReason): string {
  switch (reason) {
    case 'manifest_unavailable':
      return '场景图清单暂不可用';
    case 'ambiguous_phrase':
      return '暂无匹配授权图片（同搭配有多张图但例句不一致）';
    case 'no_phrase':
    default:
      return '暂无匹配授权图片';
  }
}
