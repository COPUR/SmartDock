import fs from 'node:fs';

export const HAN_CHAR_RE = /[\u3400-\u4DBF\u4E00-\u9FFF\uF900-\uFAFF]/;

export interface HardcodedHanFinding {
  file: string;
  line: number;
  snippet: string;
}

export interface LocaleParityReport {
  missingByLocale: Record<string, string[]>;
  emptyByLocale: Record<string, string[]>;
}

/**
 * Complete SMD-17 scoped frontend files guarded against unexternalized Han UI literals:
 * static entry HTML, router, request/error/title utilities, authentication pages,
 * layout chrome, shared shell components, and core system administration views.
 */
export const SMD17_LOCALIZED_SCOPE_FILES: readonly string[] = [
  'index.html',
  'html/ie.html',
  'src/router/index.ts',
  'src/utils/errorCode.ts',
  'src/utils/request.ts',
  'src/utils/dynamicTitle.ts',
  'src/views/login.vue',
  'src/views/login/components/LoginScene.vue',
  'src/views/login/components/LoginForm.vue',
  'src/views/login/components/ForgotPwdDialog.vue',
  'src/views/register.vue',
  'src/components/AgreementCheckbox/index.vue',
  'src/components/AppearanceDrawer/index.vue',
  'src/components/LangSelect/index.vue',
  'src/components/UserMenu/index.vue',
  'src/components/Breadcrumb/index.vue',
  'src/components/TopNav/index.vue',
  'src/components/RightToolbar/index.vue',
  'src/components/OperationsPageHeader/index.vue',
  'src/components/ListState/index.vue',
  'src/components/MobileRowList/index.vue',
  'src/composables/useAccountMenu.ts',
  'src/layout/index.vue',
  'src/layout/components/AppMain.vue',
  'src/layout/components/Navbar.vue',
  'src/layout/components/Settings/index.vue',
  'src/layout/components/TagsView/index.vue',
  'src/layout/components/TopBar/index.vue',
  'src/layout/components/TopBar/search.vue',
  'src/layout/components/Sidebar/BrandRow.vue',
  'src/layout/components/Sidebar/Logo.vue',
  'src/layout/components/Sidebar/SidebarItem.vue',
  'src/layout/components/Sidebar/UserRow.vue',
  'src/layout/components/notice/index.vue',
  'src/views/system/config/index.vue',
  'src/views/system/role/index.vue',
  'src/views/system/role/authUser.vue',
  'src/views/system/role/selectUser.vue',
  'src/views/system/tenant/index.vue',
  'src/views/system/user/index.vue',
  'src/views/system/user/authRole.vue',
  'src/views/system/user/utils/invitePolicy.ts',
  'src/views/system/user/utils/userNameChangePolicy.ts'
] as const;

const NATIVE_ZH_LABEL_RE = /(?:简体中文|中文)/g;

