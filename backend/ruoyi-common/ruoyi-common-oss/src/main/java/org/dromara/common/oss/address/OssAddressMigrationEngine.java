package org.dromara.common.oss.address;

import org.dromara.common.oss.exception.OssException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.BiPredicate;

/**
 * Keyset-batched, idempotent, resumable one-time address migration engine implementing the 6-phase
 * expand / dry-run / migrate / verify / switch / contract lifecycle (v_sketch §12.3, Exceptions E23–E26 / SMD-53).
 */
public class OssAddressMigrationEngine {

    public static final int DEFAULT_BATCH_SIZE = 1000;

    /**
     * Sanitized rollback mapping entry stored during the observation window before contract.
     * Never stores secret or presigned query parameters.
     */
    public record RollbackMappingEntry(
        long ossId,
        String tenantId,
        String originalService,
        String sanitizedOriginalUrl,
        String resolvedProfile,
        String resolvedObjectKey,
        AddressMigrationState resultingState
    ) {
    }

    public record RichTextReferenceSample(
        String sourceLocation,
        List<String> matchedStorageRefs
    ) {
    }

    public record MigrationRunReport(
        boolean dryRun,
        int batchesProcessed,
        int totalInspected,
        int convertedCount,
        int externalCount,
        int quarantinedCount,
        int fileNameFallbackCount,
        Long lastProcessedOssId,
        List<RichTextReferenceSample> richTextInventory
    ) {
    }

    public record VerificationReport(
        boolean passed,
        boolean contractEligible,
        int totalRows,
        int migratedRows,
        int externalRows,
        int quarantinedRows,
        int unmigratedPendingRows,
        List<Long> missingInStorageOssIds,
        List<Long> urlMismatchOssIds
    ) {
    }

    /**
     * Pluggable persistence port over {@code sys_oss} + {@code sys_oss_address_mapping} so unit tests and
     * DB-backed migration runners execute identical deterministic keyset logic.
     */
    public interface AddressRecordStore {

        /**
         * Fetches up to {@code limit} rows ordered by {@code oss_id ASC} with {@code oss_id > afterOssId}
         * where {@code object_key IS NULL} and {@code address_state} is {@code NULL} or {@code PENDING} (E26).
         */
        List<OssAddressNormalizer.LegacyOssRecord> fetchUnmigratedBatch(long afterOssId, int limit);

        List<OssAddressNormalizer.LegacyOssRecord> listAllRecords();

        void updateRecordAddress(
            long ossId,
            String storageProfile,
            String objectKey,
            AddressMigrationState state,
            String quarantineReason
        );

        void saveRollbackMapping(RollbackMappingEntry mapping);

        List<RollbackMappingEntry> listRollbackMappings();

        /**
         * Contract step (§12.3 step 6): nulls/clears {@code sys_oss.url} on {@code MIGRATED} rows while
         * preserving {@code EXTERNAL} URLs untouched.
         */
        int clearManagedLegacyUrls();
    }

    /**
     * Thread-safe in-memory {@link AddressRecordStore} for dry-run drills and unit/acceptance verification.
     */
    public static class InMemoryAddressRecordStore implements AddressRecordStore {
        private final NavigableMap<Long, OssAddressNormalizer.LegacyOssRecord> rows = new TreeMap<>();
        private final Map<Long, RollbackMappingEntry> mappings = new LinkedHashMap<>();

        public void putRow(OssAddressNormalizer.LegacyOssRecord row) {
            rows.put(row.ossId(), row);
        }

        public OssAddressNormalizer.LegacyOssRecord getRow(long ossId) {
            return rows.get(ossId);
        }

        @Override
        public synchronized List<OssAddressNormalizer.LegacyOssRecord> fetchUnmigratedBatch(long afterOssId, int limit) {
            return rows.tailMap(afterOssId, false).values().stream()
                .filter(r -> (r.objectKey() == null || r.objectKey().isBlank())
                    && (r.addressState() == null || r.addressState() == AddressMigrationState.PENDING))
                .sorted(Comparator.comparingLong(OssAddressNormalizer.LegacyOssRecord::ossId))
                .limit(Math.max(1, limit))
                .toList();
        }

        @Override
        public synchronized List<OssAddressNormalizer.LegacyOssRecord> listAllRecords() {
            return List.copyOf(rows.values());
        }

        @Override
        public synchronized void updateRecordAddress(
            long ossId,
            String storageProfile,
            String objectKey,
            AddressMigrationState state,
            String quarantineReason
        ) {
            OssAddressNormalizer.LegacyOssRecord cur = rows.get(ossId);
            if (cur == null) {
                throw new IllegalArgumentException("Unknown ossId: " + ossId);
            }
            rows.put(ossId, new OssAddressNormalizer.LegacyOssRecord(
                cur.ossId(),
                cur.tenantId(),
                cur.service(),
                cur.fileName(),
                cur.url(),
                storageProfile,
                objectKey,
                state,
                quarantineReason
            ));
        }

