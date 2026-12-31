/**
 * @vitest-environment jsdom
 */
import { afterEach, describe, expect, it } from 'vitest';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createApp, h, nextTick } from 'vue';
import type { App } from 'vue';
import { LanguageEnum } from '@/enums/LanguageEnum';
import {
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
import zh_CN from '@/lang/zh_CN';
import en_US from '@/lang/en_US';
import tr_TR from '@/lang/tr_TR';
import {
  findHardcodedCssContentHanInFiles,
  findHardcodedHanInFiles,
  scanCssContentForHardcodedHan,
  scanSourceForHardcodedHan
} from '@/lang/cjkGuard';
import GateCard from '@/components/Assistant/GateCard.vue';
import {
  billingNoticeAction,
  getBillingClosedHint,
  getBillingClosedText
} from '@/components/BillingClosedNotice/billingNotice';
import {
  validateApplyAmount,
  validateRemark,
  validateVoucherNo,
  validateWalletId
} from '@/views/smartdock/account-billing/orderForm';
import { getBillingOffBudgetText } from '@/views/smartdock/agent/automation/budgetState';
import { parseSandboxResourceSummary } from '@/views/smartdock/agent/runtime/sandboxResourceSummary';
import {
  buildUpdateBar,
  cardAction,
  confirmText,
  emptyHint,
  kindLabel
} from '@/views/smartdock/agent/market/marketActions';
import type { MarketItem } from '@/api/smartdock/market';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SRC_ROOT = path.resolve(HERE, '..');
const HAN_RE = /[\u4e00-\u9fff]/;
const PLACEHOLDER_RE = /\{([a-zA-Z0-9_]+)\}/g;

/**
 * SMD-18 scoped frontend views and UI helpers across all 7 requested domains:
 * language selector, AI assistant workspace, HITL approval cards, wallet/billing,
 * sandbox, agent marketplace, task monitor, and profile views.
 */
const SMD18_LOCALIZED_SCOPE_FILES = [
  'components/LangSelect/index.vue',
  'views/smartdock/agent/index.vue',
  'components/Assistant/HitlDock.vue',
  'components/Assistant/GateCard.vue',
  'components/Assistant/AskUserCard.vue',
  'components/Assistant/ElicitationCard.vue',
  'components/Assistant/SkillInstallConfirmCard.vue',
  'components/Assistant/PlanTip.vue',
  'components/Assistant/StatusCapsule.vue',
  'components/Assistant/StatusCapsuleRow.vue',
  'components/Assistant/FloatingBall.vue',
  'components/BillingClosedNotice/billingNotice.ts',
  'components/BillingClosedNotice/index.vue',
  'views/smartdock/account-billing/index.vue',
  'views/smartdock/account-billing/orderForm.ts',
  'views/smartdock/account-billing/components/OrdersTab.vue',
  'views/smartdock/wallet-payment-order/index.vue',
  'views/smartdock/tenant-wallet/index.vue',
  'views/smartdock/tenant-wallet-ledger/index.vue',
  'views/smartdock/agent/runtime/SandboxResourceForm.vue',
  'views/smartdock/agent/runtime/sandboxResourceSummary.ts',
  'views/smartdock/agent/runtime/SettingsSandboxPanel.vue',
  'views/smartdock/agent/runtime/SandboxTrialPanel.vue',
  'views/smartdock/agent/runtime/BlockedCapabilityStats.vue',
  'views/smartdock/agent/market/marketActions.ts',
  'views/smartdock/agent/market/index.vue',
  'views/smartdock/agent/market/MarketDetailDrawer.vue',
  'views/smartdock/agent/market/SourcePanel.vue',
  'views/smartdock/agent/automation/budgetState.ts',
  'views/smartdock/agent/automation/BudgetPreviewDialog.vue',
  'views/monitor/online/index.vue',
  'views/monitor/cache/index.vue',
  'views/smartdock/profile/AccessGuideCard.vue',
  'views/smartdock/profile/ops.vue',
  'views/system/user/profile/index.vue',
  'views/system/user/profile/userInfo.vue',
  'views/system/user/profile/resetPwd.vue',
  'views/system/user/profile/onlineDevice.vue',
  'views/system/user/profile/emailBindDialog.vue',
  'views/system/user/profile/userAvatar.vue',
  'views/system/user/profile/thirdParty.vue'
] as const;

function flattenLeaves(obj: Record<string, unknown>, prefix = ''): Record<string, string> {
  const out: Record<string, string> = {};
  for (const [k, v] of Object.entries(obj)) {
    const key = prefix ? `${prefix}.${k}` : k;
    if (v && typeof v === 'object' && !Array.isArray(v)) {
      Object.assign(out, flattenLeaves(v as Record<string, unknown>, key));
    } else if (typeof v === 'string') {
      out[key] = v;
    } else {
      throw new Error(`Unexpected non-string locale leaf at ${key}`);
    }
  }
  return out;
}

function extractPlaceholders(value: string): string[] {
  const names = new Set<string>();
  for (const match of value.matchAll(PLACEHOLDER_RE)) {
    names.add(match[1]);
  }
  return [...names].sort();
}

function listStyleBearingFiles(dir: string): string[] {
  const results: string[] = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...listStyleBearingFiles(full));
    } else if (/\.(vue|scss|css)$/.test(entry.name)) {
      results.push(full);
    }
  }
  return results.sort();
}

