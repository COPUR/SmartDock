package org.dromara.common.oss.capability;

import lombok.extern.slf4j.Slf4j;
import org.dromara.common.oss.port.StorageCapability;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Reports active storage backend capabilities on startup, emitting WARN logs for unsupported optional
 * capabilities and failing fast when a required capability is missing.
 */
@Slf4j
public class StorageStartupCapabilityReporter implements ApplicationRunner {

    private final StorageProperties properties;
    private final StorageCapabilityRegistry registry;
    private final AtomicReference<StorageCapabilityRegistry.CapabilityReport> lastReport = new AtomicReference<>();

    public StorageStartupCapabilityReporter(
        StorageProperties properties,
        StorageCapabilityRegistry registry
    ) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isStartupReportEnabled()) {
            log.debug("Storage startup capability report is disabled by configuration");
            return;
        }
        reportStartup();
    }

    /**
     * Evaluates backend capabilities and records the startup capability report.
     */
    public StorageCapabilityRegistry.CapabilityReport reportStartup() {
        StorageBackendType backend = properties.resolveBackendType();
        Set<StorageCapability> required = properties.parseRequiredCapabilities();
        StorageCapabilityRegistry.CapabilityReport report = registry.validateRequired(backend, required);
        lastReport.set(report);

        String supportedList = report.capabilities().supported().stream()
            .map(StorageCapability::capabilityName)
            .sorted()
            .collect(Collectors.joining(", "));
        log.info(
            "Storage backend initialized: backend={}, composeProfile={}, footprint={}, publicReadMode={}, pathStyle={}, supportedCapabilities=[{}]",
            backend.id(),
            report.profile().composeProfile(),
            report.profile().operationalFootprint(),
            report.profile().publicBucketReadMode(),
            properties.resolvePathStyle(),
            supportedList
        );
        for (String warning : report.warnings()) {
            log.warn(warning);
        }
        return report;
    }

    public Optional<StorageCapabilityRegistry.CapabilityReport> lastReport() {
        return Optional.ofNullable(lastReport.get());
    }
}
