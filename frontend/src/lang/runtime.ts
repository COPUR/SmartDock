import { tt as ttPhrase } from './tt';
import { createI18n } from 'vue-i18n';

import { LanguageEnum } from '@/enums/LanguageEnum';
import zh_CN from '@/lang/zh_CN';
import en_US from '@/lang/en_US';
import tr_TR from '@/lang/tr_TR';

export const DEFAULT_LOCALE: LanguageEnum = LanguageEnum.zh_CN;

export const SUPPORTED_LOCALES: readonly LanguageEnum[] = [
  LanguageEnum.zh_CN,
  LanguageEnum.en_US,
  LanguageEnum.tr_TR
] as const;

export const LANGUAGE_DISPLAY_NAMES: Record<LanguageEnum, string> = {
  [LanguageEnum.zh_CN]: '简体中文',
  [LanguageEnum.en_US]: 'English',
  [LanguageEnum.tr_TR]: 'Türkçe'
};

export const HTML_LANG_MAP: Record<LanguageEnum, string> = {
  [LanguageEnum.zh_CN]: 'zh-CN',
  [LanguageEnum.en_US]: 'en-US',
  [LanguageEnum.tr_TR]: 'tr-TR'
};

const BCP47_TO_LOCALE: Record<string, LanguageEnum> = {
  zh: LanguageEnum.zh_CN,
  'zh-cn': LanguageEnum.zh_CN,
  zh_cn: LanguageEnum.zh_CN,
  en: LanguageEnum.en_US,
  'en-us': LanguageEnum.en_US,
  en_us: LanguageEnum.en_US,
  tr: LanguageEnum.tr_TR,
  'tr-tr': LanguageEnum.tr_TR,
  tr_tr: LanguageEnum.tr_TR
};

export const isSupportedLocale = (raw: unknown): raw is LanguageEnum => {
  return typeof raw === 'string' && (SUPPORTED_LOCALES as readonly string[]).includes(raw);
};

export const resolveLocale = (raw: unknown): LanguageEnum => {
  if (typeof raw !== 'string') return DEFAULT_LOCALE;
  const trimmed = raw.trim();
  if (!trimmed) return DEFAULT_LOCALE;
  if (isSupportedLocale(trimmed)) return trimmed;
  const normalized = trimmed.toLowerCase();
  const exact = BCP47_TO_LOCALE[normalized];
  if (exact) return exact;
  const prefix = normalized.split(/[-_]/)[0];
  if (prefix === 'zh') return LanguageEnum.zh_CN;
  if (prefix === 'en') return LanguageEnum.en_US;
  if (prefix === 'tr') return LanguageEnum.tr_TR;
  return DEFAULT_LOCALE;
};

export const assertSupportedLocale = (raw: unknown): LanguageEnum => {
  if (typeof raw !== 'string' || !raw.trim()) {
    throw new Error('Unsupported locale: expected a non-empty locale code (zh_CN, en_US, or tr_TR)');
  }
  const trimmed = raw.trim();
  if (isSupportedLocale(trimmed)) {
    return trimmed;
  }
  const mapped = BCP47_TO_LOCALE[trimmed.toLowerCase()];
  if (mapped) {
    return mapped;
  }
  const prefix = trimmed.toLowerCase().split(/[-_]/)[0];
  if (prefix === 'zh') return LanguageEnum.zh_CN;
  if (prefix === 'en') return LanguageEnum.en_US;
  if (prefix === 'tr') return LanguageEnum.tr_TR;
  throw new Error(`Unsupported locale: "${trimmed}" (supported: ${SUPPORTED_LOCALES.join(', ')})`);
};

/**
 * 获取当前语言（兼容无 localStorage 的测试 / 隐私模式环境）
 */
let inMemoryLocale: LanguageEnum | null = null;

export const getLanguage = (): LanguageEnum => {
  try {
    if (typeof localStorage !== 'undefined' && typeof localStorage.getItem === 'function') {
      const stored = localStorage.getItem('language');
      if (stored) {
        return resolveLocale(stored);
      }
    }
  } catch {
    // 隐私模式或测试环境无法读取存储时回落默认语言
  }
  return inMemoryLocale ?? DEFAULT_LOCALE;
};

const syncDocumentLang = (locale: LanguageEnum): void => {
  if (typeof document !== 'undefined' && document.documentElement) {
    document.documentElement.setAttribute('lang', HTML_LANG_MAP[locale]);
  }
};

const initialLocale = getLanguage();

export const i18n = createI18n({
  globalInjection: true,
  allowComposition: true,
  legacy: false,
  locale: initialLocale,
  fallbackLocale: DEFAULT_LOCALE,
  messages: {
    zh_CN,
    en_US,
    tr_TR
  }
});

syncDocumentLang(initialLocale);

export const applyLocale = (nextLocale: string): LanguageEnum => {
  const valid = assertSupportedLocale(nextLocale);
  inMemoryLocale = valid;
  if (i18n.global.locale.value !== valid) {
    i18n.global.locale.value = valid;
  }
  syncDocumentLang(valid);
  try {
    if (typeof localStorage !== 'undefined' && typeof localStorage.setItem === 'function') {
      localStorage.setItem('language', valid);
    }
  } catch {
    // Storage may be unavailable (privacy mode or headless tests); locale still applies in memory.
  }
  return valid;
};

export const translate = (key: string, params?: Record<string, unknown>): string => {
  return params ? String(i18n.global.t(key, params)) : String(i18n.global.t(key));
};

export const resolveRouteTitle = (rawTitle: string | undefined): string => {
  if (!rawTitle) return '';
  if (i18n.global.te(rawTitle)) {
    return translate(rawTitle);
  }
  const phrase = ttPhrase(rawTitle);
  if (phrase !== rawTitle) return phrase;
  const routeKey = `route.${rawTitle}`;
  if (i18n.global.te(routeKey)) {
    return translate(routeKey);
  }
  return rawTitle;
};

export type LanguageType = typeof zh_CN;