        @Override
        public synchronized void saveRollbackMapping(RollbackMappingEntry mapping) {
            mappings.putIfAbsent(mapping.ossId(), mapping);
        }

        @Override
        public synchronized List<RollbackMappingEntry> listRollbackMappings() {
            return List.copyOf(mappings.values());
        }

        @Override
        public synchronized int clearManagedLegacyUrls() {
            int cleared = 0;
            for (Map.Entry<Long, OssAddressNormalizer.LegacyOssRecord> e : new ArrayList<>(rows.entrySet())) {
                OssAddressNormalizer.LegacyOssRecord r = e.getValue();
                if (r.addressState() == AddressMigrationState.MIGRATED && r.url() != null && !r.url().isEmpty()) {
                    rows.put(e.getKey(), new OssAddressNormalizer.LegacyOssRecord(
                        r.ossId(),
                        r.tenantId(),
                        r.service(),
                        r.fileName(),
                        null,
                        r.storageProfile(),
                        r.objectKey(),
                        r.addressState(),
                        r.quarantineReason()
                    ));
                    cleared++;
                }
            }
            return cleared;
        }
    }

    private final OssAddressNormalizer normalizer;
    private final AddressRecordStore store;
    private final BiPredicate<String, String> storageExistenceVerifier;

    public OssAddressMigrationEngine(
        OssAddressNormalizer normalizer,
        AddressRecordStore store,
        BiPredicate<String, String> storageExistenceVerifier
    ) {
        this.normalizer = Objects.requireNonNull(normalizer, "normalizer must not be null");
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.storageExistenceVerifier = Objects.requireNonNull(
            storageExistenceVerifier,
            "storageExistenceVerifier must not be null"
        );
    }

    /**
     * Step 2: Dry-run classification across all unmigrated rows plus rich-text URL inventory without mutating
     * any row or mapping table.
     */
    public MigrationRunReport dryRun(int batchSize, Map<String, String> richTextSamples) {
        List<RichTextReferenceSample> inventory = new ArrayList<>();
        if (richTextSamples != null) {
            for (Map.Entry<String, String> entry : richTextSamples.entrySet()) {
                List<String> refs = normalizer.scanRichTextManagedUrls(entry.getValue()).stream()
                    .map(r -> r.profile() + ":" + r.key())
                    .toList();
                if (!refs.isEmpty()) {
                    inventory.add(new RichTextReferenceSample(entry.getKey(), refs));
                }
            }
        }
        return executeBatches(batchSize, Integer.MAX_VALUE, true, inventory);
    }

    /**
     * Step 3: Executes keyset-batched migration ({@code maxBatches} allows controlled partial runs and
     * interruption/resume testing per Exception E26). Re-running is strictly idempotent because only rows with
     * {@code object_key IS NULL} and {@code PENDING} state are fetched.
     */
    public MigrationRunReport migrate(int batchSize, int maxBatches) {
        if (maxBatches < 1) {
            throw new IllegalArgumentException("maxBatches must be >= 1");
        }
        return executeBatches(batchSize, maxBatches, false, List.of());
    }

    private MigrationRunReport executeBatches(
        int batchSize,
        int maxBatches,
        boolean dryRun,
        List<RichTextReferenceSample> richTextInventory
    ) {
        int effectiveBatch = batchSize > 0 ? Math.min(batchSize, DEFAULT_BATCH_SIZE) : DEFAULT_BATCH_SIZE;
        long cursor = 0L;
        int batches = 0;
        int inspected = 0;
        int converted = 0;
        int external = 0;
        int quarantined = 0;
        int fallbackUsed = 0;
        Long lastId = null;

        while (batches < maxBatches) {
            List<OssAddressNormalizer.LegacyOssRecord> page = store.fetchUnmigratedBatch(cursor, effectiveBatch);
            if (page.isEmpty()) {
                break;
            }
            batches++;
            for (OssAddressNormalizer.LegacyOssRecord row : page) {
                inspected++;
                cursor = row.ossId();
                lastId = row.ossId();

                OssAddressNormalizer.ClassificationOutcome outcome =
                    normalizer.classify(row, storageExistenceVerifier);
                if (outcome.usedVerifiedFileNameFallback()) {
                    fallbackUsed++;
                }
                switch (outcome.state()) {
                    case MIGRATED -> {
                        converted++;
                        if (!dryRun) {
                            store.saveRollbackMapping(new RollbackMappingEntry(
                                row.ossId(),
                                row.tenantId(),
                                row.service(),
                                outcome.sanitizedRollbackUrl(),
                                outcome.resolvedProfile(),
                                outcome.resolvedObjectKey(),
                                AddressMigrationState.MIGRATED
                            ));
                            store.updateRecordAddress(
                                row.ossId(),
                                outcome.resolvedProfile(),
                                outcome.resolvedObjectKey(),
                                AddressMigrationState.MIGRATED,
                                null
                            );
                        }
                    }
                    case EXTERNAL -> {
                        external++;
                        if (!dryRun) {
                            store.saveRollbackMapping(new RollbackMappingEntry(
                                row.ossId(),
                                row.tenantId(),
                                row.service(),
                                outcome.sanitizedRollbackUrl(),
                                null,
                                null,
                                AddressMigrationState.EXTERNAL
                            ));
                            // Preserve external URL verbatim (E25)
                            store.updateRecordAddress(
                                row.ossId(),
                                null,
                                null,
                                AddressMigrationState.EXTERNAL,
                                null
                            );
                        }
                    }
                    case QUARANTINED, PENDING -> {
                        quarantined++;
                        if (!dryRun) {
                            // E23 / E24: mark quarantined with original url/fileName/service untouched
                            store.updateRecordAddress(
                                row.ossId(),
                                null,
                                null,
                                AddressMigrationState.QUARANTINED,
                                outcome.noteOrQuarantineReason()
                            );
                        }
                    }
                }
            }
            if (page.size() < effectiveBatch) {
                break;
            }
        }

        return new MigrationRunReport(
            dryRun,
            batches,
            inspected,
            converted,
            external,
            quarantined,
            fallbackUsed,
            lastId,
            List.copyOf(richTextInventory)
        );
    }

