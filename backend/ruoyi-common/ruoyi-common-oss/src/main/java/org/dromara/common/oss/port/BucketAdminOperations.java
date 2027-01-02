package org.dromara.common.oss.port;

import java.util.Optional;

/**
 * Vendor-neutral bucket administration SPI used by bootstrap without vendor CLI tools such as {@code mc}.
 */
public interface BucketAdminOperations {

    boolean bucketExists(String bucketName);

    void createBucket(String bucketName);

    Optional<String> getBucketPolicy(String bucketName);

    void putBucketPolicy(String bucketName, String policyJson);
}
