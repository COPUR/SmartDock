import { i18n } from './runtime';

export {
  DEFAULT_LOCALE,
  SUPPORTED_LOCALES,
  LANGUAGE_DISPLAY_NAMES,
  HTML_LANG_MAP,
  isSupportedLocale,
  resolveLocale,
  assertSupportedLocale,
  getLanguage,
  applyLocale,
  translate,
  resolveRouteTitle,
  i18n
} from './runtime';
export type { LanguageType } from './runtime';

export default i18n;
