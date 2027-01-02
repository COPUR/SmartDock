#!/usr/bin/env bash
# SmartDock 对象存储数据迁移运维编排脚本（SMD-49 / Storage Migration Card E）
#
# 覆盖完整八步迁移闭环（详见 docs/storage-migration/v_draft_e_data_migration_runbook.md）：
#   1) initial-sync      在线初量同步（rclone sync --checksum，业务保持可写）
#   2) incremental-sync  切流前在线增量追平（rclone sync --checksum）
#   3) write-freeze      开启/解除短时写冻结（SMARTDOCK_STORAGE_WRITE_FREEZE=true|false）
#   4) final-sync        写冻结窗口内的最终增量同步（未冻结直接拒绝）
#   5) verify            五重校验（rclone check --checksum / 对象数与总字节 / sys_oss 对账 / 抽样 SHA-256 / 6 项应用冒烟）
#   6) cutover           零差异通过后切换 sys_oss_config.endpoint + 清 Redis 缓存 + 切换 nginx /oss/ upstream + 解除写冻结
#   7) observation       ≥7 天源桶只读观察期（生成只读桶策略与最早下线时间，严禁提前删源数据）
#   8) rollback          观察期内一键回滚（短时写冻结 -> rclone copy --checksum 回拷切流后新对象 -> 校验 -> 切回源端并清缓存）
#
# 安全红线：
#   - 任何访问密钥只写权限 0600 的临时文件或读取 deploy/.env，绝不拼进命令行参数或打印到日志。
#   - 容器化 rclone 镜像固定 SHA-256 digest：
#     rclone/rclone:1.69.1@sha256:07731a6bb8beac6bfacbd525e04ffdc7fc5fb696303d8e2badff8d9fc2d9ff9e
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEPLOY_DIR="${DEPLOY_DIR:-$(cd "$SCRIPT_DIR/.." && pwd)}"
ROOT_DIR="${ROOT_DIR:-$(cd "$DEPLOY_DIR/.." && pwd)}"
ENGINE_PY="$ROOT_DIR/scripts/storage_migration_e.py"
RCLONE_IMAGE="${RCLONE_IMAGE:-rclone/rclone:1.69.1@sha256:07731a6bb8beac6bfacbd525e04ffdc7fc5fb696303d8e2badff8d9fc2d9ff9e}"

usage() {
  cat <<'EOF'
Usage:
  bash deploy/scripts/migrate-storage.sh <subcommand> [options]

Subcommands:
  initial-sync      Run initial online sync (writes open, checksum verified)
  incremental-sync  Run pre-cutover incremental delta sync (writes open)
  write-freeze      Toggle short write freeze (--enable | --disable)
  final-sync        Run final delta sync under active write freeze
  verify            Execute five-fold verification (checksums, count/size, sys_oss keys, sample SHA-256, smoke)
  cutover           Cut over sys_oss_config endpoint, clear Redis OSS caches, switch nginx /oss/ upstream
  observation       Enter >= 7-day read-only source observation window
  rollback          Copy post-cutover target writes back to source, verify checksums, and restore source routing

 helper Commands (for live Docker Compose stack):
  export-sys-oss-keys [--out state/storage-migration/sys_oss_keys.txt]
  apply-cutover-db-cache [--sql-file state/storage-migration/cutover.sql]

All subcommands forward directly to scripts/storage_migration_e.py for deterministic JSON state & verification artifacts.
EOF
}

if [ "${1:-}" = "" ] || [ "${1:-}" = "-h" ] || [ "${1:-}" = "--help" ]; then
  usage
  exit 0
fi

# shellcheck source=./lib.sh
source "$SCRIPT_DIR/lib.sh"

SUBCMD="$1"
shift

case "$SUBCMD" in
  export-sys-oss-keys)
    OUT_FILE="${1:-$DEPLOY_DIR/state/storage-migration/sys_oss_keys.txt}"
    mkdir -p "$(dirname "$OUT_FILE")"
    require_docker
    docker exec smartdock-postgres psql -U postgres -d smartdock -tAc \
      "SELECT COALESCE(NULLIF(file_name, ''), url) FROM public.sys_oss ORDER BY oss_id ASC;" > "$OUT_FILE"
    log "Exported $(wc -l < "$OUT_FILE" | tr -d ' ') sys_oss object keys to $OUT_FILE"
    ;;

  apply-cutover-db-cache)
    SQL_FILE="${1:-$DEPLOY_DIR/state/storage-migration/cutover.sql}"
    [ -f "$SQL_FILE" ] || die "Missing SQL file: $SQL_FILE"
    require_docker
    load_env
    docker exec -i smartdock-postgres psql -U postgres -d smartdock -v ON_ERROR_STOP=1 < "$SQL_FILE"
    docker exec smartdock-redis sh -eu -c '
      REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --no-auth-warning DEL global:sys_oss:default_config >/dev/null
      for k in $(REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --no-auth-warning --scan --pattern "global:sys_oss_config*"); do
        REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --no-auth-warning DEL "$k" >/dev/null
      done
    '
    docker exec smartdock-frontend nginx -s reload
    log "Applied sys_oss_config SQL, cleared Redis OSS caches, and reloaded nginx /oss/ upstream (rclone=${RCLONE_IMAGE})"
    ;;

  initial-sync|incremental-sync|write-freeze|final-sync|verify|cutover|observation|rollback)
    require_cmd python3
    exec python3 "$ENGINE_PY" "$SUBCMD" "$@"
    ;;

  *)
    die "Unknown subcommand: $SUBCMD (use --help for usage)"
    ;;
esac
