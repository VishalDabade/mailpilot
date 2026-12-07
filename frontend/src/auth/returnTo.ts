/** Only same-app paths: blocks open redirects such as //evil.example and /auth/… loops. */
export function safeReturnTo(value: unknown): string {
  if (typeof value !== 'string' || !value.startsWith('/') || value.startsWith('//') || value.includes('/auth/')) {
    return '/';
  }
  return value;
}
