**中文** | [English](conversation-domain-security-review.en.md) | [Türkçe](conversation-domain-security-review.tr.md)

# 上游同步后会话域安全回修与专家团终态对账审查记录 (`SMD-56`)

- **追溯标识**：`SMD-56` / `UC-SMD-BACKLOG` / `SMD-FS-BACKLOG` / `SMD-F-56`
- **上游基准引用**：
  - 上游 PR `!60`：`f9a4bb0a`（会话域后端并发 / 越权 / 契约回修：P0 1 / P1 4 / P2 全部）与 `c4727dd3`（公开分享导入结果返回新会话 `threadId`）；
  - 上游 PR `!75`（Issue `#1`）：`e159b4f0`（专家团计划成员缺行时按 `plan_json` 对账终态，缺行超过 60 秒宽限按 `failed` 计入）。
- **自动化验证与 CI 门禁**：`ConversationDomainSecurityReviewTest` + `scripts/check_smd56_conversation_security.py`（已接入 `scripts/ci_gate.py`）

---

## 1. 会话删除、归档、分享导入与消息回退权限与并发校验清单

经对同步后的 `ruoyi-assistant` 与 `ruoyi-admin` 代码逐项核对，上游新增的全部认证、权限、归属隔离、并发锁与事务后置边界均完整保留，分叉侧后续提交未造成任何弱化：

