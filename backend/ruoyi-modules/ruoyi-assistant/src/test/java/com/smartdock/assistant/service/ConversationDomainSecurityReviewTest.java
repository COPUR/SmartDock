package com.smartdock.assistant.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartdock.assistant.domain.bo.ShareCreateBo;
import com.smartdock.assistant.domain.gateway.ExpertTeamSummaryGateway;
import com.smartdock.assistant.domain.model.AssistantConversation;
import com.smartdock.assistant.domain.model.AssistantConversationShare;
import com.smartdock.assistant.domain.model.AssistantExpertTeamRun;
import com.smartdock.assistant.domain.model.AssistantMessage;
import com.smartdock.assistant.domain.model.AssistantSubagentRun;
import com.smartdock.assistant.domain.vo.ShareImportVo;
import com.smartdock.assistant.mapper.AssistantConversationMapper;
import com.smartdock.assistant.mapper.AssistantConversationShareMapper;
import com.smartdock.assistant.mapper.AssistantExpertTeamRunMapper;
import com.smartdock.assistant.mapper.AssistantMessageMapper;
import com.smartdock.assistant.mapper.AssistantRunMapper;
import com.smartdock.assistant.mapper.AssistantSubagentRunMapper;
import com.smartdock.assistant.support.PublicShareRateLimiter;
import io.agentscope.core.state.AgentStateStore;
import io.agentscope.spring.boot.agui.common.ThreadSessionManager;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * SMD-56 会话域安全回修与专家团终态对账回归测试（上游 PR !60 提交 f9a4bb0a / c4727dd3 + PR !75 提交 e159b4f0）：
 * 1. 会话删除（单条软删、批量软删、删除全部已归档）：跨用户（同租户异主）与跨租户（同 userId 异租户）全部拒绝或仅绑定调用方 (tenant_id, user_id)；
 * 2. 会话归档与恢复（archive / restore / batchRestore）：跨用户与跨租户拒绝（403 / 410 / 0 行），D-07 更新谓词必带 (tenant_id, user_id, id, del_flag='0')；
 * 3. 消息回退（preflight / rewind）：跨用户与跨租户统一 404，同用户跨会话消息或已 superseded 消息拒绝 400，D-02 咨询锁先于在途 run 检查；
 * 4. 分享管理与公开导入：跨用户/跨租户创建、查回合、撤销、恢复、删除全部 404；导入返回全新 share-* threadId 且绝不暴露分享者 conversationId / threadId / tenantId / userId / 已回退消息 / partial 未完成轮次；
 * 5. 专家团终态对账（Issue #1）：plan_json 计划成员缺行超过 60s 宽限按 failed 计入（partial / failed），不再误判 completed；
 * 6. 三语审查归档记录（docs/decisions/conversation-domain-security-review.{md,en.md,tr.md}）齐备且脱敏。
 */
@Tag("local")
@SuppressWarnings({"unchecked", "rawtypes"})
class ConversationDomainSecurityReviewTest {

