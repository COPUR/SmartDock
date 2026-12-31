<template>
  <div class="bcs" :class="{ 'bcs-compact': compact }" :aria-label="t('sandbox.blocked.ariaLabel')">
    <template v-if="compact">
      <div v-if="loading && !stats" class="bcs-state">{{ t('sandbox.blocked.loading') }}</div>
      <div v-else-if="error && !stats" class="bcs-error" role="alert">
        <b>{{ t('sandbox.blocked.loadFailedTitle') }}</b>
        <p>{{ error }}</p>
        <el-button size="small" @click="load">{{ t('sandbox.blocked.retry') }}</el-button>
      </div>
      <template v-else-if="stats">
        <p v-if="error" class="bcs-error-line" role="alert">{{ error }}</p>
        <p class="bcs-compact-line">
          <span>{{ t('sandbox.blocked.compactRecent', { days: statDays }) }} <b>{{ stats.total }}</b> {{ t('sandbox.blocked.compactTimes') }}</span>
          <button type="button" class="bcs-admin-link" @click="goAdmin">{{ t('sandbox.blocked.compactAdminLink') }}</button>
        </p>
      </template>
    </template>
    <template v-else>
      <div class="bcs-top">
        <p class="bcs-note">
          {{ t('sandbox.blocked.note') }}
        </p>
        <el-button v-if="!hideRefresh" size="small" :loading="loading" @click="load">{{ t('sandbox.blocked.refresh') }}</el-button>
      </div>

      <div v-if="loading && !stats" class="bcs-state">{{ t('sandbox.blocked.loading') }}</div>
      <div v-else-if="error && !stats" class="bcs-error" role="alert">
        <b>{{ t('sandbox.blocked.loadFailedTitle') }}</b>
        <p>{{ error }}</p>
        <el-button size="small" @click="load">{{ t('sandbox.blocked.retry') }}</el-button>
      </div>
      <template v-else-if="stats">
        <p v-if="error" class="bcs-error-line" role="alert">{{ error }}</p>
        <dl class="bcs-metrics">
          <div class="bcs-metric">
            <dt>{{ t('sandbox.blocked.titleToday') }}</dt>
            <dd>{{ t('sandbox.blocked.countWithUnit', { count: stats.todayCount }) }}</dd>
          </div>
          <div class="bcs-metric">
            <dt>{{ t('sandbox.blocked.titleTenantToday') }}</dt>
            <dd>{{ t('sandbox.blocked.countWithUnit', { count: stats.tenantTodayCount }) }}</dd>
          </div>
          <div class="bcs-metric">
            <dt>{{ t('sandbox.blocked.recentDaysLabel', { days: statDays }) }}</dt>
            <dd>{{ t('sandbox.blocked.countWithUnit', { count: stats.total }) }}</dd>
          </div>
        </dl>

        <p v-if="!stats.total && !stats.byDay.length && !stats.byTenant.length" class="bcs-state">
          {{ t('sandbox.blocked.emptyRecent', { days: statDays }) }}
        </p>
        <div v-else class="bcs-lists">
          <section class="bcs-list" :aria-label="t('sandbox.blocked.byDayAria')">
            <h3>{{ t('sandbox.blocked.byDayHeading') }}</h3>
            <ul v-if="stats.byDay.length">
              <li v-for="row in stats.byDay" :key="row.day">
                <span>{{ row.day }}</span>
                <b>{{ t('sandbox.blocked.countWithUnit', { count: row.count }) }}</b>
              </li>
            </ul>
            <p v-else class="bcs-state">{{ t('sandbox.blocked.emptyByDay') }}</p>
          </section>
          <section class="bcs-list" :aria-label="t('sandbox.blocked.byTenantAria')">
            <h3>{{ t('sandbox.blocked.byTenantHeading') }}</h3>
            <ul v-if="stats.byTenant.length">
              <li v-for="row in stats.byTenant" :key="row.tenantId">
                <span :title="row.tenantId">{{ row.tenantName }}</span>
                <b>{{ t('sandbox.blocked.countWithUnit', { count: row.count }) }}</b>
              </li>
            </ul>
            <p v-else class="bcs-state">{{ t('sandbox.blocked.emptyByTenant') }}</p>
          </section>
        </div>
      </template>
    </template>
  </div>
