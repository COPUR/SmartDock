-- 2027-01-02 对象存储按桶临时迁移端口（SMD-52 / Storage Migration Card H / v_sketch §12.2）：
--   新增 4 张多租户表支撑 MigratingObjectStorage 双写日志、单调世代与删除墓碑、操作幂等与异步修复队列：
--     1. public.storage_migration_bucket       — 按租户与逻辑桶的迁移状态机、方向（forward/rollback）、epoch 与回填游标
--     2. public.storage_migration_generation   — 按 (tenant_id, logical_bucket, object_key) 的单调世代号与删除墓碑
--     3. public.storage_migration_operation    — 按 (tenant_id, logical_bucket, operation_id) 的幂等写删操作记录
--     4. public.storage_migration_repair       — secondary 写入/删除失败的指数退避修复队列
--
-- 覆盖清单（与 baseline/01_schema.sql、deploy/sql/initdb/01_schema.sql、08_migrations.sql、deploy/sql/verify-schema.sql 同步）：
--   无外键、无自增（应用层 ASSIGN_ID 雪花主键）、全带 tenant_id + del_flag；
--   可重复执行（CREATE TABLE IF NOT EXISTS / CREATE UNIQUE INDEX IF NOT EXISTS / CREATE INDEX IF NOT EXISTS）。

BEGIN;
SET LOCAL lock_timeout = '3s';

CREATE TABLE IF NOT EXISTS public.storage_migration_bucket (
    id bigint NOT NULL,
    tenant_id character varying(20) DEFAULT '000000'::character varying NOT NULL,
    logical_bucket character varying(64) NOT NULL,
    old_profile_name character varying(64) NOT NULL,
    new_profile_name character varying(64) NOT NULL,
    migration_state character varying(32) NOT NULL,
    direction character varying(16) DEFAULT 'forward'::character varying NOT NULL,
    epoch bigint DEFAULT 1 NOT NULL,
    backfill_checkpoint_key character varying(1024),
    cutover_at timestamp with time zone,
    observation_ends_at timestamp with time zone,
    del_flag character(1) DEFAULT '0'::bpchar NOT NULL,
    create_dept bigint,
    create_by bigint,
    create_time timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    update_by bigint,
    update_time timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_storage_migration_bucket PRIMARY KEY (id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_storage_migration_bucket_tenant_bucket
    ON public.storage_migration_bucket USING btree (tenant_id, logical_bucket)
    WHERE del_flag = '0';

CREATE TABLE IF NOT EXISTS public.storage_migration_generation (
    id bigint NOT NULL,
    tenant_id character varying(20) DEFAULT '000000'::character varying NOT NULL,
    logical_bucket character varying(64) NOT NULL,
    object_key character varying(1024) NOT NULL,
    generation bigint NOT NULL,
    tombstone boolean DEFAULT false NOT NULL,
    sha256_hex character varying(64),
    content_length bigint DEFAULT 0 NOT NULL,
    content_type character varying(255),
    metadata_json jsonb DEFAULT '{}'::jsonb NOT NULL,
    present_on_old boolean DEFAULT false NOT NULL,
    present_on_new boolean DEFAULT false NOT NULL,
    del_flag character(1) DEFAULT '0'::bpchar NOT NULL,
    create_time timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    update_time timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_storage_migration_generation PRIMARY KEY (id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_storage_migration_gen_tenant_bucket_key
    ON public.storage_migration_generation USING btree (tenant_id, logical_bucket, object_key)
    WHERE del_flag = '0';

CREATE TABLE IF NOT EXISTS public.storage_migration_operation (
    id bigint NOT NULL,
    tenant_id character varying(20) DEFAULT '000000'::character varying NOT NULL,
    logical_bucket character varying(64) NOT NULL,
    operation_id character varying(128) NOT NULL,
    object_key character varying(1024) NOT NULL,
    operation_type character varying(16) NOT NULL,
    generation bigint NOT NULL,
    sha256_hex character varying(64),
    content_length bigint DEFAULT 0 NOT NULL,
    content_type character varying(255),
    metadata_json jsonb DEFAULT '{}'::jsonb NOT NULL,
    status character varying(32) NOT NULL,
    error_detail character varying(1024),
    del_flag character(1) DEFAULT '0'::bpchar NOT NULL,
    create_time timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    update_time timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_storage_migration_operation PRIMARY KEY (id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_storage_migration_op_tenant_bucket_opid
    ON public.storage_migration_operation USING btree (tenant_id, logical_bucket, operation_id)
    WHERE del_flag = '0';

CREATE TABLE IF NOT EXISTS public.storage_migration_repair (
    id bigint NOT NULL,
    tenant_id character varying(20) DEFAULT '000000'::character varying NOT NULL,
    logical_bucket character varying(64) NOT NULL,
    object_key character varying(1024) NOT NULL,
    operation_type character varying(16) NOT NULL,
    generation bigint NOT NULL,
    target_side character varying(16) NOT NULL,
    sha256_hex character varying(64),
    attempts integer DEFAULT 1 NOT NULL,
    next_attempt_at timestamp with time zone NOT NULL,
    status character varying(32) DEFAULT 'PENDING'::character varying NOT NULL,
    last_error character varying(1024),
    del_flag character(1) DEFAULT '0'::bpchar NOT NULL,
    create_time timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    update_time timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_storage_migration_repair PRIMARY KEY (id)
);

CREATE INDEX IF NOT EXISTS idx_storage_migration_repair_due
    ON public.storage_migration_repair USING btree (tenant_id, logical_bucket, status, next_attempt_at)
    WHERE del_flag = '0';

COMMENT ON TABLE public.storage_migration_bucket IS '对象存储按桶临时迁移运行态（SMD-52）：记录每个租户逻辑桶的迁移状态、方向、epoch 与回填游标';
COMMENT ON TABLE public.storage_migration_generation IS '对象存储迁移世代与墓碑账本（SMD-52）：保证单调世代与删除墓碑不复活已删对象';
COMMENT ON TABLE public.storage_migration_operation IS '对象存储迁移操作幂等账本（SMD-52）：按 operation_id 去重并拦截同号异内容冲突';
COMMENT ON TABLE public.storage_migration_repair IS '对象存储双写异步修复队列（SMD-52）：指数退避重试 secondary 失败并在排空前阻断切流';

COMMIT;
