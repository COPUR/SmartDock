import fs from 'node:fs';

export interface HardcodedHanFinding {
  file: string;
  line: number;
  snippet: string;
}

export interface ScanHanOptions {
  ignoreNativeLanguageNames?: boolean;
}

const HAN_CHAR_RE = /[\u4e00-\u9fff]/;
const NATIVE_LANG_NAMES_RE = /简体中文|中文/g;
const CSS_CONTENT_PROP_RE = /\bcontent\s*:\s*[^;}\n]+/g;

function maskPreservingNewlines(text: string): string {
  return text.replace(/[^\n]/g, ' ');
}

function isRegexAllowedBeforeSlash(prevNonSpace: string): boolean {
  if (!prevNonSpace) return true;
  return '([{:;,=!?&|+-*%^~<>'.includes(prevNonSpace);
}

/**
 * Strip HTML, block, and line comments while keeping exact line numbers intact.
 * Tracks JS string quotes, template literals, and regex literals so patterns
 * such as `/^[^<>"'|\\]+$/` or URLs (`https://...`) are never misclassified as
 * comments; resets single/double quote state on newlines so HTML apostrophes
 * never leak across template lines.
 */
export function stripCommentsPreservingLines(source: string): string {
  const withoutHtml = source.replace(/<!--[\s\S]*?-->/g, maskPreservingNewlines);
  let out = '';
  let i = 0;
  const len = withoutHtml.length;
  let quote: "'" | '"' | '`' | null = null;
  let inRegex = false;
  let inRegexClass = false;
  let prevNonSpace = '';

  while (i < len) {
    const ch = withoutHtml[i];
    const next = i + 1 < len ? withoutHtml[i + 1] : '';

    if (inRegex) {
      out += ch;
      if (ch === '\\' && i + 1 < len) {
        out += next;
        i += 2;
        continue;
      }
      if (ch === '\n') {
        inRegex = false;
        inRegexClass = false;
      } else if (ch === '[') {
        inRegexClass = true;
      } else if (ch === ']') {
        inRegexClass = false;
      } else if (ch === '/' && !inRegexClass) {
        inRegex = false;
        prevNonSpace = '/';
      }
      i += 1;
      continue;
    }

    if (quote) {
      out += ch;
      if (ch === '\\' && i + 1 < len) {
        out += next;
        i += 2;
        continue;
      }
      if (ch === quote) {
        quote = null;
        prevNonSpace = ch;
      } else if (ch === '\n' && quote !== '`') {
        quote = null;
      }
      i += 1;
      continue;
    }

    if (ch === '/' && next === '*') {
      const end = withoutHtml.indexOf('*/', i + 2);
      const sliceEnd = end === -1 ? len : end + 2;
      out += maskPreservingNewlines(withoutHtml.slice(i, sliceEnd));
      i = sliceEnd;
      continue;
    }

    if (ch === '/' && next === '/') {
      const nl = withoutHtml.indexOf('\n', i + 2);
      const sliceEnd = nl === -1 ? len : nl;
      out += maskPreservingNewlines(withoutHtml.slice(i, sliceEnd));
      i = sliceEnd;
      continue;
    }

    if (ch === '/' && next !== '/' && next !== '*' && isRegexAllowedBeforeSlash(prevNonSpace)) {
      const nl = withoutHtml.indexOf('\n', i + 1);
      const lineRest = nl === -1 ? withoutHtml.slice(i + 1) : withoutHtml.slice(i + 1, nl);
      if (lineRest.includes('/')) {
        inRegex = true;
        inRegexClass = false;
        out += ch;
        i += 1;
        continue;
      }
    }

    if (ch === "'" || ch === '"' || ch === '`') {
      quote = ch;
      out += ch;
      i += 1;
      continue;
    }

    out += ch;
    if (!/\s/.test(ch)) {
      prevNonSpace = ch;
    }
    i += 1;
  }

  return out;
}

export function scanSourceForHardcodedHan(
  source: string,
  filePath: string,
  options: ScanHanOptions = {}
): HardcodedHanFinding[] {
  const ignoreNative = options.ignoreNativeLanguageNames !== false;
  const cleaned = stripCommentsPreservingLines(source);
  const lines = cleaned.split('\n');
  const rawLines = source.split('\n');
  const findings: HardcodedHanFinding[] = [];

  for (let idx = 0; idx < lines.length; idx += 1) {
    let candidate = lines[idx];
    if (ignoreNative) {
      candidate = candidate.replace(NATIVE_LANG_NAMES_RE, '');
    }
    if (HAN_CHAR_RE.test(candidate)) {
      findings.push({
        file: filePath,
        line: idx + 1,
        snippet: (rawLines[idx] ?? '').trim()
      });
    }
  }
  return findings;
}

function lineNumberAt(text: string, offset: number): number {
  let line = 1;
  for (let i = 0; i < offset && i < text.length; i += 1) {
    if (text[i] === '\n') line += 1;
  }
  return line;
}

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

export function findHardcodedHanInFiles(
  filePaths: readonly string[],
  options: ScanHanOptions = {}
): HardcodedHanFinding[] {
  const findings: HardcodedHanFinding[] = [];
  for (const filePath of filePaths) {
    const content = fs.readFileSync(filePath, 'utf8');
    findings.push(...scanSourceForHardcodedHan(content, filePath, options));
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
