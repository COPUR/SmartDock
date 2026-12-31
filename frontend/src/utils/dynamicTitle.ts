import defaultSettings from '@/settings';
import { useSettingsStore } from '@/store/modules/settings';
import { resolveRouteTitle } from '@/lang';

/**
 * 动态修改标题
 */
export const useDynamicTitle = () => {
  const settingsStore = useSettingsStore();
  if (settingsStore.dynamicTitle) {
    const resolvedTitle = resolveRouteTitle(settingsStore.title);
    document.title = resolvedTitle ? resolvedTitle + ' - ' + import.meta.env.VITE_APP_TITLE : String(import.meta.env.VITE_APP_TITLE);
  } else {
    document.title = defaultSettings.title as string;
  }
};
