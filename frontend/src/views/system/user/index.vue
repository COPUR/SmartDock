<template>
  <div class="p-2">
    <OperationsPageHeader :title="t('system.user.title')" :subtitle="t('system.user.subtitle')" />
    <el-row :gutter="20">
      <!-- 部门树 -->
      <el-col :lg="4" :xs="24" class="user-dept-col">
        <el-card shadow="hover">
          <!-- P3(2026-10-27 拍板A)：6 字提示在 90px 可用宽被切半截，改 4 字短文案零布局风险 -->
          <el-input v-model="deptName" :placeholder="t('system.user.searchDept')" prefix-icon="Search" clearable />
          <el-tree
            ref="deptTreeRef"
            class="mt-2"
            node-key="id"
            :data="deptOptions"
            :props="{ label: 'label', children: 'children', disabled: 'disabled' } as any"
            :expand-on-click-node="false"
            :filter-node-method="filterNode"
            highlight-current
            default-expand-all
            @node-click="handleNodeClick"
          >
            <template #default="{ data }">
              <span class="dept-tree-node" :class="{ 'is-ancestor-only': data.ancestorOnly }">{{ data.label }}</span>
            </template>
          </el-tree>
        </el-card>
      </el-col>
      <el-col :lg="20" :xs="24">
        <transition :enter-active-class="proxy?.animate.searchAnimate.enter" :leave-active-class="proxy?.animate.searchAnimate.leave">
          <div v-show="showSearch" class="mb-[10px]">
            <el-card shadow="hover">
              <el-form ref="queryFormRef" :model="queryParams" :inline="true">
                <!-- 业务批9 Q5(2026-10-14): 搜索区叫法与表单字段统一为"登录账号"(原"用户名称"三处叫法不一) -->
                <el-form-item :label="t('system.user.loginName')" prop="userName">
                  <el-input v-model="queryParams.userName" :placeholder="t('system.user.loginNamePlaceholder')" clearable @keyup.enter="handleQuery" />
                </el-form-item>
                <el-form-item :label="t('system.user.nickName')" prop="nickName">
                  <el-input v-model="queryParams.nickName" :placeholder="t('system.user.nickNamePlaceholder')" clearable @keyup.enter="handleQuery" />
                </el-form-item>
                <el-form-item :label="t('system.user.phone')" prop="phonenumber">
                  <el-input v-model="queryParams.phonenumber" :placeholder="t('system.user.phonePlaceholder')" clearable @keyup.enter="handleQuery" />
                </el-form-item>

                <el-form-item :label="t('shell.common.status')" prop="status">
                  <el-select v-model="queryParams.status" :placeholder="t('system.user.statusPlaceholder')" clearable>
                    <el-option v-for="dict in sys_normal_disable" :key="dict.value" :label="dict.label" :value="dict.value" />
                  </el-select>
                </el-form-item>
                <el-form-item :label="t('shell.common.createTime')">
                  <el-date-picker
                    v-model="dateRange"
                    value-format="YYYY-MM-DD HH:mm:ss"
                    type="daterange"
                    range-separator="-"
                    :start-placeholder="t('shell.common.startDate')"
                    :end-placeholder="t('shell.common.endDate')"
                    :default-time="[new Date(2000, 1, 1, 0, 0, 0), new Date(2000, 1, 1, 23, 59, 59)]"
                  ></el-date-picker>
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
            <el-row :gutter="10">
              <el-col :span="1.5">
                <el-button v-has-permi="['system:user:add']" type="primary" plain icon="Plus" @click="handleAdd()">{{ t('shell.common.add') }}</el-button>
              </el-col>
              <el-col :span="1.5">
                <el-button v-has-permi="['system:user:add']" type="primary" plain icon="UserFilled" @click="openInviteDialog">{{ t('system.user.invite.title') }}</el-button>
              </el-col>
              <el-col :span="1.5">
                <el-button v-has-permi="['system:user:edit']" type="success" plain :disabled="single" icon="Edit" @click="handleUpdate()">
                  {{ t('shell.common.edit') }}
                </el-button>
              </el-col>
              <el-col :span="1.5">
                <el-button v-has-permi="['system:user:remove']" type="danger" plain :disabled="multiple" icon="Delete" @click="handleDelete()">
                  {{ t('shell.common.delete') }}
                </el-button>
              </el-col>
              <el-col :span="1.5">
                <el-dropdown class="mt-[1px]">
                  <el-button plain type="info">
                    {{ t('shell.common.more') }}
                    <el-icon class="el-icon--right"><arrow-down /></el-icon
                  ></el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item icon="Download" @click="importTemplate">{{ t('system.user.downloadTemplate') }}</el-dropdown-item>
                      <!-- 注意 由于el-dropdown-item标签是延迟加载的 所以v-has-permi自定义标签不生效 需要使用v-if调用方法执行 -->
                      <el-dropdown-item v-if="checkPermi(['system:user:import'])" icon="Top" @click="handleImport">{{ t('system.user.importData') }}</el-dropdown-item>
                      <el-dropdown-item v-if="checkPermi(['system:user:export'])" icon="Download" @click="handleExport">{{ t('system.user.exportData') }}</el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </el-col>
              <right-toolbar v-model:show-search="showSearch" :columns="columns" :search="true" @query-table="getList"></right-toolbar>
            </el-row>
          </template>

          <!-- 空态交给表格/移动列表自己的「暂无用户」（含筛选条件说明），与批 1 前一致；
               ListState 只负责骨架与错误重试，empty 置 false 防止通用空态把原插槽永久遮蔽 -->
          <ListState :loading="loading && !userList.length" :error="listError" :empty="false" @retry="getList">
          <div class="dcs-ops-table-wrap">
            <el-table v-loading="loading" class="ui-table dcs-table-only" :data="userList" @selection-change="handleSelectionChange">
              <el-table-column type="selection" width="50" align="center" :selectable="(row: UserVO) => !isProtectedUser(row)" />
              <el-table-column v-if="columns[0].visible" key="userId" :label="t('system.user.userId')" align="center" prop="userId" />
              <el-table-column
                v-if="columns[1].visible"
                key="userName"
                :label="t('system.user.loginName')"
                align="center"
                prop="userName"
                :show-overflow-tooltip="true"
              />
              <el-table-column
                v-if="columns[2].visible"
                key="nickName"
                :label="t('system.user.nickName')"
                align="center"
                prop="nickName"
                :show-overflow-tooltip="true"
              />
              <!-- UI八条Q6(2026-09-17): 只显示末级(如"26级")看不出部门归属, 用左侧部门树拼"父级 / 本级"; 树里找不到(数据权限裁剪)回退末级名。
                 min-width=170 防两段名被 ellipsis 压成"信息工程学…"(视觉复核K3+glm53双席实抓), 完整可见优先于省宽度 -->
              <el-table-column v-if="columns[3].visible" key="deptName" :label="t('system.user.dept')" align="center" min-width="170" :show-overflow-tooltip="true">
                <template #default="scope">{{ deptDisplay(scope.row) }}</template>
              </el-table-column>
              <!-- 业务批9 Q6(2026-10-14 拍板A): 角色列(部门后)——多角色小标签排开, 只读展示, 改角色仍走编辑/分配角色 -->
              <el-table-column v-if="columns[8].visible" key="roleNames" :label="t('system.user.role')" align="center" min-width="110">
                <template #default="scope">
                  <div v-if="scope.row.roles && scope.row.roles.length" class="role-tags">
                    <el-tag v-for="role in scope.row.roles" :key="role.roleId" effect="plain">{{ role.roleName }}</el-tag>
                  </div>
                  <span v-else>—</span>
                </template>
              </el-table-column>
              <!-- 2026-11-01 视觉评审 ⑤：空值显示「—」，别让整列看着像坏了 -->
              <el-table-column v-if="columns[4].visible" key="phonenumber" :label="t('system.user.phone')" align="center" prop="phonenumber" width="120">
                <template #default="scope">{{ scope.row.phonenumber || '—' }}</template>
              </el-table-column>
              <el-table-column v-if="columns[5].visible" key="userLevel" :label="t('system.user.level')" align="center" prop="userLevel" width="80">
                <template #default="scope">
                  <dict-tag v-if="scope.row.userLevel" :options="sys_user_level" :value="scope.row.userLevel" />
                  <span v-else>—</span>
                </template>
              </el-table-column>
              <el-table-column v-if="columns[6].visible" key="status" :label="t('shell.common.status')" align="center">
                <template #default="scope">
                  <el-switch v-model="scope.row.status" active-value="0" inactive-value="1" :disabled="isProtectedUser(scope.row)" @change="handleStatusChange(scope.row)"></el-switch>
                </template>
              </el-table-column>

              <el-table-column v-if="columns[7].visible" :label="t('shell.common.createTime')" align="center" prop="createTime" width="160">
                <template #default="scope">
                  <span>{{ scope.row.createTime }}</span>
                </template>
              </el-table-column>

              <el-table-column :label="t('shell.common.actions')" fixed="right" width="190" class-name="small-padding fixed-width">
                <template #default="scope">
                  <el-tooltip v-if="!isProtectedUser(scope.row)" :content="t('shell.common.edit')" placement="top">
                    <el-button v-hasPermi="['system:user:edit']" link type="primary" icon="Edit" @click="handleUpdate(scope.row)"></el-button>
                  </el-tooltip>
                  <el-tooltip v-if="!isProtectedUser(scope.row)" :content="t('shell.common.delete')" placement="top">
                    <el-button v-hasPermi="['system:user:remove']" link type="primary" icon="Delete" @click="handleDelete(scope.row)"></el-button>
                  </el-tooltip>

                  <el-tooltip v-if="!isProtectedUser(scope.row)" :content="t('system.user.resetPwd')" placement="top">
                    <el-button v-hasPermi="['system:user:resetPwd']" link type="primary" icon="Key" @click="handleResetPwd(scope.row)"></el-button>
                  </el-tooltip>

                  <el-tooltip v-if="!isProtectedUser(scope.row)" :content="t('system.user.authRole')" placement="top">
                    <el-button
                      v-hasPermi="['system:user:edit']"
                      link
                      type="primary"
                      icon="CircleCheck"
                      @click="handleAuthRole(scope.row)"
                    ></el-button>
                  </el-tooltip>

                  <el-tooltip v-if="canTransferRow(scope.row)" :content="t('system.user.transfer.title')" placement="top">
                    <el-button v-hasPermi="['system:user:edit']" link type="warning" icon="Switch" @click="openTransferDialog()"></el-button>
                  </el-tooltip>

                  <el-tooltip v-if="!isProtectedUser(scope.row)" :content="t('system.user.cleanupAction')" placement="top">
                    <el-button
                      v-hasPermi="['smartdock:assistant:session:manage']"
                      link
                      type="warning"
                      icon="Warning"
                      @click="openCleanupDialog(scope.row)"
                    ></el-button>
                  </el-tooltip>
                </template>
              </el-table-column>
              <template #empty>
                <div class="ui-empty">{{ t('system.user.empty') }}</div>
              </template>
            </el-table>

            <!-- 2026-11-01 Q3=乙：手机档两行列表，替代 560px 宽表的横滑 -->
            <mobile-row-list :rows="userList" row-key="userId" :loading="loading" :empty-text="t('system.user.empty')">
              <template #title="{ row }">{{ row.nickName || row.userName }}</template>
              <template #badge="{ row }">
                <el-switch
                  v-model="row.status"
                  active-value="0"
                  inactive-value="1"
                  :disabled="isProtectedUser(row)"
                  @change="handleStatusChange(row)"
                />
              </template>
              <template #meta="{ row }">
                <span>{{ row.userName }}</span>
                <span v-if="row.phonenumber">{{ row.phonenumber }}</span>
                <span v-if="row.deptName">{{ deptDisplay(row) }}</span>
              </template>
              <template #foot="{ row }">{{ row.createTime }}</template>
              <template #actions="{ row }">
                <el-button v-if="!isProtectedUser(row)" v-hasPermi="['system:user:edit']" size="small" @click="handleUpdate(row)">{{ t('shell.common.editShort') }}</el-button>
                <el-button v-if="!isProtectedUser(row)" v-hasPermi="['system:user:remove']" size="small" type="danger" plain @click="handleDelete(row)">{{ t('shell.common.delete') }}</el-button>
                <el-button v-if="canTransferRow(row)" v-hasPermi="['system:user:edit']" size="small" type="warning" plain @click="openTransferDialog()"
                  >{{ t('system.user.transfer.title') }}</el-button
                >
                <el-button
                  v-if="!isProtectedUser(row)"
                  v-hasPermi="['smartdock:assistant:session:manage']"
                  size="small"
                  type="warning"
                  plain
                  @click="openCleanupDialog(row)"
                  >{{ t('system.user.cleanupAction') }}</el-button
                >
              </template>
            </mobile-row-list>
          </div>
          </ListState>

          <pagination
            v-show="total > 0"
            v-model:page="queryParams.pageNum"
            v-model:limit="queryParams.pageSize"
            :total="total"
            @pagination="getList"
          />
        </el-card>
      </el-col>
    </el-row>

    <!-- 添加或修改用户配置对话框 -->
    <el-dialog ref="formDialogRef" v-model="dialog.visible" :title="dialog.title" width="760px" append-to-body @close="closeDialog">
      <el-form ref="userFormRef" :model="form" :rules="rules" label-width="80px" class="dcs-form-narrow">
        <el-row>
          <el-col :span="12">
            <el-form-item :label="t('system.user.nickName')" prop="nickName">
              <el-input v-model="form.nickName" :placeholder="t('system.user.nickNamePlaceholder')" maxlength="30" />
            </el-form-item>
          </el-col>
          <el-col :span="12" v-if="form.userId == null || form.userId != useUserStore().userId">
            <el-form-item :label="t('system.user.deptBelong')" prop="deptId">
              <el-tree-select
                v-model="form.deptId"
                :data="enabledDeptOptions"
                :props="{ value: 'id', label: 'label', children: 'children' } as any"
                value-key="id"
                :placeholder="t('system.user.deptPlaceholder')"
                check-strictly
                @change="handleDeptChange"
              />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row>
          <el-col :span="12">
            <el-form-item :label="t('system.user.phone')" prop="phonenumber">
              <el-input v-model="form.phonenumber" :placeholder="t('system.user.phonePlaceholder')" maxlength="11" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="t('system.user.email')" prop="email">
              <el-input v-model="form.email" :placeholder="t('system.user.emailPlaceholder')" maxlength="50" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row>
          <el-col :span="12">
            <el-form-item :label="t('system.user.loginName')" prop="userName">
              <el-input v-model="form.userName" :placeholder="t('system.user.loginNamePlaceholder')" maxlength="30" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item v-if="form.userId == undefined" :label="t('system.user.password')" prop="password">
              <el-input v-model="form.password" :placeholder="t('system.user.passwordPlaceholder')" type="password" maxlength="20" show-password />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row>
          <el-col :span="12">
            <el-form-item :label="t('system.user.sex')">
              <el-select v-model="form.sex" :placeholder="t('shell.common.selectPlaceholder')">
                <el-option v-for="dict in sys_user_sex" :key="dict.value" :label="dict.label" :value="dict.value"></el-option>
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="t('system.user.level')">
              <el-select v-model="form.userLevel" :placeholder="t('shell.common.selectPlaceholder')">
                <el-option v-for="dict in sys_user_level" :key="dict.value" :label="dict.label" :value="dict.value"></el-option>
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row>
          <el-col :span="12">
            <el-form-item :label="t('shell.common.status')">
              <el-radio-group v-model="form.status">
                <el-radio v-for="dict in sys_normal_disable" :key="dict.value" :value="dict.value">{{ dict.label }}</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row>
          <el-col :span="12" v-if="form.userId == null || form.userId != useUserStore().userId">
            <el-form-item :label="t('system.user.post')">
              <el-select v-model="form.postIds" multiple :placeholder="t('shell.common.selectPlaceholder')">
                <el-option
                  v-for="item in postOptions"
                  :key="item.postId"
                  :label="item.postName"
                  :value="item.postId"
                  :disabled="item.status == '1'"
                ></el-option>
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12" v-if="form.userId == null || form.userId != useUserStore().userId">
            <el-form-item :label="t('system.user.role')" prop="roleIds">
              <el-select v-model="form.roleIds" filterable multiple :placeholder="t('shell.common.selectPlaceholder')">
                <el-option
                  v-for="item in roleOptions"
                  :key="item.roleId"
                  :label="item.roleName"
                  :value="item.roleId"
                  :disabled="item.status == '1'"
                ></el-option>
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row>
          <el-col :span="24">
            <el-form-item :label="t('shell.common.remark')">
              <el-input v-model="form.remark" type="textarea" :placeholder="t('shell.common.remarkPlaceholder')"></el-input>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitForm">{{ t('shell.common.confirmSpaced') }}</el-button>
          <el-button @click="cancel()">{{ t('shell.common.cancelSpaced') }}</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 邀请成员对话框（业务走向板 Q5-1）：24 小时一次性链接 + 当前租户邀请记录 -->
    <el-dialog v-model="inviteDialog.visible" :title="t('system.user.invite.title')" width="min(760px, 92vw)" append-to-body @close="resetInviteDialog">
      <div class="invite-dialog">
        <p class="invite-dialog__notice">{{ t('system.user.invite.notice') }}</p>
        <div class="invite-dialog__create">
          <el-button v-hasPermi="['system:user:add']" type="primary" :loading="inviteDialog.creating" @click="handleCreateInvite">
            {{ t('system.user.invite.createBtn') }}
          </el-button>
          <span class="invite-dialog__hint">{{ t('system.user.invite.hint') }}</span>
        </div>
        <div v-if="inviteDialog.link" class="invite-dialog__link">
          <el-input ref="inviteLinkInputRef" :model-value="inviteDialog.link" readonly @focus="selectInviteLink" />
          <el-button type="primary" plain @click="copyInviteLink">{{ t('system.user.invite.copyBtn') }}</el-button>
          <div v-if="inviteDialog.copyFailed" class="invite-dialog__copy-fallback">{{ t('system.user.invite.copyFailedFallback') }}</div>
        </div>
        <p v-if="inviteDialog.linkExpireAt" class="invite-dialog__expire">{{ t('system.user.invite.expirePrefix', { expireAt: inviteDialog.linkExpireAt }) }}</p>

        <div class="invite-dialog__records">
          <div class="invite-dialog__records-head">
            <span>{{ t('system.user.invite.recordsTitle') }}</span>
            <el-button link type="primary" :loading="inviteDialog.loading" @click="loadInviteList">{{ t('shell.common.refresh') }}</el-button>
          </div>
          <ListState
            :loading="inviteDialog.loading && !inviteDialog.records.length"
            :error="inviteDialog.listError"
            :empty="false"
            @retry="loadInviteList"
          >
            <el-table v-loading="inviteDialog.loading" class="ui-table" :data="inviteDialog.records" size="small">
              <el-table-column :label="t('system.user.invite.statusCol')" width="90" align="center">
                <template #default="scope">
                  <el-tag :type="inviteStatusMeta(scope.row.status).tagType" effect="plain">{{ inviteStatusMeta(scope.row.status).label }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="inviterName" :label="t('system.user.invite.inviterCol')" min-width="100" align="center" :show-overflow-tooltip="true" />
              <el-table-column prop="roleName" :label="t('system.user.invite.roleCol')" min-width="90" align="center" :show-overflow-tooltip="true" />
              <el-table-column prop="expireAt" :label="t('system.user.invite.expireAtCol')" min-width="150" align="center" :show-overflow-tooltip="true">
                <template #default="scope">{{ scope.row.expireAt || '—' }}</template>
              </el-table-column>
              <el-table-column prop="usedAt" :label="t('system.user.invite.usedAtCol')" min-width="150" align="center" :show-overflow-tooltip="true">
                <template #default="scope">{{ scope.row.usedAt || '—' }}</template>
              </el-table-column>
              <el-table-column :label="t('shell.common.actions')" width="80" align="center" fixed="right">
                <template #default="scope">
                  <el-button
                    v-if="isInviteRevocable(scope.row.status)"
                    v-hasPermi="['system:user:remove']"
                    link
                    type="danger"
                    @click="handleRevokeInvite(scope.row)"
                    >{{ t('system.user.invite.revokeBtn') }}</el-button
                  >
                  <span v-else>—</span>
                </template>
              </el-table-column>
              <template #empty>
                <div class="ui-empty">{{ t('system.user.invite.empty') }}</div>
              </template>
            </el-table>
          </ListState>
          <pagination
            v-show="inviteDialog.total > 0"
            v-model:page="inviteDialog.pageNum"
            v-model:limit="inviteDialog.pageSize"
            :total="inviteDialog.total"
            @pagination="loadInviteList"
          />
        </div>
      </div>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="inviteDialog.visible = false">{{ t('shell.common.close') }}</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 转交负责人对话框（业务走向板 Q5-1） -->
    <el-dialog v-model="transferDialog.visible" :title="t('system.user.transfer.title')" width="min(560px, 92vw)" append-to-body @close="resetTransferDialog">
      <div class="transfer-dialog">
        <div class="transfer-dialog__notice">
          <div class="transfer-dialog__notice-title">{{ t('system.user.transfer.noticeTitle') }}</div>
          <ul>
            <li>{{ t('system.user.transfer.effect1') }}</li>
            <li>{{ t('system.user.transfer.effect2') }}</li>
            <li>{{ t('system.user.transfer.effect3') }}</li>
          </ul>
        </div>
        <el-form label-width="90px" class="dcs-form-narrow">
          <el-form-item :label="t('system.user.transfer.newOwnerLabel')">
            <el-select
              v-model="transferDialog.targetUserId"
              filterable
              :loading="transferDialog.candidatesLoading"
              :placeholder="t('system.user.transfer.selectPlaceholder')"
            >
              <el-option
                v-for="item in transferDialog.candidates"
                :key="item.userId"
                :label="t('system.user.transfer.optionLabel', { displayName: item.nickName || item.userName, userName: item.userName })"
                :value="String(item.userId)"
              />
            </el-select>
            <div class="transfer-dialog__hint">
              {{
                t('system.user.transfer.candidatesHint', {
                  fallback: transferDialog.candidatesFallback ? t('system.user.transfer.candidatesFallbackSuffix') : ''
                })
              }}
            </div>
          </el-form-item>
          <el-form-item :label="t('system.user.transfer.confirmAccountLabel')">
            <el-input
              v-model="transferDialog.confirmUserName"
              :disabled="!selectedTransferTarget"
              :placeholder="
                selectedTransferTarget
                  ? t('system.user.transfer.confirmPlaceholder', { userName: selectedTransferTarget.userName })
                  : t('system.user.transfer.confirmPlaceholderEmpty')
              "
            />
            <div v-if="selectedTransferTarget && !transferConfirmMatched" class="transfer-dialog__hint">
              {{ t('system.user.transfer.confirmHint', { userName: selectedTransferTarget.userName }) }}
            </div>
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="danger" :loading="transferDialog.submitting" :disabled="!transferConfirmMatched" @click="handleTransferOwner">
            {{ t('system.user.transfer.confirmBtn') }}
          </el-button>
          <el-button @click="transferDialog.visible = false">{{ t('shell.common.cancel') }}</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 用户导入对话框 -->
    <el-dialog v-model="upload.open" :title="upload.title" width="480px" append-to-body>
      <el-upload
        ref="uploadRef"
        :limit="1"
        accept=".xlsx, .xls"
        :headers="upload.headers"
        :action="upload.url + '?updateSupport=' + upload.updateSupport"
        :disabled="upload.isUploading"
        :on-progress="handleFileUploadProgress"
        :on-success="handleFileSuccess"
        :auto-upload="false"
        drag
      >
        <el-icon class="el-icon--upload">
          <i-ep-upload-filled />
        </el-icon>
        <div class="el-upload__text">{{ t('system.user.uploadDragPrefix') }}<em>{{ t('system.user.uploadDragAction') }}</em></div>
        <template #tip>
          <div class="text-center el-upload__tip">
            <div class="el-upload__tip"><el-checkbox v-model="upload.updateSupport" />{{ t('system.user.uploadUpdateExisting') }}</div>
            <span>{{ t('system.user.uploadFormatHint') }}</span>
            <el-link type="primary" :underline="false" style="font-size: 12px; vertical-align: baseline" @click="importTemplate">{{ t('system.user.downloadTemplate') }}</el-link>
          </div>
        </template>
      </el-upload>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitFileForm">{{ t('shell.common.confirmSpaced') }}</el-button>
          <el-button @click="upload.open = false">{{ t('shell.common.cancelSpaced') }}</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- Q20-1：成员离场清理（保留只读 / 导出 / 清除）+ 二次确认 + 审计提示 -->
    <el-dialog v-model="cleanupDialog.visible" :title="t('system.user.cleanup.title')" width="min(580px, 92vw)" append-to-body @close="resetCleanupDialog">
      <div class="cleanup-dialog">
        <p class="cleanup-dialog__notice">
          {{ t('system.user.cleanup.notice', { name: cleanupDialog.userName || cleanupDialog.userId }) }}
        </p>
        <el-radio-group v-model="cleanupDialog.choice" class="cleanup-dialog__choices">
          <el-radio value="retain">{{ t('system.user.cleanup.retainOption') }}</el-radio>
          <el-radio value="export">{{ t('system.user.cleanup.exportOption') }}</el-radio>
          <el-radio value="clear">{{ t('system.user.cleanup.clearOption') }}</el-radio>
        </el-radio-group>
        <p class="cleanup-dialog__tip">{{ t('system.user.cleanup.tip') }}</p>
      </div>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="cleanupDialog.visible = false">{{ t('shell.common.cancel') }}</el-button>
          <el-button type="primary" :loading="cleanupDialog.submitting" @click="confirmCleanup">{{ t('system.user.cleanup.confirmBtn') }}</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="User" lang="ts">
import { useI18n } from 'vue-i18n';
import api from '@/api/system/user';
import { UserForm, UserQuery, UserVO, UserInviteRecordVO } from '@/api/system/user/types';
import { DeptTreeVO, DeptVO } from '@/api/system/dept/types';
import { RoleVO } from '@/api/system/role/types';
import { PostVO } from '@/api/system/post/types';
import { globalHeaders } from '@/utils/request';
import { to } from 'await-to-js';
import { optionselect } from '@/api/system/post';
import { checkPermi } from '@/utils/permission';
import { getDeployment } from '@/api/smartdock/deployment';
import type { DeploymentVo } from '@/api/smartdock/deployment';
import { useUserStore } from '@/store/modules/user';
import { exportAssistantMemberData, purgeAssistantMemberData } from '@/api/smartdock/assistant/retention';
import MobileRowList from '@/components/MobileRowList/index.vue';
import OperationsPageHeader from '@/components/OperationsPageHeader/index.vue';
import ListState from '@/components/ListState/index.vue';
import { buildLoginNameChangeConfirmMessage, shouldConfirmLoginNameChange } from './utils/userNameChangePolicy';
import {
  buildInviteLink,
  canShowTransferOwner,
  filterTransferCandidates,
  inviteStatusMeta,
  isInviteRevocable,
  isTransferConfirmed
} from './utils/invitePolicy';

const { t, locale } = useI18n();
const router = useRouter();
const { proxy } = getCurrentInstance() as ComponentInternalInstance;
const { sys_normal_disable, sys_user_sex, sys_user_level } = toRefs<any>(proxy?.useDict('sys_normal_disable', 'sys_user_sex', 'sys_user_level'));
const userList = ref<UserVO[]>([]);
/** 平台转向：部署 owner（与账号 1 一样不可停用/删除/重置/改角色，后端同样拦） */
const ownerUserId = ref<number | string | null>(null);
/** 部署形态完整返回（owner 转交入口条件与 expectedVersion 来源，业务走向板 Q5-1） */
const deployment = ref<DeploymentVo | null>(null);
const isProtectedUser = (row: { userId?: string | number | null }) =>
  row.userId === 1 || (ownerUserId.value != null && String(row.userId) === String(ownerUserId.value));
/** 仅当前部署 owner 在 owner 行看到「转交负责人」入口 */
const canTransferRow = (row: { userId?: string | number | null }) => {
  return canShowTransferOwner(row, deployment.value, useUserStore().userId);
};
const loading = ref(true);
// 2026-11-01 Q3=乙：手机档默认收起筛选区（否则表格/行卡要滚过一整屏表单才看得到）
const showSearch = ref(!window.matchMedia('(max-width: 992px)').matches);
const ids = ref<Array<number | string>>([]);
const single = ref(true);
const multiple = ref(true);
const total = ref(0);
const dateRange = ref<[string, string]>(['', '']);
const deptName = ref('');
const deptOptions = ref<DeptTreeVO[]>([]);
const enabledDeptOptions = ref<DeptTreeVO[]>([]);
const initPassword = ref<string>('');
const originalUserName = shallowRef('');
const postOptions = ref<PostVO[]>([]);
const roleOptions = ref<RoleVO[]>([]);
/*** 用户导入参数 */
const upload = reactive<ImportOption>({
  // 是否显示弹出层（用户导入）
  open: false,
  // 弹出层标题（用户导入）
  title: '',
  // 是否禁用上传
  isUploading: false,
  // 是否更新已经存在的用户数据
  updateSupport: 0,
  // 设置上传的请求头部
  headers: globalHeaders(),
  // 上传的地址
  url: import.meta.env.VITE_APP_BASE_API + '/system/user/importData'
});
// 列显隐信息
// U-04(2026-10-26 拍板A)：表格可用宽 ≈ (视口-侧栏-页边距)×20/24，全列最小合计约 920px，1440 才勉强放下；
// 更窄档手机号码列会被固定操作列的 sticky 浮层盖成 ~51px 窄条，故 <1440 默认收起 部门/角色/级别 三个低优先列（列设置里可随时开回）
const narrowViewport = window.innerWidth < 1440;
const columnLabelKeys = [
  'system.user.userId',
  'system.user.loginName',
  'system.user.nickName',
  'system.user.dept',
  'system.user.phone',
  'system.user.level',
  'shell.common.status',
  'shell.common.createTime',
  'system.user.role'
] as const;
const columns = ref<FieldOption[]>([
  { key: 0, label: t(columnLabelKeys[0]), visible: false, children: [] },
  { key: 1, label: t(columnLabelKeys[1]), visible: true, children: [] },
  { key: 2, label: t(columnLabelKeys[2]), visible: true, children: [] },
  { key: 3, label: t(columnLabelKeys[3]), visible: !narrowViewport, children: [] },
  { key: 4, label: t(columnLabelKeys[4]), visible: true, children: [] },
  { key: 5, label: t(columnLabelKeys[5]), visible: !narrowViewport, children: [] },
  { key: 6, label: t(columnLabelKeys[6]), visible: true, children: [] },
  // 默认收起：1440 下内容区只有 920px，这一列会把操作列挤出卡片（列设置里可随时打开）
  { key: 7, label: t(columnLabelKeys[7]), visible: false, children: [] },
  // 业务批9 Q6(2026-10-14 拍板A): 角色列——列表直判谁是管理员/发布人/成员(原只能点编辑弹窗看);
  // 后端分页已按 userIds 聚合 roles; 追加在数组尾部避免重排既有下标绑定
  { key: 8, label: t(columnLabelKeys[8]), visible: !narrowViewport, children: [] }
]);
watch(locale, () => {
  columns.value.forEach((col, idx) => {
    col.label = t(columnLabelKeys[idx]);
  });
});

const deptTreeRef = ref<ElTreeInstance>();
const queryFormRef = ref<ElFormInstance>();
const userFormRef = ref<ElFormInstance>();
const uploadRef = ref<ElUploadInstance>();
const formDialogRef = ref<ElDialogInstance>();
const inviteLinkInputRef = ref<ElInputInstance>();

interface InviteDialogState {
  visible: boolean;
  creating: boolean;
  loading: boolean;
  listError: boolean;
  records: UserInviteRecordVO[];
  total: number;
  pageNum: number;
  pageSize: number;
  link: string;
  linkExpireAt: string;
  copyFailed: boolean;
}
const inviteDialog = reactive<InviteDialogState>({
  visible: false,
  creating: false,
  loading: false,
  listError: false,
  records: [],
  total: 0,
  pageNum: 1,
  pageSize: 10,
  link: '',
  linkExpireAt: '',
  copyFailed: false
});

interface TransferDialogState {
  visible: boolean;
  submitting: boolean;
  candidatesLoading: boolean;
  candidatesFallback: boolean;
  candidates: UserVO[];
  targetUserId: string;
  confirmUserName: string;
}
const transferDialog = reactive<TransferDialogState>({
  visible: false,
  submitting: false,
  candidatesLoading: false,
  candidatesFallback: false,
  candidates: [],
  targetUserId: '',
  confirmUserName: ''
});
const selectedTransferTarget = computed(
  () => transferDialog.candidates.find((item) => String(item.userId) === String(transferDialog.targetUserId)) ?? null
);
const transferConfirmMatched = computed(
  () => !!selectedTransferTarget.value && isTransferConfirmed(transferDialog.confirmUserName, selectedTransferTarget.value.userName)
);

interface CleanupDialogState {
  visible: boolean;
  userId: string | number;
  userName: string;
  choice: 'retain' | 'export' | 'clear';
  submitting: boolean;
}
const cleanupDialog = reactive<CleanupDialogState>({
  visible: false,
  userId: '',
  userName: '',
  choice: 'retain',
  submitting: false
});

const dialog = reactive<DialogOption>({
  visible: false,
  title: ''
});

const initFormData: UserForm = {
  userId: undefined,
  deptId: undefined,
  userName: '',
  nickName: undefined,
  password: '',
  phonenumber: undefined,
  email: undefined,
  sex: undefined,
  userLevel: undefined,
  status: '0',
  remark: '',
  postIds: [],
  roleIds: []
};

const initData: PageData<UserForm, UserQuery> = {
  form: { ...initFormData },
  queryParams: {
    pageNum: 1,
    pageSize: 10,
    userName: '',
    phonenumber: '',
    status: '',
    deptId: '',
    roleId: ''
  },
  rules: {}
};
const data = reactive<PageData<UserForm, UserQuery>>(initData);

const { queryParams, form } = toRefs<PageData<UserForm, UserQuery>>(data);
const rules = computed<ElFormRules>(() => ({
  userName: [
    // 业务批9 Q5(2026-10-14): 字段 label 已是"登录账号"(f7bc84d1 改 label 漏改提示语), 提示语同步
    { required: true, message: t('system.user.loginNameRequired'), trigger: 'blur' },
    {
      min: 2,
      max: 20,
      message: t('system.user.loginNameLength'),
      trigger: 'blur'
    }
  ],
  nickName: [{ required: true, message: t('system.user.nickNameRequired'), trigger: 'blur' }],
  password: [
    { required: true, message: t('system.user.passwordRequired'), trigger: 'blur' },
    {
      min: 5,
      max: 20,
      message: t('system.user.passwordLength'),
      trigger: 'blur'
    },
    { pattern: /^[^<>"'|\\]+$/, message: t('system.user.passwordPattern'), trigger: 'blur' }
  ],
  email: [
    {
      type: 'email',
      message: t('system.user.emailInvalid'),
      trigger: ['blur', 'change']
    }
  ],
  phonenumber: [
    {
      pattern: /^1[3456789][0-9]\d{8}$/,
      message: t('system.user.phoneInvalid'),
      trigger: 'blur'
    }
  ],
  roleIds: [{ required: true, message: t('system.user.roleRequired'), trigger: 'blur' }]
}));

/** 通过条件过滤节点  */
const filterNode = (value: string, data: any) => {
  if (!value) return true;
  return data.label.indexOf(value) !== -1;
};
/** 根据名称筛选部门树 */
watchEffect(
  () => {
    deptTreeRef.value?.filter(deptName.value);
  },
  {
    flush: 'post' // watchEffect会在DOM挂载或者更新之前就会触发，此属性控制在DOM元素更新后运行
  }
);

/** 查询用户列表 */
const listError = ref(false);
/** 清空勾选：表格被空态/错误态卸载时 EP 不会发 selection-change，ids 会留着旧用户导致误删 */
const clearSelection = () => {
  ids.value = [];
  single.value = true;
  multiple.value = true;
};
const getList = async () => {
  loading.value = true;
  listError.value = false;
  clearSelection();
  try {
    const res = await api.listUser(proxy?.addDateRange(queryParams.value, dateRange.value));
    userList.value = res.rows;
    total.value = res.total;
  } catch (e) {
    // 失败必须落到可见的「加载失败 + 重试」，且 loading 一定复位（2026-12-10 UI 批 1）
    console.warn('[system/user] failed to load user list:', e);
    listError.value = true;
    userList.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
};

/** UI八条Q6: 部门树扁平映射(key 统一 String 归一, 防雪花ID string/number 混型 miss) */
const deptFlatMap = ref(new Map<string, { label: string; parentKey?: string }>());
const buildDeptFlatMap = (nodes: DeptTreeVO[], parentKey?: string) => {
  for (const n of nodes) {
    const key = String(n.id);
    deptFlatMap.value.set(key, { label: n.label, parentKey });
    if (n.children?.length) buildDeptFlatMap(n.children, key);
  }
};
/** 部门列文案: "父级 / 本级"(如 信息工程部门 / 26级); 树里找不到回退翻译末级名 */
const deptDisplay = (row: UserVO): string => {
  if (row.deptId == null) return row.deptName || '—';
  const self = deptFlatMap.value.get(String(row.deptId));
  if (!self) return row.deptName || '—';
  const parent = self.parentKey != null ? deptFlatMap.value.get(self.parentKey) : undefined;
  return parent ? `${parent.label} / ${self.label}` : self.label;
};

/** 查询部门下拉树结构 */
const getDeptTree = async () => {
  const res = await api.deptTreeSelect();
  deptOptions.value = res.data;
  buildDeptFlatMap(res.data);
  enabledDeptOptions.value = filterDisabledDept(res.data);
};

/**
 * 归属部门选择器数据: 停用部门(disabled 且非补齐祖先)整支剔除;
 * 数据权限补齐的祖先(ancestorOnly, 左侧树仅展示置灰)自身不可选, 但保留其可见子部门(提升层级)。
 * 构建新节点, 不改写左侧展示树共享的数据。
 */
const filterDisabledDept = (deptList: DeptTreeVO[]): DeptTreeVO[] => {
  const out: DeptTreeVO[] = [];
  for (const dept of deptList) {
    const children = dept.children?.length ? filterDisabledDept(dept.children) : [];
    if (dept.ancestorOnly) {
      out.push(...children);
    } else if (!dept.disabled) {
      out.push({ ...dept, children });
    }
  }
  return out;
};

/** 节点单击事件 */
const handleNodeClick = (data: DeptVO) => {
  queryParams.value.deptId = data.id;
  handleQuery();
};

/** 搜索按钮操作 */
const handleQuery = () => {
  queryParams.value.pageNum = 1;
  getList();
};
/** 重置按钮操作 */
const resetQuery = () => {
  dateRange.value = ['', ''];
  queryFormRef.value?.resetFields();
  queryParams.value.pageNum = 1;
  queryParams.value.deptId = undefined;
  deptTreeRef.value?.setCurrentKey(undefined);
  handleQuery();
};

/** 删除按钮操作 */
const handleDelete = async (row?: UserVO) => {
  const userIds = row?.userId || ids.value;
  const [err] = await to(proxy?.$modal.confirm(t('system.user.deleteConfirm', { ids: userIds })) as any);
  if (!err) {
    await api.delUser(userIds);
    await getList();
    proxy?.$modal.msgSuccess(t('shell.common.deleteSuccess'));
  }
};

/** 用户状态修改  */
const handleStatusChange = async (row: UserVO) => {
  const text = row.status === '0' ? t('shell.common.enable') : t('shell.common.disable');
  try {
    await proxy?.$modal.confirm(t('system.user.statusConfirm', { action: text, name: row.userName }));
    await api.changeUserStatus(row.userId, row.status);
    proxy?.$modal.msgSuccess(t('shell.common.statusChangeSuccess', { action: text }));
  } catch (err) {
    row.status = row.status === '0' ? '1' : '0';
  }
};

/** Q20-1：成员离场清理入口（保留只读 / 导出 / 清除） */
const openCleanupDialog = (row: UserVO) => {
  cleanupDialog.userId = row.userId ?? '';
  cleanupDialog.userName = row.nickName || row.userName || '';
  cleanupDialog.choice = 'retain';
  cleanupDialog.submitting = false;
  cleanupDialog.visible = true;
};

const resetCleanupDialog = () => {
  cleanupDialog.submitting = false;
};

const confirmCleanup = async () => {
  const userId = cleanupDialog.userId;
  if (userId === '' || userId === null || userId === undefined) return;
  const choice = cleanupDialog.choice;
  const actionText =
    choice === 'retain'
      ? t('system.user.cleanup.actionRetain')
      : choice === 'export'
        ? t('system.user.cleanup.actionExport')
        : t('system.user.cleanup.actionClear');
  try {
    await ElMessageBox.confirm(
      t('system.user.cleanup.secondConfirmBody', {
        name: cleanupDialog.userName || userId,
        action: actionText,
        clearWarn: choice === 'clear' ? t('system.user.cleanup.secondConfirmClearWarn') : ''
      }),
      t('system.user.cleanup.secondConfirmTitle'),
      {
        confirmButtonText: t('system.user.cleanup.confirmBtn'),
        cancelButtonText: t('shell.common.cancel'),
        type: choice === 'clear' ? 'warning' : 'info'
      }
    );
  } catch {
    return;
  }
  cleanupDialog.submitting = true;
  try {
    if (choice === 'retain') {
      await api.changeUserStatus(userId, '1');
      ElMessage.success(t('system.user.cleanup.retainSuccess'));
    } else if (choice === 'export') {
      const exportKeyword = t('system.user.cleanup.exportConfirmKeyword');
      try {
        await ElMessageBox.prompt(
          t('system.user.cleanup.exportPromptBody', { keyword: exportKeyword }),
          t('system.user.cleanup.exportPromptTitle'),
          {
            confirmButtonText: exportKeyword,
            cancelButtonText: t('shell.common.cancel'),
            inputPlaceholder: exportKeyword,
            inputValidator: (v: string) => v === exportKeyword || t('system.user.cleanup.exportKeywordError', { keyword: exportKeyword })
          }
        );
      } catch {
        cleanupDialog.submitting = false;
        return;
      }
      await exportAssistantMemberData(userId, true);
      // 下载结果由 download() 自带提示（失败会显示错误），这里不抢先报成功
    } else {
      await purgeAssistantMemberData(userId);
      ElMessage.success(t('system.user.cleanup.clearSuccess'));
    }
    cleanupDialog.visible = false;
    await getList();
  } catch {
    ElMessage.error(t('system.user.cleanup.failed'));
  } finally {
    cleanupDialog.submitting = false;
  }
};
/** 跳转角色分配 */
const handleAuthRole = (row: UserVO) => {
  const userId = row.userId;
  router.push('/system/user-auth/role/' + userId);
};

/** 重置密码按钮操作 */
const handleResetPwd = async (row: UserVO) => {
  const [err, res] = await to(
    ElMessageBox.prompt(t('system.user.resetPwdPrompt', { name: row.userName }), t('shell.common.prompt'), {
      confirmButtonText: t('shell.common.confirm'),
      cancelButtonText: t('shell.common.cancel'),
      closeOnClickModal: false,
      inputPattern: /^.{5,20}$/,
      inputErrorMessage: t('system.user.passwordLength'),
      inputValidator: (value) => {
        if (/<|>|"|'|\||\\/.test(value)) {
          return t('system.user.passwordPattern');
        }
      }
    })
  );
  if (!err && res) {
    await api.resetUserPwd(row.userId, res.value);
    proxy?.$modal.msgSuccess(t('system.user.resetPwdSuccess', { password: res.value }));
  }
};

/** 选择条数  */
const handleSelectionChange = (selection: UserVO[]) => {
  ids.value = selection.map((item) => item.userId);
  single.value = selection.length != 1;
  multiple.value = !selection.length;
};

/** 导入按钮操作 */
const handleImport = () => {
  upload.title = t('system.user.importTitle');
  upload.open = true;
};
/** 导出按钮操作 */
const handleExport = () => {
  proxy?.download(
    'system/user/export',
    {
      ...queryParams.value
    },
    `user_${new Date().getTime()}.xlsx`
  );
};
/** 下载模板操作 */
const importTemplate = () => {
  proxy?.download('system/user/importTemplate', {}, `user_template_${new Date().getTime()}.xlsx`);
};

/**文件上传中处理 */
const handleFileUploadProgress = () => {
  upload.isUploading = true;
};
/** 文件上传成功处理 */
const handleFileSuccess = (response: any, file: UploadFile) => {
  upload.open = false;
  upload.isUploading = false;
  uploadRef.value?.handleRemove(file);
  ElMessageBox.alert("<div style='overflow: auto;overflow-x: hidden;max-height: 70vh;padding: 10px 20px 0;'>" + response.msg + '</div>', t('system.user.importResult'), {
    dangerouslyUseHTMLString: true
  });
  getList();
};

/** 提交上传文件 */
function submitFileForm() {
  uploadRef.value?.submit();
}

/** 重置操作表单 */
const reset = () => {
  form.value = { ...initFormData };
  originalUserName.value = '';
  userFormRef.value?.resetFields();
};
/** 取消按钮 */
const cancel = () => {
  dialog.visible = false;
  reset();
};

/** 新增按钮操作 */
const handleAdd = async () => {
  reset();
  const { data } = await api.getUser();
  dialog.visible = true;
  dialog.title = t('system.user.addTitle');
  postOptions.value = data.posts;
  roleOptions.value = data.roles;
  form.value.password = initPassword.value.toString();
  form.value.pwdChangeRequired = true;
};

/** 修改按钮操作 */
const handleUpdate = async (row?: UserForm) => {
  reset();
  const userId = row?.userId || ids.value[0];
  const { data } = await api.getUser(userId);
  dialog.visible = true;
  dialog.title = t('system.user.editTitle');
  Object.assign(form.value, data.user);
  postOptions.value = data.posts;
  roleOptions.value = Array.from(new Map([...data.roles, ...data.user.roles].map((role) => [role.roleId, role])).values());
  form.value.postIds = data.postIds;
  form.value.roleIds = data.roleIds;
  form.value.password = '';
  originalUserName.value = data.user.userName ?? '';
};

/** 提交按钮 */
const submitForm = () => {
  userFormRef.value?.validate(async (valid: boolean) => {
    if (valid) {
      if (form.value.userId) {
        if (shouldConfirmLoginNameChange(form.value.userId, originalUserName.value, form.value.userName)) {
          const [confirmError] = await to(
            proxy?.$modal.confirm(buildLoginNameChangeConfirmMessage(originalUserName.value, form.value.userName)) as any
          );
          if (confirmError) return;
        }
        // 自己编辑自己的情况下 不允许编辑角色部门岗位
        if (form.value.userId == useUserStore().userId) {
          form.value.roleIds = null;
          form.value.deptId = null;
          form.value.postIds = null;
        }
        await api.updateUser(form.value);
      } else {
        await api.addUser(form.value);
      }
      proxy?.$modal.msgSuccess(t('shell.common.operationSuccess'));
      dialog.visible = false;
      await getList();
    }
  });
};

/**
 * 关闭用户弹窗
 */
const closeDialog = () => {
  dialog.visible = false;
  resetForm();
};

/**
 * 重置表单
 */
const resetForm = () => {
  userFormRef.value?.resetFields();
  userFormRef.value?.clearValidate();

  form.value.id = undefined;
  form.value.status = '1';
};
const loadDeployment = () => {
  return getDeployment().then(({ data }) => {
    ownerUserId.value = data?.ownerUserId ?? null;
    deployment.value = data ?? null;
  }).catch(() => {});
};

/** 邀请成员弹窗：打开即拉当前租户邀请记录，链接只在生成后展示一次 */
const openInviteDialog = () => {
  inviteDialog.pageNum = 1;
  inviteDialog.link = '';
  inviteDialog.linkExpireAt = '';
  inviteDialog.copyFailed = false;
  inviteDialog.visible = true;
  void loadInviteList();
};

const resetInviteDialog = () => {
  inviteDialog.link = '';
  inviteDialog.linkExpireAt = '';
  inviteDialog.copyFailed = false;
};

const loadInviteList = async () => {
  inviteDialog.loading = true;
  inviteDialog.listError = false;
  try {
    const res = await api.listUserInvites({ pageNum: inviteDialog.pageNum, pageSize: inviteDialog.pageSize });
    inviteDialog.records = res.rows ?? [];
    inviteDialog.total = res.total ?? 0;
  } catch (e) {
    console.warn('[system/user] failed to load invite list:', e);
    inviteDialog.listError = true;
    inviteDialog.records = [];
    inviteDialog.total = 0;
  } finally {
    inviteDialog.loading = false;
  }
};

const handleCreateInvite = async () => {
  if (inviteDialog.creating) return;
  inviteDialog.creating = true;
  inviteDialog.copyFailed = false;
  try {
    const res = await api.createUserInvite();
    const data = res.data;
    inviteDialog.link = buildInviteLink(window.location.origin, data);
    inviteDialog.linkExpireAt = data?.expireAt ?? '';
    if (!inviteDialog.link) {
      ElMessage.error(t('system.user.invite.createFailed'));
    } else {
      ElMessage.success(t('system.user.invite.createSuccess'));
    }
    await loadInviteList();
  } catch {
    // 请求封装已提示后端错误
  } finally {
    inviteDialog.creating = false;
  }
};

const selectInviteLink = () => {
  inviteLinkInputRef.value?.select?.();
};

const copyInviteLink = async () => {
  const link = inviteDialog.link;
  if (!link) return;
  inviteDialog.copyFailed = false;
  try {
    if (!navigator.clipboard?.writeText) throw new Error('clipboard unavailable');
    await navigator.clipboard.writeText(link);
    ElMessage.success(t('system.user.invite.copySuccess'));
  } catch {
    inviteDialog.copyFailed = true;
    ElMessage.warning(t('system.user.invite.copyFailedToast'));
    await nextTick();
    selectInviteLink();
  }
};

const handleRevokeInvite = async (row: UserInviteRecordVO) => {
  try {
    await ElMessageBox.confirm(t('system.user.invite.revokeConfirm'), t('system.user.invite.revokeTitle'), {
      confirmButtonText: t('system.user.invite.revokeBtn'),
      cancelButtonText: t('shell.common.cancel'),
      type: 'warning'
    });
  } catch {
    return;
  }
  try {
    await api.revokeUserInvite(row.id);
    ElMessage.success(t('system.user.invite.revokeSuccess'));
    await loadInviteList();
  } catch {
    // 请求封装已提示后端错误
  }
};

/** 转交负责人：候选仅当前租户用户列表里的启用成员，排除本人与当前 owner */
const openTransferDialog = async () => {
  transferDialog.visible = true;
  transferDialog.targetUserId = '';
  transferDialog.confirmUserName = '';
  transferDialog.candidates = [];
  transferDialog.candidatesFallback = false;
  transferDialog.candidatesLoading = true;
  const ownerId = deployment.value?.ownerUserId ?? ownerUserId.value;
  const currentUserId = useUserStore().userId;
  try {
    const res = await api.listUser({ pageNum: 1, pageSize: 200, status: '0' });
    transferDialog.candidates = filterTransferCandidates(res.rows ?? [], ownerId, currentUserId);
  } catch (e) {
    console.warn('[system/user] failed to load transfer candidates, falling back to current page:', e);
    transferDialog.candidatesFallback = true;
    transferDialog.candidates = filterTransferCandidates(userList.value, ownerId, currentUserId);
  } finally {
    transferDialog.candidatesLoading = false;
  }
};

const resetTransferDialog = () => {
  transferDialog.targetUserId = '';
  transferDialog.confirmUserName = '';
};

const handleTransferOwner = async () => {
  const target = selectedTransferTarget.value;
  const version = deployment.value?.version;
  if (!target || version == null) {
    ElMessage.warning(t('system.user.transfer.selectWarning'));
    return;
  }
  if (!isTransferConfirmed(transferDialog.confirmUserName, target.userName)) {
    ElMessage.warning(t('system.user.transfer.confirmWarning', { userName: target.userName }));
    return;
  }
  transferDialog.submitting = true;
  try {
    await api.transferOwner({
      targetUserId: target.userId,
      expectedVersion: version,
      confirmUserName: transferDialog.confirmUserName.trim()
    });
    transferDialog.visible = false;
    useUserStore().clearSession();
    ElMessage.success(t('system.user.transfer.success'));
    await router.push('/login');
  } catch (e: any) {
    ElMessage.error(e?.message || t('system.user.transfer.failed'));
    await Promise.all([loadDeployment(), getList()]);
  } finally {
    transferDialog.submitting = false;
  }
};

onMounted(() => {
  loadDeployment();
  getDeptTree(); // 初始化部门数据
  getList(); // 初始化列表数据
  proxy?.getConfigKey('sys.user.initPassword').then((response) => {
    initPassword.value = response.data;
  });
});

async function handleDeptChange(value: number | string) {
  const response = await optionselect(value);
  postOptions.value = response.data;
  form.value.postIds = [];
}
</script>

<style lang="scss" scoped>
/* 数据权限裁剪后补齐的祖先部门仅作层级展示(disabled): 置灰且不可点(点击行为由 el-tree disabled 拦截) */
/* 2026-11-01 Q3=乙：手机档部门树占满整屏，先让位给行卡片 */
@media (max-width: 992px) {
  .user-dept-col {
    display: none;
  }
}

.dept-tree-node.is-ancestor-only {
  color: var(--el-text-color-placeholder);
  cursor: not-allowed;
}
/* 业务批9 Q6: 角色列多标签排开(一人多角色时不撑爆行高) */
.role-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  justify-content: center;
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

.invite-dialog__notice {
  margin: 0 0 var(--dcs-space-md);
  color: var(--dcs-text-regular);
  font-size: var(--dcs-font-base);
  line-height: 1.6;
}
.invite-dialog__create {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--dcs-space-sm);
}
.invite-dialog__hint {
  color: var(--dcs-text-secondary);
  font-size: var(--dcs-font-xs);
  line-height: 1.5;
}
.invite-dialog__link {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--dcs-space-sm);
  margin-top: var(--dcs-space-md);
}
.invite-dialog__link :deep(.el-input) {
  flex: 1;
  min-width: 0;
}
.invite-dialog__copy-fallback {
  width: 100%;
  color: var(--dcs-color-warning);
  font-size: var(--dcs-font-xs);
}
.invite-dialog__expire {
  margin: var(--dcs-space-sm) 0 0;
  color: var(--dcs-text-secondary);
  font-size: var(--dcs-font-xs);
}
.invite-dialog__records {
  margin-top: var(--dcs-space-lg);
}
.invite-dialog__records-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--dcs-space-sm);
  color: var(--dcs-text-primary);
  font-size: var(--dcs-font-lg);
  font-weight: 600;
}

