/** Lightweight ripple feedback for primary buttons (skipped under reduced motion). */
import type {Directive} from 'vue';

const handlers = new WeakMap<HTMLElement, (event: PointerEvent) => void>();

function reducedMotion(): boolean {
  return typeof window !== 'undefined' && typeof window.matchMedia === 'function'
    && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

export const ripple: Directive<HTMLElement> = {
  mounted(el) {
    el.classList.add('wf-ripple-host');
    const handler = (event: PointerEvent): void => {
      if (reducedMotion() || event.button !== 0) return;
      const rect = el.getBoundingClientRect();
      const size = Math.max(rect.width, rect.height) * 2;
      const span = document.createElement('span');
      span.className = 'wf-ripple';
      span.style.width = `${size}px`;
      span.style.height = `${size}px`;
      span.style.left = `${event.clientX - rect.left - size / 2}px`;
      span.style.top = `${event.clientY - rect.top - size / 2}px`;
      el.appendChild(span);
      window.setTimeout(() => span.remove(), 520);
    };
    handlers.set(el, handler);
    el.addEventListener('pointerdown', handler);
  },
  unmounted(el) {
    const handler = handlers.get(el);
    if (handler) el.removeEventListener('pointerdown', handler);
    handlers.delete(el);
  },
};
