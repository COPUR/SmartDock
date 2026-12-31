import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { afterEach, describe, expect, it } from 'vitest';
import { LanguageEnum } from '@/enums/LanguageEnum';
import i18n, {
  DEFAULT_LOCALE,
  LANGUAGE_DISPLAY_NAMES,
  SUPPORTED_LOCALES,
  applyLocale,
  assertSupportedLocale,
  isSupportedLocale,
  resolveLocale,
  resolveRouteTitle
} from '@/lang';
import zh_CN from '@/lang/zh_CN';
import en_US from '@/lang/en_US';
import tr_TR from '@/lang/tr_TR';
import {
  HAN_CHAR_RE,
  SMD17_LOCALIZED_SCOPE_FILES,
  collectLeafKeys,
  scanSourceForHardcodedHan,
  verifyLocaleParity
} from '@/lang/cjkGuard';
import { errorCode, getErrorMessage } from '@/utils/errorCode';
import { inviteStatusMeta } from '@/views/system/user/utils/invitePolicy';
import { buildLoginNameChangeConfirmMessage } from '@/views/system/user/utils/userNameChangePolicy';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const FRONTEND_ROOT = path.resolve(HERE, '..', '..');

afterEach(() => {
  applyLocale(DEFAULT_LOCALE);
});

describe('SMD-17 locale foundation (zh_CN, en_US, tr_TR)', () => {
  it('registers zh_CN, en_US, and tr_TR with native display names', () => {
    expect(LanguageEnum.zh_CN).toBe('zh_CN');
    expect(LanguageEnum.en_US).toBe('en_US');
    expect(LanguageEnum.tr_TR).toBe('tr_TR');
    expect(SUPPORTED_LOCALES).toEqual(['zh_CN', 'en_US', 'tr_TR']);
    expect(LANGUAGE_DISPLAY_NAMES).toEqual({
      zh_CN: '简体中文',
      en_US: 'English',
      tr_TR: 'Türkçe'
    });
  });

  it('maintains 100% recursive key parity across zh_CN, en_US, and tr_TR with zero empty or untranslated values', () => {
    const report = verifyLocaleParity({ zh_CN, en_US, tr_TR });
    expect(report.missingByLocale).toEqual({ zh_CN: [], en_US: [], tr_TR: [] });
    expect(report.emptyByLocale).toEqual({ zh_CN: [], en_US: [], tr_TR: [] });

    const brokenReport = verifyLocaleParity({
      zh_CN: { a: '好', b: '看' },
      en_US: { a: 'Good', b: '   ' },
      tr_TR: { a: 'İyi' }
    });
    expect(brokenReport.missingByLocale).toEqual({ zh_CN: [], en_US: [], tr_TR: ['b'] });
    expect(brokenReport.emptyByLocale).toEqual({ zh_CN: [], en_US: ['b'], tr_TR: [] });

    const leafKeys = collectLeafKeys(zh_CN);
    expect(leafKeys.length).toBeGreaterThan(200);
    for (const ns of ['route.', 'login.', 'register.', 'navbar.', 'shell.', 'auth.', 'layout.', 'system.']) {
      expect(leafKeys.some((key) => key.startsWith(ns))).toBe(true);
    }

    for (const [localeName, bundle] of [
      ['en_US', en_US],
      ['tr_TR', tr_TR]
    ] as const) {
      const hanLeaks: string[] = [];
      const inspect = (node: Record<string, unknown>, prefix = '') => {
        for (const [k, v] of Object.entries(node)) {
          const fullKey = prefix ? `${prefix}.${k}` : k;
          if (typeof v === 'string') {
            if (HAN_CHAR_RE.test(v)) {
              hanLeaks.push(`${localeName}:${fullKey}=${v}`);
            }
          } else if (v && typeof v === 'object') {
            inspect(v as Record<string, unknown>, fullKey);
          }
        }
      };
      inspect(bundle as Record<string, unknown>);
      expect(hanLeaks).toEqual([]);
    }
  });

  it('normalizes BCP-47 tags and fails closed on invalid locales without mutating active state', () => {
    expect(resolveLocale('zh-CN')).toBe(LanguageEnum.zh_CN);
    expect(resolveLocale('zh')).toBe(LanguageEnum.zh_CN);
    expect(resolveLocale('en-US')).toBe(LanguageEnum.en_US);
    expect(resolveLocale('en')).toBe(LanguageEnum.en_US);
    expect(resolveLocale('tr-TR')).toBe(LanguageEnum.tr_TR);
    expect(resolveLocale('tr')).toBe(LanguageEnum.tr_TR);
    expect(resolveLocale('fr-FR')).toBe(DEFAULT_LOCALE);
    expect(resolveLocale('')).toBe(DEFAULT_LOCALE);
    expect(resolveLocale(null)).toBe(DEFAULT_LOCALE);
    expect(resolveLocale(undefined)).toBe(DEFAULT_LOCALE);

    expect(isSupportedLocale('tr_TR')).toBe(true);
    expect(isSupportedLocale('xx_YY')).toBe(false);

    applyLocale(LanguageEnum.en_US);
    expect(i18n.global.locale.value).toBe(LanguageEnum.en_US);

    expect(() => assertSupportedLocale('xx_YY')).toThrow(/Unsupported locale/i);
    expect(() => assertSupportedLocale('')).toThrow(/Unsupported locale/i);
    expect(() => applyLocale('invalid-locale')).toThrow(/Unsupported locale/i);
    expect(i18n.global.locale.value).toBe(LanguageEnum.en_US);
  });

  it('is idempotent when applying the same locale repeatedly', () => {
    expect(applyLocale(LanguageEnum.tr_TR)).toBe(LanguageEnum.tr_TR);
    expect(applyLocale(LanguageEnum.tr_TR)).toBe(LanguageEnum.tr_TR);
    expect(i18n.global.locale.value).toBe(LanguageEnum.tr_TR);
  });
});

