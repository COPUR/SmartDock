package org.dromara.common.oss.config;

import org.dromara.common.oss.capability.StorageCapabilityRegistry;
import org.dromara.common.oss.capability.StorageProperties;
import org.dromara.common.oss.capability.StorageStartupCapabilityReporter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Spring Boot auto-configuration for vendor-neutral storage capability registry and startup reporting.
 */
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
    public StorageStartupCapabilityReporter storageStartupCapabilityReporter(
        StorageProperties storageProperties,
        StorageCapabilityRegistry storageCapabilityRegistry
    ) {
        return new StorageStartupCapabilityReporter(storageProperties, storageCapabilityRegistry);
    }
}
