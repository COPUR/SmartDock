<template>
  <el-form ref="userRef" :model="userForm" :rules="rules" label-width="80px">
    <el-form-item :label="t('profile.userInfo.nickName')" prop="nickName">
      <el-input v-model="userForm.nickName" maxlength="30" />
    </el-form-item>
    <el-form-item :label="t('profile.userInfo.phoneNumber')" prop="phonenumber">
      <el-input v-model="userForm.phonenumber" maxlength="11" />
    </el-form-item>
    <!-- 邮箱不在基本资料表单编辑（批B Q2-B）：邮箱是忘记密码找回通道，变更须走左侧「绑定/更换」的收件验证流程 -->
    <el-form-item :label="t('profile.userInfo.gender')">
      <el-radio-group v-model="userForm.sex">
        <el-radio value="0">{{ t('profile.userInfo.male') }}</el-radio>
        <el-radio value="1">{{ t('profile.userInfo.female') }}</el-radio>
      </el-radio-group>
    </el-form-item>
    <el-form-item>
      <el-button type="primary" @click="submit">{{ t('profile.userInfo.save') }}</el-button>
      <el-button @click="close">{{ t('profile.userInfo.close') }}</el-button>
    </el-form-item>
  </el-form>
</template>

<script setup lang="ts">
import { updateUserProfile } from '@/api/system/user';
import { propTypes } from '@/utils/propTypes';
import { translate as t } from '@/lang/runtime';

const props = defineProps({
  user: propTypes.any.isRequired
});
const userForm = computed(() => props.user);
const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const userRef = ref<ElFormInstance>();
const rules = computed<ElFormRules>(() => ({
  nickName: [{ required: true, message: t('profile.userInfo.nickNameRequired'), trigger: 'blur' }],
  phonenumber: [
    {
      required: true,
      message: t('profile.userInfo.phoneRequired'),
      trigger: 'blur'
    },
    { pattern: /^1[3456789][0-9]\d{8}$/, message: t('profile.userInfo.phoneInvalid'), trigger: 'blur' }
  ]
}));

/** 提交按钮（剔除 email：邮箱是找回通道，变更走左侧「绑定/更换」验证流程；后端对 email 置 null 双保险） */
const submit = () => {
  userRef.value?.validate(async (valid: boolean) => {
    if (valid) {
      const { email: _omit, ...payload } = { ...(props.user as any) };
      await updateUserProfile(payload);
      proxy?.$modal.msgSuccess(t('profile.userInfo.updateSuccess'));
    }
  });
};
/** 关闭按钮 */
const close = () => {
  proxy?.$tab.closePage();
};
</script>
