package org.dromara.test.arch;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Hexagonal object storage architecture guard for SMD-51 (Storage Migration Card G).
 */
@Tag("local")
class StorageHexagonalArchitectureTest {

    private static final String OBJECT_STORAGE_PORT = "org.dromara.common.oss.port.ObjectStoragePort";
    private static final String OSS_CLIENT = "org.dromara.common.oss.core.OssClient";
    private static final String SYS_OSS_SERVICE_IMPL = "org.dromara.system.service.impl.SysOssServiceImpl";
    private static final String OSS_TEXT_EXTRACTOR = "com.smartdock.assistant.support.OssTextExtractor";

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importProductionClasses() {
        productionClasses = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("org.dromara", "com.smartdock");
    }

    @Test
    void domainAndServiceMustNotDependOnAwsSdk() {
        ArchRule rule = noClasses()
            .that().resideInAnyPackage("..domain..", "..service..")
            .should().dependOnClassesThat().resideInAPackage("software.amazon.awssdk..")
            .because("Hexagonal storage isolation forbids AWS SDK types in domain and service layers");

        rule.check(productionClasses);
    }

    @Test
    void onlyS3AdapterPackageMayDependOnAwsSdk() {
        ArchRule rule = noClasses()
            .that().resideInAnyPackage("org.dromara..", "com.smartdock..")
            .and().resideOutsideOfPackage("org.dromara.common.oss.adapter.s3..")
            .should().dependOnClassesThat().resideInAPackage("software.amazon.awssdk..")
            .because("software.amazon.awssdk must remain confined to org.dromara.common.oss.adapter.s3");

        rule.check(productionClasses);
    }

    @Test
    void noProductionClassMayDependOnMinioSdk() {
        ArchRule rule = noClasses()
            .that().resideInAnyPackage("org.dromara..", "com.smartdock..")
            .should().dependOnClassesThat().resideInAPackage("io.minio..")
            .because("SmartDock object storage must stay vendor-neutral without io.minio SDK");

        rule.check(productionClasses);
    }

    @Test
    void existingCallersMustUseObjectStoragePortInsteadOfOssClient() {
        assertCallerUsesPortOnly(SYS_OSS_SERVICE_IMPL);
        assertCallerUsesPortOnly(OSS_TEXT_EXTRACTOR);
    }

    private static void assertCallerUsesPortOnly(String callerClassName) {
        JavaClass caller = productionClasses.get(callerClassName);
        Set<String> dependencyNames = caller.getDirectDependenciesFromSelf().stream()
            .map(dep -> dep.getTargetClass().getName())
            .collect(Collectors.toSet());

        assertThat(dependencyNames)
            .as("%s must depend on ObjectStoragePort", callerClassName)
            .contains(OBJECT_STORAGE_PORT);
        assertThat(dependencyNames)
            .as("%s must not depend directly on OssClient", callerClassName)
            .doesNotContain(OSS_CLIENT);
    }
}
