<template>
  <el-dropdown trigger="click" @command="handleLanguageChange">
    <div class="lang-select--style" :aria-label="t('navbar.language')">
      <svg-icon icon-class="language" />
    </div>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item
          v-for="item in localeOptions"
          :key="item.value"
          :disabled="appStore.language === item.value"
          :command="item.value"
        >
          {{ item.label }}
        </el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>

<script setup lang="ts">
import { ElMessage } from 'element-plus';
import { LanguageEnum } from '@/enums/LanguageEnum';
import { LANGUAGE_DISPLAY_NAMES, SUPPORTED_LOCALES, applyLocale, translate as t } from '@/lang/runtime';
import { useAppStore } from '@/store/modules/app';
import SvgIcon from '@/components/SvgIcon/index.vue';

const appStore = useAppStore();

const localeOptions = SUPPORTED_LOCALES.map((code) => ({
  value: code,
  label: LANGUAGE_DISPLAY_NAMES[code]
}));

const handleLanguageChange = (lang: LanguageEnum) => {
  const applied = applyLocale(lang);
  appStore.changeLanguage(applied);
  ElMessage.success(t('navbar.switchLanguageSuccess'));
};
</script>

<style lang="scss" scoped>
.lang-select--style {
  font-size: 18px;
  line-height: 50px;
}
</style>
