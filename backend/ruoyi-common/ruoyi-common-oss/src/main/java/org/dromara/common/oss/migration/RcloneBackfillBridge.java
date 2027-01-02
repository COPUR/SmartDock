package org.dromara.common.oss.migration;

import org.dromara.common.oss.exception.OssObjectNotFoundException;
import org.dromara.common.oss.port.ObjectRef;
import org.dromara.common.oss.port.ObjectStoragePort;
import org.dromara.common.oss.port.ObjectStream;
import org.dromara.common.oss.port.PutObjectCommand;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Non-destructive {@code rclone copy --ignore-existing --checksum} bridge for background backfill while a
 * {@link MigratingObjectStorage} decorator is active (v_sketch §12.2.4, Exception E21 / SMD-52).
 *
 * <p>Unlike maintenance-window {@code rclone sync} (owned by Card E / SMD-49 in {@code scripts/storage_migration_e.py}),
 * live-traffic backfill MUST NEVER use {@code rclone sync} (which could delete newly dual-written objects) and MUST
 * include {@code --ignore-existing} so external copy passes cannot clobber concurrent live writes.</p>
 */
public interface RcloneBackfillBridge {

    String PINNED_RCLONE_IMAGE =
        "rclone/rclone:1.69.1@sha256:07731a6bb8beac6bfacbd525e04ffdc7fc5fb696303d8e2badff8d9fc2d9ff9e";

    default List<String> buildCopyIgnoreExistingCommandPlan(
        String sourceRemote,
        String targetRemote,
        int transfers
    ) {
        int bounded = Math.max(1, Math.min(transfers, 64));
        return List.of(
            "rclone",
            "copy",
            sourceRemote,
            targetRemote,
            "--ignore-existing",
            "--checksum",
            "--transfers",
            Integer.toString(bounded),
            "--fast-list",
            "--metadata"
        );
    }

    /**
     * Copies only missing keys from {@code oldPort} to {@code newPort} (matching {@code rclone copy --ignore-existing}),
     * leaving journal reconciliation, tombstone enforcement, and SHA-256 verification to {@link MigratingObjectStorage}.
     */
    void copyMissingKeys(
        ObjectStoragePort oldPort,
        String oldProfileName,
        ObjectStoragePort newPort,
        String newProfileName,
        List<String> candidateKeys
    );

    static RcloneBackfillBridge defaultBridge() {
        return (oldPort, oldProfileName, newPort, newProfileName, candidateKeys) -> {
            for (String key : candidateKeys) {
                if (newPort.exists(ObjectRef.of(newProfileName, key))) {
                    continue;
                }
                try (ObjectStream src = oldPort.get(ObjectRef.of(oldProfileName, key))) {
                    byte[] bytes = src.readAllBytes();
                    Map<String, String> meta = MetadataAwareObjectStream.extractMetadata(src);
                    newPort.put(PutObjectCommand.fromBytes(
                        ObjectRef.of(newProfileName, key),
                        bytes,
                        src.contentType(),
                        meta
                    ));
                } catch (OssObjectNotFoundException ignored) {
                    // Key vanished concurrently; journal reconciliation handles it
                } catch (IOException e) {
                    throw new IllegalStateException("rclone backfill copy failed on key '" + key + "': " + e.getMessage(), e);
                }
            }
        };
    }
}
