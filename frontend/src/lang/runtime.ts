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
  [LanguageEnum.zh_CN]: '中文',
  [LanguageEnum.en_US]: 'English',
  [LanguageEnum.tr_TR]: 'Türkçe'
};

export const HTML_LANG_MAP: Record<LanguageEnum, string> = {
  [LanguageEnum.zh_CN]: 'zh-CN',
  [LanguageEnum.en_US]: 'en-US',
  [LanguageEnum.tr_TR]: 'tr-TR'
};

const STORAGE_KEY = 'language';
let inMemoryLocale: LanguageEnum | null = null;

export function isSupportedLocale(value: unknown): value is LanguageEnum {
  return typeof value === 'string' && (SUPPORTED_LOCALES as readonly string[]).includes(value);
}

export function resolveLocale(value: unknown): LanguageEnum {
  if (isSupportedLocale(value)) return value;
  if (typeof value !== 'string') return DEFAULT_LOCALE;
  const normalized = value.trim().replace(/-/g, '_').toLowerCase();
  if (!normalized) return DEFAULT_LOCALE;
  if (normalized === 'zh_cn' || normalized.startsWith('zh')) return LanguageEnum.zh_CN;
  if (normalized === 'en_us' || normalized.startsWith('en')) return LanguageEnum.en_US;
  if (normalized === 'tr_tr' || normalized.startsWith('tr')) return LanguageEnum.tr_TR;
  return DEFAULT_LOCALE;
}

export function assertSupportedLocale(value: unknown): LanguageEnum {
  if (!isSupportedLocale(value)) {
    throw new Error(`Unsupported locale: ${String(value)}`);
  }
  return value;
}

function readStoredLocale(): string | null {
  try {
    if (typeof window !== 'undefined' && window.localStorage && typeof window.localStorage.getItem === 'function') {
      return window.localStorage.getItem(STORAGE_KEY);
    }
  } catch {
    // Ignore storage access errors in restricted or headless environments
  }
  return null;
}

function writeStoredLocale(locale: LanguageEnum): void {
  try {
    if (typeof window !== 'undefined' && window.localStorage && typeof window.localStorage.setItem === 'function') {
      window.localStorage.setItem(STORAGE_KEY, locale);
    }
  } catch {
    // Ignore storage write errors in restricted or headless environments
  }
}

export const getLanguage = (): LanguageEnum => {
  const stored = readStoredLocale();
  if (stored) {
    return resolveLocale(stored);
  }
  return inMemoryLocale ?? DEFAULT_LOCALE;
};

export const i18n = createI18n({
  globalInjection: true,
  allowComposition: true,
  legacy: false,
  locale: getLanguage(),
  fallbackLocale: DEFAULT_LOCALE,
  messages: {
    [LanguageEnum.zh_CN]: zh_CN,
    [LanguageEnum.en_US]: en_US,
    [LanguageEnum.tr_TR]: tr_TR
  }
});

export function applyLocale(locale: LanguageEnum): LanguageEnum {
  const valid = assertSupportedLocale(locale);
  inMemoryLocale = valid;
  if (i18n.global.locale.value !== valid) {
    i18n.global.locale.value = valid;
  }
  writeStoredLocale(valid);
  if (typeof document !== 'undefined' && document.documentElement) {
    document.documentElement.lang = HTML_LANG_MAP[valid];
  }
  return valid;
}

export function translate(key: string, params?: Record<string, unknown>): string {
  const fn = i18n.global.t as (k: string, p?: Record<string, unknown>) => string;
  return params ? fn(key, params) : fn(key);
}

export function resolveRouteTitle(title?: string): string {
  if (!title) return '';
  if (i18n.global.te(title)) {
    return translate(title);
  }
  const routeKey = `route.${title}`;
  if (i18n.global.te(routeKey)) {
    return translate(routeKey);
  }
  return title;
}

export type LanguageType = typeof zh_CN;
