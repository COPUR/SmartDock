import i18n from '@/lang';

export const shouldConfirmLoginNameChange = (
  userId: number | string | null | undefined,
  originalUserName: string,
  currentUserName: string
): boolean => userId != null && originalUserName !== currentUserName;

export const buildLoginNameChangeConfirmMessage = (originalUserName: string, currentUserName: string): string =>
  String(i18n.global.t('system.user.loginNameChangeConfirm', { originalUserName, currentUserName }));