</template>

<script setup lang="ts">
/**
 * 被挡记录管理台统计卡（2026-12-18，OCR P1 回修；2026-12-28 Q3-1 加 compact）。
 * - 数据源：GET /assistant/admin/blocked-capability/stats?days=7（管理员读权限，后端校验为准）；
 * - 只展示计数与按天 / 按租户聚合，不展示需求原文；
 * - compact=true（工作台设置页）：只出一条线「近 N 天被挡 X 次」+ 去企业后台看明细链接，
 *   隐藏三个数字框、角色说明、按天 / 按租户明细与刷新按钮；后台默认 false 保持完整视图；
 * - 读失败内联报错并可重试；已有旧数据时保留旧值并显示错误行，不把失败伪装成 0。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { translate as t } from '@/lang/runtime';
import { useRouter } from 'vue-router';
import { ASSISTANT_ADMIN_PATH } from '@/router';
import {
  getBlockedCapabilityStats,
  type BlockedCapabilityStatsVo
} from '@/api/smartdock/assistant/blockedCapability';
import {
  BLOCKED_STATS_DAYS,
  normalizeBlockedCapabilityStats,
  type BlockedCapabilityStatsView
} from './blockedCapabilityStats';

const props = withDefaults(
  defineProps<{
    days?: number;
    scopeEpoch?: number;
    /** 嵌入设置页时隐藏卡片内刷新按钮，由页头统一刷新（WS-07）；企业后台默认仍显示 */
    hideRefresh?: boolean;
    /** 工作台紧凑模式：只出一条线 + 后台明细链接；企业后台默认 false 保持完整视图 */
    compact?: boolean;
  }>(),
  { days: BLOCKED_STATS_DAYS, scopeEpoch: 0, hideRefresh: false, compact: false }
);

const router = useRouter();
const stats = ref<BlockedCapabilityStatsView | null>(null);
const loading = ref(false);
const error = ref('');
const statDays = computed(() => (Number.isFinite(props.days) && props.days > 0 ? Math.floor(props.days) : BLOCKED_STATS_DAYS));

let alive = true;
let seq = 0;

function errorText(e: unknown, fallback: string): string {
  if (e instanceof Error && e.message?.trim()) return e.message.trim();
  if (typeof e === 'string' && e.trim()) return e.trim();
  if (e && typeof e === 'object') {
    const m = (e as { msg?: unknown; message?: unknown }).msg ?? (e as { message?: unknown }).message;
    if (typeof m === 'string' && m.trim()) return m.trim();
  }
  return fallback;
}

async function load() {
  const my = ++seq;
  loading.value = true;
  error.value = '';
  try {
    const raw: BlockedCapabilityStatsVo | null = await getBlockedCapabilityStats(statDays.value);
    if (!alive || my !== seq) return;
    if (!raw) {
      error.value = t('sandbox.blocked.emptyResponseError');
      return;
    }
    stats.value = normalizeBlockedCapabilityStats(raw);
  } catch (e) {
    if (!alive || my !== seq) return;
    error.value = errorText(e, t('sandbox.blocked.loadFailedFallback'));
  } finally {
    if (alive && my === seq) loading.value = false;
  }
}

defineExpose({ refresh: load });

function goAdmin() {
  void router.push({ path: ASSISTANT_ADMIN_PATH, query: { tab: 'runtime' } });
}

watch(
  () => [props.days, props.scopeEpoch],
  () => {
    seq += 1;
    stats.value = null;
    error.value = '';
    loading.value = false;
    void load();
  }
);

onMounted(() => {
  void load();
});

onBeforeUnmount(() => {
  alive = false;
  seq += 1;
});
</script>