function sampleMarketItem(overrides: Partial<MarketItem> = {}): MarketItem {
  return {
    extKey: 'meeting-notes-pack',
    kind: 'SKILL_PACK',
    name: 'Meeting Notes Pack',
    summary: 'Summarize meeting records',
    tags: ['notes'],
    version: '1.2.0',
    minAppVersion: '1.12.0',
    compatible: true,
    installed: false,
    updateAvailable: false,
    sourceKey: 'official',
    sourceName: 'Official',
    canInstall: true,
    canManage: true,
    ...overrides
  };
}

const mountedApps: Array<{ app: App; root: HTMLElement }> = [];

afterEach(() => {
  while (mountedApps.length) {
    const item = mountedApps.pop()!;
    item.app.unmount();
    item.root.remove();
  }
  document.body.innerHTML = '';
  applyLocale(DEFAULT_LOCALE);
});

describe('SMD-18 locale registry, parity, and fail-closed validation', () => {
  it('registers zh_CN, en_US, and tr_TR with BCP-47 mappings and native names', () => {
    expect(LanguageEnum.zh_CN).toBe('zh_CN');
    expect(LanguageEnum.en_US).toBe('en_US');
    expect(LanguageEnum.tr_TR).toBe('tr_TR');
    expect(SUPPORTED_LOCALES).toEqual(['zh_CN', 'en_US', 'tr_TR']);
    expect(HTML_LANG_MAP).toEqual({
      zh_CN: 'zh-CN',
      en_US: 'en-US',
      tr_TR: 'tr-TR'
    });
    expect(LANGUAGE_DISPLAY_NAMES.tr_TR).toBe('Türkçe');
    expect(isSupportedLocale('tr_TR')).toBe(true);
    expect(isSupportedLocale('fr_FR')).toBe(false);
    expect(resolveLocale('tr-TR')).toBe('tr_TR');
    expect(resolveLocale('en-GB')).toBe('en_US');
    expect(resolveLocale('zh-Hans')).toBe('zh_CN');
    expect(resolveLocale('unknown')).toBe(DEFAULT_LOCALE);
  });

  it('rejects unsupported locales fail-closed without mutating active locale state', () => {
    applyLocale(LanguageEnum.tr_TR);
    expect(() => assertSupportedLocale('fr_FR')).toThrow(/Unsupported locale/i);
    expect(() => applyLocale('de_DE' as unknown as LanguageEnum)).toThrow(/Unsupported locale/i);
    expect(document.documentElement.lang).toBe('tr-TR');
    expect(translate('workspace.gate.continueSend')).not.toMatch(HAN_RE);
  });

  it('is idempotent when re-applying the same locale repeatedly', () => {
    const first = applyLocale(LanguageEnum.tr_TR);
    const second = applyLocale(LanguageEnum.tr_TR);
    expect(first).toBe(LanguageEnum.tr_TR);
    expect(second).toBe(LanguageEnum.tr_TR);
    expect(getLanguage()).toBe(LanguageEnum.tr_TR);
    expect(document.documentElement.lang).toBe('tr-TR');
    expect(resolveRouteTitle('dashboard')).toBe(tr_TR.route.dashboard);
    expect(resolveRouteTitle('route.document')).toBe(tr_TR.route.document);
    expect(resolveRouteTitle('Custom Title')).toBe('Custom Title');
    expect(resolveRouteTitle('')).toBe('');
  });

  it('maintains 100% recursive key parity, placeholder parity, and zero Han in en_US/tr_TR across all modular namespaces', () => {
    const requiredNamespaces = ['route', 'login', 'register', 'navbar', 'workspace', 'wallet', 'sandbox', 'market', 'monitor', 'profile'];
    for (const ns of requiredNamespaces) {
      expect(zh_CN).toHaveProperty(ns);
      expect(en_US).toHaveProperty(ns);
      expect(tr_TR).toHaveProperty(ns);
    }

    const zhFlat = flattenLeaves(zh_CN as Record<string, unknown>);
    const enFlat = flattenLeaves(en_US as Record<string, unknown>);
    const trFlat = flattenLeaves(tr_TR as Record<string, unknown>);

    const zhKeys = Object.keys(zhFlat).sort();
    const enKeys = Object.keys(enFlat).sort();
    const trKeys = Object.keys(trFlat).sort();

    expect(enKeys).toEqual(zhKeys);
    expect(trKeys).toEqual(zhKeys);

    for (const key of zhKeys) {
      expect(zhFlat[key].trim().length, `empty zh_CN key: ${key}`).toBeGreaterThan(0);
      expect(enFlat[key].trim().length, `empty en_US key: ${key}`).toBeGreaterThan(0);
      expect(trFlat[key].trim().length, `empty tr_TR key: ${key}`).toBeGreaterThan(0);
      expect(HAN_RE.test(enFlat[key]), `Han character found in en_US.${key}: ${enFlat[key]}`).toBe(false);
      expect(HAN_RE.test(trFlat[key]), `Han character found in tr_TR.${key}: ${trFlat[key]}`).toBe(false);
      expect(extractPlaceholders(enFlat[key]), `en_US placeholder mismatch at ${key}`).toEqual(extractPlaceholders(zhFlat[key]));
      expect(extractPlaceholders(trFlat[key]), `tr_TR placeholder mismatch at ${key}`).toEqual(extractPlaceholders(zhFlat[key]));
    }
  });
});

