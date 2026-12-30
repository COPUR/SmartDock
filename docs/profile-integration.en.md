[中文](profile-integration.md) | **English** | [Türkçe](profile-integration.tr.md)

# Profile Integration Guide (10-Minute Edition)

> This document is the **single source of truth** on how to integrate your business system into the profiling system. The built-in "Task Forwarding" demo module (`ruoyi-modules/ruoyi-mission`) is the official reference implementation and follows the same pattern as this guide; however, because it is early code, its event-name setter still uses the legacy name `setEventType` and the first segment of its event ID does not include a module name—for new integrations, follow this guide (`setEventName` + module-name prefix) and use the demo strictly as a structural reference.
>
> Applies to: Current version (**single-source mode is in effect**: the `source` field is retained for backward compatibility; whether you pass any value or omit it, the engine funnels everything into a single unified source, so your events will be persisted regardless of how your calling code is written).

## 0. What You Will Do in 10 Minutes

Add an "event reporting" class to your business code and call a one-line method whenever a key action occurs. **Success criterion**: After triggering a business action, open the "User Profiles" page—within seconds you can see the subject (person/order/work order), and clicking into it displays the event.

Prerequisites: Your business code and SmartDock live in the same backend project (see Section 2 below); if you are not using Java or prefer not to write code, go to Section 10 for CSV import.

## 1. Primary Example: Copy from the Built-in "Task Forwarding" Demo

The built-in demo module `ruoyi-mission` (multi-task forwarding collection demo) is prepared specifically for you to copy from. Understand these three files and replicate the pattern directly:

| What to Check | Which File to Open | What to Learn |
|---|---|---|
| Injection & invocation | `ruoyi-mission/.../service/TaskService.java` | Constructor-inject `ProfileEventPublisher`, publish events inside business methods, log failures without blocking business logic |
| How to populate events | Same file, near `publish()` | Dot-separated lowercase event names, store numeric property values as numbers, display name fallback |
| How to format event IDs | `ruoyi-profile-engine/.../ProfileUids.java` | 3-segment / 4-segment idempotent IDs (Section 5) |

## 2. Five Steps to Wire Up a Module (Must-Read for New Business Modules)

1. Add a line with your module name to the module list in `backend/ruoyi-modules/pom.xml`;
2. Copy your module's POM dependencies from `ruoyi-mission/pom.xml`—it **already includes** the `org.dromara:ruoyi-profile-engine` line (versions are centrally managed by the parent project), so do not declare it twice when creating your own POM;
3. Add your module dependency to `backend/ruoyi-admin/pom.xml`. **Without this line, the module will not be bundled into the installation package, and no error will be reported**;
4. **Hard rule on package naming**: Your code must reside under the `com.smartdock.<your_module>` package. Both startup component scanning and database mapping scanning are hardcoded to this prefix—putting code in the wrong package causes features to fail silently;
5. Inject `ProfileEventPublisher` into your Service (a standard Spring interface, via constructor injection) and publish events as shown in Section 3.

## 3. Publish Your First Event (Full Class Ready to Paste and Compile; Imports Omitted—lombok and profile-engine Dependencies Are Already in the Same Project)

```java
@Slf4j
@RequiredArgsConstructor
@Service
public class BizEventReporter {

    private final ProfileEventPublisher eventPublisher;  // Single entry point

    /** Call one line in business code when a core action happens: reporter.onOrderPaid(orderNo, userId, amountFen, "wxpay") */
    public void onOrderPaid(String orderNo, Long userId, int amountFen, String channel) {
        ProfileEventBo e = new ProfileEventBo();
        e.setSource("myapp");            // Optional: under single-source mode the engine routes all sources into the built-in source
        e.setEventName("order.paid");    // Dot-separated lowercase: entity.action
        e.setEventUid(ProfileUids.uid("myapp.order", "paid", orderNo)); // First segment carries module name (Section 5)
        e.setSubjectType("member");      // Subject type (see Section 6); internal staff uses "user" (default)
        e.setSubjectId(String.valueOf(userId));
        e.setOccurredTime(new Date());   // Optional, defaults to now
        e.getProps().put("amountFen", amountFen);  // Numbers must use numeric types, never strings
        e.getProps().put("payChannel", channel);
        try {
            eventPublisher.publish(e);   // false = duplicate UID skipped idempotently, not an error;
                                         // inside @Transactional, true = accepted (persisted and deduped after outer commit);
                                         // use publishBatchDetailed for per-item reconciliation (written/duplicate/failed)
        } catch (Exception ex) {
            log.warn("[MyApp] Failed to publish profile event {}: {}", e.getEventUid(), ex.getMessage()); // Never block business flow
        }
    }
}
```

