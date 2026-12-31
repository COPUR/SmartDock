import { describe, expect, it } from 'vitest';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import zhSandbox from '@/lang/modules/sandbox.zh_CN';
import enSandbox from '@/lang/modules/sandbox.en_US';
import trSandbox from '@/lang/modules/sandbox.tr_TR';

/**
 * 被挡记录管理台统计卡接线守卫（2026-12-18，OCR P1 回修）：
 * 后端 /assistant/admin/blocked-capability/stats 已有但前端没有入口；这里钉住 API 与两个管理员入口。
 */
const HERE = path.dirname(fileURLToPath(import.meta.url));
const FRONTEND = path.resolve(HERE, '../../../../..');

function read(...parts: string[]): string {
  return fs.readFileSync(path.join(FRONTEND, ...parts), 'utf8');
}

describe('被挡记录管理台统计卡', () => {
  it('API 走统一 request、打 stats 端点、带 days 与静默', () => {
    const api = read('src/api/smartdock/assistant/blockedCapability.ts');
    expect(api).toContain("url: '/assistant/admin/blocked-capability/stats'");
    expect(api).toContain('export function getBlockedCapabilityStats');
    expect(api).toContain('params: { days }');
    expect(api).toContain('silent: true');
  });

  it('统计卡只展示计数与按天/按租户聚合，不展示需求原文，也不把读失败伪装成 0', () => {
    const card = read('src/views/smartdock/agent/runtime/BlockedCapabilityStats.vue');
    expect(card).toContain('getBlockedCapabilityStats');
    expect(card).toContain('normalizeBlockedCapabilityStats');
    expect(card).toContain("t('sandbox.blocked.titleToday')");
    expect(card).toContain("t('sandbox.blocked.titleTenantToday')");
    expect(card).toContain("t('sandbox.blocked.byDayHeading')");
    expect(card).toContain("t('sandbox.blocked.byTenantHeading')");
    expect(card).toContain("t('sandbox.blocked.loadFailedTitle')");
    expect(zhSandbox.blocked.titleToday).toBe('今日');
    expect(zhSandbox.blocked.titleTenantToday).toBe('本租户今日');
    expect(zhSandbox.blocked.byDayHeading).toBe('按天');
    expect(zhSandbox.blocked.byTenantHeading).toBe('按租户');
    expect(zhSandbox.blocked.loadFailedTitle).toBe('被挡记录没读出来');
    expect(enSandbox.blocked.loadFailedTitle.length).toBeGreaterThan(0);
    expect(trSandbox.blocked.loadFailedTitle.length).toBeGreaterThan(0);
    expect(card).not.toContain('needText');
    expect(card).not.toContain('need_text');
    // WS-07：嵌入设置页时隐藏卡片内刷新按钮（企业后台默认仍显示）；对外暴露 refresh
    expect(card).toContain('hideRefresh');
    expect(card).toContain('v-if="!hideRefresh"');
    expect(card).toContain('defineExpose({ refresh: load })');
  });

  it('统计卡新增 compact（默认 false）：紧凑模式一条线 + 去企业后台看明细链接，完整模式保留三个数字框与明细', () => {
    const card = read('src/views/smartdock/agent/runtime/BlockedCapabilityStats.vue');
    expect(card).toContain('compact?: boolean');
    expect(card).toContain('compact: false');
    expect(card).toContain("import { ASSISTANT_ADMIN_PATH } from '@/router'");
    expect(card).toContain("router.push({ path: ASSISTANT_ADMIN_PATH, query: { tab: 'runtime' } })");
    expect(card).toContain("t('sandbox.blocked.compactRecent', { days: statDays })");
    expect(card).toContain("t('sandbox.blocked.compactAdminLink')");
    expect(card).toContain('bcs-compact-line');
    // 共用组件不直接删内容：完整模式的三个数字框与按天/按租户明细仍在
    expect(card).toContain('bcs-metrics');
    expect(card).toContain('bcs-lists');
  });

  it('设置页「沙箱环境」只给管理员分支接入，成员只读分支不渲染统计', () => {
    const sandbox = read('src/views/smartdock/agent/runtime/SettingsSandboxPanel.vue');
    expect(sandbox).toContain("import BlockedCapabilityStats from './BlockedCapabilityStats.vue'");
    const adminAt = sandbox.indexOf("v-if=\"viewer === 'admin'\"");
    const memberAt = sandbox.indexOf('v-else class="ssp-card"');
    expect(adminAt).toBeGreaterThan(-1);
    expect(memberAt).toBeGreaterThan(adminAt);
    expect(sandbox.slice(adminAt, memberAt)).toContain('<BlockedCapabilityStats');
    const templateEnd = sandbox.indexOf('</template>', memberAt);
    expect(templateEnd).toBeGreaterThan(memberAt);
    expect(sandbox.slice(memberAt, templateEnd)).not.toContain('BlockedCapabilityStats');
    // Q3-1：工作台传 compact（一条线），企业后台保持默认完整视图
    expect(sandbox).toContain('<BlockedCapabilityStats ref="blockedRef" :scope-epoch="scopeEpoch" hide-refresh compact />');
  });

  it('企业后台「运行环境」页给管理员接一张只读统计卡，调用不传 compact（默认完整）', () => {
    const admin = read('src/views/smartdock/assistant/admin/index.vue');
    expect(admin).toContain("import BlockedCapabilityStats from '@/views/smartdock/agent/runtime/BlockedCapabilityStats.vue'");
    expect(admin).toContain('title="被挡记录"');
    expect(admin).toContain('<BlockedCapabilityStats');
    const calls = admin.match(/<BlockedCapabilityStats\b[^>]*>/g) ?? [];
    expect(calls.length).toBeGreaterThan(0);
    for (const tag of calls) {
      expect(tag).not.toContain('compact');
    }
  });
});
