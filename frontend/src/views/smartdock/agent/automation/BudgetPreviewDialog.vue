<template>
  <el-dialog v-model="visible" :title="t('monitor.budget.dialogTitle')" width="480px" append-to-body>
    <div v-loading="loading" class="pv-body">
      <template v-if="data">
        <template v-if="billingOff">
          <p class="pv-tip">{{ billingOffText }}</p>
        </template>
        <template v-else>
          <div class="pv-line">
            <span>{{ t('monitor.budget.estimateBasisLabel') }}</span>
            <b>{{ estimateText }}</b>
          </div>
          <div class="pv-line">
            <span>{{ t('monitor.budget.weeklyUsedBudgetLabel') }}</span>
            <b>{{
              data.weeklyBudget > 0
                ? t('monitor.budget.weeklyWithBudget', { used: data.weeklyUsed, budget: data.weeklyBudget })
                : t('monitor.budget.weeklyNoBudget', { used: data.weeklyUsed })
            }}</b>
          </div>
          <div class="pv-line">
            <span>{{ t('monitor.budget.perRunBudgetLabel') }}</span>
            <b>{{ data.perRunBudget > 0 ? t('monitor.budget.perRunCredits', { budget: data.perRunBudget }) : t('monitor.budget.perRunUnlimited') }}</b>
          </div>
          <div class="pv-line">
            <span>{{ t('monitor.budget.conclusionLabel') }}</span>
            <b :class="data.wouldBlock ? 'pv-warn' : 'pv-ok'">{{ data.reasonText }}</b>
          </div>
          <p class="pv-tip">{{ t('monitor.budget.dryRunNote') }}</p>
        </template>
      </template>
      <div v-else-if="failed" class="pv-tip">{{ t('monitor.budget.loadFailedTip') }}</div>
    </div>
    <template #footer>
      <el-button @click="visible = false">{{ t('monitor.budget.closeBtn') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed } from 'vue';
import { translate as t } from '@/lang/runtime';
import type { AutomationBudgetPreview } from '@/api/smartdock/assistant/automation';
import { getBillingOffBudgetText, isBillingOff } from './budgetState';

/** 试运行结果弹窗（列表行与详情页共用；Q1 板三态文案由后端 reasonText 提供） */
const props = defineProps<{
  modelValue: boolean;
  loading: boolean;
  failed: boolean;
  data: AutomationBudgetPreview | null;
}>();

const emit = defineEmits<{ 'update:modelValue': [boolean] }>();

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
});

/** Q4-1：计费关闭时不展示假 0 的估算/预算行 */
const billingOff = computed(() => isBillingOff(props.data));
const billingOffText = computed(() => getBillingOffBudgetText());

/**
 * 估算依据一句话。估到 0 分两种情况：这次运行真没消耗，或运行早于两层账本、
 * 流水没挂 automation_run_id（本批迁移不回填历史）——后者说「约 0 积分」会让人
 * 以为上次真没花钱，所以统一说实话：没查到这次运行的消耗记录（2026-12-13 二轮审计）。
 */
const estimateText = computed(() => {
  const d = props.data;
  if (!d) return '';
  if (!d.hasHistory) return t('monitor.budget.noHistoryEstimate');
  if (d.estimatedCredits === 0) return t('monitor.budget.zeroCreditEstimate');
  return t('monitor.budget.recentEstimate', { credits: d.estimatedCredits });
});
</script>

<style lang="scss" scoped>
.pv-body {
  min-height: 132px;
}
.pv-line {
  display: flex;
  gap: 12px;
  padding: 8px 0;
  border-bottom: 1px solid var(--app-rule);
  font-size: var(--dcs-font-sm);

  > span {
    flex: 0 0 100px;
    color: var(--app-muted);
  }
  > b {
    flex: 1 1 auto;
    min-width: 0;
    color: var(--app-text);
    font-weight: 500;
    line-height: 1.5;
  }
  &:last-of-type {
    border-bottom: none;
  }
}
.pv-ok {
  color: var(--el-color-success);
}
.pv-warn {
  color: var(--el-color-warning);
}
.pv-tip {
  margin: 10px 0 0;
  color: var(--app-faint);
  font-size: var(--dcs-font-xs);
  line-height: 1.5;
}
</style>