describe('SMD-17 dynamic localization for errors, routes, and system helpers', () => {
  it('resolves errorCode and getErrorMessage dynamically in zh_CN, en_US, and tr_TR', () => {
    applyLocale(LanguageEnum.zh_CN);
    expect(errorCode['401']).toContain('认证失败');
    expect(getErrorMessage(403)).toContain('权限');
    expect(getErrorMessage(999)).toContain('管理员');

    applyLocale(LanguageEnum.en_US);
    expect(errorCode['401']).not.toMatch(HAN_CHAR_RE);
    expect(errorCode['401'].toLowerCase()).toContain('authentication');
    expect(getErrorMessage('403').toLowerCase()).toContain('permission');
    expect(getErrorMessage(404).toLowerCase()).toContain('not found');
    expect(getErrorMessage(undefined).toLowerCase()).toContain('administrator');
    expect(errorCode.default.toLowerCase()).toContain('administrator');
    expect(errorCode['999']).toBeUndefined();

    applyLocale(LanguageEnum.tr_TR);
    expect(errorCode['401']).not.toMatch(HAN_CHAR_RE);
    expect(errorCode['403']).not.toMatch(HAN_CHAR_RE);
    expect(getErrorMessage('404')).not.toMatch(HAN_CHAR_RE);
    expect(getErrorMessage('unknown')).not.toMatch(HAN_CHAR_RE);
  });

  it('resolves route meta title keys dynamically across all three locales', () => {
    applyLocale(LanguageEnum.zh_CN);
    expect(resolveRouteTitle('shell.route.dashboard')).toBe('首页');
    expect(resolveRouteTitle('shell.route.agentWorkspace')).toBe('智能体工作台');

    applyLocale(LanguageEnum.en_US);
    expect(resolveRouteTitle('shell.route.dashboard')).toBe('Dashboard');
    expect(resolveRouteTitle('shell.route.agentWorkspace')).not.toMatch(HAN_CHAR_RE);
    expect(resolveRouteTitle('Custom Dynamic Title')).toBe('Custom Dynamic Title');
    expect(resolveRouteTitle('')).toBe('');

    applyLocale(LanguageEnum.tr_TR);
    expect(resolveRouteTitle('shell.route.dashboard')).toBe('Ana Sayfa');
    expect(resolveRouteTitle('shell.route.personalCenter')).not.toMatch(HAN_CHAR_RE);
  });

  it('localizes user invite statuses and login-name change confirmations across all three locales', () => {
    applyLocale(LanguageEnum.zh_CN);
    expect(inviteStatusMeta('PENDING').label).toBe('待使用');
    expect(buildLoginNameChangeConfirmMessage('alice', 'bob')).toContain('alice');

    applyLocale(LanguageEnum.en_US);
    expect(inviteStatusMeta('PENDING').label).toBe('Pending');
    expect(inviteStatusMeta('USED').label).toBe('Used');
    expect(inviteStatusMeta('EXPIRED').label).toBe('Expired');
    expect(inviteStatusMeta('REVOKED').label).toBe('Revoked');
    expect(inviteStatusMeta('').label).toBe('Unknown');
    expect(buildLoginNameChangeConfirmMessage('alice', 'bob')).not.toMatch(HAN_CHAR_RE);
    expect(buildLoginNameChangeConfirmMessage('alice', 'bob')).toContain('bob');

    applyLocale(LanguageEnum.tr_TR);
    expect(inviteStatusMeta('PENDING').label).not.toMatch(HAN_CHAR_RE);
    expect(inviteStatusMeta('REVOKED').label).not.toMatch(HAN_CHAR_RE);
    expect(buildLoginNameChangeConfirmMessage('alice', 'bob')).not.toMatch(HAN_CHAR_RE);
  });
});