| 操作域 | 入口与核心实现 | 认证 / 权限 / 租户与用户归属校验（含并发与契约保护） | 覆盖测试类 |
|---|---|---|---|
| **会话删除**（单条软删 / 批量软删 / 删除全部已归档） | `AssistantConversationManageController` (`POST /assistant/conversation/{id}/delete`, `/batch-delete`, `/delete-all-archived`) → `ConversationMetaService` | `@SaCheckPermission("smartdock:assistant:use")`；`ActiveScopeResolver.resolve()` 取服务端 `(tenantId, userId)`；单条软删 `LambdaUpdateWrapper` 强制 `(tenant_id, user_id, id, del_flag='0')` 置 `del_flag='2'` 且 `updated == 0` 抛 `404`；批量软删上限 200 条且绑定 `(tenant_id, user_id, del_flag='0')`；删除全部已归档强制 `(tenant_id, user_id, del_flag='0', is_draft='0', status='ARCHIVED')`。 | `AssistantConversationManageEndpointContractTest`、`ConversationMetaServiceManageTest`、`ConversationDomainSecurityReviewTest` |
| **会话归档与恢复**（归档 / 单条恢复 / 批量恢复） | `AssistantConversationController` (`POST /assistant/conversation/{id}`, `/{id}/restore`)、`AssistantConversationManageController` (`/batch-restore`) → `ConversationMetaService` | `@SaCheckPermission("smartdock:assistant:use")`；先 `selectOwned(tenantId, id, userId)` 校验归属（归档异主/跨租户 `403`，单条恢复异主/已清理 `410`）；**D-07** 更新语句二次携带 `(tenant_id, user_id, id, del_flag='0')` 并校验影响行数（并发软删返回 `404` / `410`，绝不返回虚假成功）；批量恢复绑定 `(tenant_id, user_id, del_flag='0', status='ARCHIVED')`。 | `ConversationMetaServiceManageTest`、`AssistantConversationMapperSqlGuardTest`、`ConversationDomainSecurityReviewTest` |
| **分享管理与公开分享导入** | `AssistantShareController` (`/assistant/share/**`)、`AssistantPublicShareController` (`GET /assistant/public/share/{token}`, `POST /{token}/import`) → `ConversationShareService`、`PublicShareService`、`PublicShareAccessRecorder` | **D-09** `application.yml` 白名单仅放行 `/assistant/public/share/**`（绝不放宽 `/assistant/share/**`）；公开 `GET` 强制 `Cache-Control: no-store` + `X-Robots-Tag: noindex`、`PublicShareRateLimiter.checkGet`、**D-05** `selectActiveByConversation` 显式小列（不含 `tool_steps`/`followup_suggestions`），失效/撤销/过期/原会话软删统一同一 `404` 文案防枚举；公开 `import` 在方法体内显式执行 `StpUtil.checkLogin()` + `StpUtil.checkPermission("smartdock:assistant:use")` + `rateLimiter.checkImport`，校验 `permission=import`（`view` 拒 `403`），仅复制已完成且未 `superseded` 的选中回合（**D-06** `ShareTurns` 服务端权威序号，上限 `1000` 回合 / 最大编号 `100_000`）到导入者 `(tenantId, userId)` 名下全新 `share-<snowflake>` 会话；**D-01** 访问计数移至 `afterCommit` + `REQUIRES_NEW` 独立事务。 | `AssistantPublicShareWhitelistGuardTest`、`AssistantConversationManageEndpointContractTest`、`ConversationShareServiceTest`、`PublicShareServiceTest`、`ShareTurnsTest`、`AssistantConversationShareMapperSqlContractTest`、`ConversationDomainSecurityReviewTest` |
| **消息回退**（预检与执行） | `AssistantConversationRewindController` (`POST /assistant/conversation/{id}/rewind/preflight`, `/rewind`) → `ConversationRewindService` | `@SaCheckPermission("smartdock:assistant:use")`；`conversationMapper.selectOwned` 校验归属（异主/跨租户统一 `404`）；`messageMapper.selectByIdOwned` + `selectLatestUserMessageId` 强制仅允许回退本会话最后一条未退出 `user` 消息（否则 `400`）；`workspaceMode=rewind` 显式 `400` 阻断；**D-02** `preserve` 模式在 `@Transactional(rollbackFor = Exception.class)` 内先取会话发送咨询锁 `runMapper.acquireThreadSendLock(tenantId, userId, threadId)` 再查 `countOtherRunning`（在途 `409`），随后 `markSuperseded` append-only 标记 `id >= messageId`；**D-03** AgentScope 状态与内存会话清理延后至 `afterCommit`（按 `"t:" + tenantId + ":" + userId` 隔离键精准清理）。 | `ConversationRewindServiceTest`、`AssistantMessageMapperSqlContractTest`、`AssistantConversationManageEndpointContractTest`、`ConversationDomainSecurityReviewTest` |
| **专家团终态对账**（上游 PR `!75` / Issue `#1`） | `ExpertTeamRunWatcher` + `ExpertTeamRunPolicy.plannedExpertIds` | 解析 `plan_json` 计划成员 `expertId`，与 `assistant_subagent_run` 实际运行行按 `defId` 对账：`60s` 启动宽限期内缺行继续等待；超过 `60s` 仍无运行行的计划成员按 `failed` 计入终态（部分完成判 `partial`，全缺行判 `failed` 且 `summary_error="成员未能启动"`），消除派工失败缺行被误判为 `completed` 的状态失真。 | `ExpertTeamRunWatcherTest`、`ExpertTeamRunStatusTest`、`ConversationDomainSecurityReviewTest` |

---

## 2. 跨用户与跨租户负向测试及分享导入契约核验结论

1. **跨用户（同租户异主）与跨租户（异租户同/异用户 ID）负向隔离**：
   - `ConversationDomainSecurityReviewTest` 对会话单条删除、批量删除、删除全部已归档、归档、单条恢复、批量恢复、分享创建/回合列表/撤销/恢复/物理删除、消息回退预检与执行分别构造了同租户异主与跨租户调用，验证全部 fail-closed（`403` / `404` / `410` 或严格绑定调用方 `(tenant_id, user_id)` 影响 `0` 行），零跨主写入。
2. **分享导入返回新 `threadId` 且零原会话泄露**：
   - `PublicShareService.importShare` 生成全新 `"share-" + IdWorker.getId()` 并在导入者 `(tenantId, userId)` 作用域下创建独立新会话，`ShareImportVo` 序列化仅输出新会话的 `conversationId` 与 `threadId` 两个字段，不暴露原会话 `conversationId`、原 `threadId`、分享者 `tenantId` / `ownerUserId`、已回退（`superseded_at != null`）消息或流式 `partial` 未完成草稿。
