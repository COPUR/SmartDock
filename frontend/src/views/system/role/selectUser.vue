<template>
  <el-row>
    <el-dialog v-model="visible" :title="t('system.role.authUser.selectUserTitle')" width="760px" top="5vh" append-to-body>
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
      <el-row>
        <el-table
          ref="tableRef"
          border
          class="ui-table"
          :data="userList"
          height="260px"
          @row-click="clickRow"
          @selection-change="handleSelectionChange"
        >
          <el-table-column type="selection" width="55"></el-table-column>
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
              <span>{{ proxy.parseTime(scope.row.createTime) }}</span>
            </template>
          </el-table-column>
          <template #empty>
            <div class="ui-empty">{{ t('system.role.authUser.emptySelectable') }}</div>
          </template>
        </el-table>
        <pagination v-if="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" :total="total" @pagination="getList" />
      </el-row>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="handleSelectUser">{{ t('shell.common.confirmSpaced') }}</el-button>
          <el-button @click="visible = false">{{ t('shell.common.cancelSpaced') }}</el-button>
        </div>
      </template>
    </el-dialog>
  </el-row>
</template>

<script setup name="SelectUser" lang="ts">
import { useI18n } from 'vue-i18n';
import { authUserSelectAll, unallocatedUserList } from '@/api/system/role';
import { UserVO } from '@/api/system/user/types';
import { UserQuery } from '@/api/system/user/types';

const { t } = useI18n();

const props = defineProps({
  roleId: {
    type: [Number, String],
    required: true
  }
});

const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const { sys_normal_disable } = toRefs<any>(proxy?.useDict('sys_normal_disable'));

const userList = ref<UserVO[]>([]);
const visible = ref(false);
const total = ref(0);
const userIds = ref<Array<string | number>>([]);

const queryParams = reactive<UserQuery>({
  pageNum: 1,
  pageSize: 10,
  roleId: undefined,
  userName: undefined,
  phonenumber: undefined
});

const tableRef = ref<ElTableInstance>();
const queryFormRef = ref<ElFormInstance>();

const show = () => {
  queryParams.roleId = props.roleId;
  getList();
  visible.value = true;
};

/**
 * 选择行
 */
const clickRow = (row: any) => {
  // ele的bug
  tableRef.value?.toggleRowSelection(row, false);
};
/** 多选框选中数据 */
const handleSelectionChange = (selection: UserVO[]) => {
  userIds.value = selection.map((item: UserVO) => item.userId);
};

/** 查询数据 */
const getList = async () => {
  const res = await unallocatedUserList(queryParams);
  userList.value = res.rows;
  total.value = res.total;
};
/** 搜索按钮操作 */
const handleQuery = () => {
  queryParams.pageNum = 1;
  getList();
};
/** 重置按钮操作 */
const resetQuery = () => {
  queryFormRef.value?.resetFields();
  getList();
};

const emit = defineEmits(['ok']);
/**选择授权用户操作 */
const handleSelectUser = async () => {
  const roleId = queryParams.roleId;
  const ids = userIds.value.join(',');
  if (ids == '') {
    proxy?.$modal.msgError(t('system.role.authUser.selectRequired'));
    return;
  }
  await authUserSelectAll({ roleId, userIds: ids });
  proxy?.$modal.msgSuccess(t('system.role.authUser.assignSuccess'));
  emit('ok');
  visible.value = false;
};
// 暴露
defineExpose({
  show
});
</script>

<style lang="scss" scoped>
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
