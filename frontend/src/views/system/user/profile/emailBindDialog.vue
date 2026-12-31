<template>
  <el-dialog
    v-model="visible"
    :title="props.current ? t('profile.emailBind.titleChange') : t('profile.emailBind.titleBind')"
    width="640px"
    append-to-body
    :close-on-click-modal="false"
    class="email-bind"
    @closed="resetState"
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-width="80px">
      <el-form-item v-if="props.current" :label="t('profile.emailBind.currentEmail')">
        <span class="email-bind__current">{{ props.current }}</span>
      </el-form-item>
      <el-form-item :label="t('profile.emailBind.newEmail')" prop="email">
        <el-input v-model="form.email" maxlength="50" :placeholder="t('profile.emailBind.newEmailPlaceholder')" />
      </el-form-item>
      <el-form-item :label="t('profile.emailBind.code')" prop="code">
        <div class="email-bind__code">
          <el-input v-model="form.code" maxlength="6" :placeholder="t('profile.emailBind.codePlaceholder')" @keyup.enter="handleBind" />
          <el-button :disabled="countdown > 0" :loading="sending" @click="handleSendCode">
            {{ countdown > 0 ? t('profile.emailBind.resendAfter', { seconds: countdown }) : t('profile.emailBind.sendCode') }}
          </el-button>
        </div>
      </el-form-item>
    </el-form>
    <p class="email-bind__hint">{{ t('profile.emailBind.hint') }}</p>
    <template #footer>
      <el-button @click="visible = false">{{ t('profile.emailBind.cancel') }}</el-button>
      <el-button type="primary" :loading="submitting" @click="handleBind">{{ t('profile.emailBind.confirmBind') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/**
 * 个人信息·邮箱自助绑定弹窗（批B 2026-09-26 拍板 Q2-B）
 * 流程：输新邮箱 → 发码到该邮箱（所有权验证，60 秒限发）→ 输码 → 确认绑定。
 * 邮箱已被占用/格式错误/码错误由后端校验并报错，前端原样 toast。
 */
import { bindEmail, sendEmailBindCode } from '@/api/system/user';
import { translate as t } from '@/lang/runtime';

const props = defineProps<{ current?: string }>();
const emit = defineEmits<{ (e: 'bound'): void }>();
const visible = defineModel<boolean>({ default: false });

const formRef = ref<ElFormInstance>();
const form = reactive({ email: '', code: '' });
const sending = ref(false);
const submitting = ref(false);
const countdown = ref(0);
let timer: ReturnType<typeof setInterval> | null = null;

const rules = computed<ElFormRules>(() => ({
  email: [
    { required: true, message: t('profile.emailBind.emailRequired'), trigger: 'blur' },
    { type: 'email', message: t('profile.emailBind.emailInvalid'), trigger: ['blur', 'change'] }
  ],
  code: [
    { required: true, message: t('profile.emailBind.codeRequired'), trigger: 'blur' },
    { pattern: /^\d{6}$/, message: t('profile.emailBind.codeInvalid'), trigger: 'blur' }
  ]
}));

const startCountdown = () => {
  countdown.value = 60;
  timer && clearInterval(timer);
  timer = setInterval(() => {
    countdown.value--;
    if (countdown.value <= 0 && timer) {
      clearInterval(timer);
      timer = null;
    }
  }, 1000);
};

const handleSendCode = () => {
  formRef.value?.validateField('email', async (valid: boolean) => {
    if (!valid) return;
    sending.value = true;
    try {
      const res: any = await sendEmailBindCode(form.email.trim());
      ElMessage.success(t('profile.emailBind.codeSent', { target: res.data || form.email.trim() }));
      form.code = '';
      startCountdown();
    } finally {
      sending.value = false;
    }
  });
};

const handleBind = () => {
  formRef.value?.validate(async (valid: boolean) => {
    if (!valid) return;
    submitting.value = true;
    try {
      await bindEmail({ email: form.email.trim(), code: form.code.trim() });
      ElMessage.success(t('profile.emailBind.bindSuccess'));
      emit('bound');
      visible.value = false;
    } finally {
      submitting.value = false;
    }
  });
};

const resetState = () => {
  form.email = '';
  form.code = '';
  // 清校验态（深挖审核 Q8④）：resetState 原来只清值不清红字——输错邮箱关窗重开后，
  // 空弹窗上还挂着上一次"请输入正确的邮箱地址"，100% 复现
  formRef.value?.clearValidate();
  if (timer) {
    clearInterval(timer);
    timer = null;
  }
  countdown.value = 0;
};

onBeforeUnmount(() => {
  if (timer) clearInterval(timer);
});
</script>

<style lang="scss" scoped>
.email-bind__current {
  color: var(--app-faint);
  word-break: break-all;
}
.email-bind__code {
  display: flex;
  gap: 12px;
  width: 100%;
  .el-input {
    flex: 1;
  }
  .el-button {
    flex-shrink: 0;
    min-width: 116px;
  }
}
.email-bind__hint {
  margin: 0;
  color: var(--app-faint);
  font-size: 12px;
  line-height: 1.7;
}
</style>
