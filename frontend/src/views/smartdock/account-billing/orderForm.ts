/**
 * 充值申请（Q4-1 商业化 P0：申请 → owner/平台确认入账）的表单校验与提交载荷。
 * 人话提示、不改接口路径；纯函数，node 环境可单测。
 */
import { translate as t } from '@/lang/runtime';

export interface RechargeApplyForm {
  walletId?: number | string | null;
  amount?: number | string | null;
  channel?: string;
  voucherNo?: string;
  remark?: string;
}

export interface RechargeApplyPayload {
  /** 雪花 ID 超过 JS 安全整数（2^53），必须按字符串提交，避免被四舍五入成别人的钱包 */
  walletId: string;
  amount: number;
  channel: string;
  voucherNo: string;
  remark: string;
}

export function validateWalletId(value: unknown): string {
  const s = String(value ?? '').trim();
  if (!s) return t('wallet.orderForm.walletIdRequired');
  if (!/^[1-9]\d{0,19}$/.test(s)) return t('wallet.orderForm.walletIdInvalid');
  return '';
}

export interface WalletOptionLike {
  walletId?: number | string | null;
  tenantId?: string | number | null;
  tenantName?: string | null;
}

/** 钱包下拉选项：单位名（缺省用租户编号）+ 钱包 ID 尾 4 位，方便区分同租户多钱包 */
export function walletOptionLabel(wallet: WalletOptionLike): string {
  const tenantName = String(wallet.tenantName ?? '').trim();
  const tenantId = String(wallet.tenantId ?? '').trim();
  const owner = tenantName || t('wallet.orderForm.tenantFallback', { id: tenantId || t('wallet.orderForm.unknown') });
  const id = String(wallet.walletId ?? '').trim();
  const tail = id.length > 4 ? `…${id.slice(-4)}` : id;
  return t('wallet.orderForm.walletOptionLabel', { owner, tail });
}

export function validateApplyAmount(value: unknown): string {
  if (value === null || value === undefined || String(value).trim() === '') return t('wallet.orderForm.amountRequired');
  const n = Number(value);
  if (!Number.isFinite(n) || n <= 0) return t('wallet.orderForm.amountInvalid');
  return '';
}

export function validateVoucherNo(value: unknown): string {
  const s = String(value ?? '').trim();
  if (!s) return t('wallet.orderForm.voucherRequired');
  if (s.length > 64) return t('wallet.orderForm.voucherMaxLength');
  return '';
}

export function validateRemark(value: unknown): string {
  const s = String(value ?? '').trim();
  if (s.length > 200) return t('wallet.orderForm.remarkMaxLength');
  return '';
}

/** 提交载荷：去首尾空格、金额转数字、钱包 ID 保持字符串（雪花 ID 防精度丢失）、渠道缺省 MANUAL */
export function buildOrderApplyPayload(form: RechargeApplyForm): RechargeApplyPayload {
  return {
    walletId: String(form.walletId ?? '').trim(),
    amount: Number(form.amount),
    channel: String(form.channel || 'MANUAL').trim() || 'MANUAL',
    voucherNo: String(form.voucherNo ?? '').trim(),
    remark: String(form.remark ?? '').trim()
  };
}
