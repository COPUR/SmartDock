package org.dromara.system.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import org.dromara.common.tenant.core.TenantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * OSS对象存储对象
 *
 * @author Lion Li
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_oss")
public class SysOss extends TenantEntity {

    /**
     * 对象存储主键
     */
    @TableId(value = "oss_id")
    private Long ossId;

    /**
     * 文件名
     */
    private String fileName;

    /**
     * 原名
     */
    private String originalName;

    /**
     * 文件后缀名
     */
    private String fileSuffix;

    /**
     * URL地址（兼容过渡字段；规范地址为 storageProfile + objectKey，SMD-53）
     */
    private String url;

    /**
     * 扩展字段
     */
    private String ext1;

    /**
     * 服务商（20 字符旧别名兼容列；新 Profile 名写入 storageProfile）
     */
    private String service;

    /**
     * 规范存储 Profile 名称（varchar 64，v_sketch §12.3 / SMD-53）
     */
    private String storageProfile;

    /**
     * 规范对象键（varchar 1024，v_sketch §12.3 / SMD-53）
     */
    private String objectKey;

    /**
     * 地址迁移状态：PENDING / MIGRATED / EXTERNAL / QUARANTINED（SMD-53）
     */
    private String addressState;

    /**
     * 地址隔离原因（E23 / E24 冲突或未知前缀时记录原因，未解决前拒绝删除）
     */
    private String quarantineReason;

}
