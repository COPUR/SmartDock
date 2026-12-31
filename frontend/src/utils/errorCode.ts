import { translate } from '@/lang/runtime';

const KNOWN_ERROR_CODES = new Set(['401', '403', '404']);

export function getErrorMessage(code: string | number | undefined): string {
  const key = code == null ? 'default' : String(code);
  const messageKey = KNOWN_ERROR_CODES.has(key) ? `shell.errorCode.${key}` : 'shell.errorCode.default';
  return translate(messageKey);
}

export const errorCode: Record<string, string> = new Proxy({} as Record<string, string>, {
  get(_target, prop: string | symbol) {
    if (typeof prop !== 'string') return undefined;
    if (prop === 'default') return getErrorMessage('default');
    if (KNOWN_ERROR_CODES.has(prop)) return getErrorMessage(prop);
    return undefined;
  }
});

export default errorCode;
