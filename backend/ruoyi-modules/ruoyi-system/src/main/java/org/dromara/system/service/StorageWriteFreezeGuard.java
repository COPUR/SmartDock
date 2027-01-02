package org.dromara.system.service;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * 对象存储维护写冻结守卫（SMD-49 / Storage Migration Card E）：
 * 在存储数据迁移进入「短时写冻结 + 最终增量同步 + 切流校验」窗口时，
 * 拒绝一切新增上传与删除写入（fail-closed），读/下载/预览保持可用，切流或回滚完成后立即放开。
 */
@Component
@RequiredArgsConstructor
public class StorageWriteFreezeGuard {

    public static final String PROPERTY_KEY = "smartdock.storage.write-freeze";
    public static final String ENV_KEY = "SMARTDOCK_STORAGE_WRITE_FREEZE";

    private final Environment environment;

    public boolean isWriteFrozen() {
        String sysVal = System.getProperty(PROPERTY_KEY);
        if (sysVal != null && !sysVal.isBlank()) {
            return isTruthy(sysVal);
        }
        String envVal = environment != null ? environment.getProperty(PROPERTY_KEY) : null;
        if (envVal != null && !envVal.isBlank()) {
            return isTruthy(envVal);
        }
        return isTruthy(System.getenv(ENV_KEY));
    }

    public void assertWritable(String operation) {
        if (isWriteFrozen()) {
            throw new ServiceException(
                "对象存储正处于迁移维护写冻结窗口，暂不可执行写操作(" + operation + ")，请稍后重试"
            );
        }
    }

    private static boolean isTruthy(String raw) {
        if (raw == null) {
            return false;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return "true".equals(normalized)
            || "1".equals(normalized)
            || "yes".equals(normalized)
            || "on".equals(normalized);
    }
}