## 4. Event Fields at a Glance

| Field | Required | Max Length | Description |
|---|---|---|---|
| `source` | No | — | Retained for compatibility: unified by the engine; any value passed is routed to the built-in source |
| `eventName` | Yes (either this or eventType) | 64 chars | Dot-separated lowercase `entity.action`; **populate only this field**—`eventType` is the legacy name, do not use it |
| `eventUid` | Yes | 128 chars | Idempotent event ID, see Section 5 |
| `subjectId` | Yes | 64 chars | Subject ID (string) |
| `subjectType` | No (default: user) | 32 chars | Lowercase without spaces: user/member/order/operator… |
| `subjectName` | No | 128 chars | Display name; falls back to traits if omitted |
| `occurredTime` | No | — | Defaults to current time |
| `props` | No | — | Business properties; **use numbers for numeric values and 1/0 for booleans**; use English camelCase for key names |
| `context` / `traits` / `identifiers` | No | — | Environment context / static subject traits / strong identifiers (use hashed identifiers for emails and phone numbers) |

## 5. How to Format Event IDs (Most Important Section)

The event ID is the guarantee that "the same event is recorded only once." Follow three rules: **(1) Always include the module name in the first segment** (prevents collisions across modules); (2) Use a 3-segment format when an action occurs only once per object; (3) When the same action can occur multiple times on the same object, you must add a fourth segment (sequence number or timestamp).

> Single-source reminder: `eventUid` is **globally unique across the entire tenant** (no longer isolated by source)—preventing collisions across different modules relies entirely on the module-name prefix in the first segment, so follow this rule strictly.

| Scenario | Format | Verdict |
|---|---|---|
| Payment succeeded (an order is paid once) | `myapp.order:paid:NO001` | Correct (3-segment) |
| Same customer adds the same item to cart twice | `myapp.cart:added:SKU9:C7-2` | Correct (4-segment; both are genuine actions) |
| Taking a shortcut in the above case with only 3 segments | `myapp.cart:added:SKU9` | **Wrong: the second event is silently dropped**, permanently leaving the profile short by one with no error |
| Using a random UUID as the ID | — | **Wrong: retries/replays cannot be deduplicated, recording the same event twice** |
| Omitting the module name | `order:paid:NO001` | **Wrong: collides whenever another module uses the same name; the later event is dropped** |

## 6. How to Design Events (A Universal 4-Step Method for Any System)

1. **Define the subject**: Whose or what object's profile do you want to view? Internal systems = employee (user); customer-facing systems = customer (member); you can also create profiles for orders/work orders (order/workorder) in parallel, each calculated independently;
2. **List core actions**: 5–8 actions are enough to start; clarify "which action indicates the user is genuinely using the product";
3. **Define properties**: Attach 2–5 properties to each action, and always store numeric values as numbers (amount, quantity, minutes);
4. **Connect a funnel**: Pick 3–4 event names to form a primary path (e.g., Browse → Place Order → Pay), and on the same day you finish integrating you can view the chart under "Data Analytics → Conversion Funnel".

**Scenario Cheat Sheet** (a starting point, not a restriction—any business system can be customized using the 4-step method; "Profile Studio" provides ready-made scoring templates for common scenarios, or you can build your own from scratch):

| Scenario | Subject Type | Core Event Reference |
|---|---|---|
| Internal collaboration / office | user (employee) | Login succeeded · Document published · Approval submitted · Approval passed |
| Retail e-commerce | member (customer) + order | Product detail view · Add to cart · Place order · Payment |
| Food delivery | member (user) + order | Browse · Place order · Payment · Confirm receipt · Submit review |
| Cultural & tourist attractions | member (visitor) + ticket | Browse · Ticket purchase · Park entry · Secondary spending · Submit review |
| Community / content | member (user) + post | Browse · Publish · Comment · Like · Bookmark |
| SaaS tools | user (member) | Login succeeded · Core feature used · Teammate invited · Data exported |
| MES / manufacturing | operator (operator) + workorder | Work start report · Work completion report · Quality inspection submitted |

