<template>
  <div class="dcs-ops-page">
    <OperationsPageHeader
      :eyebrow="t('wallet.tenantWallet.eyebrow')"
      :title="t('wallet.tenantWallet.title')"
      :subtitle="t('wallet.tenantWallet.subtitle')"
      :metrics="headerMetrics"
    >
      <template #actions>
        <el-button type="primary" :icon="Plus" @click="openInit">{{ t('wallet.tenantWallet.initWallet') }}</el-button>
        <el-button :icon="Refresh" @click="getList">{{ t('wallet.tenantWallet.refresh') }}</el-button>
      </template>
    </OperationsPageHeader>

    <el-card shadow="never" class="dcs-ops-table-card">
      <!-- 搜索栏 -->
      <div class="ui-toolbar">
        <el-form :model="queryParams" :inline="true" class="search-form wallet-search-form">
          <el-form-item :label="t('wallet.tenantWallet.tenantIdLabel')">
            <el-input v-model="queryParams.tenantId" :placeholder="t('wallet.tenantWallet.tenantIdPlaceholder')" clearable style="width: 220px" @keyup.enter="handleQuery" />
          </el-form-item>
          <el-form-item>
            <el-button :icon="Search" @click="handleQuery">{{ t('wallet.tenantWallet.search') }}</el-button>
            <el-button :icon="RefreshLeft" @click="resetQuery">{{ t('wallet.tenantWallet.reset') }}</el-button>
          </el-form-item>
        </el-form>
      </div>

      <div class="ui-table-wrap">
        <el-table v-loading="loading" :data="walletList" class="ui-table">
          <el-table-column :label="t('wallet.tenantWallet.colWalletId')" prop="walletId" min-width="172" align="center">
            <template #default="{ row }"
              ><span class="dcs-ops-id">{{ row.walletId }}</span></template
            >
          </el-table-column>
          <el-table-column :label="t('wallet.tenantWallet.colTenantId')" prop="tenantId" min-width="160" show-overflow-tooltip />
          <el-table-column :label="t('wallet.tenantWallet.colType')" width="110" align="center">
            <template #default="{ row }">
              <span class="ui-pill" :class="row.walletType === 'MAIN' ? 'ui-pill--pos' : 'ui-pill--muted'">{{
                walletTypeLabel(row.walletType)
              }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('wallet.tenantWallet.colBalance')" width="120" align="right">
            <template #default="{ row }">{{ money(row.balanceAmount) }}</template>
          </el-table-column>
          <el-table-column :label="t('wallet.tenantWallet.colFrozen')" width="120" align="right">
            <template #default="{ row }">
              <span :class="{ 'amount-warn': Number(row.frozenAmount || 0) > 0 }">{{ money(row.frozenAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('wallet.tenantWallet.colAvailable')" width="120" align="right">
            <template #default="{ row }">
              <span :class="{ 'amount-danger': Number(row.availableAmount || 0) < 0 }">{{ money(row.availableAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('wallet.tenantWallet.colStatus')" width="100" align="center">
            <template #default="{ row }">
              <span class="ui-pill" :class="statusPillClass(row.status)">{{ statusLabel(row.status) }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('wallet.tenantWallet.colLowThreshold')" width="120" align="right">
            <template #default="{ row }">{{ money(row.lowBalanceThreshold) }}</template>
          </el-table-column>
          <el-table-column :label="t('wallet.tenantWallet.colCreateTime')" prop="createTime" width="170" />
          <el-table-column :label="t('wallet.tenantWallet.colActions')" width="340" align="center" fixed="right">
            <template #default="{ row }">
              <el-button link class="ui-row-action" @click="openRecharge(row)">{{ t('wallet.tenantWallet.actionRecharge') }}</el-button>
              <el-button link class="ui-row-action" @click="openDeduct(row)">{{ t('wallet.tenantWallet.actionDeduct') }}</el-button>
              <el-button v-if="row.status !== 'DISABLED'" link :type="row.status === 'ACTIVE' ? 'danger' : 'success'" @click="onToggleStatus(row)">
                {{ row.status === 'ACTIVE' ? t('wallet.tenantWallet.actionFreeze') : t('wallet.tenantWallet.actionUnfreeze') }}
              </el-button>
              <el-button link class="ui-row-action" @click="openThreshold(row)">{{ t('wallet.tenantWallet.actionThreshold') }}</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <div class="ui-empty">
              <p class="ui-empty__title">{{ t('wallet.tenantWallet.emptyTitle') }}</p>
              <p class="ui-empty__hint">{{ t('wallet.tenantWallet.emptyHint') }}</p>
            </div>
          </template>
        </el-table>
      </div>

      <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" @pagination="getList" />
    </el-card>

    <!-- 初始化钱包 -->
    <el-dialog v-model="initDialog.visible" :title="t('wallet.tenantWallet.initDialogTitle')" width="480px" append-to-body>
      <el-form :model="initDialog.form" label-width="90px">
        <el-form-item :label="t('wallet.tenantWallet.tenantIdLabel')">
          <el-input v-model="initDialog.form.tenantId" :placeholder="t('wallet.tenantWallet.initTenantPlaceholder')" clearable />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="initDialog.visible = false">{{ t('wallet.tenantWallet.cancel') }}</el-button>
        <el-button type="primary" :loading="initDialog.submitting" @click="submitInit">{{ t('wallet.tenantWallet.confirm') }}</el-button>
      </template>
    </el-dialog>

    <!-- 充值 / 扣减 -->
    <el-dialog v-model="opDialog.visible" :title="opDialog.title" width="640px" append-to-body>
      <el-form :model="opDialog.form" label-width="90px">
        <el-form-item :label="t('wallet.tenantWallet.walletField')">
          <span>{{ opDialog.row?.walletId }} ({{ opDialog.row?.tenantId }})</span>
        </el-form-item>
        <el-form-item :label="t('wallet.tenantWallet.currentBalanceField')">
          <span>{{ money(opDialog.row?.balanceAmount) }}</span>
        </el-form-item>
        <el-form-item :label="t('wallet.tenantWallet.amountField')" required>
          <el-input-number v-model="opDialog.form.amount" :min="0.01" :precision="2" :step="100" controls-position="right" style="width: 220px" />
        </el-form-item>
        <el-form-item :label="t('wallet.tenantWallet.reasonField')" required>
          <el-input v-model="opDialog.form.reason" type="textarea" :rows="2" maxlength="200" show-word-limit :placeholder="t('wallet.tenantWallet.reasonPlaceholder')" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="opDialog.visible = false">{{ t('wallet.tenantWallet.cancel') }}</el-button>
        <el-button :type="opDialog.kind === 'recharge' ? 'primary' : 'warning'" :loading="opDialog.submitting" @click="submitOp">{{ t('wallet.tenantWallet.confirm') }}</el-button>
      </template>
    </el-dialog>

    <!-- 调阈值 -->
    <el-dialog v-model="thresholdDialog.visible" :title="t('wallet.tenantWallet.thresholdDialogTitle')" width="640px" append-to-body>
      <el-form :model="thresholdDialog.form" label-width="110px">
        <el-form-item :label="t('wallet.tenantWallet.walletField')">
          <span>{{ thresholdDialog.row?.walletId }} ({{ thresholdDialog.row?.tenantId }})</span>
        </el-form-item>
        <el-form-item :label="t('wallet.tenantWallet.currentThresholdField')">
          <span>{{ money(thresholdDialog.row?.lowBalanceThreshold) }}</span>
        </el-form-item>
        <el-form-item :label="t('wallet.tenantWallet.newThresholdField')" required>
          <el-input-number
            v-model="thresholdDialog.form.lowBalanceThreshold"
            :min="0"
            :precision="2"
            :step="100"
            controls-position="right"
            style="width: 220px"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="thresholdDialog.visible = false">{{ t('wallet.tenantWallet.cancel') }}</el-button>
        <el-button type="primary" :loading="thresholdDialog.submitting" @click="submitThreshold">{{ t('wallet.tenantWallet.confirm') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { Plus, Search, Refresh, RefreshLeft } from '@element-plus/icons-vue';
import { translate as t } from '@/lang/runtime';
import {
  listTenantWallet,
  initMainWallet,
  manualRecharge,
  manualDeduct,
  updateWalletThreshold,
  updateWalletStatus,
  type TenantWalletVO,
  type WalletOperationForm
} from '@/api/smartdock/tenant-wallet';

defineOptions({ name: 'TenantWallet' });

const { proxy } = getCurrentInstance() as ComponentInternalInstance;

const loading = ref(false);
const walletList = ref<TenantWalletVO[]>([]);
const total = ref(0);
const headerMetrics = computed(() => [
  { label: t('wallet.tenantWallet.metricCount'), value: total.value, hint: t('wallet.tenantWallet.metricCountHint'), tone: 'primary' as const },
  {
    label: t('wallet.tenantWallet.metricPageBalance'),
    value: money(walletList.value.reduce((sum, item) => sum + Number(item.balanceAmount || 0), 0)),
    hint: t('wallet.tenantWallet.metricPageBalanceHint'),
    tone: 'success' as const
  },
  {
    label: t('wallet.tenantWallet.metricPageAvailable'),
    value: money(walletList.value.reduce((sum, item) => sum + Number(item.availableAmount || 0), 0)),
    hint: t('wallet.tenantWallet.metricPageAvailableHint'),
    tone: 'neutral' as const
  },
  {
    label: t('wallet.tenantWallet.metricAbnormal'),
    value: walletList.value.filter((item) => item.status !== 'ACTIVE').length,
    hint: t('wallet.tenantWallet.metricAbnormalHint'),
    tone: 'warning' as const
  }
]);
const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  tenantId: ''
});

const walletTypeLabel = (val: string) => {
  const map: Record<string, string> = { MAIN: t('wallet.tenantWallet.typeMain'), SUB: t('wallet.tenantWallet.typeSub') };
  return map[val] || val || '--';
};

const statusLabel = (s: string) => {
  const map: Record<string, string> = {
    ACTIVE: t('wallet.tenantWallet.statusActive'),
    FROZEN: t('wallet.tenantWallet.statusFrozen'),
    DISABLED: t('wallet.tenantWallet.statusDisabled')
  };
  return map[s] || s || '--';
};

/** 状态药丸：正常=成功 / 冻结=警告 / 停用=中性 */
const statusPillClass = (s: string) => {
  const map: Record<string, string> = { ACTIVE: 'ui-pill--pos', FROZEN: 'ui-pill--warn', DISABLED: 'ui-pill--muted' };
  return map[s] || 'ui-pill--muted';
};

const money = (value?: number) => `${Number(value || 0).toFixed(2)}`;

const getList = async () => {
  loading.value = true;
  try {
    const res: any = await listTenantWallet(queryParams);
    walletList.value = res.rows || [];
    total.value = res.total || 0;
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
  queryParams.pageNum = 1;
  getList();
};

// 初始化钱包
const initDialog = reactive({
  visible: false,
  submitting: false,
  form: { tenantId: '' }
});
const openInit = () => {
  initDialog.form.tenantId = '';
  initDialog.visible = true;
};
const submitInit = async () => {
  initDialog.submitting = true;
  try {
    await initMainWallet(initDialog.form.tenantId || undefined);
    proxy?.$modal.msgSuccess(t('wallet.tenantWallet.initSuccess'));
    initDialog.visible = false;
    getList();
  } finally {
    initDialog.submitting = false;
  }
};

// 充值 / 扣减
const opDialog = reactive({
  visible: false,
  submitting: false,
  title: '',
  kind: 'recharge' as 'recharge' | 'deduct',
  row: null as TenantWalletVO | null,
  form: { amount: 100, reason: '' } as WalletOperationForm
});
const openRecharge = (row: TenantWalletVO) => {
  opDialog.kind = 'recharge';
  opDialog.title = t('wallet.tenantWallet.manualRechargeTitle');
  opDialog.row = row;
  opDialog.form = { amount: 100, reason: '' };
  opDialog.visible = true;
};
const openDeduct = (row: TenantWalletVO) => {
  opDialog.kind = 'deduct';
  opDialog.title = t('wallet.tenantWallet.manualDeductTitle');
  opDialog.row = row;
  opDialog.form = { amount: 100, reason: '' };
  opDialog.visible = true;
};
const submitOp = async () => {
  if (!opDialog.row) return;
  if (!opDialog.form.amount || opDialog.form.amount <= 0) {
    proxy?.$modal.msgWarning(t('wallet.tenantWallet.amountGtZeroWarn'));
    return;
  }
  if (!opDialog.form.reason || !opDialog.form.reason.trim()) {
    proxy?.$modal.msgWarning(t('wallet.tenantWallet.reasonRequiredWarn'));
    return;
  }
  const opAction = opDialog.kind === 'recharge' ? t('wallet.tenantWallet.actionRecharge') : t('wallet.tenantWallet.actionDeduct');
  await proxy?.$modal.confirm(
    t('wallet.tenantWallet.opConfirmPrompt', { walletId: opDialog.row.walletId, action: opAction, amount: money(opDialog.form.amount) })
  );
  opDialog.submitting = true;
  try {
    if (opDialog.kind === 'recharge') {
      await manualRecharge(opDialog.row.walletId, opDialog.form);
    } else {
      await manualDeduct(opDialog.row.walletId, opDialog.form);
    }
    proxy?.$modal.msgSuccess(opDialog.kind === 'recharge' ? t('wallet.tenantWallet.rechargeSuccess') : t('wallet.tenantWallet.deductSuccess'));
    opDialog.visible = false;
    getList();
  } finally {
    opDialog.submitting = false;
  }
};

// 冻结 / 解冻
const onToggleStatus = async (row: TenantWalletVO) => {
  if (row.status === 'DISABLED') return;
  const target = row.status === 'ACTIVE' ? 'FROZEN' : 'ACTIVE';
  const action = target === 'FROZEN' ? t('wallet.tenantWallet.actionFreeze') : t('wallet.tenantWallet.actionUnfreeze');
  await proxy?.$modal.confirm(t('wallet.tenantWallet.toggleStatusConfirm', { action, tenantId: row.tenantId }));
  await updateWalletStatus(row.walletId, target);
  proxy?.$modal.msgSuccess(t('wallet.tenantWallet.toggleStatusSuccess', { action }));
  getList();
};

// 调阈值
const thresholdDialog = reactive({
  visible: false,
  submitting: false,
  row: null as TenantWalletVO | null,
  form: { lowBalanceThreshold: 0 }
});
const openThreshold = (row: TenantWalletVO) => {
  thresholdDialog.row = row;
  thresholdDialog.form.lowBalanceThreshold = Number(row.lowBalanceThreshold || 0);
  thresholdDialog.visible = true;
};
const submitThreshold = async () => {
  if (!thresholdDialog.row) return;
  thresholdDialog.submitting = true;
  try {
    await updateWalletThreshold(thresholdDialog.row.walletId, thresholdDialog.form.lowBalanceThreshold);
    proxy?.$modal.msgSuccess(t('wallet.tenantWallet.thresholdSuccess'));
    thresholdDialog.visible = false;
    getList();
  } finally {
    thresholdDialog.submitting = false;
  }
};

onMounted(getList);
</script>

<style scoped>
.dcs-ops-page {
  min-width: 0;
}
/* 页头主操作与工具栏控件同高 36 */
.dcs-ops-header :deep(.dcs-ops-header__actions) {
  --el-component-size: var(--dcs-control-h);
}
.dcs-ops-header :deep(.dcs-ops-header__actions .el-button:not(.is-text):not(.is-link)) {
  height: var(--dcs-control-h);
}
/* 筛选条与表格同卡：.ui-toolbar 给 1px 底线与 36 高控件 */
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
.ui-row-action.el-button.is-link {
  color: var(--app-muted);
}
.ui-row-action.el-button.is-link:hover {
  color: var(--app-text);
}
.amount-warn {
  color: var(--el-color-warning);
  font-weight: 600;
}
.amount-danger {
  color: var(--el-color-danger);
  font-weight: 600;
}
</style>
