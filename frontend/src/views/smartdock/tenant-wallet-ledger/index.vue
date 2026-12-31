<template>
  <div class="dcs-ops-page">
    <OperationsPageHeader
      :eyebrow="t('wallet.walletLedger.eyebrow')"
      :title="t('wallet.walletLedger.title')"
      :subtitle="t('wallet.walletLedger.subtitle')"
      :metrics="headerMetrics"
    >
      <template #actions><el-button :icon="Refresh" @click="getList">{{ t('wallet.walletLedger.refresh') }}</el-button></template>
    </OperationsPageHeader>

    <el-card shadow="never" class="dcs-ops-table-card">
      <!-- 搜索栏 -->
      <div class="ui-toolbar">
        <el-form :model="queryParams" :inline="true" class="search-form" @submit.prevent>
          <el-form-item :label="t('wallet.walletLedger.tenantIdLabel')">
            <el-input v-model="queryParams.tenantId" :placeholder="t('wallet.walletLedger.tenantIdLabel')" clearable style="width: 180px" @keyup.enter="handleQuery" />
          </el-form-item>
          <el-form-item :label="t('wallet.walletLedger.walletIdLabel')">
            <el-input v-model="queryParams.walletId" :placeholder="t('wallet.walletLedger.walletIdLabel')" clearable style="width: 150px" @keyup.enter="handleQuery" />
          </el-form-item>
          <el-form-item :label="t('wallet.walletLedger.directionLabel')">
            <el-select v-model="queryParams.direction" clearable :placeholder="t('wallet.walletLedger.allOption')" style="width: 130px" @change="handleQuery">
              <el-option :label="t('wallet.walletLedger.directionInOption')" value="IN" />
              <el-option :label="t('wallet.walletLedger.directionOutOption')" value="OUT" />
            </el-select>
          </el-form-item>
          <el-form-item :label="t('wallet.walletLedger.bizTypeLabel')">
            <el-select v-model="queryParams.bizType" clearable :placeholder="t('wallet.walletLedger.allOption')" style="width: 150px" @change="handleQuery">
              <el-option v-for="(label, key) in bizTypeText" :key="key" :label="label" :value="key" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :icon="Search" @click="handleQuery">{{ t('wallet.walletLedger.search') }}</el-button>
            <el-button :icon="RefreshLeft" @click="resetQuery">{{ t('wallet.walletLedger.reset') }}</el-button>
          </el-form-item>
        </el-form>
      </div>

      <div class="ui-table-wrap">
        <el-table v-loading="loading" :data="ledgerList" class="ui-table dcs-table-only">
          <el-table-column :label="t('wallet.walletLedger.colLedgerId')" prop="ledgerId" min-width="172" align="center">
            <template #default="{ row }"
              ><span class="dcs-ops-id">{{ row.ledgerId }}</span></template
            >
          </el-table-column>
          <el-table-column :label="t('wallet.walletLedger.colTenantId')" prop="tenantId" min-width="150" show-overflow-tooltip />
          <el-table-column :label="t('wallet.walletLedger.colWalletId')" prop="walletId" min-width="172" align="center">
            <template #default="{ row }"
              ><span class="dcs-ops-id">{{ row.walletId }}</span></template
            >
          </el-table-column>
          <el-table-column :label="t('wallet.walletLedger.colBizType')" width="140" align="center">
            <template #default="{ row }">
              <span class="ui-pill">{{ bizTypeLabel(row.bizType) }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('wallet.walletLedger.colDirection')" width="90" align="center">
            <template #default="{ row }">
              <span class="ui-pill" :class="row.direction === 'IN' ? 'ui-pill--pos' : 'ui-pill--neg'">{{ directionLabel(row.direction) }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('wallet.walletLedger.colAmount')" width="130" align="right">
            <template #default="{ row }">
              <span :class="row.direction === 'IN' ? 'amount-in' : 'amount-out'">
                {{ row.direction === 'IN' ? '+' : '-' }}{{ money(row.amount) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column :label="t('wallet.walletLedger.colBalanceChange')" min-width="180" align="right">
            <template #default="{ row }">
              <span class="balance-change">
                {{ money(row.balanceBefore) }}
                <el-icon class="arrow"><ArrowRight /></el-icon>
                <span :class="Number(row.balanceAfter || 0) >= Number(row.balanceBefore || 0) ? 'amount-in' : 'amount-out'">{{
                  money(row.balanceAfter)
                }}</span>
              </span>
            </template>
          </el-table-column>
          <el-table-column :label="t('wallet.walletLedger.colService')" width="170" show-overflow-tooltip>
            <template #default="{ row }">
              <!-- 业务批7 Q5：服务码中文化（raw code 进 title 供排障）——与 AI 助手管理
                 计费口径（原「服务码价目」行，2026-10-14 起改动态「消费方式」）同款零技术词，充值/赠送等非 AI 行不显服务 -->
              <span :title="row.serviceCode || undefined">{{ row.serviceCodeLabel || serviceCodeLabel(row.serviceCode) }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('wallet.walletLedger.colTime')" prop="createTime" width="170" />
          <template #empty>
            <div class="ui-empty">
              <p class="ui-empty__title">{{ t('wallet.walletLedger.emptyTitle') }}</p>
              <p class="ui-empty__hint">{{ t('wallet.walletLedger.emptyHint') }}</p>
            </div>
          </template>
        </el-table>
      </div>

      <!-- U-09：≤992 流水表改卡片（9 列约 1360px，手机上不再整表横滑） -->
      <div class="dcs-mobile-list">
        <div v-if="ledgerList.length === 0" class="ui-empty">
          <p class="ui-empty__title">{{ t('wallet.walletLedger.emptyTitle') }}</p>
          <p class="ui-empty__hint">{{ t('wallet.walletLedger.emptyHint') }}</p>
        </div>
        <div v-for="row in ledgerList" :key="row.ledgerId" class="dcs-mobile-card">
          <div class="dcs-card-head">
            <span class="dcs-card-title">{{ row.serviceCodeLabel || serviceCodeLabel(row.serviceCode) }}</span>
            <span class="dcs-card-badge"
              ><span class="ui-pill" :class="row.direction === 'IN' ? 'ui-pill--pos' : 'ui-pill--neg'">{{ directionLabel(row.direction) }}</span></span
            >
          </div>
          <div class="dcs-card-meta">
            <span class="ui-pill">{{ bizTypeLabel(row.bizType) }}</span>
            <span :class="row.direction === 'IN' ? 'amount-in' : 'amount-out'">
              {{ row.direction === 'IN' ? '+' : '-' }}{{ money(row.amount) }}
            </span>
            <span>{{ t('wallet.walletLedger.mobileBalance', { before: money(row.balanceBefore), after: money(row.balanceAfter) }) }}</span>
          </div>
          <div class="dcs-card-foot">
            <span class="dcs-card-time">{{ t('wallet.walletLedger.mobileWalletFoot', { time: row.createTime, walletId: row.walletId }) }}</span>
          </div>
        </div>
      </div>

      <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" @pagination="getList" />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { Search, Refresh, RefreshLeft, ArrowRight } from '@element-plus/icons-vue';
import { translate as t } from '@/lang/runtime';
import { listWalletLedger, type WalletLedgerVO } from '@/api/smartdock/tenant-wallet-ledger';

defineOptions({ name: 'TenantWalletLedger' });

const { proxy } = getCurrentInstance() as ComponentInternalInstance;

const loading = ref(false);
const ledgerList = ref<WalletLedgerVO[]>([]);
const total = ref(0);
const headerMetrics = computed(() => [
  { label: t('wallet.walletLedger.metricTotal'), value: total.value, hint: t('wallet.walletLedger.metricTotalHint'), tone: 'primary' as const },
  {
    label: t('wallet.walletLedger.metricPageIn'),
    value: money(ledgerList.value.filter((item) => item.direction === 'IN').reduce((sum, item) => sum + Number(item.amount || 0), 0)),
    hint: t('wallet.walletLedger.metricPageInHint'),
    tone: 'success' as const
  },
  {
    label: t('wallet.walletLedger.metricPageOut'),
    value: money(ledgerList.value.filter((item) => item.direction === 'OUT').reduce((sum, item) => sum + Number(item.amount || 0), 0)),
    hint: t('wallet.walletLedger.metricPageOutHint'),
    tone: 'danger' as const
  },
  {
    label: t('wallet.walletLedger.metricBizTypes'),
    value: new Set(ledgerList.value.map((item) => item.bizType).filter(Boolean)).size,
    hint: t('wallet.walletLedger.metricBizTypesHint'),
    tone: 'neutral' as const
  }
]);
const queryParams = reactive({
  pageNum: 1,
  pageSize: 20,
  tenantId: '',
  walletId: '',
  direction: '',
  bizType: ''
});

const BIZ_TYPE_KEYS = ['RECHARGE', 'DEDUCT', 'FREEZE', 'UNFREEZE', 'CONSUME', 'REFUND', 'ADJUST'] as const;
const SERVICE_CODE_KEYS = [
  'AI_ASSISTANT_CHAT',
  'AI_PROFILE_SCORE',
  'AI_PROFILE_DIAGNOSE',
  'AI_FIELD_GENERATE',
  'AI_SCORE_ENHANCE',
  'AI_SCORE_RULE_RECOMMEND',
  'AI_PROFILE_EMBEDDING',
  'ADMIN_GIFT',
  'AI_CREDIT_SUBSCRIBE',
  'AI_CREDIT_BOOST'
] as const;

const bizTypeText = computed<Record<string, string>>(() =>
  Object.fromEntries(BIZ_TYPE_KEYS.map((key) => [key, t(`wallet.walletLedger.bizTypes.${key}`)]))
);

const bizTypeLabel = (code: string) => bizTypeText.value[code] || code || '--';

const serviceCodeLabel = (code?: string | null) => {
  if (!code) return '--';
  if ((SERVICE_CODE_KEYS as readonly string[]).includes(code)) {
    return t(`wallet.walletLedger.serviceCodes.${code}`);
  }
  return code;
};

const directionLabel = (d: string) => {
  const map: Record<string, string> = {
    IN: t('wallet.walletLedger.directionIn'),
    OUT: t('wallet.walletLedger.directionOut')
  };
  return map[d] || d || '--';
};

const money = (value?: number) => `${Number(value || 0).toFixed(2)}`;

const getList = async () => {
  loading.value = true;
  try {
    const res: any = await listWalletLedger(queryParams);
    ledgerList.value = res.rows || [];
    total.value = res.total || 0;
  } catch {
    proxy?.$modal.msgError(t('wallet.walletLedger.loadFailed'));
  } finally {
    loading.value = false;
  }
};

const handleQuery = () => {
  queryParams.pageNum = 1;
  getList();
};

const resetQuery = () => {
  queryParams.tenantId = '';
  queryParams.walletId = '';
  queryParams.direction = '';
  queryParams.bizType = '';
  queryParams.pageNum = 1;
  getList();
};

onMounted(getList);
</script>

<style scoped>
.dcs-ops-page {
  min-width: 0;
}
/* 页头工具与工具栏控件同高 36 */
.dcs-ops-header :deep(.dcs-ops-header__actions) {
  --el-component-size: var(--dcs-control-h);
}
.dcs-ops-header :deep(.dcs-ops-header__actions .el-button:not(.is-text):not(.is-link)) {
  height: var(--dcs-control-h);
}
.search-form {
  width: 100%;
  min-width: 0;
  margin: 0;
}
.search-form :deep(.el-form-item) {
  margin-bottom: 8px;
}
/* 375：表格外层容器可横滚，父链 min-width:0 */
.dcs-ops-table-card {
  min-width: 0;
}
.ui-table-wrap {
  width: 100%;
  min-width: 0;
  overflow-x: auto;
}
/* 表格规格走 Element Plus 变量：表头无底带 / 行线令牌 / 行 hover 中性底 / 冻结列无阴影 */
.ui-table {
  --el-table-text-color: var(--app-muted);
  --el-table-header-text-color: var(--app-faint);
  --el-table-header-bg-color: transparent;
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: transparent;
  --el-table-row-hover-bg-color: var(--app-raised);
  --el-table-current-row-bg-color: var(--app-raised);
  --el-table-fixed-box-shadow: none;
  --el-table-fixed-left-column: none;
  --el-table-fixed-right-column: none;
}
.ui-table :deep(.el-table__empty-text) {
  width: 100%;
  line-height: 1.6;
}
.amount-in {
  color: var(--el-color-success);
  font-weight: 600;
}
.amount-out {
  color: var(--el-color-danger);
  font-weight: 600;
}
.balance-change {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-variant-numeric: tabular-nums;
}
.balance-change .arrow {
  color: var(--app-faint);
}
</style>
