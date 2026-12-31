<template>
  <el-form ref="pwdRef" :model="user" :rules="rules" label-width="80px">
    <el-form-item :label="t('profile.resetPwd.oldPassword')" prop="oldPassword">
      <el-input v-model="user.oldPassword" :placeholder="t('profile.resetPwd.oldPasswordPlaceholder')" type="password" show-password />
    </el-form-item>
    <el-form-item :label="t('profile.resetPwd.newPassword')" prop="newPassword">
      <el-input v-model="user.newPassword" :placeholder="t('profile.resetPwd.newPasswordPlaceholder')" type="password" show-password />
    </el-form-item>
    <el-form-item :label="t('profile.resetPwd.confirmPassword')" prop="confirmPassword">
      <el-input v-model="user.confirmPassword" :placeholder="t('profile.resetPwd.confirmPasswordPlaceholder')" type="password" show-password />
    </el-form-item>
    <el-form-item>
      <el-button type="primary" @click="submit">{{ t('profile.resetPwd.save') }}</el-button>
      <el-button @click="close">{{ t('profile.resetPwd.close') }}</el-button>
    </el-form-item>
  </el-form>
</template>

<script setup lang="ts">
import { updateUserPwd } from '@/api/system/user';
import type { ResetPwdForm } from '@/api/system/user/types';
import { useUserStore } from '@/store/modules/user';
import { translate as t } from '@/lang/runtime';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const router = useRouter();
/** 嵌入宿主（如设置壳安全分节）传 embedded 并监听 close 自己收起，不再关闭整个页签 */
const props = defineProps<{ embedded?: boolean }>();
const emit = defineEmits<{ (e: 'close'): void }>();
const pwdRef = ref<ElFormInstance>();
const user = ref<ResetPwdForm>({
  oldPassword: '',
  newPassword: '',
  confirmPassword: ''
});

const equalToPassword = (rule: any, value: string, callback: any) => {
  if (user.value.newPassword !== value) {
    callback(new Error(t('profile.resetPwd.passwordMismatch')));
  } else {
    callback();
  }
};
const rules = computed(() => ({
  oldPassword: [{ required: true, message: t('profile.resetPwd.oldPasswordRequired'), trigger: 'blur' }],
  newPassword: [
    { required: true, message: t('profile.resetPwd.newPasswordRequired'), trigger: 'blur' },
    {
      min: 6,
      max: 20,
      message: t('profile.resetPwd.passwordLength'),
      trigger: 'blur'
    },
    { pattern: /^[^<>"'|\\]+$/, message: t('profile.resetPwd.passwordInvalidChars'), trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: t('profile.resetPwd.confirmPasswordRequired'), trigger: 'blur' },
    {
      required: true,
      validator: equalToPassword,
      trigger: 'blur'
    }
  ]
}));

/** 提交按钮 */
const submit = () => {
  pwdRef.value?.validate(async (valid: boolean) => {
    if (valid) {
      await updateUserPwd(user.value.oldPassword, user.value.newPassword);
      // 平台转向 B5（2026-12-14）：改完密码，「还在用默认密码」的软提示条当场收起
      const userStore = useUserStore();
      userStore.defaultPwdPrompt = false;
      // 改密成功后服务端踢掉该账号全部会话（含当前）：只清本地登录态再回登录页
      // （不发登出请求：会话已死，调了会先撞 401 弹「登录状态已过期」框）。
      userStore.clearSession();
      proxy?.$modal.msgSuccess(t('profile.resetPwd.updateSuccess'));
      await router.replace('/login');
    }
  });
};
/** 关闭按钮 */
const close = () => {
  if (props.embedded) {
    emit('close');
    return;
  }
  proxy?.$tab.closePage();
};
</script>
