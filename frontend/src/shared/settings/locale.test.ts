import dayjs from 'dayjs';
import { afterEach, describe, expect, it } from 'vitest';
import { antdLocaleFor, applyDayjsLocale, DEFAULT_ANTD_LOCALE } from './locale';

afterEach(() => {
  applyDayjsLocale(null);
});

describe('company language', () => {
  it('picks Ant Design texts for the language, English (UK) otherwise', () => {
    expect(antdLocaleFor('hi-IN').Empty?.description).toBe('कोई आकड़ा उपलब्ध नहीं है');
    expect(antdLocaleFor('en-US').locale).toBe('en');
    expect(antdLocaleFor('en-IN')).toBe(DEFAULT_ANTD_LOCALE);
    expect(antdLocaleFor('fr-FR')).toBe(DEFAULT_ANTD_LOCALE);
    expect(antdLocaleFor(null)).toBe(DEFAULT_ANTD_LOCALE);
  });

  it('switches dayjs month names and back', () => {
    applyDayjsLocale('hi-IN');
    expect(dayjs('2026-04-09').format('MMMM')).toBe('अप्रैल');
    applyDayjsLocale(null);
    expect(dayjs.locale()).toBe('en-gb');
    expect(dayjs('2026-04-09').format('MMMM')).toBe('April');
  });
});
