<template>
  <el-drawer
    :model-value="modelValue"
    :size="drawerSize"
    :with-header="false"
    append-to-body
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <div class="mkt-src">
      <div class="mkt-src-head">
        <b class="mkt-src-title">{{ t('market.sources.title') }}</b>
        <button class="mkt-src-btn" type="button" @click="openAdd"><IconSpan name="plus" :size="13" /> {{ t('market.sources.addBtn') }}</button>
        <button class="mkt-src-x" type="button" :aria-label="t('market.sources.closeAria')" @click="close"><IconSpan name="x" :size="14" /></button>
      </div>
      <p class="mkt-src-hint">{{ t('market.sources.hint') }}</p>

      <div v-if="loading" class="mkt-src-loading" :aria-label="t('market.sources.loadingAria')">
        <div v-for="i in 3" :key="i" class="mkt-src-skel" />
      </div>

      <div v-else-if="error" class="mkt-src-state">
        <b>{{ t('market.sources.loadErrorTitle') }}</b>
        <button class="mkt-src-btn" type="button" @click="load">{{ t('market.sources.retry') }}</button>
      </div>

      <div v-else-if="sources.length === 0" class="mkt-src-state">
        <b>{{ t('market.sources.emptyTitle') }}</b>
        <p>{{ t('market.sources.emptyHint') }}</p>
      </div>

      <table v-else class="mkt-src-table" :aria-label="t('market.sources.tableAria')">
        <thead>
          <tr>
            <th>{{ t('market.sources.colName') }}</th>
            <th>{{ t('market.sources.colType') }}</th>
            <th>{{ t('market.sources.colCount') }}</th>
            <th>{{ t('market.sources.colTime') }}</th>
            <th>{{ t('market.sources.colActions') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="s in sources" :key="s.id">
            <td :data-label="t('market.sources.colName')">{{ s.name }}</td>
            <td :data-label="t('market.sources.colType')">
              <span class="mkt-src-badge" :class="s.kind === 'OFFICIAL' ? 'official' : ''">{{ s.kind === 'OFFICIAL' ? t('market.sources.typeOfficial') : t('market.sources.typeCustom') }}</span>
              <!-- 官方源随版本走，不给删：一句人话说明原因，不摆一枚永远点不了的灰按钮 -->
              <template v-if="s.kind === 'OFFICIAL'">
                <span class="mkt-src-badge builtin">{{ t('market.sources.badgeBuiltin') }}</span>
                <span class="mkt-src-why" :title="t('market.sources.officialReasonTitle')">{{ t('market.sources.officialReasonLine1') }}<br class="mkt-src-br" />{{ t('market.sources.officialReasonLine2') }}</span>
              </template>
            </td>
            <td :data-label="t('market.sources.colCount')">{{ s.extensionCount }}</td>
            <td :data-label="t('market.sources.colTime')">{{ s.updatedAt || '—' }}</td>
            <td :data-label="t('market.sources.colActions')">
              <button v-if="s.kind !== 'OFFICIAL'" class="mkt-src-btn danger" type="button" :disabled="busyId === s.id" @click="onDelete(s)">
                {{ busyId === s.id ? t('market.sources.deleting') : t('market.sources.deleteBtn') }}
              </button>
              <span v-else class="mkt-src-dash" aria-hidden="true">—</span>
            </td>
          </tr>
        </tbody>
      </table>

      <!-- 添加来源：名称 + 清单 JSON（可从本地 .json 文件读入，不上传到别处） -->
      <el-dialog
        :model-value="addVisible"
        :title="t('market.sources.addDialogTitle')"
        width="min(520px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
        @update:model-value="
          (v: boolean) => {
            if (!v) closeAdd();
          }
        "
      >
        <div class="mkt-src-form">
          <label class="mkt-src-field">
            <span class="mkt-src-label">{{ t('market.sources.nameLabel') }}</span>
            <input v-model="form.name" class="mkt-src-input" type="text" maxlength="64" :placeholder="t('market.sources.namePlaceholder')" />
          </label>
          <label class="mkt-src-field">
            <span class="mkt-src-label">{{ t('market.sources.manifestLabel') }}</span>
            <textarea
              v-model="form.manifest"
              class="mkt-src-textarea"
              rows="8"
              :placeholder="t('market.sources.manifestPlaceholder')"
            ></textarea>
          </label>
          <div class="mkt-src-fileline">
            <button class="mkt-src-btn" type="button" @click="pickFile">{{ t('market.sources.pickFileBtn') }}</button>
            <span class="mkt-src-filehint">{{ t('market.sources.pickFileHint') }}</span>
            <input ref="fileInput" class="mkt-src-file" type="file" accept=".json,application/json" @change="onFile" />
          </div>
        </div>
        <template #footer>
          <div class="mkt-src-foot">
            <button class="mkt-src-btn" type="button" @click="closeAdd">{{ t('market.sources.cancelBtn') }}</button>
            <button class="mkt-src-btn dark" type="button" :disabled="adding" @click="onAdd">{{ adding ? t('market.sources.addingBtn') : t('market.sources.submitAddBtn') }}</button>
          </div>
        </template>
      </el-dialog>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
/**
 * 来源管理面板（工单 F3 §3.7，超管）：看来源清单、添加自定义源、删自定义源。
 * 官方源不给删（随版本更新）；删自定义源保留已安装扩展。
 * 增删成功后发 changed，让目录页刷新目录与来源；确认弹窗与 toast 在本组件内闭环。
 */
import { ref, watch, onBeforeUnmount, onMounted, computed } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { translate as t } from '@/lang/runtime';
import IconSpan from '@/components/Assistant/IconSpan.vue';
import { addMarketSource, deleteMarketSource, getMarketSources, type MarketSource } from '@/api/smartdock/market';

/** 单个清单的体积上限（与后端一致）：200KB */
const MANIFEST_MAX_BYTES = 200 * 1024;

const props = defineProps<{ modelValue: boolean }>();

const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void;
  (e: 'changed'): void;
}>();

const loading = ref(false);
const error = ref(false);
const sources = ref<MarketSource[]>([]);
const busyId = ref<string>('');

async function load() {
  loading.value = true;
  error.value = false;
  try {
    const res = await getMarketSources();
    sources.value = ((res as unknown as { data?: MarketSource[] })?.data ?? []) as MarketSource[];
  } catch {
    // 错误 toast 由 request 拦截器统一弹；面板内切失败态给一枚重试
    error.value = true;
  } finally {
    loading.value = false;
  }
}

watch(
  () => props.modelValue,
  (v) => {
    if (v) void load();
  }
);

const narrow = ref(false);
const drawerSize = computed(() => (narrow.value ? '100%' : '520px'));
const syncNarrow = () => {
  narrow.value = typeof window !== 'undefined' && window.innerWidth <= 768;
};

onMounted(() => {
  syncNarrow();
  window.addEventListener('resize', syncNarrow);
});
onBeforeUnmount(() => {
  window.removeEventListener('resize', syncNarrow);
});

function close() {
  emit('update:modelValue', false);
}

/* ---------- 删除自定义源 ---------- */
async function onDelete(source: MarketSource) {
  try {
    await ElMessageBox.confirm(t('market.sources.deleteConfirm', { name: source.name }), t('market.sources.title'), {
      confirmButtonText: t('market.sources.deleteBtn'),
      cancelButtonText: t('market.sources.cancelBtn'),
      confirmButtonClass: 'el-button--danger',
      type: 'warning'
    });
  } catch {
    return; // 取消 / 关闭，什么都不做
  }
  busyId.value = source.id;
  try {
    await deleteMarketSource(source.id);
    ElMessage.success(t('market.sources.deleteSuccess'));
    await load();
    emit('changed'); // 目录里「来源已删除」的口径要跟着变
  } catch {
    // 错误 toast 由 request 拦截器统一弹
  } finally {
    busyId.value = '';
  }
}

/* ---------- 添加来源 ---------- */
const addVisible = ref(false);
const adding = ref(false);
const form = ref({ name: '', manifest: '' });
const fileInput = ref<HTMLInputElement | null>(null);

function openAdd() {
  form.value = { name: '', manifest: '' };
  addVisible.value = true;
}

function closeAdd() {
  addVisible.value = false;
}

function pickFile() {
  fileInput.value?.click();
}

/** 读本地 .json 文件填进文本域：只读入内存，不发任何请求 */
function onFile(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = ''; // 允许重复选同一个文件
  if (!file) return;
  if (file.size > MANIFEST_MAX_BYTES) {
    ElMessage.error(t('market.sources.fileTooLarge'));
    return;
  }
  const reader = new FileReader();
  reader.onload = () => {
    form.value.manifest = String(reader.result ?? '');
  };
  reader.onerror = () => {
    ElMessage.error(t('market.sources.fileReadError'));
  };
  reader.readAsText(file);
}

async function onAdd() {
  const name = form.value.name.trim();
  const manifest = form.value.manifest.trim();
  if (!name) {
    ElMessage.warning(t('market.sources.nameRequired'));
    return;
  }
  if (name.length > 64) {
    ElMessage.warning(t('market.sources.nameTooLong'));
    return;
  }
  if (!manifest) {
    ElMessage.warning(t('market.sources.manifestRequired'));
    return;
  }
  if (new Blob([manifest]).size > MANIFEST_MAX_BYTES) {
    ElMessage.error(t('market.sources.manifestTooLarge'));
    return;
  }
  adding.value = true;
  try {
    await addMarketSource(name, manifest);
    ElMessage.success(t('market.sources.addSuccess'));
    closeAdd();
    await load();
    emit('changed');
  } catch {
    // 错误 toast 由 request 拦截器统一弹
  } finally {
    adding.value = false;
  }
}
</script>

<style lang="scss" scoped>
/* 调色板沿用目录页一家（面板 teleport 到 body，自带一份语义别名；值全部指向全局令牌）。
   文字分档与动作色口径同 modules/index.vue。
   「添加来源」弹窗也是 append-to-body：表单与 footer 不在 .mkt-src 里面，别名必须同时钉在它们自己的根上
   （2026-12-14 多审回归扫描 + 真机确认：取不到别名时 border: 1px solid var(--s-bd) 整条声明失效，
   输入框连边框和底色都没有，只剩占位文字）。 */
.mkt-src,
.mkt-src-form,
.mkt-src-foot {
  --s-bd: var(--app-border);
  --s-bd-soft: var(--app-rule);
  --s-bg: var(--app-ground);
  --s-panel: var(--app-surface);
  --s-text: var(--app-text);
  --s-mut: var(--app-faint);
  --s-faint: var(--el-text-color-placeholder);
  --s-fill: var(--app-raised);
  --s-acc: var(--app-text);
  --s-acc-txt: var(--app-surface);
}
.mkt-src {
  display: flex;
  flex-direction: column;
  min-height: 100%;
  color: var(--s-text);
  font-size: 13px;
  line-height: 1.5;
}

.mkt-src-head {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.mkt-src-title {
  min-width: 0;
  font-size: 15px;
  font-weight: 600;
}
.mkt-src-btn {
  height: 28px;
  padding: 0 10px;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: 1px solid var(--s-bd);
  border-radius: 8px;
  background: var(--s-panel);
  color: var(--s-text);
  font-size: 12px;
  cursor: pointer;
  white-space: nowrap;
}
.mkt-src-btn:hover {
  background: var(--s-fill);
}
.mkt-src-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.mkt-src-btn.dark {
  border-color: var(--s-acc);
  background: var(--s-acc);
  color: var(--s-acc-txt);
}
.mkt-src-btn.danger {
  color: var(--el-color-danger);
}
.mkt-src-x {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 26px;
  height: 26px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--s-mut);
  cursor: pointer;
}
.mkt-src-x:hover {
  background: var(--s-fill);
}

.mkt-src-hint {
  margin: 6px 0 12px;
  color: var(--s-faint);
  font-size: 12px;
}

.mkt-src-loading {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.mkt-src-skel {
  height: 40px;
  border: 1px solid var(--s-bd-soft);
  border-radius: 8px;
  background: var(--s-bg);
}

.mkt-src-state {
  padding: 20px;
  border: 1px solid var(--s-bd);
  border-radius: 8px;
  background: var(--s-panel);
  text-align: center;
}
.mkt-src-state b {
  display: block;
  margin-bottom: 8px;
  font-size: 14px;
}
.mkt-src-state p {
  margin: 0 0 10px;
  color: var(--s-mut);
  font-size: 12px;
}

.mkt-src-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}
.mkt-src-table th,
.mkt-src-table td {
  padding: 8px;
  border-bottom: 1px solid var(--s-bd-soft);
  text-align: left;
  vertical-align: top;
}
.mkt-src-table th {
  color: var(--s-mut);
  font-weight: 500;
  background: var(--s-fill);
  /* 抽屉只有 520px，五列表头一折行就成「扩展 / 数」「操 / 作」（2026-12-14 真机读图）；表头与短值列一律单行，
     可折的空间全让给名称与类型两列 */
  white-space: nowrap;
}
.mkt-src-table th:first-child {
  min-width: 96px;
}
.mkt-src-table td:nth-child(3),
.mkt-src-table td:nth-child(5) {
  white-space: nowrap;
}
/* 名称上限 64 字、不限制字符：粘一个无空格的 URL / 哈希是合法输入。表格不会断词，520px 抽屉会被撑出
   横向滚动、第 5 列「操作」初始在视口外（多审回修第三批，2026-12-14）。只给名称列放开断词。 */
.mkt-src-table td:first-child {
  overflow-wrap: anywhere;
}
.mkt-src-badge {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 8px;
  margin-right: 4px;
  border-radius: 999px;
  background: var(--s-fill);
  color: var(--s-mut);
  font-size: 12px;
  white-space: nowrap;
}
.mkt-src-badge.official {
  background: var(--s-fill);
  color: var(--s-text);
  font-weight: 600;
}
.mkt-src-why {
  display: block;
  margin-top: 2px;
  color: var(--s-faint);
  font-size: 12px;
}
.mkt-src-dash {
  color: var(--s-faint);
}

.mkt-src-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.mkt-src-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.mkt-src-label {
  color: var(--s-mut);
  font-size: 12px;
}
.mkt-src-input,
.mkt-src-textarea {
  width: 100%;
  box-sizing: border-box;
  padding: 8px 10px;
  border: 1px solid var(--s-bd);
  border-radius: 8px;
  background: var(--s-panel);
  color: var(--s-text);
  font-size: 13px;
  font-family: inherit;
  outline: none;
  resize: vertical;
}
.mkt-src-input:focus,
.mkt-src-textarea:focus {
  border-color: var(--s-faint);
}
.mkt-src-fileline {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.mkt-src-filehint {
  color: var(--s-faint);
  font-size: 12px;
}
.mkt-src-file {
  display: none;
}

.mkt-src-foot {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 768px) {
  /* 手机档整行摊开，说明句不用在逗号处断行 */
  .mkt-src-br {
    display: none;
  }
  .mkt-src-table thead {
    display: none;
  }
  .mkt-src-table tr {
    display: block;
    padding: 8px 0;
    border-bottom: 1px solid var(--s-bd-soft);
  }
  .mkt-src-table td {
    display: block;
    padding: 1px 0;
    border-bottom: 0;
  }
  .mkt-src-table td::before {
    content: attr(data-label) ': ';
    color: var(--s-mut);
  }
}
</style>