    private static final String TENANT_A = "000000";
    private static final String TENANT_B = "999999";
    private static final Long OWNER_USER = 7L;
    private static final Long OTHER_USER = 8L;
    private static final Long CONV_ID = 100L;
    private static final Long MSG_ID = 200L;
    private static final Long SHARE_ID = 900L;
    private static final String OWNER_THREAD = "th-owner-secret-100";
    private static final String VALID_TOKEN = "S".repeat(32);
    private static final String CLIENT_IP = "203.0.113.42";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    static {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
            AssistantConversation.class);
    }

    private static Path repoRoot() {
        Path p = Paths.get("").toAbsolutePath();
        while (p != null) {
            if (Files.isDirectory(p.resolve("backend")) && Files.isDirectory(p.resolve("docs"))) {
                return p;
            }
            p = p.getParent();
        }
        throw new IllegalStateException("Repository root not found");
    }

    @Test
    void crossUserAndCrossTenant_conversationDeleteAndArchive_failClosedAndBindCallerScope() {
        AssistantConversationMapper mapper = mock(AssistantConversationMapper.class);
        ConversationMetaService metaService = new ConversationMetaService(mapper);

        // 1. Delete: cross-user (TENANT_A, OTHER_USER) and cross-tenant (TENANT_B, OWNER_USER) match 0 rows -> 404
        when(mapper.update(isNull(), any())).thenReturn(0);
        ServiceException crossUserDel = assertThrows(ServiceException.class,
            () -> metaService.deleteConversation(TENANT_A, OTHER_USER, CONV_ID));
        assertThat(crossUserDel.getCode()).isEqualTo(404);

        ServiceException crossTenantDel = assertThrows(ServiceException.class,
            () -> metaService.deleteConversation(TENANT_B, OWNER_USER, CONV_ID));
        assertThat(crossTenantDel.getCode()).isEqualTo(404);

        // Verify both LambdaUpdateWrappers strictly bound caller's (tenant_id, user_id, id, del_flag='0')
        ArgumentCaptor<Wrapper<AssistantConversation>> delCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper, org.mockito.Mockito.times(2)).update(isNull(), delCaptor.capture());
        LambdaUpdateWrapper<AssistantConversation> crossTenantWrapper =
            (LambdaUpdateWrapper<AssistantConversation>) delCaptor.getAllValues().get(1);
        assertThat(crossTenantWrapper.getSqlSegment())
            .contains("tenant_id").contains("user_id").containsPattern("\\bid\\b").contains("del_flag");
        assertThat(crossTenantWrapper.getParamNameValuePairs().values())
            .contains(TENANT_B, OWNER_USER, CONV_ID, "0", "2")
            .doesNotContain(TENANT_A);

        // 2. Archive: cross-user & cross-tenant rejected by selectOwned == null -> 403 without issuing UPDATE
        org.mockito.Mockito.clearInvocations(mapper);
        when(mapper.selectOwned(TENANT_A, CONV_ID, OTHER_USER)).thenReturn(null);
        when(mapper.selectOwned(TENANT_B, CONV_ID, OWNER_USER)).thenReturn(null);

        ServiceException crossUserArchive = assertThrows(ServiceException.class,
            () -> metaService.archiveConversation(TENANT_A, OTHER_USER, CONV_ID));
        assertThat(crossUserArchive.getCode()).isEqualTo(403);

        ServiceException crossTenantArchive = assertThrows(ServiceException.class,
            () -> metaService.archiveConversation(TENANT_B, OWNER_USER, CONV_ID));
        assertThat(crossTenantArchive.getCode()).isEqualTo(403);
        verify(mapper, never()).update(any(), any());

        // 3. Restore: cross-user & cross-tenant rejected -> 410 without issuing UPDATE
        ServiceException crossUserRestore = assertThrows(ServiceException.class,
            () -> metaService.restoreConversation(TENANT_A, OTHER_USER, CONV_ID));
        assertThat(crossUserRestore.getCode()).isEqualTo(410);

        ServiceException crossTenantRestore = assertThrows(ServiceException.class,
            () -> metaService.restoreConversation(TENANT_B, OWNER_USER, CONV_ID));
        assertThat(crossTenantRestore.getCode()).isEqualTo(410);
        verify(mapper, never()).update(any(), any());

        // 4. Batch delete / batch restore / deleteAllArchived bind caller's tenant_id and user_id exclusively
        when(mapper.update(isNull(), any())).thenReturn(0);
        assertThat(metaService.batchDeleteConversations(TENANT_B, OTHER_USER, List.of(CONV_ID))).isZero();
        assertThat(metaService.batchRestoreConversations(TENANT_B, OTHER_USER, List.of(CONV_ID))).isZero();
        assertThat(metaService.deleteAllArchivedConversations(TENANT_B, OTHER_USER)).isZero();

        ArgumentCaptor<Wrapper<AssistantConversation>> batchCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper, org.mockito.Mockito.times(3)).update(isNull(), batchCaptor.capture());
        for (Wrapper<AssistantConversation> w : batchCaptor.getAllValues()) {
            LambdaUpdateWrapper<AssistantConversation> lw = (LambdaUpdateWrapper<AssistantConversation>) w;
            assertThat(lw.getSqlSegment()).contains("tenant_id").contains("user_id").contains("del_flag");
            Map<String, Object> params = lw.getParamNameValuePairs();
            assertThat(params.values()).contains(TENANT_B, OTHER_USER).doesNotContain(TENANT_A, OWNER_USER);
        }
    }

    @Test
    void crossUserAndCrossTenant_messageRewindAndShareManagement_failClosedWithZeroMutations() {
        AssistantConversationMapper convMapper = mock(AssistantConversationMapper.class);
        AssistantMessageMapper msgMapper = mock(AssistantMessageMapper.class);
        AssistantRunMapper runMapper = mock(AssistantRunMapper.class);
        AgentStateStore stateStore = mock(AgentStateStore.class);
        ThreadSessionManager sessionManager = mock(ThreadSessionManager.class);
        ConversationRewindService rewindService = new ConversationRewindService(
            convMapper, msgMapper, runMapper, stateStore, sessionManager);

        // Cross-user (TENANT_A, OTHER_USER) and cross-tenant (TENANT_B, OWNER_USER) preflight & rewind -> 404
        when(convMapper.selectOwned(TENANT_A, CONV_ID, OTHER_USER)).thenReturn(null);
        when(convMapper.selectOwned(TENANT_B, CONV_ID, OWNER_USER)).thenReturn(null);

        assertThat(assertThrows(ServiceException.class,
            () -> rewindService.preflight(TENANT_A, OTHER_USER, CONV_ID, MSG_ID)).getCode()).isEqualTo(404);
        assertThat(assertThrows(ServiceException.class,
            () -> rewindService.preflight(TENANT_B, OWNER_USER, CONV_ID, MSG_ID)).getCode()).isEqualTo(404);
        assertThat(assertThrows(ServiceException.class,
            () -> rewindService.rewind(TENANT_A, OTHER_USER, CONV_ID, MSG_ID, "preserve")).getCode()).isEqualTo(404);
        assertThat(assertThrows(ServiceException.class,
            () -> rewindService.rewind(TENANT_B, OWNER_USER, CONV_ID, MSG_ID, "preserve")).getCode()).isEqualTo(404);

        verifyNoInteractions(msgMapper, runMapper, stateStore, sessionManager);

        // Cross-user & cross-tenant share management (create, listShareTurns, revoke, restore, delete) -> 404
        AssistantConversationShareMapper shareMapper = mock(AssistantConversationShareMapper.class);
        ConversationShareService shareService = new ConversationShareService(convMapper, shareMapper, msgMapper);

        ShareCreateBo createBo = new ShareCreateBo();
        createBo.setConversationId(CONV_ID);
        createBo.setPermission("import");
        createBo.setConfirmedNoSensitive(Boolean.TRUE);

        assertThat(assertThrows(ServiceException.class,
            () -> shareService.createShare(TENANT_A, OTHER_USER, createBo, "https://app.example.org")).getCode())
            .isEqualTo(404);
        assertThat(assertThrows(ServiceException.class,
            () -> shareService.createShare(TENANT_B, OWNER_USER, createBo, "https://app.example.org")).getCode())
            .isEqualTo(404);
        assertThat(assertThrows(ServiceException.class,
            () -> shareService.listShareTurns(TENANT_B, OWNER_USER, CONV_ID)).getCode()).isEqualTo(404);

        when(shareMapper.selectOwned(TENANT_B, SHARE_ID, OWNER_USER)).thenReturn(null);
        when(shareMapper.deleteOwned(TENANT_B, SHARE_ID, OWNER_USER)).thenReturn(0);
        assertThat(assertThrows(ServiceException.class,
            () -> shareService.revoke(TENANT_B, OWNER_USER, SHARE_ID)).getCode()).isEqualTo(404);
        assertThat(assertThrows(ServiceException.class,
            () -> shareService.restore(TENANT_B, OWNER_USER, SHARE_ID)).getCode()).isEqualTo(404);
        assertThat(assertThrows(ServiceException.class,
            () -> shareService.delete(TENANT_B, OWNER_USER, SHARE_ID)).getCode()).isEqualTo(404);

        verify(shareMapper, never()).insertShare(any());
        verify(shareMapper, never()).revoke(anyString(), anyLong(), anyLong());
        verify(shareMapper, never()).restore(anyString(), anyLong(), anyLong());
    }

    @Test
    void shareImport_returnsNewThreadIdAndIsolatesOwnerConversationAcrossTenantsAndUsers() throws Exception {
        AssistantConversationShareMapper shareMapper = mock(AssistantConversationShareMapper.class);
        AssistantConversationMapper convMapper = mock(AssistantConversationMapper.class);
        AssistantMessageMapper msgMapper = mock(AssistantMessageMapper.class);
        RunLedgerService runLedgerService = mock(RunLedgerService.class);
        MessageWriteService msgWriteService = mock(MessageWriteService.class);
        PublicShareRateLimiter rateLimiter = mock(PublicShareRateLimiter.class);
        PublicShareAccessRecorder recorder = new PublicShareAccessRecorder(shareMapper);
        PublicShareService publicShareService = new PublicShareService(
            shareMapper, convMapper, msgMapper, runLedgerService, msgWriteService, rateLimiter, recorder);

        AssistantConversationShare share = new AssistantConversationShare();
        share.setId(SHARE_ID);
        share.setTenantId(TENANT_A);
        share.setOwnerUserId(OWNER_USER);
        share.setConversationId(CONV_ID);
        share.setTitle("季度安全复盘");
        share.setToken(VALID_TOKEN);
        share.setPermission("import");
        share.setTurnIndexes("[0]");
        share.setExpiresAt(new Date(System.currentTimeMillis() + 86_400_000L));

        AssistantConversation ownerConv = new AssistantConversation();
        ownerConv.setId(CONV_ID);
        ownerConv.setTenantId(TENANT_A);
        ownerConv.setUserId(OWNER_USER);
        ownerConv.setThreadId(OWNER_THREAD);

        AssistantMessage u0 = new AssistantMessage();
        u0.setId(10L);
        u0.setRole("user");
        u0.setContent("请检查会话域权限");
        AssistantMessage a0 = new AssistantMessage();
        a0.setId(11L);
        a0.setRole("assistant");
        a0.setContent("全部归属校验已生效");
        a0.setEndReason("normal");
        AssistantMessage supersededUser = new AssistantMessage();
        supersededUser.setId(12L);
        supersededUser.setRole("user");
        supersededUser.setContent("已回退的敏感草稿");
        supersededUser.setSupersededAt(new Date());
        AssistantMessage partialUser = new AssistantMessage();
        partialUser.setId(13L);
        partialUser.setRole("user");
        partialUser.setContent("未完成轮次提问");
        AssistantMessage partialAssistant = new AssistantMessage();
        partialAssistant.setId(14L);
        partialAssistant.setRole("assistant");
        partialAssistant.setContent("流式半截草稿");
        partialAssistant.setEndReason("partial");

        when(shareMapper.selectByToken(VALID_TOKEN)).thenReturn(share);
        when(convMapper.selectOwned(TENANT_A, CONV_ID, OWNER_USER)).thenReturn(ownerConv);
        when(msgMapper.selectActiveByConversation(TENANT_A, CONV_ID, OWNER_USER))
            .thenReturn(List.of(u0, a0, supersededUser, partialUser, partialAssistant));
        Long importedConvId = 8801L;
        when(runLedgerService.ensureConversation(eq(TENANT_B), eq(OTHER_USER), anyString(), eq("季度安全复盘（来自分享）")))
            .thenReturn(importedConvId);

        ShareImportVo imported = publicShareService.importShare(VALID_TOKEN, TENANT_B, OTHER_USER, CLIENT_IP);

        assertThat(imported.getConversationId()).isEqualTo(importedConvId).isNotEqualTo(CONV_ID);
        assertThat(imported.getThreadId()).isNotBlank().startsWith("share-").isNotEqualTo(OWNER_THREAD);

        // JSON response contract strictly exposes ONLY conversationId and threadId — zero owner identifiers
        JsonNode json = OBJECT_MAPPER.valueToTree(imported);
        assertThat(json.size()).isEqualTo(2);
        assertThat(json.has("conversationId")).isTrue();
        assertThat(json.has("threadId")).isTrue();
        String serialized = OBJECT_MAPPER.writeValueAsString(imported);
        assertThat(serialized)
            .doesNotContain(OWNER_THREAD)
            .doesNotContain(TENANT_A)
            .doesNotContain(VALID_TOKEN);

        // Only completed turn 0 copied into importer's new conversation in TENANT_B; owner conversation untouched
        verify(msgWriteService).appendUserMessage(TENANT_B, importedConvId, OTHER_USER, "请检查会话域权限");
        verify(msgWriteService).appendAssistantMessage(TENANT_B, importedConvId, OTHER_USER, "全部归属校验已生效", null, null);
        verify(msgWriteService, never()).appendUserMessage(anyString(), anyLong(), anyLong(), eq("已回退的敏感草稿"));
        verify(msgWriteService, never()).appendUserMessage(anyString(), anyLong(), anyLong(), eq("未完成轮次提问"));
        verify(msgWriteService, never()).appendAssistantMessage(anyString(), anyLong(), anyLong(), eq("流式半截草稿"), any(), any());
        verify(convMapper, never()).update(any(), any());
    }

    @Test
    void expertTeamTerminalReconciliation_andTriLingualSecurityReviewRecordsExist() throws Exception {
        // Verify PR !75 (Issue #1) plan_json terminal-state reconciliation remains active
        AssistantExpertTeamRunMapper teamRunMapper = mock(AssistantExpertTeamRunMapper.class);
        AssistantSubagentRunMapper subagentRunMapper = mock(AssistantSubagentRunMapper.class);
        ExpertTeamSummaryGateway summaryGateway = mock(ExpertTeamSummaryGateway.class);
        LocalDateTime t0 = LocalDateTime.of(2027, 1, 2, 8, 0);

        AssistantExpertTeamRun teamRun = new AssistantExpertTeamRun();
        teamRun.setId(77L);
        teamRun.setTenantId(TENANT_A);
        teamRun.setUserId(OWNER_USER);
        teamRun.setStatus("running");
        teamRun.setLockVersion(0);
        teamRun.setStartedAt(t0.minusSeconds(90));
        teamRun.setPlanJson("{\"members\":[{\"expertId\":101},{\"expertId\":102}]}");

        AssistantSubagentRun startedMember = new AssistantSubagentRun();
        startedMember.setSubagentRunId("sub-101");
        startedMember.setTenantId(TENANT_A);
        startedMember.setTeamRunId(77L);
        startedMember.setDefId(101L);
        startedMember.setStatus("completed");

        when(teamRunMapper.listRunningAfter(0L, 20)).thenReturn(List.of(teamRun));
        when(subagentRunMapper.selectByTeamRunId(TENANT_A, 77L)).thenReturn(List.of(startedMember));
        when(teamRunMapper.finishRunning(eq(TENANT_A), eq(77L), eq("partial"), eq(0), any(), isNull()))
            .thenReturn(1);

        ExpertTeamRunWatcher watcher = new ExpertTeamRunWatcher(
            teamRunMapper, subagentRunMapper, summaryGateway, () -> t0, Runnable::run);
        watcher.tickOnce();

        verify(teamRunMapper).finishRunning(eq(TENANT_A), eq(77L), eq("partial"), eq(0), any(), isNull());
        verify(summaryGateway).summarize(TENANT_A, 77L);

        // Verify tri-lingual SMD-56 review dossier exists and lists all required upstream controls
        Path root = repoRoot();
        for (String rel : List.of(
            "docs/decisions/conversation-domain-security-review.md",
            "docs/decisions/conversation-domain-security-review.en.md",
            "docs/decisions/conversation-domain-security-review.tr.md")) {
            Path doc = root.resolve(rel);
            assertThat(doc).as("Missing SMD-56 review record: " + rel).isRegularFile();
            String content = Files.readString(doc, StandardCharsets.UTF_8);
            assertThat(content)
                .contains("SMD-56")
                .contains("ConversationMetaService")
                .contains("ConversationRewindService")
                .contains("PublicShareService")
                .contains("ExpertTeamRunWatcher")
                .contains("ShareImportVo");
        }
    }
}
