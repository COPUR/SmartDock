/**
 * 接线守卫（Q4-1 商业化 P0）：
 * 充值订单页「申请（金额 + 凭证号）→ 确认入账」拆成 add/confirm 两个接口；
 * confirm 按钮按 smartdock:payment-order:confirm 显隐并带二次确认；
 * 自托管默认隐藏套餐/直充入口；旧钱包订单页跳新页。
 */
import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import zhWallet from '@/lang/modules/wallet.zh_CN';
import enWallet from '@/lang/modules/wallet.en_US';
import trWallet from '@/lang/modules/wallet.tr_TR';

const read = (rel: string) => readFileSync(resolve(__dirname, rel), 'utf8');
const ordersTab = read('components/OrdersTab.vue');
const overview = read('components/OverviewTab.vue');
const oldOrders = read('../wallet-payment-order/index.vue');
const creditPage = read('../ai-credit/index.vue');
const api = read('../../../api/smartdock/wallet-payment-order/index.ts');

describe('充值订单页签 · add / confirm 接线', () => {
  it('用 addWalletPaymentOrder 提交申请，不再用旧 create 即时入账', () => {
    expect(ordersTab).toContain('addWalletPaymentOrder');
    expect(ordersTab).not.toContain('createWalletPaymentOrder');
    expect(ordersTab).toContain('buildOrderApplyPayload(');
    expect(api).toContain('addWalletPaymentOrder');
    expect(api).not.toContain('createWalletPaymentOrder');
  });
  it('凭证号字段必填 + 人话校验，历史订单可展示凭证号', () => {
    expect(ordersTab).toContain('voucherNo');
    expect(ordersTab).toContain('validateVoucherNo');
    expect(ordersTab).toContain("t('wallet.ordersTab.colVoucherNo')");
    expect(ordersTab).toContain("t('wallet.ordersTab.colRemark')");
    expect(zhWallet.ordersTab.colVoucherNo).toBe('凭证号');
    expect(zhWallet.ordersTab.colRemark).toBe('备注');
    expect(enWallet.ordersTab.colVoucherNo.length).toBeGreaterThan(0);
    expect(trWallet.ordersTab.colVoucherNo.length).toBeGreaterThan(0);
  });
  it('确认入账按钮按 smartdock:payment-order:confirm 显隐，点击前二次确认', () => {
    expect(ordersTab).toContain("v-hasPermi=\"['smartdock:payment-order:confirm']\"");
    expect(ordersTab).toContain('onConfirm');
    expect(ordersTab).toMatch(/async \(row: WalletPaymentOrderVO\) => \{[\s\S]{0,500}\$modal\.confirm\([\s\S]{0,260}confirmWalletPaymentOrder\(row\.orderId\)/);
    expect(ordersTab).toContain('confirmWalletPaymentOrder(row.orderId)');
  });
  it('关闭按钮仍按 smartdock:payment-order:close 显隐', () => {
    expect(ordersTab).toContain("v-hasPermi=\"['smartdock:payment-order:close']\"");
  });
  it('申请入口文案不再叫直充，空态不再引导去账户总览直接点充值', () => {
    expect(ordersTab).toContain("t('wallet.ordersTab.applyRecharge')");
    expect(zhWallet.ordersTab.applyRecharge).toBe('申请充值');
    expect(enWallet.ordersTab.applyRecharge.length).toBeGreaterThan(0);
    expect(trWallet.ordersTab.applyRecharge.length).toBeGreaterThan(0);
    expect(ordersTab).not.toContain('在「账户总览」页签直接点「充值」');
  });
});

describe('账户总览 · 直充/购买入口可见性', () => {
  it('直充按钮保留 smartdock:wallet:recharge 权限门，并受自托管商用入口开关控制', () => {
    expect(overview).toContain("v-hasPermi=\"['smartdock:wallet:recharge']\"");
    expect(overview).toContain('showCommercial');
    expect(overview).toContain('canShowCommercialEntry');
    expect(overview).toContain("import { canShowCommercialEntry } from '@/utils/commercialEntry'");
  });
  it('没有直充权限但有订单权限时给出「申请充值」入口，跳订单页签', () => {
    expect(overview).toContain('permOrders');
    expect(overview).toContain("checkPermi(['smartdock:payment-order:list'])");
    expect(overview).toContain('申请充值');
    expect(overview).toMatch(/router\.push\(\{ path: '\/tenant\/account-billing', query: \{ tab: 'orders' \} \}\)/);
  });
  it('套餐购买入口自托管默认隐藏', () => {
    expect(overview).toMatch(/v-if="showCommercial"[^>]*@click="goCredit"/);
  });
});

describe('积分套餐页与旧钱包订单页', () => {
  it('积分套餐页购买按钮受自托管开关控制', () => {
    expect(creditPage).toContain('canShowCommercialEntry');
    expect(creditPage).toMatch(/v-if="showCommercial"[\s\S]{0,200}smartdock:aicredit:subscribe/);
    expect(creditPage).toMatch(/v-if="canUpgrade\(p\) && showCommercial"/);
  });
  it('旧钱包订单页仍可达时跳转新页签', () => {
    expect(oldOrders).toContain("path: '/tenant/account-billing'");
    expect(oldOrders).toContain("tab: 'orders'");
  });
});
