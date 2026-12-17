import { setFrameRunner } from '@/shared/auth/renew';
import '@testing-library/jest-dom/vitest';
import { configure } from '@testing-library/react';

// jsdom lacks APIs that Ant Design uses for responsive layout and measuring.
if (!window.matchMedia) {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: (query: string): MediaQueryList => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: () => {},
      removeListener: () => {},
      addEventListener: () => {},
      removeEventListener: () => {},
      dispatchEvent: () => false,
    }),
  });
}

if (!('ResizeObserver' in window)) {
  class ResizeObserverStub {
    observe() {}
    unobserve() {}
    disconnect() {}
  }
  Object.defineProperty(window, 'ResizeObserver', { writable: true, value: ResizeObserverStub });
}

/*
 * jsdom computes styles by re-reading every stylesheet on each call, and antd injects hundreds of
 * them, so getByRole (which checks visibility) became very slow. jsdom has no layout anyway, so
 * decide visibility from inline styles plus antd's "*-hidden" classes: all that tests need.
 */
const HIDDEN_CLASS = /(^|\s)[\w-]+-hidden(\s|$)/;
window.getComputedStyle = ((elt: Element) => {
  const inline = (elt as HTMLElement).style ?? ({} as CSSStyleDeclaration);
  const hidden = typeof elt.className === 'string' && HIDDEN_CLASS.test(elt.className);
  const display = hidden ? 'none' : inline.display || 'block';
  const visibility = inline.visibility || 'visible';
  return new Proxy(inline, {
    get(target, prop) {
      if (prop === 'display') return display;
      if (prop === 'visibility') return visibility;
      if (prop === 'getPropertyValue') {
        return (name: string) =>
          name === 'display'
            ? display
            : name === 'visibility'
              ? visibility
              : (target.getPropertyValue?.(name) ?? '');
      }
      const value = Reflect.get(target, prop) as unknown;
      return typeof value === 'function'
        ? (value as (...args: unknown[]) => unknown).bind(target)
        : value;
    },
  });
}) as typeof window.getComputedStyle;

// Ant Design renders a lot in jsdom: allow findBy/waitFor more than the 1 s default.
configure({ asyncUtilTimeout: 8000 });

// jsdom does not load frames: silent token renewal answers "not signed in" unless a test says otherwise
setFrameRunner((url) =>
  Promise.resolve(
    new URLSearchParams({
      error: 'login_required',
      state: new URL(url).searchParams.get('state') ?? '',
    }),
  ),
);