const REGEX_PREV_CHAR_RE = /[=(,:;!&|?{}\[\n]/;

/**
 * Replace comment bodies with spaces while preserving line breaks so finding line numbers stay exact.
 */
function stripCommentsPreservingLines(source: string): string {
  let out = '';
  let i = 0;
  const len = source.length;
  let quote: '"' | "'" | '`' | null = null;
  let lastNonSpace = '\n';

  while (i < len) {
    const ch = source[i];
    const next = i + 1 < len ? source[i + 1] : '';

    if (quote) {
      out += ch;
      if (ch === '\\' && i + 1 < len) {
        out += next;
        i += 2;
        continue;
      }
      // Single- and double-quoted strings cannot span raw newlines; reset so HTML apostrophes never bleed.
      if (ch === quote || ((quote === "'" || quote === '"') && ch === '\n')) {
        quote = null;
      }
      i += 1;
      continue;
    }

    // HTML comments <!-- ... -->
    if (source.startsWith('<!--', i)) {
      const end = source.indexOf('-->', i + 4);
      const stop = end === -1 ? len : end + 3;
      out += source.slice(i, stop).replace(/[^\n]/g, ' ');
      i = stop;
      continue;
    }

    // Block comments /* ... */
    if (ch === '/' && next === '*') {
      const end = source.indexOf('*/', i + 2);
      const stop = end === -1 ? len : end + 2;
      out += source.slice(i, stop).replace(/[^\n]/g, ' ');
      i = stop;
      continue;
    }

    // Single-line comments // ... (avoid stripping http:// or https://)
    if (ch === '/' && next === '/' && (i === 0 || source[i - 1] !== ':')) {
      const end = source.indexOf('\n', i + 2);
      const stop = end === -1 ? len : end;
      out += ' '.repeat(stop - i);
      i = stop;
      continue;
    }

    // JS/TS regex literals like /^[^<>"'|\\]+$/ so embedded quotes inside regexes do not enter string state
    if (ch === '/' && next !== '/' && next !== '*' && REGEX_PREV_CHAR_RE.test(lastNonSpace)) {
      let j = i + 1;
      let inClass = false;
      let closed = false;
      while (j < len && source[j] !== '\n') {
        if (source[j] === '\\' && j + 1 < len) {
          j += 2;
          continue;
        }
        if (source[j] === '[') {
          inClass = true;
        } else if (source[j] === ']') {
          inClass = false;
        } else if (source[j] === '/' && !inClass) {
          closed = true;
          j += 1;
          break;
        }
        j += 1;
      }
      if (closed) {
        out += source.slice(i, j);
        lastNonSpace = '/';
        i = j;
        continue;
      }
    }

    if (ch === '"' || ch === "'" || ch === '`') {
      quote = ch;
    }
    if (ch !== ' ' && ch !== '\t' && ch !== '\r') {
      lastNonSpace = ch;
    }
    out += ch;
    i += 1;
  }

  return out;
}

/**
 * Scan a Vue, TypeScript, CSS, or HTML source file for unexternalized Han UI literals.
 * Comments and explicit native Chinese language labels in locale switchers are excluded.
 */
export function scanSourceForHardcodedHan(source: string, filePath: string): HardcodedHanFinding[] {
  const cleaned = stripCommentsPreservingLines(source);
  const lines = cleaned.split(/\r?\n/);
  const findings: HardcodedHanFinding[] = [];

  for (let idx = 0; idx < lines.length; idx += 1) {
    const rawLine = lines[idx];
    if (!HAN_CHAR_RE.test(rawLine)) continue;

    // Allow explicit native Chinese language names inside language switcher items only
    const withoutNativeLanguageLabel = rawLine.replace(NATIVE_ZH_LABEL_RE, '');
    if (!HAN_CHAR_RE.test(withoutNativeLanguageLabel)) continue;

    findings.push({
      file: filePath,
      line: idx + 1,
      snippet: rawLine.trim().slice(0, 140)
    });
  }

  return findings;
}

export function collectLeafKeys(node: Record<string, unknown>, prefix = ''): string[] {
  const keys: string[] = [];
  for (const [key, value] of Object.entries(node)) {
    const full = prefix ? `${prefix}.${key}` : key;
    if (value && typeof value === 'object' && !Array.isArray(value)) {
      keys.push(...collectLeafKeys(value as Record<string, unknown>, full));
    } else {
      keys.push(full);
    }
  }
  return keys.sort();
}

function readByPath(node: Record<string, unknown>, dottedPath: string): unknown {
  return dottedPath.split('.').reduce<unknown>((acc, seg) => {
    if (acc && typeof acc === 'object' && seg in (acc as Record<string, unknown>)) {
      return (acc as Record<string, unknown>)[seg];
    }
    return undefined;
  }, node);
}

export function verifyLocaleParity(bundles: Record<string, Record<string, unknown>>): LocaleParityReport {
  const allKeys = new Set<string>();
  for (const bundle of Object.values(bundles)) {
    for (const key of collectLeafKeys(bundle)) {
      allKeys.add(key);
    }
  }
  const sortedKeys = Array.from(allKeys).sort();
  const missingByLocale: Record<string, string[]> = {};
  const emptyByLocale: Record<string, string[]> = {};

  for (const [locale, bundle] of Object.entries(bundles)) {
    missingByLocale[locale] = [];
    emptyByLocale[locale] = [];
    for (const key of sortedKeys) {
      const val = readByPath(bundle, key);
      if (val === undefined) {
        missingByLocale[locale].push(key);
      } else if (typeof val === 'string' && val.trim() === '') {
        emptyByLocale[locale].push(key);
      }
    }
  }

  return { missingByLocale, emptyByLocale };
}

const CSS_CONTENT_PROP_RE = /\bcontent\s*:\s*[^;}\n]+/g;

function lineNumberAt(text: string, offset: number): number {
  let line = 1;
  for (let i = 0; i < offset && i < text.length; i += 1) {
    if (text[i] === '\n') line += 1;
  }
  return line;
}

/** Scan CSS `content:` rules (including Vue <style> blocks) for hard-coded Han text. */
export function scanCssContentForHardcodedHan(source: string, filePath: string): HardcodedHanFinding[] {
  const findings: HardcodedHanFinding[] = [];
  const chunks: Array<{ body: string; offset: number }> = [];

  if (filePath.endsWith('.vue')) {
    const styleRe = /<style[^>]*>([\s\S]*?)<\/style>/g;
    let m: RegExpExecArray | null;
    while ((m = styleRe.exec(source))) {
      const start = m.index + m[0].indexOf('>') + 1;
      chunks.push({ body: m[1], offset: start });
    }
  } else if (filePath.endsWith('.css') || filePath.endsWith('.scss')) {
    chunks.push({ body: source, offset: 0 });
  }

  for (const chunk of chunks) {
    const cleaned = stripCommentsPreservingLines(chunk.body);
    let m: RegExpExecArray | null;
    CSS_CONTENT_PROP_RE.lastIndex = 0;
    while ((m = CSS_CONTENT_PROP_RE.exec(cleaned))) {
      if (HAN_CHAR_RE.test(m[0])) {
        const absOffset = chunk.offset + m.index;
        findings.push({
          file: filePath,
          line: lineNumberAt(source, absOffset),
          snippet: m[0].trim()
        });
      }
    }
  }

  return findings;
}

export function findHardcodedHanInFiles(filePaths: readonly string[]): HardcodedHanFinding[] {
  const findings: HardcodedHanFinding[] = [];
  for (const filePath of filePaths) {
    const content = fs.readFileSync(filePath, 'utf8');
    findings.push(...scanSourceForHardcodedHan(content, filePath));
  }
  return findings;
}

export function findHardcodedCssContentHanInFiles(filePaths: readonly string[]): HardcodedHanFinding[] {
  const findings: HardcodedHanFinding[] = [];
  for (const filePath of filePaths) {
    const content = fs.readFileSync(filePath, 'utf8');
    findings.push(...scanCssContentForHardcodedHan(content, filePath));
  }
  return findings;
}