describe('SMD-18 dynamic locale switching across AI workspace, HITL cards, wallet, sandbox, monitor, and marketplace', () => {
  it('updates GateCard approval modal reactively across zh_CN, en_US, and tr_TR without app.use(i18n)', async () => {
    const root = document.createElement('div');
    document.body.appendChild(root);
    const app = createApp({
      render: () => h(GateCard, { message: 'Summarize contract', onOk: () => {}, onCancel: () => {} })
    });
    app.mount(root);
    mountedApps.push({ app, root });
    await nextTick();

    const okBtn = () => document.body.querySelector('.g-ok')?.textContent?.trim() ?? '';
    const cancelBtn = () => document.body.querySelector('.g-cancel')?.textContent?.trim() ?? '';

    expect(okBtn()).toBe('继续发送');
    expect(cancelBtn()).toBe('取消');

    applyLocale(LanguageEnum.en_US);
    await nextTick();
    expect(okBtn()).not.toMatch(HAN_RE);
    expect(cancelBtn()).not.toMatch(HAN_RE);
    expect(okBtn().toLowerCase()).toContain('send');

    applyLocale(LanguageEnum.tr_TR);
    await nextTick();
    expect(okBtn()).not.toMatch(HAN_RE);
    expect(cancelBtn()).not.toMatch(HAN_RE);
    expect(okBtn()).not.toBe('继续发送');
  });

  it('translates wallet, billing notice, automation budget, sandbox summary, and marketplace helpers dynamically', () => {
    for (const loc of [LanguageEnum.en_US, LanguageEnum.tr_TR]) {
      applyLocale(loc);

      const billingText = getBillingClosedText();
      const billingHint = getBillingClosedHint();
      const linkAction = billingNoticeAction({ canEdit: true, canEnterWorkspace: true });
      const hintAction = billingNoticeAction({ canEdit: false, canEnterWorkspace: false });
      expect(billingText).not.toMatch(HAN_RE);
      expect(billingHint).not.toMatch(HAN_RE);
      expect(linkAction.text).not.toMatch(HAN_RE);
      expect(hintAction.text).not.toMatch(HAN_RE);

      expect(getBillingOffBudgetText()).not.toMatch(HAN_RE);
      expect(validateWalletId('')).not.toMatch(HAN_RE);
      expect(validateApplyAmount(0)).not.toMatch(HAN_RE);
      expect(validateVoucherNo('')).not.toMatch(HAN_RE);
      expect(validateRemark('x'.repeat(201))).not.toMatch(HAN_RE);

      const parsedOk = parseSandboxResourceSummary({ cpu: 2, memoryMiB: 1024, diskWatchdogMiB: 2048 });
      expect(parsedOk.ok).toBe(true);
      for (const item of parsedOk.items) {
        expect(item.label).not.toMatch(HAN_RE);
        expect(item.value).not.toMatch(HAN_RE);
      }
      const parsedFail = parseSandboxResourceSummary({});
      expect(parsedFail.ok).toBe(false);
      expect(parsedFail.error).not.toMatch(HAN_RE);

      expect(kindLabel('SKILL_PACK')).not.toMatch(HAN_RE);
      expect(kindLabel('CONNECTOR')).not.toMatch(HAN_RE);
      expect(kindLabel('THEME')).not.toMatch(HAN_RE);
      const act = cardAction(sampleMarketItem({ installed: true, enabled: true, updateAvailable: true, installedVersion: '1.0.0' }));
      expect(act.badge).not.toMatch(HAN_RE);
      expect(act.primary?.label).not.toMatch(HAN_RE);
      expect(act.primary?.reason).not.toMatch(HAN_RE);
      expect(act.secondary[0]?.label).not.toMatch(HAN_RE);

      const bar = buildUpdateBar([sampleMarketItem({ installed: true, updateAvailable: true })]);
      expect(bar.text).not.toMatch(HAN_RE);
      expect(confirmText('install', sampleMarketItem(), 2).title).not.toMatch(HAN_RE);
      expect(confirmText('uninstall', sampleMarketItem({ kind: 'CONNECTOR' })).title).not.toMatch(HAN_RE);
      expect(emptyHint('notes')).not.toMatch(HAN_RE);
      expect(emptyHint('')).not.toMatch(HAN_RE);
    }
  });
});