    /**
     * Step 4: Full-table verification (never mere sampling): verifies {@code total == migrated + external + quarantined},
     * every migrated row has non-blank {@code storage_profile} and {@code object_key} that exist in storage and render
     * a valid dynamic URL, and reports whether the contract phase is eligible ({@code quarantined == 0 && pending == 0},
     * v_sketch §10 CoE thresholds &amp; §12.3 step 4).
     */
    public VerificationReport verifyAll(OssDynamicUrlService urlService) {
        Objects.requireNonNull(urlService, "urlService must not be null");
        Collection<OssAddressNormalizer.LegacyOssRecord> all = store.listAllRecords();
        int migrated = 0;
        int external = 0;
        int quarantined = 0;
        int pending = 0;
        List<Long> missingInStorage = new ArrayList<>();
        List<Long> urlMismatches = new ArrayList<>();

        for (OssAddressNormalizer.LegacyOssRecord r : all) {
            AddressMigrationState st = r.addressState() == null ? AddressMigrationState.PENDING : r.addressState();
            switch (st) {
                case MIGRATED -> {
                    migrated++;
                    if (r.storageProfile() == null || r.storageProfile().isBlank()
                        || r.objectKey() == null || r.objectKey().isBlank()) {
                        urlMismatches.add(r.ossId());
                        continue;
                    }
                    if (!storageExistenceVerifier.test(r.storageProfile(), r.objectKey())) {
                        missingInStorage.add(r.ossId());
                    }
                    String rendered = urlService.renderUrl(
                        r.tenantId(),
                        r.storageProfile(),
                        r.objectKey(),
                        r.service(),
                        r.url(),
                        st
                    );
                    if (rendered == null || rendered.isBlank() || !rendered.contains(r.objectKey())) {
                        urlMismatches.add(r.ossId());
                    }
                }
                case EXTERNAL -> external++;
                case QUARANTINED -> quarantined++;
                case PENDING -> pending++;
            }
        }

        int total = all.size();
        boolean accountingExact = total == (migrated + external + quarantined + pending);
        boolean contractEligible = accountingExact
            && pending == 0
            && quarantined == 0
            && missingInStorage.isEmpty()
            && urlMismatches.isEmpty();

        return new VerificationReport(
            accountingExact && missingInStorage.isEmpty() && urlMismatches.isEmpty(),
            contractEligible,
            total,
            migrated,
            external,
            quarantined,
            pending,
            List.copyOf(missingInStorage),
            List.copyOf(urlMismatches)
        );
    }

    /**
     * Step 6: Contract phase — clears managed legacy {@code sys_oss.url} values ONLY when {@code verifyAll} reports
     * 0 quarantined rows, 0 pending unmigrated rows, and 0 storage/URL discrepancies (v_sketch §10 &amp; §12.3 step 6).
     */
    public int executeContractPhase(OssDynamicUrlService urlService) {
        VerificationReport report = verifyAll(urlService);
        if (!report.contractEligible()) {
            throw new OssException(
                "Contract step blocked: quarantined=" + report.quarantinedRows()
                    + ", pending=" + report.unmigratedPendingRows()
                    + ", missingInStorage=" + report.missingInStorageOssIds().size()
                    + ", urlMismatches=" + report.urlMismatchOssIds().size()
            );
        }
        return store.clearManagedLegacyUrls();
    }
}
