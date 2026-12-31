<template>
  <el-card shadow="never" class="access-guide">
    <div class="access-guide__title">{{ variant === 'sharpen' ? t('profile.accessGuide.titleSharpen') : t('profile.accessGuide.titleOnboard') }}</div>
    <ol class="access-guide__steps">
      <li v-if="variant === 'sharpen'">
        <b>{{ t('profile.accessGuide.step1SharpenTitle') }}</b>
        <span class="muted">{{ t('profile.accessGuide.step1SharpenDesc') }}</span>
      </li>
      <li v-else>
        <b>{{ t('profile.accessGuide.step1OnboardTitle') }}</b>
        <span class="muted">{{ t('profile.accessGuide.step1OnboardDesc') }}</span>
      </li>
      <li>
        <div class="access-guide__code">
          <pre>{{ codeSample }}</pre>
          <el-button link type="primary" class="access-guide__copy" @click="copyCode">{{ t('profile.accessGuide.copyBtn') }}</el-button>
        </div>
      </li>
      <li v-if="variant === 'sharpen'">
        <b>{{ t('profile.accessGuide.step2SharpenTitle') }}</b>
        <span class="muted">{{ t('profile.accessGuide.step2SharpenDesc') }}</span>
      </li>
      <li v-else>
        <b>{{ t('profile.accessGuide.step2OnboardTitle') }}</b>
        <span class="muted">{{ t('profile.accessGuide.step2OnboardDesc') }}</span>
      </li>
      <li>
        <b>{{ variant === 'sharpen' ? t('profile.accessGuide.step3SharpenTitle') : t('profile.accessGuide.step3OnboardTitle') }}</b>
        <span class="muted">{{ variant === 'sharpen' ? t('profile.accessGuide.step3SharpenDesc') : t('profile.accessGuide.step3OnboardDesc') }}</span>
      </li>
    </ol>
    <p class="access-guide__alt muted">
      {{ t('profile.accessGuide.altNote') }}
    </p>
    <div class="access-guide__actions">
      <el-button v-if="canTestSend" type="primary" @click="goTestSend">{{ t('profile.accessGuide.testSendBtn') }}</el-button>
      <slot name="extra" />
    </div>
  </el-card>
</template>

<script setup lang="ts" name="ProfileAccessGuideCard">
import { checkPermi } from '@/utils/permission';
import { translate as t } from '@/lang/runtime';

/**
 * 接入示例卡: 不做接入码/新端点/向导页, 只把门面调用摆到明面上。
 * 单源重构 M1 D 片(题4 常驻+文案分叉):
 *  - onboard 无数据 → 三步接入(怎么把数据接进来);
 *  - sharpen 有数据 → 怎么更准(接更多业务操作/换模板/补历史)。
 * 代码示例与 docs/profile-integration.md(唯一真源)同口径。
 */
const props = withDefaults(defineProps<{ variant?: 'onboard' | 'sharpen' }>(), { variant: 'onboard' });
void props; // 模板直接用 variant; 留此行表明 prop 仅模板消费

const canTestSend = checkPermi(['profile:engine:query']);
const router = useRouter();
const goTestSend = () => router.push('/insight/engine-ops/profile-ops?tab=admin&sub=seed');

const codeSample = computed(() =>
  [
    'ProfileEventBo e = new ProfileEventBo();',
    `e.setEventName("order.paid");   // ${t('profile.accessGuide.codeCommentEventName')}`,
    `e.setEventUid(uid);             // ${t('profile.accessGuide.codeCommentEventUid')}`,
    `e.setSubjectType("user");       // ${t('profile.accessGuide.codeCommentSubjectType')}`,
    `e.setSubjectId("user-123");     // ${t('profile.accessGuide.codeCommentSubjectId')}`,
    'profileEventPublisher.publish(e);'
  ].join('\n')
);

const copyCode = async () => {
  try {
    await navigator.clipboard.writeText(codeSample.value);
    ElMessage.success(t('profile.accessGuide.copySuccess'));
  } catch {
    // 局域网 http(非安全上下文)没有 navigator.clipboard, 退 execCommand
    try {
      const ta = document.createElement('textarea');
      ta.value = codeSample.value;
      ta.style.position = 'fixed';
      ta.style.opacity = '0';
      document.body.appendChild(ta);
      ta.select();
      const ok = document.execCommand('copy');
      ta.remove();
      if (ok) {
        ElMessage.success(t('profile.accessGuide.copySuccess'));
        return;
      }
    } catch {
      // 继续走提示
    }
    ElMessage.warning(t('profile.accessGuide.copyFailed'));
  }
};
</script>

<style scoped>
.access-guide {
  border: 1px solid var(--app-border);
}
.access-guide__title {
  font-size: 15px;
  font-weight: 600;
  margin-bottom: 10px;
}
.access-guide__steps {
  margin: 0 0 10px;
  padding-left: 18px;
  font-size: 13px;
  line-height: 1.9;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.access-guide__code {
  position: relative;
  margin-top: 6px;
}
.access-guide__code pre {
  background: var(--app-raised);
  border: 1px solid var(--app-rule);
  border-radius: var(--app-control-radius);
  padding: 10px 14px;
  margin: 0;
  font-family: Consolas, monospace;
  font-size: 12px;
  line-height: 1.7;
  overflow-x: auto;
  white-space: pre;
}
.access-guide__copy {
  position: absolute;
  top: 6px;
  right: 8px;
}
.access-guide__alt {
  font-size: 12px;
  margin: 0 0 10px;
}
.access-guide__actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.muted {
  color: var(--app-muted);
}
</style>
