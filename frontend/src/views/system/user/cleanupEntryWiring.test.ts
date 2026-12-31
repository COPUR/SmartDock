/**
 * Q20 用户管理页离场清理入口接线守卫：
 * 保留（只读）/ 导出 / 清除 三选一 + 二次确认 + 审计提示；权限隐藏入口；清除走现有 purge 端点。
 */
import { describe, expect, it } from 'vitest';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { systemZhCN } from '@/lang/modules/system.zh_CN';
import { systemEnUS } from '@/lang/modules/system.en_US';
import { systemTrTR } from '@/lang/modules/system.tr_TR';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const SRC = path.join(HERE, '..', '..', '..');
const read = (rel: string) => fs.readFileSync(path.join(SRC, rel), 'utf8');

describe('用户管理：成员离场清理入口（Q20-1）', () => {
  const page = read('views/system/user/index.vue');
  const retentionApi = read('api/smartdock/assistant/retention.ts');

  it('工具栏行操作新增「离场清理」按钮，权限不足隐藏', () => {
    expect(page).toContain("t('system.user.cleanupAction')");
    expect(systemZhCN.user.cleanupAction).toBe('离场清理');
    expect(systemEnUS.user.cleanupAction.length).toBeGreaterThan(0);
    expect(systemTrTR.user.cleanupAction.length).toBeGreaterThan(0);
    expect(page).toMatch(/v-hasPermi="\['smartdock:assistant:session:manage'\]"[^>]*@click="openCleanupDialog/);
    expect(page).toContain('openCleanupDialog');
  });

  it('弹窗提供保留（只读）/ 导出 / 清除 三选一，写清审计与不可恢复', () => {
    expect(page).toContain("t('system.user.cleanup.retainOption')");
    expect(page).toContain("t('system.user.cleanup.exportOption')");
    expect(page).toContain("t('system.user.cleanup.clearOption')");
    expect(page).toContain("t('system.user.cleanup.notice'");
    expect(systemZhCN.user.cleanup.retainOption).toContain('保留（只读）');
    expect(systemZhCN.user.cleanup.exportOption).toContain('导出');
    expect(systemZhCN.user.cleanup.clearOption).toContain('清除');
    expect(systemZhCN.user.cleanup.notice).toContain('记入审计');
    expect(systemZhCN.user.cleanup.notice).toContain('不可恢复');
    expect(page).toContain('cleanupDialog');
  });

  it('确认执行前二次确认；保留调用停用接口，导出/清除调用清理接口', () => {
    expect(page).toContain('ElMessageBox.confirm');
    expect(page).toContain('confirmCleanup');
    expect(page).toContain('exportAssistantMemberData');
    expect(page).toContain('purgeAssistantMemberData');
    expect(page).toContain('changeUserStatus');
    expect(retentionApi).toContain("url: '/assistant/admin/session/purge'");
    expect(retentionApi).toContain("download('/assistant/retention/member/export'");
  });

  it('失败不伪造成功：catch 中提示失败并保留弹窗可重试', () => {
    expect(page).toMatch(/catch\s*\{[\s\S]{0,260}system\.user\.cleanup\.failed|catch\s*\([^)]*\)\s*\{[\s\S]{0,260}system\.user\.cleanup\.failed/);
    expect(systemZhCN.user.cleanup.failed).toContain('失败');
    expect(page).toContain('cleanupDialog.submitting = false');
  });
});
