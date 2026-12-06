import { areaOf, areaRoot } from './oidc';

/**
 * Only same-app paths: blocks open redirects such as //evil.example, /auth/… loops and jumps between
 * the tenant app and the platform console.
 */
export function safeReturnTo(value: unknown, area = areaOf()): string {
  const home = areaRoot(area);
  if (typeof value !== 'string' || !value.startsWith('/') || value.startsWith('//') || value.includes('/auth/')) {
    return home;
  }
  return areaOf(value) === area ? value : home;
}
