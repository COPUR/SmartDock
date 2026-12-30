[中文](PULL_REQUEST_TEMPLATE.zh-CN.md) | **English** | [Türkçe](PULL_REQUEST_TEMPLATE.tr.md)

## Related Issue
Closes #

## What Changed / Why
<!-- Current problem → change → resulting behavior; explain it in one paragraph, no play-by-play -->

## How It Was Verified (only include what was actually run)
- [ ] Backend: `cd backend && mvn test -DskipTests=false -P local`
- [ ] Frontend: `cd frontend && npm test && npm run build:prod`
- [ ] Live verification: Account → Page → Steps → Expected result
- [ ] UI changes: Attach before / after screenshots
- [ ] Statistics changes: Include calculation criteria and numbers

## Type and Impact Scope
- [ ] feat [ ] fix [ ] docs [ ] refactor [ ] perf [ ] chore
- Impact: Frontend / Backend / Database / Configuration / Assistant / Profile / Analytics
- Breaking changes: None / Yes (describe migration path)

## Checklist
- [ ] Commit messages follow Conventional Commits
- [ ] Contains only files for this task (no `git add -A`)
- [ ] No secrets / intranet addresses / real personal names (logs and screenshots redacted)
- [ ] Table schema changes synced to baseline + migration
- [ ] Primarily AI-generated code has been reviewed line by line and noted in the description