describe('SMD-17 static CJK UI literal guard', () => {
  it('flags hard-coded Han strings in Vue templates, TS code, HTML, and CSS content rules', () => {
    const vueBad = [
      '<template>',
      '  <!-- 注释里的中文允许 -->',
      '  <el-button>保存配置</el-button>',
      '</template>',
      '<script setup lang="ts">',
      '// 注释允许',
      'const msg = "操作成功";',
      '</script>',
      '<style scoped>',
      ".badge::after { content: '待审批'; font-family: 'Microsoft YaHei', sans-serif; }",
      '</style>'
    ].join('\n');

    const findings = scanSourceForHardcodedHan(vueBad, 'src/demo/Sample.vue');
    expect(findings.length).toBe(3);
    expect(findings.map((f) => f.line)).toEqual([3, 7, 10]);
  });

  it('ignores comments, font-family names, and native Chinese language selector labels', () => {
    const clean = [
      '<template>',
      '  <!-- 中文注释 -->',
      '  <el-dropdown-item command="zh_CN">简体中文</el-dropdown-item>',
      '  <el-dropdown-item command="zh_CN">中文</el-dropdown-item>',
      '  <span>{{ t("layout.navbar.workspace") }}</span>',
      '</template>',
      '<script setup lang="ts">',
      '/* 多行注释说明 */',
      '// 单行注释说明',
      'const label = t("shell.common.save");',
      '</script>',
      '<style scoped>',
      ".page { font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif; }",
      '</style>'
    ].join('\n');

    expect(scanSourceForHardcodedHan(clean, 'src/demo/Clean.vue')).toEqual([]);

    const regexAndApostrophe = [
      '<template><p>User\'s profile</p></template>',
      '<script setup lang="ts">',
      'const re = /^[^<>"\'|\\\\]+$/;',
      '// 正则后面的中文注释必须被忽略',
      'const leaked = "未翻译提示";',
      '</script>'
    ].join('\n');
    const regexFindings = scanSourceForHardcodedHan(regexAndApostrophe, 'src/demo/RegexCase.vue');
    expect(regexFindings.map((f) => f.line)).toEqual([5]);
  });

  it('passes with zero unexternalized Han UI literals across every SMD-17 localized scope file and is idempotent', () => {
    expect(SMD17_LOCALIZED_SCOPE_FILES.length).toBeGreaterThanOrEqual(40);
    const runScan = () => {
      const violations: string[] = [];
      for (const relPath of SMD17_LOCALIZED_SCOPE_FILES) {
        const absPath = path.join(FRONTEND_ROOT, relPath);
        expect(fs.existsSync(absPath), `Missing scoped file: ${relPath}`).toBe(true);
        const content = fs.readFileSync(absPath, 'utf8');
        for (const finding of scanSourceForHardcodedHan(content, relPath)) {
          violations.push(`${finding.file}:${finding.line}: ${finding.snippet}`);
        }
      }
      return violations;
    };

    const first = runScan();
    const second = runScan();
    expect(first).toEqual(second);
    expect(first).toEqual([]);
  });

  it('localizes static HTML boot preloader and IE fallback page for zh_CN, en_US, and tr_TR', () => {
    const indexHtml = fs.readFileSync(path.join(FRONTEND_ROOT, 'index.html'), 'utf8');
    expect(indexHtml).toContain('en_US');
    expect(indexHtml).toContain('tr_TR');
    expect(indexHtml).toContain('zh_CN');
    expect(indexHtml).toContain('Loading system resources');
    expect(indexHtml).toContain('Sistem kaynaklar');
    expect(scanSourceForHardcodedHan(indexHtml, 'index.html')).toEqual([]);

    const ieHtml = fs.readFileSync(path.join(FRONTEND_ROOT, 'html/ie.html'), 'utf8');
    expect(ieHtml).toContain('en_US');
    expect(ieHtml).toContain('tr_TR');
    expect(ieHtml).toContain('zh_CN');
    expect(ieHtml).toContain('Please upgrade your browser');
    expect(ieHtml).toContain('taray');
    expect(scanSourceForHardcodedHan(ieHtml, 'html/ie.html')).toEqual([]);
  });
});
