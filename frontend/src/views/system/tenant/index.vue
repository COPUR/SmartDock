<template>
  <div class="dcs-ops-page">
    <OperationsPageHeader :title="t('system.tenant.pageTitle')" :subtitle="t('system.tenant.pageSubtitle')" />
    <transition :enter-active-class="proxy?.animate.searchAnimate.enter" :leave-active-class="proxy?.animate.searchAnimate.leave">
      <div v-show="showSearch" class="mb-[10px]">
        <el-card shadow="hover">
          <el-form ref="queryFormRef" :model="queryParams" :inline="true">
            <el-form-item :label="t('system.tenant.id')" prop="tenantId">
              <el-input v-model="queryParams.tenantId" :placeholder="t('system.tenant.idPlaceholder')" clearable @keyup.enter="handleQuery" />
            </el-form-item>
            <el-form-item :label="t('system.tenant.contactUser')" prop="contactUserName">
              <el-input v-model="queryParams.contactUserName" :placeholder="t('system.tenant.contactUserPlaceholder')" clearable @keyup.enter="handleQuery" />
            </el-form-item>
            <el-form-item :label="t('system.tenant.contactPhone')" prop="contactPhone">
              <el-input v-model="queryParams.contactPhone" :placeholder="t('system.tenant.contactPhonePlaceholder')" clearable @keyup.enter="handleQuery" />
            </el-form-item>
            <el-form-item :label="t('system.tenant.companyName')" prop="companyName">
              <el-input v-model="queryParams.companyName" :placeholder="t('system.tenant.companyNamePlaceholder')" clearable @keyup.enter="handleQuery" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" icon="Search" @click="handleQuery">{{ t('shell.common.search') }}</el-button>
              <el-button icon="Refresh" @click="resetQuery">{{ t('shell.common.reset') }}</el-button>
            </el-form-item>
          </el-form>
        </el-card>
      </div>
    </transition>

    <el-card shadow="hover">
      <template #header>
        <el-row :gutter="10" class="mb8">
          <template v-if="!isMobile">
            <el-col :span="1.5">
              <el-button v-hasPermi="['system:tenant:add']" type="primary" plain icon="Plus" @click="handleAdd">{{ t('shell.common.add') }}</el-button>
            </el-col>
            <el-col :span="1.5">
              <el-button v-hasPermi="['system:tenant:edit']" type="success" plain icon="Edit" :disabled="single" @click="handleUpdate()"
                >{{ t('shell.common.edit') }}</el-button
              >
            </el-col>
            <el-col :span="1.5">
              <el-button v-hasPermi="['system:tenant:remove']" type="danger" plain icon="Delete" :disabled="multiple" @click="handleDelete()">
                {{ t('shell.common.delete') }}
              </el-button>
            </el-col>
            <el-col :span="1.5">
              <el-button v-hasPermi="['system:tenant:export']" type="warning" plain icon="Download" @click="handleExport">{{ t('shell.common.export') }}</el-button>
            </el-col>
            <el-col :span="1.5">
              <el-button v-if="userId === 1" type="success" plain icon="Refresh" @click="handleSyncTenantDict">{{ t('system.tenant.syncDict') }}</el-button>
            </el-col>
            <el-col :span="1.5">
              <el-button v-if="userId === 1" type="success" plain icon="Refresh" @click="handleSyncTenantConfig">{{ t('system.tenant.syncConfig') }}</el-button>
            </el-col>
          </template>
          <template v-else>
            <el-col :span="1.5">
              <el-button v-hasPermi="['system:tenant:add']" type="primary" plain icon="Plus" @click="handleAdd">{{ t('shell.common.add') }}</el-button>
            </el-col>
            <el-col :span="1.5">
              <el-dropdown trigger="click">
                <el-button plain type="info">
                  {{ t('shell.common.more') }}
                  <el-icon class="el-icon--right"><arrow-down /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item v-if="checkPermi(['system:tenant:edit'])" icon="Edit" :disabled="single" @click="handleUpdate()">
                      {{ t('shell.common.edit') }}
                    </el-dropdown-item>
                    <el-dropdown-item v-if="checkPermi(['system:tenant:remove'])" icon="Delete" :disabled="multiple" @click="handleDelete()">
                      {{ t('shell.common.delete') }}
                    </el-dropdown-item>
                    <el-dropdown-item v-if="checkPermi(['system:tenant:export'])" icon="Download" @click="handleExport">{{ t('shell.common.export') }}</el-dropdown-item>
                    <el-dropdown-item v-if="userId === 1" icon="Refresh" @click="handleSyncTenantDict">{{ t('system.tenant.syncDict') }}</el-dropdown-item>
                    <el-dropdown-item v-if="userId === 1" icon="Refresh" @click="handleSyncTenantConfig">{{ t('system.tenant.syncConfig') }}</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </el-col>
          </template>
          <right-toolbar v-model:show-search="showSearch" @query-table="getList"></right-toolbar>
        </el-row>
      </template>

      <div v-if="packageError" class="tenant-package-tip">
        <span>{{ t('system.tenant.packageLoadFailed') }}</span>
        <el-button v-if="canViewTenantPackage" link type="primary" @click="getTenantPackage">{{ t('shell.common.retry') }}</el-button>
      </div>
      <div v-else-if="packageLoaded && packageList.length === 0" class="tenant-package-tip">
        <span>{{ t('system.tenant.packageEmpty') }}</span>
        <el-button v-if="canViewTenantPackage" link type="primary" @click="goCreatePackage">{{ t('system.tenant.goCreatePackage') }}</el-button>
      </div>

      <p class="mobile-scroll-hint">{{ t('shell.common.mobileScrollMore') }}</p>
      <div class="dcs-ops-table-wrap">
        <el-table v-loading="loading" border class="ui-table" :data="tenantList" @selection-change="handleSelectionChange">
          <el-table-column type="selection" width="55" align="center" />
          <el-table-column v-if="false" label="id" align="center" prop="id" />
          <el-table-column :label="t('system.tenant.id')" align="center" prop="tenantId" />
          <el-table-column :label="t('system.tenant.contactUser')" align="center" prop="contactUserName" />
          <el-table-column :label="t('system.tenant.contactPhone')" align="center" prop="contactPhone" min-width="130" />
          <el-table-column :label="t('system.tenant.companyName')" align="center" prop="companyName" />
          <el-table-column :label="t('system.tenant.creditCode')" align="center" prop="licenseNumber">
            <template #default="scope">{{ licenseNumberText(scope.row.licenseNumber) }}</template>
          </el-table-column>
          <el-table-column :label="t('system.tenant.expireTime')" align="center" prop="expireTime" width="180">
            <template #default="scope">
              <span>{{ proxy.parseTime(scope.row.expireTime, '{y}-{m}-{d}') }}</span>
            </template>
          </el-table-column>
          <el-table-column :label="t('system.tenant.status')" align="center" prop="status">
            <template #default="scope">
              <el-switch v-model="scope.row.status" active-value="0" inactive-value="1" @change="handleStatusChange(scope.row)"></el-switch>
            </template>
          </el-table-column>
          <el-table-column width="150" :label="t('shell.common.actions')" align="center" fixed="right" class-name="small-padding fixed-width">
            <template #default="scope">
              <el-tooltip :content="t('shell.common.edit')" placement="top">
                <el-button v-hasPermi="['system:tenant:edit']" link type="primary" icon="Edit" @click="handleUpdate(scope.row)"></el-button>
              </el-tooltip>
              <el-tooltip :content="syncTenantPackageTooltip(packageList.length, scope.row)" placement="top">
                <span class="sync-package-btn">
                  <el-button
                    v-hasPermi="['system:tenant:edit']"
                    link
                    type="primary"
                    icon="Refresh"
                    :disabled="!canSyncTenantPackage(packageList.length, scope.row)"
                    @click="handleSyncTenantPackage(scope.row)"
                  >
                  </el-button>
                </span>
              </el-tooltip>
              <el-tooltip :content="t('shell.common.delete')" placement="top">
                <el-button v-hasPermi="['system:tenant:remove']" link type="primary" icon="Delete" @click="handleDelete(scope.row)"></el-button>
              </el-tooltip>
            </template>
          </el-table-column>
          <template #empty>
            <div class="ui-empty">{{ t('system.tenant.empty') }}</div>
          </template>
        </el-table>
      </div>

      <pagination v-show="total > 0" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" :total="total" @pagination="getList" />
    </el-card>
    <!-- 添加或修改租户对话框 -->
    <el-dialog v-model="dialog.visible" :title="dialog.title" width="760px" append-to-body>
      <el-form ref="tenantFormRef" :model="form" :rules="rules" label-width="80px">
        <el-form-item :label="t('system.tenant.companyName')" prop="companyName">
          <el-input v-model="form.companyName" :placeholder="t('system.tenant.companyNamePlaceholder')" maxlength="30" show-word-limit />
        </el-form-item>
        <el-form-item :label="t('system.tenant.contactUser')" prop="contactUserName">
          <el-input v-model="form.contactUserName" :placeholder="t('system.tenant.contactUserPlaceholder')" />
        </el-form-item>
        <el-form-item :label="t('system.tenant.contactPhone')" prop="contactPhone">
          <el-input v-model="form.contactPhone" :placeholder="t('system.tenant.contactPhonePlaceholder')" />
        </el-form-item>
        <el-form-item v-if="!form.id" :label="t('system.tenant.username')" prop="username">
          <el-input v-model="form.username" :placeholder="t('system.tenant.usernamePlaceholder')" maxlength="30" />
        </el-form-item>
        <el-form-item v-if="!form.id" :label="t('system.tenant.password')" prop="password">
          <el-input v-model="form.password" type="password" :placeholder="t('system.tenant.passwordPlaceholder')" maxlength="20" />
        </el-form-item>
        <el-form-item :label="t('system.tenant.package')" prop="packageId">
          <el-select v-model="form.packageId" :disabled="!!form.tenantId" :placeholder="t('system.tenant.packagePlaceholder')" clearable style="width: 100%">
            <el-option v-for="item in packageList" :key="item.packageId" :label="item.packageName" :value="item.packageId" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('system.tenant.expireTime')" prop="expireTime">
          <el-date-picker v-model="form.expireTime" clearable type="datetime" value-format="YYYY-MM-DD HH:mm:ss" :placeholder="t('system.tenant.expireTimePlaceholder')">
          </el-date-picker>
        </el-form-item>
        <!-- 用户数量=租户名额上限而非当前人数(2026-09-26 租户实测: 建租户时默认0导致一个用户都建不了,
             checkAccountBalance 要求 名额-现有人数>0, -1 才是不限制), 默认改-1 并加人话提示防再踩 -->
        <el-form-item :label="t('system.tenant.accountCount')" prop="accountCount">
          <el-input v-model="form.accountCount" :placeholder="t('system.tenant.accountCountPlaceholder')" />
          <div class="account-count-hint">
            <el-icon><InfoFilled /></el-icon>
            {{ t('system.tenant.accountCountHint') }}
          </div>
        </el-form-item>
        <el-form-item :label="t('system.tenant.domain')" prop="domain">
          <el-input v-model="form.domain" :placeholder="t('system.tenant.domainPlaceholder')" />
        </el-form-item>
        <el-form-item :label="t('system.tenant.address')" prop="address">
          <el-input v-model="form.address" :placeholder="t('system.tenant.addressPlaceholder')" />
        </el-form-item>
        <el-form-item :label="t('system.tenant.enterpriseCode')" prop="licenseNumber">
          <el-input v-model="form.licenseNumber" :placeholder="t('system.tenant.creditCodePlaceholder')" />
        </el-form-item>
        <el-form-item :label="t('system.tenant.intro')" prop="intro">
          <el-input v-model="form.intro" type="textarea" :placeholder="t('system.tenant.introPlaceholder')" />
        </el-form-item>
        <!-- 责任审核开关 UI 已撤(2026-09-24 业务反馈#4 拍板Q1-A): 备而未用的超管技术配置不再暴露给业务。
             后端能力全保留(sys_tenant 列/校验/API 不动), form.responsibilityEnabled 仍随 Object.assign 回填
             并原值回传, 撤 UI 不影响存量值; 未来需要时改库或临时恢复此表单项即可。 -->
        <el-form-item :label="t('shell.common.remark')" prop="remark">
          <el-input v-model="form.remark" :placeholder="t('system.tenant.remarkPlaceholder')" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button :loading="buttonLoading" type="primary" @click="submitForm">{{ t('shell.common.confirmSpaced') }}</el-button>
          <el-button @click="cancel">{{ t('shell.common.cancelSpaced') }}</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="Tenant" lang="ts">
import { useI18n } from 'vue-i18n';
import {
  listTenant,
  getTenant,
  delTenant,
  addTenant,
  updateTenant,
  changeTenantStatus,
  syncTenantPackage,
  syncTenantDict,
  syncTenantConfig
} from '@/api/system/tenant';
import { selectTenantPackage } from '@/api/system/tenantPackage';
import { useUserStore } from '@/store/modules/user';
import { TenantForm, TenantQuery, TenantVO } from '@/api/system/tenant/types';
import { TenantPkgVO } from '@/api/system/tenantPackage/types';
import OperationsPageHeader from '@/components/OperationsPageHeader/index.vue';
import { checkPermi } from '@/utils/permission';
import { buildDeleteConfirmMessage } from '../deleteConfirm';
import { canSyncTenantPackage, licenseNumberText, syncTenantPackageTooltip } from './tenantPresentation';

const { t } = useI18n();
const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const { width: viewportWidth } = useWindowSize();
/** 2026-12-27 M390-03：手机档工具条收成一行 +「更多」下拉；1440 桌面照旧平铺 */
const isMobile = computed(() => Number(viewportWidth.value ?? 1440) <= 992);

const userStore = useUserStore();
const router = useRouter();
const userId = ref(userStore.userId);
const tenantList = ref<TenantVO[]>([]);
const packageList = ref<TenantPkgVO[]>([]);
/** 套餐列表是否已加载完（避免首屏未返回时误显示「当前没有套餐」） */
const packageLoaded = ref(false);
/** 套餐列表读取失败（与「确实没有套餐」区分，给重试入口而不是误导性空态） */
const packageError = ref(false);
const canViewTenantPackage = checkPermi(['system:tenantPackage:list']);
const buttonLoading = ref(false);
const loading = ref(true);
const showSearch = ref(true);
const ids = ref<Array<string | number>>([]);
const selectedRows = ref<TenantVO[]>([]);
const single = ref(true);
const multiple = ref(true);
const total = ref(0);

const queryFormRef = ref<ElFormInstance>();
const tenantFormRef = ref<ElFormInstance>();

const dialog = reactive<DialogOption>({
  visible: false,
  title: ''
});

const initFormData: TenantForm = {
  id: undefined,
  tenantId: undefined,
  contactUserName: '',
  contactPhone: '',
  username: '',
  password: '',
  companyName: '',
  licenseNumber: '',
  domain: '',
  address: '',
  intro: '',
  remark: '',
  responsibilityEnabled: '1',
  packageId: '',
  expireTime: '',
  accountCount: -1,
  status: '0'
};
const data = reactive<PageData<TenantForm, TenantQuery>>({
  form: { ...initFormData },
  queryParams: {
    pageNum: 1,
    pageSize: 10,
    tenantId: '',
    contactUserName: '',
    contactPhone: '',
    companyName: ''
  },
  rules: {}
});

const { queryParams, form } = toRefs(data);
const rules = computed<ElFormRules>(() => ({
  id: [{ required: true, message: t('system.tenant.idRequired'), trigger: 'blur' }],
  tenantId: [{ required: true, message: t('system.tenant.tenantIdRequired'), trigger: 'blur' }],
  contactUserName: [{ required: true, message: t('system.tenant.contactUserRequired'), trigger: 'blur' }],
  contactPhone: [{ required: true, message: t('system.tenant.contactPhoneRequired'), trigger: 'blur' }],
  companyName: [
    { required: true, message: t('system.tenant.companyNameRequired'), trigger: 'blur' },
    { max: 30, message: t('system.tenant.companyNameMax'), trigger: 'blur' }
  ],
  username: [
    { required: true, message: t('system.tenant.usernameRequired'), trigger: 'blur' },
    { min: 2, max: 20, message: t('system.tenant.usernameLength'), trigger: 'blur' }
  ],
  password: [
    { required: true, message: t('system.tenant.passwordRequired'), trigger: 'blur' },
    { min: 5, max: 20, message: t('system.tenant.passwordLength'), trigger: 'blur' }
  ]
}));

/** 查询所有租户套餐 */
const getTenantPackage = async () => {
  packageError.value = false;
  try {
    const res = await selectTenantPackage();
    packageList.value = res.data || [];
  } catch {
    packageList.value = [];
    packageError.value = true;
  } finally {
    packageLoaded.value = true;
  }
};

/** 套餐库为空时引导去创建套餐（租户套餐管理页） */
const goCreatePackage = () => router.push('/tenant/tenantPackage');

/** 查询租户列表 */
const getList = async () => {
  loading.value = true;
  const res = await listTenant(queryParams.value);
  tenantList.value = res.rows;
  total.value = res.total;
  loading.value = false;
};

// 租户套餐状态修改
const handleStatusChange = async (row: TenantVO) => {
  const text = row.status === '0' ? t('shell.common.enable') : t('shell.common.disable');
  try {
    await proxy?.$modal.confirm(t('system.tenant.statusConfirm', { action: text, name: row.companyName }));
    await changeTenantStatus(row.id, row.tenantId, row.status);
    proxy?.$modal.msgSuccess(t('shell.common.statusChangeSuccess', { action: text }));
  } catch {
    row.status = row.status === '0' ? '1' : '0';
  }
};

// 取消按钮
const cancel = () => {
  reset();
  dialog.visible = false;
};

// 表单重置
const reset = () => {
  form.value = { ...initFormData };
  tenantFormRef.value?.resetFields();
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

// 多选框选中数据
const handleSelectionChange = (selection: TenantVO[]) => {
  ids.value = selection.map((item) => item.id);
  selectedRows.value = selection;
  single.value = selection.length != 1;
  multiple.value = !selection.length;
};

/** 新增按钮操作 */
const handleAdd = () => {
  reset();
  getTenantPackage();
  dialog.visible = true;
  dialog.title = t('system.tenant.addTitle');
};

/** 修改按钮操作 */
const handleUpdate = async (row?: TenantVO) => {
  reset();
  await getTenantPackage();
  const _id = row?.id || ids.value[0];
  const res = await getTenant(_id);
  Object.assign(form.value, res.data);
  dialog.visible = true;
  dialog.title = t('system.tenant.editTitle');
};

/** 提交按钮 */
const submitForm = () => {
  tenantFormRef.value?.validate(async (valid: boolean) => {
    if (valid) {
      buttonLoading.value = true;
      if (form.value.id) {
        await updateTenant(form.value).finally(() => (buttonLoading.value = false));
      } else {
        await addTenant(form.value).finally(() => (buttonLoading.value = false));
      }
      proxy?.$modal.msgSuccess(t('shell.common.operationSuccess'));
      dialog.visible = false;
      await getList();
    }
  });
};

/** 删除按钮操作 */
const handleDelete = async (row?: TenantVO) => {
  const _ids = row?.id || ids.value;
  const targets = (row ? [row] : selectedRows.value).map((item) => ({
    id: item.id,
    name: item.companyName || item.tenantId
  }));
  await proxy?.$modal.confirm(buildDeleteConfirmMessage(t('system.tenant.entityLabel'), targets));
  loading.value = true;
  await delTenant(_ids).finally(() => (loading.value = false));
  await getList();
  proxy?.$modal.msgSuccess(t('shell.common.deleteSuccess'));
};

/** 同步租户套餐按钮操作 */
const handleSyncTenantPackage = async (row: TenantVO) => {
  if (!canSyncTenantPackage(packageList.value.length, row)) {
    proxy?.$modal.msgWarning(syncTenantPackageTooltip(packageList.value.length, row));
    return;
  }
  try {
    await proxy?.$modal.confirm(t('system.tenant.syncPackageConfirm', { tenantId: row.tenantId }));
    loading.value = true;
    await syncTenantPackage(row.tenantId, row.packageId);
    await getList();
    proxy?.$modal.msgSuccess(t('system.tenant.syncSuccess'));
  } catch {
    return;
  } finally {
    loading.value = false;
  }
};

/** 导出按钮操作 */
const handleExport = () => {
  proxy?.download(
    'system/tenant/export',
    {
      ...queryParams.value
    },
    `tenant_${new Date().getTime()}.xlsx`
  );
};

/**同步租户字典*/
const handleSyncTenantDict = async () => {
  await proxy?.$modal.confirm(t('system.tenant.syncDictConfirm'));
  const res = await syncTenantDict();
  proxy?.$modal.msgSuccess(res.msg);
};

/**同步租户参数配置*/
const handleSyncTenantConfig = async () => {
  await proxy?.$modal.confirm(t('system.tenant.syncConfigConfirm'));
  const res = await syncTenantConfig();
  proxy?.$modal.msgSuccess(res.msg);
};

onMounted(() => {
  getList();
  getTenantPackage();
});
</script>

<style lang="scss" scoped>
.dcs-ops-table-wrap :deep(.el-table) {
  min-width: 960px;
}

.account-count-hint {
  display: flex;
  align-items: center;
  gap: 4px;
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.4;
  color: var(--el-text-color-secondary);
}

.tenant-package-tip {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.sync-package-btn {
  display: inline-flex;
  margin: 0 4px;
}
</style>
