<template>
  <el-dropdown trigger="click" @command="handleLanguageChange">
    <div class="lang-select--style">
      <svg-icon icon-class="language" />
    </div>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item :disabled="appStore.language === 'zh_CN'" command="zh_CN">简体中文</el-dropdown-item>
        <el-dropdown-item :disabled="appStore.language === 'en_US'" command="en_US">English</el-dropdown-item>
        <el-dropdown-item :disabled="appStore.language === 'tr_TR'" command="tr_TR">Türkçe</el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n';
import { useAppStore } from '@/store/modules/app';
import { applyLocale } from '@/lang';
import SvgIcon from '@/components/SvgIcon/index.vue';

const appStore = useAppStore();
const { t } = useI18n();

const handleLanguageChange = (lang: string) => {
  const next = applyLocale(lang);
  appStore.changeLanguage(next);
  ElMessage.success(t('shell.languageSwitched'));
};
</script>

<style lang="scss" scoped>
.lang-select--style {
  font-size: 18px;
  line-height: 50px;
}
</style>
