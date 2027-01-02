-- 2027-01-02 对象存储地址无关化与一次性 URL 归一化（SMD-53 / Storage Migration Card I / v_sketch §12.3）：
--   1. public.sys_oss 扩容（Expand 阶段，全部可空，存量读写无缝兼容）：
--        storage_profile   character varying(64)
--        object_key        character varying(1024)
--        address_state     character varying(20)
--        quarantine_reason character varying(500)
--      并将 public.sys_oss.url 放宽为可空（DROP NOT NULL），为观察期后 Contract 清空受管 URL 铺路；
--   2. 新增 public.sys_oss_address_mapping 回滚映射表（仅存脱敏后无预签名密钥参数的原始 URL 与 service，
--      雪花主键、带 tenant_id + del_flag、无外键）。
--
-- 覆盖清单（与 baseline/01_schema.sql、deploy/sql/initdb/01_schema.sql、08_migrations.sql、deploy/sql/verify-schema.sql 同步）：
--   可重复执行（ADD COLUMN IF NOT EXISTS / CREATE TABLE IF NOT EXISTS / CREATE INDEX IF NOT EXISTS）。

BEGIN;
SET LOCAL lock_timeout = '3s';

ALTER TABLE public.sys_oss
    ADD COLUMN IF NOT EXISTS storage_profile character varying(64),
    ADD COLUMN IF NOT EXISTS object_key character varying(1024),
    ADD COLUMN IF NOT EXISTS address_state character varying(20),
    ADD COLUMN IF NOT EXISTS quarantine_reason character varying(500);

ALTER TABLE public.sys_oss
    ALTER COLUMN url DROP NOT NULL;

CREATE INDEX IF NOT EXISTS idx_sys_oss_profile_key
    ON public.sys_oss USING btree (tenant_id, storage_profile, object_key);

CREATE TABLE IF NOT EXISTS public.sys_oss_address_mapping (
    id bigint NOT NULL,
    tenant_id character varying(20) DEFAULT '000000'::character varying NOT NULL,
    oss_id bigint NOT NULL,
    original_service character varying(20),
    sanitized_original_url character varying(500),
    resolved_profile character varying(64),
    resolved_object_key character varying(1024),
    resulting_state character varying(20) NOT NULL,
    del_flag character(1) DEFAULT '0'::bpchar NOT NULL,
    create_time timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_sys_oss_address_mapping PRIMARY KEY (id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_sys_oss_address_mapping_oss_id
    ON public.sys_oss_address_mapping USING btree (tenant_id, oss_id)
    WHERE del_flag = '0';

COMMENT ON COLUMN public.sys_oss.storage_profile IS '规范存储 Profile 名称（SMD-53 地址无关化；突破 service 20 字符限制）';
COMMENT ON COLUMN public.sys_oss.object_key IS '规范对象键（SMD-53 地址无关化；删除与读取仅按 profile + key 寻址）';
COMMENT ON COLUMN public.sys_oss.address_state IS '地址迁移状态：PENDING / MIGRATED / EXTERNAL / QUARANTINED（SMD-53）';
COMMENT ON COLUMN public.sys_oss.quarantine_reason IS '地址隔离原因（E23 未知/歧义前缀或 E24 url 与 file_name 冲突，解决前拒绝删除）';
COMMENT ON TABLE public.sys_oss_address_mapping IS '对象存储地址归一化观察期回滚映射表（SMD-53）：不存预签名密钥查询参数';

COMMIT;