> Single takeaway: Each event has only one subject. For example, for a quality inspection event, the subject is the quality inspector and the work order number goes into a property; to analyze by work order, group by that property.

## 7. Where to Check After Sending (Three Verification Paths)

1. **Profiles page** (fastest): The subject appears within seconds along with the event; if a score is shown, it refreshes within ~2 seconds (events trigger automatic recalculation);
2. **Test Send page**: To validate the format first, go to "System → Runtime Monitoring → Engine Operations → Engine Management → Test Send", paste a JSON event array to send a single event, and click "View Results on Profiles Page";
3. **Database query**: `SELECT event_name, subject_id, occurred_time FROM profile_event WHERE event_uid LIKE 'myapp.%' ORDER BY occurred_time DESC;`

## 8. Common Pitfalls Reference

| Pitfall | Wrong Approach | Consequence | Correct Approach |
|---|---|---|---|
| Publishing events in background jobs | Calling publish directly in scheduled tasks / message listeners | Entire event is rejected (missing tenant marker), leaving only a single log line | Wrap with `TenantHelper.dynamic(tenantId, () -> ...)` before publishing (refer to `RiskBehaviorSinkAdapter`) |
| Event ID collision | Two modules both use `order:paid:1` | The later event is silently dropped | Include the module name in the first segment of the ID |
| Writing numbers as strings | `props.put("amount","99.9 USD")` | Skipped during score calculation without errors | Store numbers; convert unit-bearing values yourself |
| Mixed casing/spaces in subject type | Mixing "Member" and " member " | The same person splits into multiple subjects | Use lowercase without spaces consistently; define constants |
| Dual-writing new and legacy fields | Populating different values in eventName and eventType | Three subsystems each read one of them, causing intermittent data loss | Populate only eventName |
| Duplicate CSV import | Importing the same file twice without an ID column | Generates a new ID each time, double-counting data | Include an eventUid column in the CSV, or import only once |

## 9. Getting Meaningful Scores: The Truth Behind the Score of 50

Once events are sent in, the Profiles page **immediately shows the subject** (this step truly requires zero configuration). However, **when no scoring rules are configured, everyone gets a neutral score of 50**—it is neither automatic scoring nor a bug. To get scores that distinguish good from poor engagement:

1. Go to "Profile Studio" to create a new dimension, pick a template card (Activity / Completion Rate / Content Consumption / Churn Risk) for one-click pre-filling, and replace the sample event names in the template with your own;
2. Configure the weights and publish → trigger recalculation → scores update within ~2 seconds.

> **Note**: When scoring rules are not configured, the Profiles page explicitly displays "No scoring rules configured." The score of 50 is merely a placeholder and **will not** enter the low-score review queue (the issue in older versions where it flooded the queue has been fixed)—so you can safely integrate events first and configure rules later.

## 10. Ingesting Data Without Writing Java

Paste a CSV under "Data Analytics → Data Import": the header must include `eventName`, with 17 optional columns; each import supports ≤5000 rows / ≤5MB; **including the `eventUid` column is recommended** (without it, a new ID is generated each time, so re-importing the same file will double-count the data).

## Appendix A: Hard Limits on Length and Naming

eventName ≤64 · eventUid ≤128 · subjectType ≤32 · subjectId ≤64 · anonymousId/sessionId ≤128 · schemaVersion ≤32 (source is unified into a single source and is not validated). English camelCase (`^[A-Za-z][A-Za-z0-9_]{0,62}$`) is recommended for property key names—event ingestion itself does not validate key format, but dimension and scoring model configurations reference property keys using this regex, so non-compliant event property keys cannot be referenced there. Fields exceeding the maximum length are rejected immediately with an exception.

## Appendix B: One-Line Glossary

- **Subject**: The entity being profiled (a person or an order), uniquely identified by `subjectType + subjectId`;
- **Event**: An action performed by a subject; append-only (insert-only, never modified)—mistakes can only be superseded via new events in the calculation rules;
- **Properties (props)**: Business details of an event; numeric properties are used for scoring.

## Appendix C: Deep Customization

The profile engine is configuration-driven: dimensions, weights, segments, and custom analytics all require zero code; for advanced extension points (three Spring Bean interfaces: custom dimension operators, event post-processors, and external query ports), see the extension points section of [profile-engine.md](profile-engine.en.md); scoring templates support import, export, and sharing (see Profile Studio for the template library).
