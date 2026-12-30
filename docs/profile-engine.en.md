[中文](profile-engine.md) | **English** | [Türkçe](profile-engine.tr.md)

# User Profiling Engine · In-Depth Documentation

> This document builds on the "Engine: User Profiling" section in the README with implementation details: complete data model, universal integration protocol,
> scoring models and RFM, tag segmentation and low-score review, and the Behavioral Analytics Center. See the README for the capability overview and three-step integration guide.

![User Profiling: Events → Metrics → Snapshots](images/profile-flow.svg)

[Diagram hard to read? View full size →](diagrams.en.html#profile-flow)

## 1. Complete Data Model

| Table | Purpose | Key Fields |
|---|---|---|
| `profile_event` | Raw events (append-only) | `source`, `event_type`, `event_uid`, `subject_type`, `subject_id`, `occurred_time`, `props(jsonb)` |
| `profile_subject` | Subject registry (upserted on event write) | Subject, first/last event timestamps, event count |
| `profile_protocol` | Business source integration protocol registry (`profile.protocol/v1`) | `source`, event catalog, subject types, retention period |
| `profile_schema_registry` | Event schema registration and lightweight validation | `event_name`, `schema_version`, `required`, `properties` |
| `profile_identity_link` / `profile_identity_merge` | Identity graph: anonymous → logged-in subject merging | `identity_type`, `identity_value`, `subject_id`, merge records |
| `profile_score_dimension` | Dimension governance (separate sets per `subject_type`) | `dim_code`, `source`, `subject_type`, `calc_mode`, `calc_config(jsonb)`, `score_max`, `enabled`, `builtin` |
| `profile_score_rule` | Scoring rules/weights (separate sets per `subject_type`) | `rule_version`, `weights(jsonb)`, `subject_type`, `enabled` |
| `profile_recalc_batch` | Batch recalculation runs | `status`, `total_subjects`, `done_subjects`, `last_subject_id`, `error_msg` |
| `profile_score_snapshot` | Versioned snapshots | `total_score`, `dimension_detail(jsonb)`, `rule_version`, `prev_snapshot_id`, `calc_time` |
| `profile_score_model` / `profile_model_run` / `profile_model_snapshot` | Universal scoring models (RFM is just a preset; separate sets per `subject_type`) | `model_config(jsonb)`, binning/weights, model snapshot chain |
| `profile_segment` / `profile_segment_member` / `profile_segment_run` | Tag segmentation | Rule DSL (domain-specific mini-language for expressing rules via configuration expressions), static lists, member snapshots, execution records |
| `profile_review_queue` | Low-score review queue | Trigger source, score, status, confirmed/ignored by |
| `profile_engine_config` | Engine switches per business source | Auto-recalculation, review, debounce window |
| `analytics_session` / `analytics_daily` | Behavioral analytics: sessions and daily rollups | Visitor, channel, device, region, PV/UV/visits, bounce |
| `analytics_funnel` | Funnel definitions | Steps JSON, window days |

Key design points:

- **Idempotency**: `(tenant_id, source, event_uid)` is unique; duplicate deliveries of the same business event are written only once.
- **Subject registry**: The first event upserts the subject; subsequent events update the first/last timestamps and event count, so profile pages do not need to rescan the event table.
- **Snapshot ledger**: Snapshots are append-only and immutable, with `prev_snapshot_id` linking historical trends; events can be purged based on their retention period, whereas snapshots are never purged.
- **Multi-tenancy**: Every table carries `tenant_id`; tenant isolation is jointly enforced by the MyBatis-Plus tenant plugin and an explicit tenant context.

## 2. Universal Integration Protocol

The profiling engine is not tied to any specific business domain. Before integrating, any system first registers a protocol (`profile_protocol`)
and then writes events using a uniform structure; the protocol version is `profile.protocol/v1`.

| Protocol Element | Description |
|---|---|
| `source` | Business source identifier (orders, supply chain, engineering, e-commerce, leasing, users, etc.); dimensions, models, and segments are all isolated by it |
| `subjectTypes` | Subject type catalog, such as `user` / `order` / `supplier` / `project` / `tenant` |
| `events` | Event name, schema version, required `props` / `context` |
| `retentionDays` | Event retention period; snapshots and model outputs are unaffected |

Event envelope (written to `profile_event`):

```json
{
  "eventName": "order.paid",
  "eventUid": "order:paid:202610190001:v1",
  "subjectType": "order",
  "subjectId": "202610190001",
  "anonymousId": "visitor-a1b2",
  "sessionId": "s-9f8e",
  "occurredTime": "2026-10-19T10:30:00+08:00",
  "schemaVersion": "1-0-0",
  "props": { "amount": 399, "channel": "wechat" },
  "context": { "pageUrl": "/checkout", "deviceType": "mobile" }
}
```

Event envelope fields at a glance (`ProfileEventBo`; the publish API and CSV import share identical semantics):

| Field | Required | Description |
|---|---|---|
| `source` | ✅ | Business source identifier, matching the protocol registration; dimensions / models / segments / retention period are isolated by it |
| `eventName` | ✅ | Event name in dot-separated notation (`order.paid` / `page_view`) |
| `eventUid` | Required for publish | Idempotency key (≤128 chars): duplicate delivery of `(tenant, source, eventUid)` returns `false` without error; if left blank in CSV, `csv-<uuid>` is auto-generated |
| `subjectType` / `subjectId` | `subjectId` required | Subject ID is required; `subjectType` is nullable and falls back to `user`; analytics prioritizes the logged-in subject |
| `anonymousId` | Recommended | Unauthenticated visitor ID (recommended for anonymous events); automatically merged with the logged-in subject, never transferring identities across subjects |
| `sessionId` | Recommended | Explicit session ID; defaults to splitting after 30 minutes of inactivity |
| `occurredTime` | Recommended | Event occurrence timestamp; defaults to database ingestion time |
| `schemaVersion` | Optional | Schema version (e.g., `1-0-0`), used with lightweight validation |
| `props` / `context` / `traits` | Optional | Business properties / page context / subject tags, all JSON objects; derived properties (response duration, quality score) should be pre-calculated by the business system and placed in `props` |

Java integration depends on only a single facade Bean (a Spring Boot business project simply imports the `ruoyi-profile-engine` module):

```java
@RequiredArgsConstructor
@Service
public class OrderEventReporter {

    private final ProfileEventPublisher eventPublisher;   // Engine facade, idempotent append

    public void onOrderPaid(Order order) {
        ProfileEventBo event = new ProfileEventBo();
        event.setSource("order");                          // Matches the registered source in the protocol
        event.setEventName("order.paid");
        event.setEventUid("order:paid:" + order.getOrderNo()); // Idempotency key: replay/retry writes once
        event.setSubjectType("order");
        event.setSubjectId(order.getOrderNo());
        event.setOccurredTime(order.getPaidAt());
        event.getProps().put("amount", order.getAmount());
        event.getProps().put("channel", order.getChannel());
        eventPublisher.publish(event);                     // Returns false = duplicate eventUid, skipped idempotently
    }
}
```

- **Identity merging**: When the same `anonymousId` first generates anonymous events and later, after login, sends events carrying `userId` (`subjectType=user`),
  the identity chain is written to `profile_identity_link`; analytics sessions prioritize the merged logged-in subject.
- **Lightweight schema validation**: Checks only required keys and primitive types; events without a registered schema pass straight through, ensuring zero breakage for existing integrations.
- **Three extension points**: `DimensionStrategy` (custom dimension calculation logic) and `ProfilePostProcessor` (post-processing callback after snapshot
  persistence) are plug-and-play Spring Beans once registered; `EventQueryPort` (event query port) is the engine's internal
  unified query interface—when switching storage or adding caching, update the adapter implementation in `ProfileScoreEngine`. All three are read-only and never write to tables.

## 3. Scoring Models and RFM

`profile_score_model` turns "Metric → Binning → Weights → Tier" into a JSON configuration, with RFM being just one of the built-in presets.
The same table can configure order amount models, supplier fulfillment models, or project progress models without adding new Java classes.

| Capability | Description |
|---|---|
| Model management | Create/clone/enable/disable/delete; built-in models cannot be deleted, though their binning and weights can be modified |
| Execution and snapshots | Each run writes `profile_model_run` and per-subject `profile_model_snapshot`, with `prev_snapshot_id` linking historical trends |
| Binning | `fixed` (fixed boundaries) or `percentile` (quantiles); direction `higher` / `lower` |
| RFM preset | R/F/M (Recency / Frequency / Monetary) 3 dimensions × 2 quantiles = 8 Chinese customer tiers (High-Value Key Customers, General Retention Customers, etc.), plus High/Medium/Low-value fallback tiers |
| Auto-recalculation | Coalesced and triggered per `profile_engine_config.debounce_ms` after new events are written, calculating at most once per subject |

The Profile RFM page provides tier distribution, dimension quality, average standardized score trends, subject details, and model configuration editing.

## 4. Tag Segmentation and Low-Score Review

**Segmentation** (`profile_segment`) supports two membership sources:

1. **Rule-based segments**: Condition trees using `all` / `any`, where leaf nodes compare "subject attributes / dimension scores / event counts"
   with optional time windows; preview matched counts first, then materialize into a member snapshot (`profile_segment_member`).
2. **Static lists**: Imported via CSV or line-by-line subject IDs, ideal for offline lists, allowlists, and experiment groups.

Each execution writes `profile_segment_run`, making member snapshots traceable; segmentation results can be reused by assistant tools and operations pages.

**Review** (`profile_review_queue`) provides a manual safety net for low-scoring subjects: a subject enters the queue when its score drops below a threshold;
once confirmed or ignored, it will not be re-queued unless its score drops further (suppressing repeated alerts).
Review, auto-recalculation, and the debounce window can all be toggled independently per business source via `profile_engine_config`.

## 5. Behavioral Analytics Center

The Analytics Center and User Profiling share the same event ledger with no extra tracking instrumentation required:

```text
profile_event
  └─ Session reconstruction (analytics_session)
       ├─ Explicit sessionId takes precedence
       └─ Otherwise split by visitor + 30 min inactivity
            └─ Daily rollup (analytics_daily) → Trends / Device type / Browser / Adoption
                 ├─ Funnels (analytics_funnel): ordered per-user step matching with inter-step window limits
                 ├─ Retention: grouped by first active day, measuring Day-N return rate
                 ├─ Pages & search: page_view / keyword drill-down
                 ├─ Custom analytics: dimensions × metrics (page views / active users / sessions / events)
                 └─ Usage details: sessions + event timeline
```

Metric definitions are fixed and explainable (since the single-source refactoring on 2026-10-28, the Analytics Center tracks only the system's own usage):

- **Page Usage Count** = count of `page_view` events; **Active Users** = deduplicated users; **Sessions** = deduplicated sessions.
  The Usage Overview tab already uses these new names; column headers on the "Pages & Search" tab and some API fields still retain the legacy names
  PV / UV (identical definitions, just legacy naming) and will be unified in a future release.
- **Single-Page Exit** = a session with no more than 1 meaningful event (`page_leave` is a closing receipt and does not count as a meaningful action).
  Renamed from the legacy term "Bounce Rate".
- **New Colleagues** = users appearing in this system for the first time; returning = users with prior sessions.
- Funnel steps are counted by a user's "first-time ordered completion"; completions across sessions that exceed the time window are not counted.

There are only two ways data enters the system (external website collection endpoints and SDKs were removed on 2026-10-23):

- **Internal business systems via the event protocol**: The server calls the `ProfileEventPublisher` facade to publish
  `ProfileEventBo` (event name/subject/session/context/properties). Events are idempotent by `eventUid`;
  batch publishing is recommended for large volumes.
- **Offline data via CSV import**: Paste CSV content in the admin console under "Data Analytics → Data Import" (up to 5,000 rows, 5 MB);
  events go through the same schema validation and idempotent write pipeline.

  CSV rules:

  | Rule | Description |
  |---|---|
  | Required column | `eventName` (or `event_name`) — the only required column; all others are optional |
  | Idempotency column | `eventUid` — if left blank, `csv-<uuid>` is auto-generated; to prevent duplicate counting when re-importing the same file, **you must supply a stable eventUid** |
  | Subject columns | `subjectType` (defaults to `user`), `subjectId`, `anonymousId`, `subjectName` |
  | Session/time columns | `sessionId`, `occurredTime` (or `time`, common formats supported) |
  | Property columns | `props` / `properties` / `context` are JSON strings; `pageUrl`, `keyword`, `referrer`, `channel` (or `sourceChannel`), `campaign`, `deviceType`, `os` can be provided as standalone columns and are automatically merged into `context` on import |
  | Encoding | Leading BOMs exported by Excel/Windows are stripped automatically; newlines and quotes follow standard CSV escaping |
  | Demo data | Data written by the official synthetic demo script carries the `demo-` prefix in eventUid; purge old records by prefix before replaying across days, otherwise counts will stack |

The analytics page is located under "Profiling & Analytics → Data Analytics" and includes ten tabs: Data Import, Usage Overview, Pages & Search,
Path Analysis, Conversion Funnel, Continued Usage, Activity Analysis, Usage Details, Custom Analysis, and Real-Time Dashboard
(following the 2026-10-28 single-source conversion, metrics are calculated under the "system usage" definition; page-view metrics are populated only for data sources with page-level tracking integrated).

## 6. Customization Guide: Adapting Profiling to Your Business (Three-Layer Path)

To customize profiling definitions, there are three layers ranging from lightweight to deep. Most requirements can be met entirely at Layer 1.

| What You Want to Change | Layer | Where to Make Changes |
|---|---|---|
| What a dimension measures and how it is scored | Layer 1 | Profile Studio → Dimension Configuration |
| How much weight each dimension carries | Layer 1 | Profile Studio → Weight Rules (Draft → Validate → Impact Assessment → Publish) |
| Audience targeting conditions | Layer 1 | Profiling → Segments (Rule-Based Segments / Static Lists) |
| Funnel steps, custom analysis | Layer 1 | Data Analytics → Funnel Management / Custom Analysis |
| A complete bundle of dimensions + weights + segments + funnels | Layer 2 | Profile Studio → Scenario Templates (Apply / Import / Export) |
| Calculation logic beyond event aggregation operators | Layer 3 | Write Java: `DimensionStrategy` extension point |

### Layer 1: Zero-Code Configuration Changes

Configure everything in the UI without writing a single line of code:

- **Dimension = metric definition**. Create an EVENT_AGG dimension under Studio → Dimension Configuration: choose an operator
  (Count / Distinct Count / Sum / Average / Ratio / Latest Value) → bind an event name and property key → choose a scoring method
  (linear range or tiered buckets). The creation dialog includes single-dimension templates that prefill all fields with one click.
- **Weights = versioned formula**. Weight updates go through a draft workflow: Save → Validate (must cover all enabled dimensions and sum to 1) →
  Impact Assessment (how many subjects' scores will change) → Publish. Publishing itself does not recalculate historical data; new weights enter snapshots only after a recalculation is triggered.
- **Segment condition field allowlist**: `totalScore` / `eventCount` / `lastEventDays` /
  `dimension.<dimCode>` / `property.<propKey>` / `tag.<code>.<key>`, with comparison operators such as equals/greater than/contains;
  arbitrary SQL is not supported—rules are evaluated against candidate sets entirely in the application layer, inherently preventing SQL injection.
  **Note**: `dimension.<dimCode>` evaluates that dimension's **0~100 normalized score**, not the raw business value—
  to target subjects with "average order value ≥ 300 CNY", convert 300 CNY into a score threshold according to that dimension's scoring range before entering it.

### Layer 2: Template JSON (Import, Export, and Share)

Studio → Scenario Templates provides 7 built-in recommended scenarios (Internal Collaboration Adoption is the recommended default, alongside Retail Mall,
Food Delivery Platform, Cultural Tourism & Attractions, Community Content, SaaS Tools, and MES Operators), each bundling a complete four-part set of "Dimensions + Weights + Segments +
Funnels":

- **Non-destructive apply**: Dimensions / segments / funnels with existing codes are skipped; weights are generated only as a draft and affect scoring only after you review and publish them under "Weight Rules".
- **Event names are examples**: Event names in industry templates (such as `order.paid`) are generic placeholders; after applying a template, replace them with your actual business event names per the
  [Integration Guide](profile-integration.en.md).
- **Export → Edit → Import**: Any template can be exported as a JSON file, edited (or edited by a colleague), and imported under
  "My Templates"; once imported, it is shared across the tenant.

Template JSON structure (exported files use this exact format; below is a **complete, importable** minimal template—weights must
cover all dimensions and sum to ≈1, funnels need at least 2 steps, and segment thresholds use score values):

```json
{
  "code": "my_retail",
  "name": "My Retail Template",
  "scenario": "Retail Store",
  "description": "Customers who buy frequently, spend more, and refund less score higher. Replace event names with your store's real events.",
  "dimensions": [
    {
      "dimCode": "purchase_frequency",
      "dimName": "Purchase Frequency",
      "calcMode": "EVENT_AGG",
      "calcConfig": {
        "score": { "type": "linear", "lo": 0, "hi": 20, "direction": "higher" },
        "metric": { "operator": "COUNT", "target": { "eventType": "order.paid" } },
        "window": { "type": "rolling", "days": 90 },
        "missing": "zero"
      },
      "scoreMax": 100,
      "sortOrder": 1
    },
    {
      "dimCode": "my_avg_order",
      "dimName": "Average Order Value",
      "calcMode": "EVENT_AGG",
      "calcConfig": {
        "score": { "type": "linear", "lo": 50, "hi": 500, "direction": "higher" },
        "metric": { "operator": "AVG", "prop": "amount", "target": { "eventType": "order.paid" } },
        "window": { "type": "all" },
        "missing": "neutral"
      },
      "scoreMax": 100,
      "sortOrder": 2
    }
  ],
  "weights": { "purchase_frequency": 0.5, "my_avg_order": 0.5 },
  "segments": [
    {
      "segmentCode": "high_value",
      "segmentName": "High-Value Customers",
      "description": "AOV dimension score >= 56, roughly >= 300 currency units (dimension.* evaluates 0~100 scores)",
      "ruleConfig": {
        "match": "ALL",
        "conditions": [{ "field": "dimension.my_avg_order", "op": "GTE", "value": 56 }]
      }
    }
  ],
  "funnels": [
    {
      "funnelCode": "mall_conversion",
      "funnelName": "Browse to Purchase",
      "steps": [
        { "eventName": "page_view", "name": "View Product" },
        { "eventName": "cart.add", "name": "Add to Cart" },
        { "eventName": "order.paid", "name": "Pay Order" }
      ],
      "windowDays": 7
    }
  ]
}
```

Import validation blocks invalid templates: code not starting with a letter / weights not summing to 1, missing dimension weights, or referencing
nonexistent dimensions / dimensions using anything other than `EVENT_AGG` (STRATEGY references Beans in the host environment and is not portable) /
dimension name exceeding 100 characters or scoreMax outside 1~1000 / segment fields not on the allowlist / funnel step count outside 2~10 or
window days outside 1~90 / template definition exceeding 256 KB.

Permission note: The Apply/Import/Delete buttons require the `profile:scenario:edit` permission—because a template populates dimensions, weights,
segments, and funnels all at once, granting this permission effectively grants edit access to all four configuration types; assign it only to administrators
responsible for profiling configuration.

### Layer 3: Code Extension Points

For calculation logic that event aggregation cannot express, write Java. The first two are plug-and-play Spring Beans once registered; the third is an internal
unified query interface inside the engine (changing it requires modifying engine code). All three are read-only and never write to tables:

1. **`DimensionStrategy`**: Custom dimension operator — implement `source()` / `dimCode()` and the evaluation method,
   and STRATEGY dimensions in Studio will discover it automatically.
2. **`ProfilePostProcessor`**: Callback **after** snapshot persistence — performs supplementary enrichment on the tag fields of a new snapshot
   (for example, backfilling tiers from an external system); dimension scores and the total score are already finalized at this stage, and by contract must not be modified.
3. **`EventQueryPort`**: Internal event query port — consolidates queries from strategy classes against the event ledger into
   a single interface; when switching storage or adding caching, modify the adapter implementation in `ProfileScoreEngine`.

```java
@Component
public class LoyaltyDimension implements DimensionStrategy {

    @Override
    public String source() { return ProfileSources.UNIFIED; }

    @Override
    public String dimCode() { return "loyalty"; }

    @Override
    public DimensionResult calc(DimensionContext ctx) {
        // Read-only: ctx provides event queries for this subject; table writes are forbidden
        // Exceptions are caught by the engine and handled via the dimension's missing policy without interrupting other dimensions
        DimensionResult result = new DimensionResult();
        result.setScore(java.math.BigDecimal.valueOf(80));
        result.getTags().put("basis", "Consistently active over the last 90 days");
        return result;
    }
}
```

Once implemented, simply create a STRATEGY dimension in Studio pointing to it; everything else (weights, publishing, recalculation) works identically to standard dimensions.
