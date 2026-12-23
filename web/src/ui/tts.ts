/** Browser speechSynthesis wrapper. Never reports success unless the browser accepted it. */

export interface SpeakOptions {
  lang?: string;
  rate?: number;
  onStart?: () => void;
  onEnd?: () => void;
  onError?: (message: string) => void;
}

export function canSpeak(): boolean {
  return typeof window !== 'undefined' && 'speechSynthesis' in window && typeof SpeechSynthesisUtterance !== 'undefined';
}

export function stopSpeaking(): void {
  try {
    if (typeof window !== 'undefined' && 'speechSynthesis' in window) window.speechSynthesis.cancel();
  } catch {/* ignore */}
}

export function speak(text: string, options: SpeakOptions = {}): boolean {
  if (!text.trim()) {
    options.onError?.('没有可朗读的文本。');
    return false;
  }
  if (!canSpeak()) {
    options.onError?.('当前浏览器不支持语音朗读（speechSynthesis），请使用系统朗读或稍后再试。');
    return false;
  }
  try {
    const synth = window.speechSynthesis;
    const utterance = new SpeechSynthesisUtterance(text);
    utterance.lang = options.lang || 'en-US';
    utterance.rate = options.rate ?? 0.95;
    let finished = false;
    let guard = 0;
    const finish = (): void => {
      if (finished) return;
      finished = true;
      window.clearTimeout(guard);
      options.onEnd?.();
    };
    utterance.onstart = () => options.onStart?.();
    utterance.onend = finish;
    utterance.onerror = event => {
      if (finished) return;
      finished = true;
      window.clearTimeout(guard);
      const reason = (event as SpeechSynthesisErrorEvent).error;
      const message = reason === 'not-allowed'
        ? '浏览器拦截了朗读，请再次点击播放按钮。'
        : reason === 'language-unavailable' || reason === 'voice-unavailable'
          ? '系统没有可用的英文语音，朗读失败。'
          : '朗读失败，请检查系统语音设置。';
      options.onError?.(message);
      options.onEnd?.();
    };
    synth.cancel();
    synth.speak(utterance);
    // Some headless/embedded browsers never fire onend; release the UI after 20s.
    guard = window.setTimeout(finish, 20000);
    return true;
  } catch {
    options.onError?.('朗读初始化失败，请检查浏览器语音设置。');
    return false;
  }
}
