<template>
  <div class="dcs-ops-page">
    <OperationsPageHeader :title="t('system.role.authUserAction')" :subtitle="t('system.role.authUserSubtitle')" />
    <transition :enter-active-class="proxy?.animate.searchAnimate.enter" :leave-active-class="proxy?.animate.searchAnimate.leave">
      <div v-show="showSearch" class="search">
        <el-form ref="queryFormRef" :model="queryParams" :inline="true">
          <el-form-item :label="t('system.role.authUser.userName')" prop="userName">
            <el-input v-model="queryParams.userName" :placeholder="t('system.role.authUser.userNamePlaceholder')" clearable @keyup.enter="handleQuery" />
          </el-form-item>
          <el-form-item :label="t('system.role.authUser.phone')" prop="phonenumber">
            <el-input v-model="queryParams.phonenumber" :placeholder="t('system.role.authUser.phonePlaceholder')" clearable @keyup.enter="handleQuery" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" icon="Search" @click="handleQuery">{{ t('shell.common.search') }}</el-button>
            <el-button icon="Refresh" @click="resetQuery">{{ t('shell.common.reset') }}</el-button>
          </el-form-item>
        </el-form>
      </div>
    </transition>
    <el-card shadow="never">
      <template #header>
        <el-row :gutter="10">
          <el-col :span="1.5">
            <el-button v-hasPermi="['system:role:add']" type="primary" plain icon="Plus" @click="openSelectUser">{{ t('system.role.authUser.addUser') }}</el-button>
          </el-col>
          <el-col :span="1.5">
            <el-button v-hasPermi="['system:role:remove']" type="danger" plain icon="CircleClose" :disabled="multiple" @click="cancelAuthUserAll">
              {{ t('system.role.authUser.batchCancelAuth') }}
            </el-button>
          </el-col>
          <el-col :span="1.5">
            <el-button type="warning" plain icon="Close" @click="handleClose">{{ t('shell.common.close') }}</el-button>
          </el-col>
          <right-toolbar v-model:show-search="showSearch" :search="true" @query-table="getList"></right-toolbar>
        </el-row>
      </template>
      <div class="dcs-ops-table-wrap">
        <el-table ref="userTableRef" v-loading="loading" border class="ui-table dcs-table-only" :data="userList" @selection-change="handleSelectionChange">
          <el-table-column type="selection" width="55" align="center" />
          <el-table-column :label="t('system.role.authUser.userName')" prop="userName" :show-overflow-tooltip="true" />
          <el-table-column :label="t('system.user.nickName')" prop="nickName" :show-overflow-tooltip="true" />
          <el-table-column :label="t('system.role.authUser.email')" prop="email" :show-overflow-tooltip="true" />
          <el-table-column :label="t('system.role.authUser.mobile')" prop="phonenumber" :show-overflow-tooltip="true" />
          <el-table-column :label="t('shell.common.status')" align="center" prop="status">
            <template #default="scope">
              <dict-tag :options="sys_normal_disable" :value="scope.row.status" />
            </template>
          </el-table-column>
          <el-table-column :label="t('shell.common.createTime')" align="center" prop="createTime" width="180">
            <template #default="scope">
              <span>{{ scope.row.createTime }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('shell.common.actions')" align="center" class-name="small-padding fixed-width">
            <template #default="scope">
              <el-tooltip :content="t('system.role.authUser.cancelAuth')" placement="top">
                <el-button v-hasPermi="['system:role:remove']" link type="primary" icon="CircleClose" @click="cancelAuthUser(scope.row)"> </el-button>
              </el-tooltip>
            </template>
          </el-table-column>
          <template #empty>
            <div class="ui-empty">{{ t('system.role.authUser.empty') }}</div>
          </template>
        </el-table>
      </div>
      <!-- 2026-11-13 题 2（P1-11）：≤992 表格改卡片；批量勾选沿用表格的选择状态（toggleRowSelection），
           单行「取消授权」照旧走 cancelAuthUser -->
      <div class="dcs-mobile-list">
        <div v-if="userList.length === 0 && !loading" class="ui-empty">{{ t('system.role.authUser.empty') }}</div>
        <div v-for="row in userList" :key="row.userId" class="dcs-mobile-card">
          <div class="dcs-card-head">
            <span class="dcs-card-title">
              <el-checkbox :model-value="userIds.includes(row.userId)" @click.stop @change="toggleUserCard(row)" />
              {{ row.userName }}
            </span>
            <span class="dcs-card-badge">
              <dict-tag :options="sys_normal_disable" :value="row.status" />
            </span>
          </div>
          <div class="dcs-card-meta">
            <span>{{ row.nickName || '—' }}</span>
            <span>{{ row.phonenumber || '—' }}</span>
          </div>
          <div v-if="row.email" class="dcs-card-field">
            <span class="dcs-card-field__label">{{ t('system.role.authUser.email') }}</span>
            <span class="dcs-card-field__value">{{ row.email }}</span>
          </div>
          <div class="dcs-card-foot">
            <span class="dcs-card-time">{{ row.createTime }}</span>
            <div class="dcs-card-actions">
              <el-button v-hasPermi="['system:role:remove']" link type="primary" icon="CircleClose" @click="cancelAuthUser(row)">{{ t('system.role.authUser.cancelAuth') }}</el-button>
            </div>
          </div>
        </div>
      </div>

      <pagination v-show="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" :total="total" @pagination="getList" />
      <select-user ref="selectRef" :role-id="queryParams.roleId" @ok="handleQuery" />
    </el-card>
  </div>
</template>

<script setup name="AuthUser" lang="ts">
import { useI18n } from 'vue-i18n';
import { allocatedUserList, authUserCancel, authUserCancelAll } from '@/api/system/role';
import { UserQuery } from '@/api/system/user/types';
import { UserVO } from '@/api/system/user/types';
import SelectUser from './selectUser.vue';
import { RouteLocationRaw } from 'vue-router';
import OperationsPageHeader from '@/components/OperationsPageHeader/index.vue';

const { t } = useI18n();
const route = useRoute();
const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const { sys_normal_disable } = toRefs<any>(proxy?.useDict('sys_normal_disable'));

const userList = ref<UserVO[]>([]);
const loading = ref(true);
const showSearch = ref(true);
const multiple = ref(true);
const total = ref(0);
const userIds = ref<Array<string | number>>([]);

/** 2026-11-13 题 2：手机卡片上的勾选与表格选择共用同一份状态（≤992 表格只是 display:none，选择 API 照常可用） */
const userTableRef = ref<ElTableInstance>();
const toggleUserCard = (row: UserVO) => {
  userTableRef.value?.toggleRowSelection(row);
};

const queryFormRef = ref<ElFormInstance>();
const selectRef = ref<InstanceType<typeof SelectUser>>();

const queryParams = reactive<UserQuery>({
  pageNum: 1,
  pageSize: 10,
  roleId: route.params.roleId as string,
  userName: undefined,
  phonenumber: undefined
});

/** 查询授权用户列表 */
const getList = async () => {
  loading.value = true;
  const res = await allocatedUserList(queryParams);
  userList.value = res.rows;
  total.value = res.total;
  loading.value = false;
};
// 返回按钮
const handleClose = () => {
  const obj = {
    path: '/system/role',
    fullPath: '',
    hash: '',
    matched: [],
    meta: undefined,
    name: undefined,
    params: undefined,
    query: undefined,
    redirectedFrom: undefined
  };
  proxy?.$tab.closeOpenPage(obj as RouteLocationRaw);
};
/** 搜索按钮操作 */
const handleQuery = () => {
  queryParams.pageNum = 1;
  getList();
};
/** 重置按钮操作 */
const resetQuery = () => {
  queryFormRef.value?.resetFields();
  handleQuery();
};
// 多选框选中数据
const handleSelectionChange = (selection: UserVO[]) => {
  userIds.value = selection.map((item) => item.userId);
  multiple.value = !selection.length;
};
/** 打开授权用户表弹窗 */
const openSelectUser = () => {
  selectRef.value?.show();
};
/** 取消授权按钮操作 */
const cancelAuthUser = async (row: UserVO) => {
  await proxy?.$modal.confirm(t('system.role.authUser.cancelConfirm', { name: row.userName }));
  await authUserCancel({ userId: row.userId, roleId: queryParams.roleId });
  await getList();
  proxy?.$modal.msgSuccess(t('system.role.authUser.cancelSuccess'));
};
/** 批量取消授权按钮操作 */
const cancelAuthUserAll = async () => {
  const roleId = queryParams.roleId;
  const uIds = userIds.value.join(',');
  await proxy?.$modal.confirm(t('system.role.authUser.batchCancelConfirm'));
  await authUserCancelAll({ roleId: roleId, userIds: uIds });
  await getList();
  proxy?.$modal.msgSuccess(t('system.role.authUser.cancelSuccess'));
};

onMounted(() => {
  getList();
});
</script>

<style lang="scss" scoped>
.dcs-ops-table-wrap :deep(.el-table) {
  min-width: 800px;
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