<style scoped lang="scss">
.bcs {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
  font-size: var(--dcs-font-base, 13px);
  line-height: 1.5;
}
.bcs-top {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}
.bcs-note {
  flex: 1 1 240px;
  margin: 0;
  color: var(--app-muted, var(--el-text-color-secondary));
  font-size: var(--dcs-font-xs, 12px);
  overflow-wrap: anywhere;
}
.bcs-metrics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin: 0;
}
.bcs-metric {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  padding: 9px 11px;
  border: 1px solid var(--app-rule, var(--el-border-color-lighter));
  border-radius: var(--dcs-radius-sm);
  background: var(--app-ground, var(--el-fill-color-light));

  dt {
    color: var(--app-muted, var(--el-text-color-secondary));
    font-size: var(--dcs-font-xs, 12px);
  }
  dd {
    margin: 0;
    color: var(--app-text, var(--el-text-color-primary));
    font-size: var(--dcs-font-base, 13px);

    b {
      font-size: var(--dcs-font-lg, 16px);
      font-weight: 700;
      color: var(--el-color-primary);
    }
  }
}
.bcs-lists {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 10px;
}
.bcs-list {
  min-width: 0;
  padding: 9px 11px;
  border: 1px solid var(--app-rule, var(--el-border-color-lighter));
  border-radius: var(--dcs-radius-sm);

  h3 {
    margin: 0 0 6px;
    color: var(--app-text, var(--el-text-color-primary));
    font-size: var(--dcs-font-sm, 13px);
    font-weight: 600;
  }
  ul {
    display: flex;
    flex-direction: column;
    gap: 4px;
    margin: 0;
    padding: 0;
    list-style: none;
  }
  li {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    gap: 8px;
    min-width: 0;
    padding: 4px 0;
    border-bottom: 1px dashed var(--app-rule, var(--el-border-color-lighter));
    color: var(--app-text, var(--el-text-color-primary));

    &:last-child {
      border-bottom: none;
    }
    span {
      min-width: 0;
      overflow-wrap: anywhere;
    }
    b {
      flex: none;
      color: var(--app-text, var(--el-text-color-primary));
      font-weight: 600;
    }
  }
}
.bcs-state {
  margin: 0;
  padding: 10px 12px;
  border: 1px solid var(--app-rule, var(--el-border-color-lighter));
  border-radius: var(--dcs-radius-sm);
  background: var(--app-ground, var(--el-fill-color-light));
  color: var(--app-muted, var(--el-text-color-secondary));
  font-size: var(--dcs-font-xs, 12px);
  overflow-wrap: anywhere;
}
.bcs-error {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
  padding: 10px 12px;
  border: 1px solid var(--el-color-danger);
  border-radius: var(--dcs-radius-sm);
  background: var(--app-ground, var(--el-fill-color-light));
  font-size: var(--dcs-font-xs, 12px);

  b {
    color: var(--app-text, var(--el-text-color-primary));
  }
  p {
    margin: 0;
    color: var(--app-muted, var(--el-text-color-secondary));
    overflow-wrap: anywhere;
  }
}
.bcs-error-line {
  margin: 0;
  color: var(--el-color-danger);
  font-size: var(--dcs-font-xs, 12px);
  overflow-wrap: anywhere;
}
.bcs-compact-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin: 0;
  color: var(--app-text, var(--el-text-color-primary));
  font-size: var(--dcs-font-base, 13px);
  line-height: 1.5;
  overflow-wrap: anywhere;

  b {
    color: var(--el-color-primary);
    font-weight: 700;
  }
}
.bcs-admin-link {
  padding: 0;
  border: 0;
  border-radius: var(--dcs-radius-xs);
  background: transparent;
  color: var(--el-color-primary);
  font: inherit;
  font-size: var(--dcs-font-xs, 12px);
  cursor: pointer;
  text-decoration: underline;
  text-underline-offset: 2px;

  &:focus-visible {
    outline: 1px solid var(--el-color-primary);
    outline-offset: 2px;
  }
}
@media (max-width: 640px) {
  .bcs-metrics,
  .bcs-lists {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
