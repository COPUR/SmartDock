<template>
  <div class="srf" :aria-label="t('sandbox.resourceForm.ariaLabel')">
    <div v-if="loading && !loaded" class="srf-state">{{ t('sandbox.resourceForm.loading') }}</div>
    <div v-else-if="error && !loaded" class="srf-error" role="alert">
      <b>{{ t('sandbox.resourceForm.loadErrorTitle') }}</b>
      <p>{{ error }}</p>
      <el-button size="small" @click="loadConfig">{{ t('sandbox.resourceForm.retry') }}</el-button>
    </div>
    <template v-else>
      <p class="srf-note">{{ t('sandbox.resourceForm.appliesToNewNote') }}</p>
      <div class="srf-form">
        <label class="srf-field">
          <span>{{ t('sandbox.resourceForm.cpuLabel') }}</span>
          <el-input-number
            v-model="form.cpu"
            :min="SANDBOX_LIMITS.cpu.min"
            :max="SANDBOX_LIMITS.cpu.max"
            :step="1"
            :precision="0"
            :disabled="disabled"
            :aria-label="t('sandbox.resourceForm.cpuAria')"
          />
        </label>
        <label class="srf-field">
          <span>{{ t('sandbox.resourceForm.memoryLabel') }}</span>
          <el-input-number
            v-model="form.memoryMiB"
            :min="SANDBOX_LIMITS.memoryMiB.min"
            :max="SANDBOX_LIMITS.memoryMiB.max"
            :step="128"
            :disabled="disabled"
            :aria-label="t('sandbox.resourceForm.memoryAria')"
          />
        </label>
        <label class="srf-field">
          <span>{{ t('sandbox.resourceForm.diskLabel') }}</span>
          <el-input-number
            v-model="form.diskWatchdogMiB"
            :min="SANDBOX_LIMITS.diskWatchdogMiB.min"
            :max="SANDBOX_LIMITS.diskWatchdogMiB.max"
            :step="128"
            :disabled="disabled"
            :aria-label="t('sandbox.resourceForm.diskAria')"
          />
          <small class="srf-field-note">{{ t('sandbox.resourceForm.diskNote') }}</small>
        </label>
      </div>
      <p v-if="errors.length" class="srf-error-line" role="alert">{{ errors.join(t('sandbox.resourceForm.errorJoiner')) }}</p>
      <p v-if="error && loaded" class="srf-error-line" role="alert">{{ error }}</p>
      <div class="srf-actions">
        <el-button v-if="!disabled" size="small" type="primary" plain :loading="saving" @click="onSave">
          {{ t('sandbox.resourceForm.saveBtn') }}
        </el-button>
        <span v-else class="srf-note">{{ t('sandbox.resourceForm.readonlyNote') }}</span>
        <span v-if="!disabled" class="srf-note">{{ t('sandbox.resourceForm.appliesToNewShort') }}</span>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
/**
 * 企业后台「运行与存储 → 运行环境」的资源参数块（Q4-1：后台管配）。
 * 复用原有 GET/POST /assistant/runtime/sandbox/config 与校验纯函数；不放独立卡片边框，
 * 由宿主 SectionCard 承载（不再在 SectionCard 里套 .rt-card）。
 */
import { computed, onMounted, reactive, ref } from 'vue';
import { ElMessage } from 'element-plus';
import { translate as t } from '@/lang/runtime';
import { getSandboxConfig, saveSandboxConfig } from '@/api/smartdock/assistant/runtime';
import {
  DEFAULT_SANDBOX_CONFIG,
  normalizeSandboxConfig,
  SANDBOX_LIMITS,
  validateSandboxConfig,
  type SandboxConfig
} from './runtimePanel';

const props = withDefaults(defineProps<{ readonly?: boolean; degraded?: boolean }>(), {
  readonly: false,
  degraded: false
});

const disabled = computed(() => props.readonly || props.degraded);

const form = reactive<SandboxConfig>({ ...DEFAULT_SANDBOX_CONFIG });
const loaded = ref(false);
const loading = ref(false);
const error = ref('');
const errors = ref<string[]>([]);
const saving = ref(false);
let seq = 0;

function applyConfig(next: SandboxConfig) {
  form.cpu = next.cpu;
  form.memoryMiB = next.memoryMiB;
  form.diskWatchdogMiB = next.diskWatchdogMiB;
}

async function loadConfig() {
  const my = ++seq;
  loading.value = true;
  error.value = '';
  try {
    const res = await getSandboxConfig();
    if (my !== seq) return;
    applyConfig(normalizeSandboxConfig(res));
    loaded.value = true;
  } catch (e: any) {
    if (my !== seq) return;
    error.value = String(e?.message || t('sandbox.resourceForm.loadFailedFallback'));
  } finally {
    if (my === seq) loading.value = false;
  }
}

async function onSave() {
  if (disabled.value || saving.value) return;
  const checked = validateSandboxConfig({ ...form });
  errors.value = checked.errors;
  if (!checked.ok) return;
  const my = ++seq;
  saving.value = true;
  error.value = '';
  try {
    const res = await saveSandboxConfig({ ...checked.value });
    if (my !== seq) return;
    const next =
      res && typeof res === 'object' && Object.keys(res as object).length
        ? normalizeSandboxConfig(res)
        : { ...checked.value };
    applyConfig(next);
    loaded.value = true;
    ElMessage.success(t('sandbox.resourceForm.saveSuccess'));
  } catch (e: any) {
    if (my === seq) error.value = String(e?.message || t('sandbox.resourceForm.saveFailedFallback'));
  } finally {
    if (my === seq) saving.value = false;
  }
}

onMounted(() => {
  void loadConfig();
});
</script>

<style scoped lang="scss">
.srf {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
  padding: 12px 0 14px;
  color: var(--app-text);
  font-size: var(--dcs-font-base);
  line-height: 1.5;
}
.srf-state {
  margin: 0;
  padding: 10px;
  border: 1px solid var(--app-rule);
  border-radius: var(--dcs-radius-sm);
  background: var(--app-ground);
  color: var(--app-muted);
  font-size: var(--dcs-font-xs);
}
.srf-error {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
  margin: 0;
  padding: 10px;
  border: 1px solid var(--el-color-danger);
  border-radius: var(--dcs-radius-sm);
  background: var(--app-ground);
  font-size: var(--dcs-font-xs);

  b {
    color: var(--app-text);
  }
  p {
    margin: 0;
    color: var(--app-muted);
    overflow-wrap: anywhere;
  }
}
.srf-note {
  margin: 0;
  color: var(--app-muted);
  font-size: var(--dcs-font-xs);
  overflow-wrap: anywhere;
}
.srf-form {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 12px;
  align-items: start;
}
.srf-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  color: var(--app-text);
  font-size: var(--dcs-font-base);
}
.srf-field-note {
  color: var(--app-muted);
  font-size: var(--dcs-font-xs);
  overflow-wrap: anywhere;
}
.srf-error-line {
  margin: 0;
  color: var(--el-color-danger);
  font-size: var(--dcs-font-xs);
  overflow-wrap: anywhere;
}
.srf-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
@media (max-width: 640px) {
  .srf-form {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
