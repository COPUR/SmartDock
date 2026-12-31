import { i18n } from './runtime';
import { PHRASES_EN, PHRASES_TR } from './phrases';

/**
 * Translate an upstream Chinese UI phrase for the active locale.
 * Reactive: reads the i18n locale, so templates re-render on language change.
 * Falls back to the source text when no translation exists.
 */
export const tt = (text: string | null | undefined): string => {
  if (text == null) return '';
  const src = String(text);
  const locale = String(i18n.global.locale.value);
  const key = src.trim();
  let hit: string | undefined;
  if (locale === 'tr_TR') hit = PHRASES_TR[key];
  else if (locale === 'en_US') hit = PHRASES_EN[key];
  if (hit == null) return src;
  const lead = src.slice(0, src.indexOf(key[0]) >= 0 ? src.indexOf(key) : 0);
  return lead + hit + src.slice(lead.length + key.length);
};

export default tt;