describe('SMD-18 static CJK UI literal & CSS content pseudo-element guard', () => {
  it('detects hard-coded Han in Vue templates, TS scripts, and CSS content rules while ignoring comments and native language names', () => {
    const sampleVue = [
      '<template>',
      '  <!-- 这是注释不应报错 -->',
      '  <button>继续发送</button>',
      '  <span>中文</span>',
      '</template>',
      '<script setup lang="ts">',
      '// 行注释里的中文忽略',
      'const pat = /^[^<>"\'|\\\\]+$/;',
      'const msg = "未外部化文案";',
      '</script>',
      '<style scoped>',
      '/* CSS 注释忽略 */',
      ".box::before { content: '为什么没回答：'; }",
      '</style>'
    ].join('\n');

    const uiHits = scanSourceForHardcodedHan(sampleVue, 'Sample.vue');
    expect(uiHits.map((h) => h.line)).toEqual([3, 9, 13]);

    const cssHits = scanCssContentForHardcodedHan(sampleVue, 'Sample.vue');
    expect(cssHits.map((h) => h.line)).toEqual([13]);
    expect(scanCssContentForHardcodedHan(".a::after { content: '横滑'; }", 'Sample.scss').map((h) => h.line)).toEqual([1]);

    // Idempotency: re-running yields identical output
    expect(scanSourceForHardcodedHan(sampleVue, 'Sample.vue')).toEqual(uiHits);
    expect(scanCssContentForHardcodedHan(sampleVue, 'Sample.vue')).toEqual(cssHits);
  });

  it('audits all 41 SMD-18 scoped frontend files for zero hard-coded Han UI literals', () => {
    const absPaths = SMD18_LOCALIZED_SCOPE_FILES.map((rel) => path.join(SRC_ROOT, rel));
    for (const p of absPaths) {
      expect(fs.existsSync(p), `missing scoped file: ${p}`).toBe(true);
    }
    const findings = findHardcodedHanInFiles(absPaths);
    const formatted = findings.map((f) => `${path.relative(SRC_ROOT, f.file)}:${f.line}: ${f.snippet}`).join('\n');
    expect(findings, `Unexternalized Han UI literals found:\n${formatted}`).toEqual([]);
  });

  it('audits all AI workspace, market, and SMD-18 style blocks for zero hard-coded Han CSS content rules', () => {
    const assistantDir = path.join(SRC_ROOT, 'components/Assistant');
    const marketDir = path.join(SRC_ROOT, 'views/smartdock/agent/market');
    const files = [
      ...new Set([
        ...listStyleBearingFiles(assistantDir),
        ...listStyleBearingFiles(marketDir),
        ...SMD18_LOCALIZED_SCOPE_FILES.map((rel) => path.join(SRC_ROOT, rel))
      ])
    ];
    const cssFindings = findHardcodedCssContentHanInFiles(files);
    const formatted = cssFindings.map((f) => `${path.relative(SRC_ROOT, f.file)}:${f.line}: ${f.snippet}`).join('\n');
    expect(cssFindings, `Unexternalized Han CSS content rules found:\n${formatted}`).toEqual([]);
  });

  it('binds localized CSS pseudo-element captions in StatPanel.vue and TurnBlock.vue', () => {
    const statPanel = fs.readFileSync(path.join(SRC_ROOT, 'components/Assistant/StatPanel.vue'), 'utf8');
    const turnBlock = fs.readFileSync(path.join(SRC_ROOT, 'components/Assistant/TurnBlock.vue'), 'utf8');

    expect(statPanel).toContain(':data-why-prefix=');
    expect(statPanel).toContain('content: attr(data-why-prefix);');
    expect(statPanel).not.toContain("content: '为什么没回答：'");

    expect(turnBlock).toContain('--sd-tbl-scroll-hint');
    expect(turnBlock).toContain('--sd-mermaid-err-label');
    expect(turnBlock).toContain('content: var(--sd-tbl-scroll-hint);');
    expect(turnBlock).toContain('content: var(--sd-mermaid-err-label);');
    expect(turnBlock).not.toContain("content: ' · ←→ 可横滑'");
    expect(turnBlock).not.toContain("content: '图渲染失败，已保留源码'");
  });
});
