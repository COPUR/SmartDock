**中文** | [English](v2-0-0-i18n-release.en.md) | [Türkçe](v2-0-0-i18n-release.tr.md)

# SmartDock `v2.0.0-i18n` 三语版本收敛与标签发布规程 (`SMD-43`)

- **追溯标识**：`SMD-43` / `UC-SMD-07` / `SMD-FS-09` / `SMD-F24`
- **发布版本与 Git 标签**：`2.0.0-i18n` / `v2.0.0-i18n`（目标主干：`master`）
- **自动化校验与产物构建器**：`scripts/check_v2_release.py`（已接入 `scripts/ci_gate.py`）

---

## 1. 版本号唯一真源与跨栈同步清单

为避免多语言与数据底座升级后各子系统版本号漂移，`scripts/check_v2_release.py` 在每次 PR CI 中强制对齐以下清单为 `2.0.0-i18n`：

| 位置 | 字段 / 用途 | 目标值 |
|---|---|---|
| `VERSION` | 仓库根单一语义化版本真源 | `2.0.0-i18n` |
| `backend/pom.xml` | Maven 多模块反应堆 `<revision>` | `2.0.0-i18n` |
| `backend/ruoyi-common/ruoyi-common-bom/pom.xml` | 公共 BOM `<revision>` | `2.0.0-i18n` |
| `backend/ruoyi-admin/src/main/resources/application.yml` | `smartdock.market.app-version` 扩展市场兼容基线 | `2.0.0-i18n` |
| `frontend/package.json` | 前端工程包 `version` | `2.0.0-i18n` |
| `deploy/scripts/package.sh` | 交付包默认 `TAG`（读取 `VERSION`） | `v2.0.0-i18n` |

---

## 2. 三语更新日志六大必审维度

根目录 `CHANGELOG.md` (`zh-CN`)、`CHANGELOG.en.md` (`en-US`) 与 `CHANGELOG.tr.md` (`tr-TR`) 必须同时覆盖：

1. **多语言支持**（`zh-CN` / `en-US` / `tr-TR` 全界面、后端消息束与三语文档门禁）；
2. **安全修复与供应链加固**（启动期密钥与 JWT fail-closed 校验、`@sha256:` 容器摘要钉死、GitHub Actions 40 位 SHA 钉死、零白名单 `gitleaks`）；
3. **正确性与幂等保障**（HITL 写前确认、`eventUid` 与 `@RepeatSubmit` 幂等、双轨计费利润护栏、专家团 `plan_json` 缺行对账）；
4. **沙箱加固**（默认关闭、本地 Docker 断网只读非 root 路线与 OpenSandbox 无 `docker.sock` HTTP 服务路线）；
5. **可观测性与质量门禁**（虚拟线程 `traceId` MDC 传播、工具步与积分明细、`>=85%` 覆盖率门禁）；
6. **LTS 与数据底座升级**（Java 21 LTS、Spring Boot 3.5.14、PostgreSQL 18、Redis 8 + Redisson 3.52.0、Vue 3.5.30）。

---

## 3. GitHub 标签与 Release 发布步骤（合入主干后由发布门禁执行）

PR 合入 `master` 且全部 CI 门禁通过后，按以下确定性步骤生成发布包并创建附注标签与 GitHub Release（PR 阶段严禁提前推标签）：

```bash
# 1. 本地门禁复核与三语合并 Release Notes 产物包生成
python3 scripts/check_v2_release.py --write-release-bundle deploy/release/v2.0.0-i18n-github

# 2. 在最新已合入的 master 提交上创建附注标签并推送
git checkout master && git pull --ff-only
git tag -a v2.0.0-i18n -m "SmartDock v2.0.0-i18n"
git push origin v2.0.0-i18n

# 3. 校验远端标签并发布三语 GitHub Release
gh release create v2.0.0-i18n \
  --verify-tag \
  --title "SmartDock v2.0.0-i18n" \
  --notes-file deploy/release/v2.0.0-i18n-github/RELEASE_NOTES_v2.0.0-i18n.md
```
