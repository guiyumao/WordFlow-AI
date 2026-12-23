/** Small pure formatting helpers shared by the learner views. */

export function formatTime(ms: number, tz?: string): string {
  if (!ms) return '—';
  try {
    return new Intl.DateTimeFormat('zh-CN', {
      month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false,
      ...(tz ? {timeZone: tz} : {}),
    }).format(new Date(ms));
  } catch {
    return '—';
  }
}

export function formatDateTime(isoOrMs: string | number): string {
  if (!isoOrMs) return '—';
  const date = typeof isoOrMs === 'number' ? new Date(isoOrMs) : new Date(isoOrMs);
  if (Number.isNaN(date.getTime())) return typeof isoOrMs === 'string' ? isoOrMs : '—';
  try {
    return new Intl.DateTimeFormat('zh-CN', {month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false}).format(date);
  } catch {
    return date.toLocaleString();
  }
}

export function platformName(platform?: string): string {
  if (platform === 'android') return '安卓';
  if (platform === 'web') return '网页';
  if (platform === 'other') return '其他';
  return '未知';
}

export function independentCount(event: {first_independent: boolean; second_independent: boolean}): number {
  return (event.first_independent ? 1 : 0) + (event.second_independent ? 1 : 0);
}

/** Same normalisation the legacy scene practice used, so history keys stay stable. */
export function normalizeAnswer(value: string): string {
  return (value || '')
    .trim()
    .toLowerCase()
    .replace(/’/g, "'")
    .replace(/\s+/g, ' ')
    .replace(/[.!?。！？]+$/g, '')
    .trim();
}

export function sceneKey(target: string, phrase: string): string {
  return `${normalizeAnswer(target)}|${normalizeAnswer(phrase)}`.slice(0, 128);
}

export function formatInterval(days: number): string {
  if (!Number.isFinite(days) || days <= 0) return '—';
  if (days < 1 / 24) return `${Math.max(1, Math.round(days * 24 * 60))} 分钟`;
  if (days < 1) return `${Math.round(days * 24)} 小时`;
  return `${days < 10 ? Number(days.toFixed(1)) : Math.round(days)} 天`;
}

export function greetingFor(hour: number): string {
  if (hour < 5) return '夜深了';
  if (hour < 11) return '早上好';
  if (hour < 14) return '中午好';
  if (hour < 18) return '下午好';
  return '晚上好';
}

/** Deterministic shuffle so options do not jump between re-renders. */
export function seededShuffle<T>(items: T[], seed: number): T[] {
  const list = [...items];
  let state = (seed >>> 0) || 1;
  const next = (): number => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
  for (let i = list.length - 1; i > 0; i--) {
    const j = Math.floor(next() * (i + 1));
    [list[i], list[j]] = [list[j], list[i]];
  }
  return list;
}