.transfer-dialog__notice {
  margin-bottom: var(--dcs-space-lg);
  padding: var(--dcs-space-md);
  border-radius: var(--dcs-radius-md);
  background: var(--dcs-color-warning-light-9);
  color: var(--dcs-text-regular);
  font-size: var(--dcs-font-base);
  line-height: 1.6;
}
.transfer-dialog__notice-title {
  color: var(--dcs-text-primary);
  font-weight: 600;
}
.transfer-dialog__notice ul {
  margin: var(--dcs-space-sm) 0 0;
  padding-left: 18px;
}
.transfer-dialog__hint {
  width: 100%;
  margin-top: var(--dcs-space-xs);
  color: var(--dcs-text-secondary);
  font-size: var(--dcs-font-xs);
  line-height: 1.5;
}

.cleanup-dialog__notice {
  margin: 0 0 var(--dcs-space-md);
  color: var(--dcs-text-regular);
  font-size: var(--dcs-font-base);
  line-height: 1.6;
}
.cleanup-dialog__choices {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--dcs-space-sm);
}
.cleanup-dialog__choices :deep(.el-radio) {
  height: auto;
  margin-right: 0;
  white-space: normal;
  line-height: 1.6;
}
.cleanup-dialog__tip {
  margin: var(--dcs-space-md) 0 0;
  color: var(--dcs-text-secondary);
  font-size: var(--dcs-font-xs);
  line-height: 1.5;
}
</style>
