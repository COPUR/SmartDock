// 自定义国际化配置
import { i18n } from '@/lang/runtime';

export {
  DEFAULT_LOCALE,
  HTML_LANG_MAP,
  LANGUAGE_DISPLAY_NAMES,
  SUPPORTED_LOCALES,
  applyLocale,
  assertSupportedLocale,
  getLanguage,
  isSupportedLocale,
  resolveLocale,
  resolveRouteTitle,
  translate
} from '@/lang/runtime';
export type { LanguageType } from '@/lang/runtime';

export default i18n;
