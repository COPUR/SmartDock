<template>
  <div class="dcs-ops-page">
    <OperationsPageHeader :title="t('monitor.online.pageTitle')" :subtitle="t('monitor.online.pageSubtitle')" />
    <div class="mb-[10px]">
      <el-card shadow="hover">
        <el-form ref="queryFormRef" :model="queryParams" :inline="true">
          <el-form-item :label="t('monitor.online.ipLabel')" prop="ipaddr">
            <el-input v-model="queryParams.ipaddr" :placeholder="t('monitor.online.ipPlaceholder')" clearable @keyup.enter="handleQuery" />
          </el-form-item>
          <el-form-item :label="t('monitor.online.userNameLabel')" prop="userName">
            <el-input v-model="queryParams.userName" :placeholder="t('monitor.online.userNamePlaceholder')" clearable @keyup.enter="handleQuery" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" icon="Search" @click="handleQuery">{{ t('monitor.online.search') }}</el-button>
            <el-button icon="Refresh" @click="resetQuery">{{ t('monitor.online.reset') }}</el-button>
          </el-form-item>
        </el-form>
      </el-card>
    </div>
    <el-card shadow="hover">
      <p class="mobile-scroll-hint">{{ t('monitor.mobileScrollHint') }}</p>
      <div class="mobile-table-fade">
        <div class="dcs-ops-table-wrap">
          <el-table
            v-if="onlineList.length > 0 || loading"
            v-loading="loading"
            border
            :data="onlineList.slice((queryParams.pageNum - 1) * queryParams.pageSize, queryParams.pageNum * queryParams.pageSize)"
            class="ui-table"
            style="width: 100%"
          >
            <el-table-column :label="t('monitor.online.colIndex')" width="50" type="index" align="center">
              <template #default="scope">
                <span>{{ (queryParams.pageNum - 1) * queryParams.pageSize + scope.$index + 1 }}</span>
              </template>
            </el-table-column>
            <!-- 2026-11-01 视觉评审 ②：列宽 103 装不下「…＋后 10 位」，编号被挤成两行、行高从 47 撑到 70 -->
            <el-table-column :label="t('monitor.online.colSessionId')" align="center" prop="tokenId" width="130">
              <template #default="scope">
                <el-tooltip :content="scope.row.tokenId" placement="top">
                  <span class="session-token">…{{ scope.row.tokenId.slice(-10) }}</span>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column :label="t('monitor.online.colLoginName')" align="center" prop="userName" min-width="90" :show-overflow-tooltip="true" />
            <el-table-column :label="t('monitor.online.colDeviceType')" align="center" width="80">
              <template #default="scope">
                <dict-tag :options="sys_device_type" :value="scope.row.deviceType" />
              </template>
            </el-table-column>
            <el-table-column :label="t('monitor.online.colDept')" align="center" prop="deptName" min-width="100" :show-overflow-tooltip="true" />
            <el-table-column :label="t('monitor.online.colHost')" align="center" prop="ipaddr" min-width="120" :show-overflow-tooltip="true" />
            <el-table-column :label="t('monitor.online.colLocation')" align="center" prop="loginLocation" min-width="90" :show-overflow-tooltip="true">
              <template #default="scope">
                <span>{{ loginLocationText(scope.row.loginLocation) }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('monitor.online.colOs')" align="center" prop="os" min-width="110" :show-overflow-tooltip="true">
              <template #default="scope">
                <span>{{ osDisplayName(scope.row.os) }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('monitor.online.colBrowser')" align="center" prop="browser" min-width="80" :show-overflow-tooltip="true" />
            <el-table-column :label="t('monitor.online.colLoginTime')" align="center" prop="loginTime" width="180" :show-overflow-tooltip="true">
              <template #default="scope">
                <span>{{ proxy.parseTime(scope.row.loginTime) }}</span>
              </template>
            </el-table-column>
            <el-table-column :label="t('monitor.online.colActions')" align="center" width="70" class-name="small-padding fixed-width">
              <template #default="scope">
                <el-tooltip :content="t('monitor.online.forceLogout')" placement="top">
                  <el-button v-hasPermi="['monitor:online:forceLogout']" link type="primary" icon="CircleClose" @click="handleForceLogout(scope.row)">
                  </el-button>
                </el-tooltip>
              </template>
            </el-table-column>
            <!-- 2026-11-13 题 2：空态不再放在表格里——表格列宽合计 ~1050px 且外层可横向滚动，
                 居中算的是整张表的宽度，手机（可见 332px）要横滑 ~260px 才读得到文案。
                 空态改到表格外层（见下），表格只在有数据/加载中时渲染 -->
          </el-table>
        </div>
      </div>
      <div v-if="onlineList.length === 0 && !loading" class="ui-empty online-empty">
        <p class="ui-empty__title">{{ hasFilter ? t('monitor.online.emptyFilteredTitle') : t('monitor.online.emptyAllTitle') }}</p>
        <p class="ui-empty__hint">
          {{ hasFilter ? t('monitor.online.emptyFilteredHint') : t('monitor.online.emptyAllHint') }}
        </p>
        <el-button v-if="hasFilter" type="primary" plain @click="resetQuery">{{ t('monitor.online.clearFilterBtn') }}</el-button>
        <el-button v-else plain @click="getList">{{ t('monitor.online.refreshListBtn') }}</el-button>
      </div>

      <pagination v-show="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" :total="total" />
    </el-card>
  </div>
</template>

<script setup name="Online" lang="ts">
import { forceLogout, list as initData } from '@/api/monitor/online';
import { OnlineQuery, OnlineVO } from '@/api/monitor/online/types';
import { translate as t } from '@/lang/runtime';
import api from '@/api/system/user';
import { to } from 'await-to-js';
import OperationsPageHeader from '@/components/OperationsPageHeader/index.vue';
import { loginLocationText, osDisplayName } from './onlineDisplay';

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const { sys_device_type } = toRefs<any>(proxy?.useDict('sys_device_type'));

const onlineList = ref<OnlineVO[]>([]);
const loading = ref(true);
const total = ref(0);

const queryFormRef = ref<ElFormInstance>();

const queryParams = ref<OnlineQuery>({
  pageNum: 1,
  pageSize: 10,
  ipaddr: '',
  userName: ''
});
/* 空态要分得清「本来就没有」和「筛没了」（2026-11-01 Q6 深挖席 P2-8） */
const hasFilter = computed(() => !!queryParams.value.ipaddr || !!queryParams.value.userName);

/** 查询登录日志列表 */
const getList = async () => {
  loading.value = true;
  try {
    const res = await initData(queryParams.value);
    onlineList.value = res.rows;
    total.value = res.total;
  } finally {
    // 失败也要收掉转圈，否则空态永远不可见（Q6 深挖席 P2-8）
    loading.value = false;
  }
};
/** 搜索按钮操作 */
const handleQuery = () => {
  queryParams.value.pageNum = 1;
  getList();
};
/** 重置按钮操作 */
const resetQuery = () => {
  queryFormRef.value?.resetFields();
  handleQuery();
};
/** 强退按钮操作 */
const handleForceLogout = async (row: OnlineVO) => {
  const [err] = await to(proxy?.$modal.confirm(t('monitor.online.forceLogoutConfirm', { userName: row.userName })) as any);
  if (!err) {
    await forceLogout(row.tokenId);
    await getList();
    proxy?.$modal.msgSuccess(t('monitor.online.forceLogoutSuccess'));
  }
};

onMounted(() => {
  getList();
});
</script>

<style lang="scss" scoped>
.dcs-ops-table-wrap :deep(.el-table) {
  min-width: 1100px;
}

/* Q7.1：手机档宽表右侧渐隐，提示还有列可横滑 */
.mobile-table-fade {
  position: relative;
}

@media (max-width: 992px) {
  .mobile-table-fade::after {
    content: '';
    position: absolute;
    top: 0;
    right: 0;
    bottom: 0;
    width: 24px;
    pointer-events: none;
    background: linear-gradient(to right, transparent, var(--app-surface));
  }
}

/* 会话编号「…＋后 10 位」共 11 个字符，必须单行——折行会把整行高度从 47 撑到 70 */
.session-token {
  white-space: nowrap;
}

/* 字典状态标签统一成药丸形（共用 DictTag 渲染的 el-tag 只调形状，不换组件） */
:deep(.el-tag) {
  height: 22px;
  padding: 0 10px;
  border-radius: var(--dcs-pill-radius);
  font-size: var(--dcs-font-xs);
  font-weight: 500;
}

:deep(.el-tag:not(.el-tag--plain)) {
  border-color: transparent;
}
</style>
