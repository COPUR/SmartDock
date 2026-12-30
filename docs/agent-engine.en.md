[中文](agent-engine.md) | **English** | [Türkçe](agent-engine.tr.md)

# Agent Engine · In-Depth Documentation

> This document follows up on the "Engine: Agent Runtime" section of the README with implementation details: registration model, assembly code, decorator chain,
> skills and prompts, state reliability, the complete AGUI event reference, and management and operations surfaces. See the README for the capability overview and tool system.

> **2026-11-20 Calibration Note**: Some implementation details in this document lag behind the current main branch (skill count 4→10, compaction formula, CUSTOM frames 3→11, HITL endpoints, AgentScope version, and assembly examples). For the latest layer-by-layer facts, refer to Chapter 5 and the Appendix C errata in [Backend Architecture Deep Dive](backend-architecture.en.md); this document is retained for design intent and historical context—verify against the code before citing specific numbers.

![Agent Request Flow](images/ai-flow.svg)

[Can't read this diagram clearly? Zoom in →](diagrams.en.html#ai-flow)

## 1. Multi-Agent Registration Model

An agent is not a hardcoded singleton, but a factory in a registry. The starter uses `ObjectProvider` to collect all
`AguiAgentRegistryCustomizer` instances and invokes their callbacks once the registry is ready:

```java
@Bean
public AguiAgentRegistryCustomizer assistantAgentRegistryCustomizer() {
    return registry -> registry.registerFactory(
        AssistantAgentFactory.AGENT_ID,      // "smartdock-assistant"
        agentFactory::createFromLogin);      // Lazily created per logged-in tenant
}
```

| Concern | Behavior |
|---|---|
| Routing | `POST /agui/run/{agentId}`; when `agentId` is omitted, falls back to `app.agui.default-agent-id` (default: `smartdock-assistant`) |
| Creation Timing | Lazily created per logged-in tenant on the first request thread; tenants without a configured model receive `AiNotConfiguredException`, with no silent fallback |
| Instance Granularity | A new instance is created for each new session (`userId + threadId`), paired with the tenant scope of `AssistantRuntimeContextResolver` to achieve session isolation |
| Shared Capabilities | Tool registration, permission context, memory, skills, PII, billing, AGUI events, and state storage are uniformly provided by the engine |
| Multi-Agent | Multiple factories can be registered in a single runtime, sharing tenant settings, provider configurations, and billing ledgers; collaborative orchestration (handoff/team: patterns where one agent hands off tasks to another or agents team up to divide work) must be implemented at the factory layer |

## 2. ReActAgent Assembly

The following code is excerpted from `AssistantAgentFactory` (wrapped and stripped of extra parameters for readability; the order matches the actual assembly):

```java
Model innermost = new ThinkingTierModelDecorator(
        modelFactory.buildModel(cfg, aguiThreadId), aguiThreadId,
        capabilityService.matchCapability(tenantId, cfg.getProvider(), cfg.getModelName()));

innermost = new SkillInjectModelDecorator(innermost, aguiThreadId, identity.getRoleLevel());
innermost = new DateInjectModelDecorator(innermost);
if (memoryOn) {
    innermost = new MemoryInjectModelDecorator(
        innermost, memoryService, tenantId, userId);
}

Model model = new BillingModelDecorator(
        new AssistantPiiModelDecorator(innermost, piiFilter, tenantId),
        cfg, userId, aiBillingService, tenantWalletService,
        modelPriceService, costLedger, aguiThreadId)
    .creditService(creditService)
    .keyPool(providerKeyPool);

Toolkit toolkit = new Toolkit();
PermissionContextState.Builder pb = PermissionContextState.builder();
Set<String> registered = ToolRegistry.registerAll(toolkit, identity, deps, pb);
registered.addAll(providerToolRegistry.registerProviders(toolkit, identity, aguiThreadId, pb));

ReActAgent agent = ReActAgent.builder()
    .name("smartdock-assistant")
    .sysPrompt(PromptAssets.filterCheatsheet(
        PromptAssets.sysPrompt(memoryOn, false), registered)
        + SkillAssets.catalog(identity.getRoleLevel()))
    .model(model)
    .stateStore(stateStore)
    .toolkit(toolkit)
    .permissionContext(pb.build())
    .middleware(new AssistantCompactionMiddleware(
        workspaceManager, new CompactionSummaryModel(model),
        AssistantCompactionAssets.buildConfig(
            AssistantCompactionPolicy.deriveTriggerTokens(
                cfg.getContextWindow(), cfg.getMaxTokens())),
        conversationService))
    .enablePendingToolRecovery(true)
    .build();
```

When adding a new agent, `name`, the system prompt, and the tool surface can be tailored to business needs, while the rest of the assembly sequence can be reused as is.

## 3. Model Decorator Chain

Decorators wrap the model sequentially from inside out. The order is deliberate: the further inside, the closer to the model; the further outside, the closer to the request boundary.

| Order | Decorator | Responsibility | Toggle / Notes |
|---|---|---|---|
| 1 (Innermost) | `ThinkingTierModelDecorator` | Translates `fast/balanced/deep` into native parameters: `reasoning_effort` or `thinking.type` | `balanced` is not injected; uses server default |
| 2 | `SkillInjectModelDecorator` | Injects the user-selected skill body for the current turn only, without persisting it into session memory | `skillId` is sent upstream with the request; gone once deselected |
| 3 | `DateInjectModelDecorator` | Appends a "Today is …" date anchor to the end of messages | Per-turn dynamic zone; does not touch the cached prefix |
| 4 | `MemoryInjectModelDecorator` | Injects tenant-scoped long-term memory | Assembled only when `memoryEnabled=1` on the tenant |
| 5 | `AssistantPiiModelDecorator` | Masks names, phone numbers, IDs, and emails before outbound requests | PII inside, billing outside |
| 6 (Outermost) | `BillingModelDecorator` | Wallet/credits billing, per-turn cost aggregation, and provider key pool reporting | Prefers model usage; estimates from outbound characters when missing |

**Why PII sits inside billing**: The PII decorator wraps directly around the native model so that content actually sent to the model is already redacted;
the billing decorator sits at the outermost layer, preferring the usage returned by the model and falling back to estimating tokens from outbound messages only when usage is missing; the ledger records only usage and cost,
never persisting full conversation text.

**Why skill injection sits inside memory**: A skill body is a temporary system instruction for the current turn and sits inside the memory decorator;
decorators always append to the end of the message list, resulting in an actual message order of `[original..., memory-segment, date-segment, skill-segment]`. The skill segment is never written into session memory—once deselected, it is gone.

## 4. Skill and Prompt Assets

**Skill Library (progressive disclosure: exposes only a one-sentence summary upfront, and the model fetches the full text only when deemed relevant; loaded via the official framework starting from Batch B)**:

- Skill assets use the official **SKILL.md format**: `resources/skills/<skill-name>/SKILL.md`, consisting of YAML frontmatter (the YAML metadata section at the top of the file: `name/description/version/displayName/minRole`) + body text; **the one-sentence summary (description) in frontmatter is the sole basis for the model to decide when to use a skill** (the legacy triggers keyword mechanism was removed on 2026-10-28 and is ignored even if specified);
- Loading goes through the official **layered AgentSkillRepository** (`AssistantSkillSource`): classpath `/skills` (built-in) → `config/skills/<skill-name>/SKILL.md` (deployment-time override/add/remove, where later layers win on name collisions) → **online database layer** (edited directly in Capability Center `/ai/assistant-caps?s=skills`, highest priority; active since 2026-10-28, moved from the Admin Console into the Capability Center on 2026-12-11); the legacy flat override path `config/prompts/skills/*.md` is deprecated;
- The skill catalog section of the system prompt is dynamically reassembled on each call by the official **DynamicSkillMiddleware** (our subclass `AssistantSkillGateMiddleware` enforces visibility);
- All three paths through which a skill body enters context pass through the same gate (frontmatter `minRole` + the `skill:<skill-name>` rows in the tenant tool toggle matrix, where off = excluded and member/admin = can only raise, never lower the required role; **disabled skills are completely masked for all roles and invisible even to super admins**): model self-fetch via official `load_skill_through_path`, per-turn user-selected injection (`SkillInjectModelDecorator`), and fallback self-fetch via the `view_skill` tool;
- Changes to the toggle matrix invalidate cached sessions via the assembly-surface fingerprint and **take effect in the next new session**, without cutting off ongoing conversations mid-stream;
- A single skill body is capped at **20000 characters**; saving beyond this limit is rejected;
- Tiered activation timing: **changes in the online database layer take effect within seconds of saving** (instant invalidation via Redis broadcast, with a 30-second fallback TTL); changes in the `config/skills` deployment directory layer still require a restart; container deployments must mount `config/skills` explicitly;
- The legacy embedded skill constant table (`SkillAssets.SKILLS`) has been retired to serve solely as the reference baseline for zero-drift guardrail unit tests.

Built-in example skills: `create-mission` (create task), `create-template` (create template),
`data-reading` (data interpretation), `urge-wording` (follow-up copywriting, drafts text only, does not send).

**Prompt Assets**:

- Segmented assets: role, discipline, memory, routing, layout, chart protocol, and cheat sheet;
- Overridable via external `config/prompts/<file>` (following the same path and caching rules as above); falls back to classpath if blank or unreadable, and then to embedded constants;
- `PromptAssets.filterCheatsheet` prunes the cheat sheet based on **actually registered tool names**, preventing tools invisible to the model from appearing in the prompt;
- The follow-up discipline section is assembled only when the session's registered surface includes follow-up tools; neither the current platform nor the demo registers follow-up tools, so it is omitted at runtime;
- The skill catalog is pruned by `minRole`, ensuring publisher/admin skills never appear in a regular member's catalog.

## 5. Context, State, and Reliability

| Capability | Implementation |
|---|---|
| Session State | `JdbcAgentStateStore` + `PostgresDialect`, with tables pre-created in the `agentscope` schema, `autoCreateTable=false` |
| Connection Isolation | `SearchPathDataSource` proxy: executes `SET search_path TO agentscope, public` when borrowing a connection and restores it before returning |
| Auto-Compaction | `AssistantCompactionMiddleware` extends `CompactionMiddleware`; default tenant threshold is **60000 tokens**, retaining roughly 1/10 (minimum 2000) |
| Compaction Marker | Writes a divider entry into the session after compaction so the frontend can render a "Compacted" status; compaction can also be triggered manually from the Session Management page |
| Recovery | `enablePendingToolRecovery(true)` handles resultless `tool_use` entries; flips dangling `asking` states to `allowed` on startup |
| Session Cache | Assembles an agent per session; invalidates and rebuilds when model selection or the custom-scope fingerprint changes (explicit web-search disablement via the legacy API is also included); skills and thinking level are read per request and take effect on the next turn |
| Tenant Isolation | Tool identity snapshots are bound to `userId/tenantId`; throws an error when no usable model configuration row exists rather than silently falling back to platform configuration |

## 6. Complete AGUI Event Protocol Reference

**Endpoint**: `POST ${VITE_APP_BASE_API}/agui/run/{agentId}` (in development, `/dev-api` is proxied to 8090 by Vite).
The frontend reads SSE frames using `fetch` + `ReadableStream` instead of `EventSource` so that it can explicitly carry `Authorization`.

`AguiEventType` in AgentScope 2.0.3 defines **28 event types** in total:

| Group | Events |
|---|---|
| Run (3) | `RUN_STARTED`, `RUN_FINISHED`, `RUN_ERROR` |
| Text (4) | `TEXT_MESSAGE_START`, `TEXT_MESSAGE_CONTENT`, `TEXT_MESSAGE_END`, `TEXT_MESSAGE_CHUNK` |
| Tool (5) | `TOOL_CALL_START`, `TOOL_CALL_ARGS`, `TOOL_CALL_END`, `TOOL_CALL_RESULT`, `TOOL_CALL_CHUNK` |
| State / Activity (5) | `STATE_SNAPSHOT`, `STATE_DELTA`, `MESSAGES_SNAPSHOT`, `ACTIVITY_SNAPSHOT`, `ACTIVITY_DELTA` |
| Reasoning (7) | `REASONING_START`, `REASONING_MESSAGE_START`, `REASONING_MESSAGE_CONTENT`, `REASONING_MESSAGE_END`, `REASONING_MESSAGE_CHUNK`, `REASONING_END`, `REASONING_ENCRYPTED_VALUE` |
| Step (2) | `STEP_STARTED`, `STEP_FINISHED` |
| Raw / Custom (2) | `RAW`, `CUSTOM` |

Beyond the standard events, `AssistantEventEnricher` forwards the following CUSTOM frames:

| Frame Name | Purpose |
|---|---|
| `plan` | Plan card generated by `submit_plan` (steps, status, three buttons) |
| `todo` | Session checklist generated by `todo_write` |
| `cost_meta` | Cost and token count for the current turn (the frontend only displays values and never calculates pricing on its own) |

## 7. Management and Operations Surfaces

Alongside the primary conversation pipeline, the agent comes with a set of management pages and APIs (controllers reside in
`ruoyi-assistant` under package `controller/`, and frontend pages live under `views/smartdock/assistant/`):

| Surface | Contents |
|---|---|
| Session Management Page | Session list, message replay, rename, export, recovery, and governance (admin cleanup supported) |
| Memory Management Page | Viewing and maintaining tenant long-term memory entries |
| Assistant Management Page (Admin) | Usage statistics, session governance, web search configuration and connectivity testing, announcement publishing/retraction, feedback list and metrics, and quota overrides (per-user daily quota override or disablement) |
| Capability Panorama | `AssistantCapabilityPanoramaController` outputs the models, tools, and toggles available to the current tenant for diagnosing "why doesn't my agent have a certain capability?" |
| HITL | `AssistantHitlController` handles approval/abort actions from confirmation cards and resumes the original run |
| Attachments | `AssistantAttachmentController` manages attachments for the current session to be read by the `read_attachment` tool |
