<template>
  <div class="dcs-ops-page">
    <div class="ui-empty">
      <p class="ui-empty__title">{{ t('wallet.legacyOrderRedirect.title') }}</p>
      <p class="ui-empty__hint">{{ t('wallet.legacyOrderRedirect.hint') }}</p>
      <div class="ui-empty__actions">
        <el-button type="primary" @click="goOrders">{{ t('wallet.legacyOrderRedirect.action') }}</el-button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * 旧钱包订单页（Q4-1）：路由层旧地址已 redirect，但隐藏菜单/深链仍可能命中本组件；
 * 这里统一跳转到「账户与账单 → 充值订单」，避免维护第二套 add/confirm 界面。
 */
import { useRouter } from 'vue-router';
import { onMounted } from 'vue';
import { translate as t } from '@/lang/runtime';

defineOptions({ name: 'WalletPaymentOrder' });

const router = useRouter();
const goOrders = () => router.replace({ path: '/tenant/account-billing', query: { tab: 'orders' } });

onMounted(goOrders);
</script>

<style scoped>
.dcs-ops-page {
  min-width: 0;
}
</style>
