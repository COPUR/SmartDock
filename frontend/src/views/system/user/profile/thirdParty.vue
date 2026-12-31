<template>
  <div>
    <div class="dcs-ops-table-wrap">
      <el-table :data="auths" border class="ui-table" style="width: 100%; height: 100%">
        <el-table-column :label="t('profile.thirdParty.colIndex')" width="50" type="index" />
        <el-table-column :label="t('profile.thirdParty.colPlatform')" width="140" align="center" prop="source" show-overflow-tooltip />
        <el-table-column :label="t('profile.thirdParty.colAvatar')" width="120" align="center" prop="avatar">
          <template #default="scope">
            <img :src="scope.row.avatar" style="width: 45px; height: 45px" />
          </template>
        </el-table-column>
        <el-table-column :label="t('profile.thirdParty.colSystemAccount')" width="180" align="center" prop="userName" :show-overflow-tooltip="true" />
        <el-table-column :label="t('profile.thirdParty.colBindTime')" width="180" align="center" prop="createTime" />
        <el-table-column :label="t('profile.thirdParty.colActions')" width="80" align="center" class-name="small-padding fixed-width">
          <template #default="scope">
            <el-button link type="danger" @click="unlockAuth(scope.row)">{{ t('profile.thirdParty.unbindBtn') }}</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="ui-empty">{{ t('profile.thirdParty.emptyText') }}</div>
        </template>
      </el-table>
    </div>

    <div id="git-user-binding">
      <h4 class="provider-desc">{{ t('profile.thirdParty.bindHeading') }}</h4>
      <div id="authlist" class="user-bind">
        <a class="third-app" href="#" :title="t('profile.thirdParty.loginWithProvider', { provider: t('profile.thirdParty.providerWechat') })" @click="authUrl('wechat')">
          <div class="git-other-login-icon">
            <svg-icon icon-class="wechat" />
          </div>
          <span class="app-name">{{ t('profile.thirdParty.providerWechat') }}</span>
        </a>
        <a class="third-app" href="#" :title="t('profile.thirdParty.loginWithProvider', { provider: 'MaxKey' })" @click="authUrl('maxkey')">
          <div class="git-other-login-icon">
            <svg-icon icon-class="maxkey" />
          </div>
          <span class="app-name">MaxKey</span>
        </a>
        <a class="third-app" href="#" :title="t('profile.thirdParty.loginWithProvider', { provider: 'TopIAM' })" @click="authUrl('topiam')">
          <div class="git-other-login-icon">
            <svg-icon icon-class="topiam" />
          </div>
          <span class="app-name">TopIAM</span>
        </a>
        <a class="third-app" href="#" :title="t('profile.thirdParty.loginWithProvider', { provider: 'Gitee' })" @click="authUrl('gitee')">
          <div class="git-other-login-icon">
            <svg-icon icon-class="gitee" />
          </div>
          <span class="app-name">Gitee</span>
        </a>
        <a class="third-app" href="#" :title="t('profile.thirdParty.loginWithProvider', { provider: 'GitHub' })" @click="authUrl('github')">
          <div class="git-other-login-icon">
            <svg-icon icon-class="github" />
          </div>
          <span class="app-name">GitHub</span>
        </a>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { authUnlock, authRouterUrl } from '@/api/system/social/auth';
import { propTypes } from '@/utils/propTypes';
import { useUserStore } from '@/store/modules/user';
import { translate as t } from '@/lang/runtime';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;

const props = defineProps({
  auths: propTypes.any.isRequired
});
const auths = computed(() => props.auths);

const unlockAuth = (row: any) => {
  ElMessageBox.confirm(t('profile.thirdParty.unbindConfirm', { source: row.source }))
    .then(() => {
      return authUnlock(row.id);
    })
    .then((res: any) => {
      if (res.code === 200) {
        proxy?.$modal.msgSuccess(t('profile.thirdParty.unbindSuccess'));
        proxy?.$tab.refreshPage();
      } else {
        proxy?.$modal.msgError(res.msg);
      }
    })
    .catch(() => {});
};

const authUrl = (source: string) => {
  authRouterUrl(source, useUserStore().tenantId).then((res: any) => {
    if (res.code === 200) {
      window.location.href = res.data;
    } else {
      proxy?.$modal.msgError(res.msg);
    }
  });
};
</script>

<style lang="scss" scoped>
.user-bind .third-app {
  display: -webkit-box;
  display: -ms-flexbox;
  display: flex;
  -webkit-box-orient: vertical;
  -webkit-box-direction: normal;
  -ms-flex-direction: column;
  flex-direction: column;
  -webkit-box-align: center;
  -ms-flex-align: center;
  align-items: center;
  min-width: 80px;
  float: left;
}

.user-bind {
  font-size: 1rem;
  text-align: start;
  height: 50px;
  margin-top: 10px;
}

.git-other-login-icon > img {
  height: 32px;
}

a {
  text-decoration: none;
  cursor: pointer;
  color: var(--app-accent);
}

.dcs-ops-table-wrap :deep(.el-table) {
  min-width: 760px;
}

.provider-desc {
  font-family:
    -apple-system, BlinkMacSystemFont, 'Segoe UI', Helvetica, Arial, 'Apple Color Emoji', 'Segoe UI Emoji', 'Segoe UI Symbol', 'Liberation Sans',
    'PingFang SC', 'Microsoft YaHei', 'Hiragino Sans GB', 'Wenquanyi Micro Hei', 'WenQuanYi Zen Hei', 'ST Heiti', SimHei, SimSun,
    'WenQuanYi Zen Hei Sharp', sans-serif;
  font-size: 1.071rem;
}

td > img {
  height: 20px;
  width: 20px;
  display: inline-block;
  border-radius: 50%;
  margin-right: 5px;
}
</style>
