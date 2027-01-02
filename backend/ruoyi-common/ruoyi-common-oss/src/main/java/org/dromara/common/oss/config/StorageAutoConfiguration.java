package org.dromara.common.oss.config;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.capability.StorageProperties;
import org.dromara.common.oss.capability.StorageStartupCapabilityReporter;
import org.dromara.common.oss.migration.BucketMigrationPortManager;
import org.dromara.common.oss.migration.InMemoryStorageMigrationJournal;
import org.dromara.common.oss.migration.StorageMigrationJournal;
import org.dromara.common.oss.migration.StorageMigrationTelemetry;
import org.dromara.common.oss.profile.CredentialRefResolver;
import org.dromara.common.oss.profile.PublicOssReadRouter;
import org.dromara.common.oss.profile.StorageBindingDefinition;
import org.dromara.common.oss.profile.StorageBindingRegistry;
import org.dromara.common.oss.profile.StorageProfileDefinition;
import org.dromara.common.oss.profile.StorageProfileRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.util.List;

/**
 * Spring Boot auto-configuration for vendor-neutral storage capability registry, profile/binding registry,
 * temporary per-bucket migration port manager, public {@code /oss/} router, and startup validation
 * (SMD-45 / SMD-51 / SMD-52).
 */
@Slf4j
@AutoConfiguration
@EnableConfigurationProperties(StorageProperties.class)
public class StorageAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public StorageCapabilityRegistry storageCapabilityRegistry() {
        return new StorageCapabilityRegistry();
    }

    @Bean
    @ConditionalOnMissingBean
    public CredentialRefResolver credentialRefResolver() {
        return new CredentialRefResolver();
    }

    @Bean
    @ConditionalOnMissingBean
    public StorageProfileRegistry storageProfileRegistry(
        StorageCapabilityRegistry storageCapabilityRegistry,
        CredentialRefResolver credentialRefResolver
    ) {
        return new StorageProfileRegistry(storageCapabilityRegistry, credentialRefResolver);
    }

    @Bean
    @ConditionalOnMissingBean
    public StorageMigrationJournal storageMigrationJournal() {
        return new InMemoryStorageMigrationJournal();
    }

    @Bean
    @ConditionalOnMissingBean
    public StorageMigrationTelemetry storageMigrationTelemetry(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        MeterRegistry registry = meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new);
        return new StorageMigrationTelemetry(registry);
    }

    @Bean
    @ConditionalOnMissingBean
    public BucketMigrationPortManager bucketMigrationPortManager(
        StorageProfileRegistry storageProfileRegistry,
        StorageMigrationJournal storageMigrationJournal,
        StorageMigrationTelemetry storageMigrationTelemetry
    ) {
        return new BucketMigrationPortManager(
            storageProfileRegistry,
            storageMigrationJournal,
            storageMigrationTelemetry
        );
    }

    public StorageBindingRegistry storageBindingRegistry(StorageProfileRegistry storageProfileRegistry) {
        return new StorageBindingRegistry(storageProfileRegistry);
    }

    @Bean
    @ConditionalOnMissingBean
    public StorageBindingRegistry storageBindingRegistry(
        StorageProfileRegistry storageProfileRegistry,
        BucketMigrationPortManager bucketMigrationPortManager
    ) {
        return new StorageBindingRegistry(storageProfileRegistry, bucketMigrationPortManager);
    }

    @Bean
    @ConditionalOnMissingBean
    public PublicOssReadRouter publicOssReadRouter(StorageBindingRegistry storageBindingRegistry) {
        return new PublicOssReadRouter(storageBindingRegistry);
    }

    @Bean
    @ConditionalOnMissingBean
    public StorageStartupCapabilityReporter storageStartupCapabilityReporter(
        StorageProperties storageProperties,
        StorageCapabilityRegistry storageCapabilityRegistry
    ) {
        return new StorageStartupCapabilityReporter(storageProperties, storageCapabilityRegistry);
    }

    @Bean
    public ApplicationRunner storageProfileRegistryStartupValidator(
        StorageProperties storageProperties,
        StorageProfileRegistry storageProfileRegistry
    ) {
        return args -> {
            if (storageProperties.getProfiles() != null && !storageProperties.getProfiles().isEmpty()) {
                List<StorageProfileDefinition> profiles = storageProperties.toProfileDefinitions();
                List<StorageBindingDefinition> bindings = storageProperties.toBindingDefinitions();
                if (storageProperties.getBackend() != null && !storageProperties.getBackend().isBlank()) {
                    log.warn(
                        "Explicit smartdock.storage.profiles registry is active ({} profile(s)); "
                            + "profile registry takes precedence over global smartdock.storage.backend='{}'",
                        profiles.size(),
                        storageProperties.getBackend()
                    );
                }
                storageProfileRegistry.applySnapshot(profiles, bindings);
            }
        };
    }
}
