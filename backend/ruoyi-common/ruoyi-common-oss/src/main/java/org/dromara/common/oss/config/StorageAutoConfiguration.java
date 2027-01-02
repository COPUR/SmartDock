package org.dromara.common.oss.config;

import lombok.extern.slf4j.Slf4j;
import org.dromara.common.oss.address.OssDynamicUrlService;
import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.capability.StorageProperties;
import org.dromara.common.oss.capability.StorageStartupCapabilityReporter;
import org.dromara.common.oss.profile.CredentialRefResolver;
import org.dromara.common.oss.profile.PublicOssReadRouter;
import org.dromara.common.oss.profile.StorageBindingDefinition;
import org.dromara.common.oss.profile.StorageBindingRegistry;
import org.dromara.common.oss.profile.StorageProfileDefinition;
import org.dromara.common.oss.profile.StorageProfileRegistry;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.util.List;

/**
 * Spring Boot auto-configuration for vendor-neutral storage capability registry, profile/binding registry,
 * public {@code /oss/} router, and startup validation (SMD-45 / SMD-51).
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
    public StorageBindingRegistry storageBindingRegistry(StorageProfileRegistry storageProfileRegistry) {
        return new StorageBindingRegistry(storageProfileRegistry);
    }

    @Bean
    @ConditionalOnMissingBean
    public PublicOssReadRouter publicOssReadRouter(StorageBindingRegistry storageBindingRegistry) {
        return new PublicOssReadRouter(storageBindingRegistry);
    }

    @Bean
    @ConditionalOnMissingBean
    public OssDynamicUrlService ossDynamicUrlService(
        StorageProfileRegistry storageProfileRegistry,
        StorageBindingRegistry storageBindingRegistry
    ) {
        return new OssDynamicUrlService(storageProfileRegistry, storageBindingRegistry);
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
