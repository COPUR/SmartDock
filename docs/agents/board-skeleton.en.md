[中文](board-skeleton.md) | **English** | [Türkçe](board-skeleton.tr.md)

# Decision Page HTML Skeleton (Copy As-Is)

> Extracted in full from Hard Rule 10 of the main `AGENTS.md` file (2026-12-14) with content and specifications unchanged; the two rules "pass all gates" and "draw diagrams with a real graphing library" remain in the main file.

`<header class="top">` contains kick (version/date/not started) + h1 + lede + badges → 01 See What It Actually Changes (two-column before/after) → 02 Two Worlds / Difference Table → 03 Explicit Out-of-Scope List → 04 Clickable Question Checklist (`#q0..#qN` anchors + cards) → 05 Question-by-Question (per question: `.qsub` intro + per option: `.opt`/`.oth`+`.tag`+`.why`+`.risk` + option screenshot) → 06 Execution Workflow (STEP, with verification method per step) → 07 Engineering Breakdown Table → 08 Reference Repository Comparison Table → 09 Source Code Basis in This Repository → 10 Revision History → `<footer>` reply string.

All images must use `<a class="shot" href="assets-…/x.png" target="_blank"><img …></a>` (clickable to open the full-size original), with captions formatted as "Number · Name | What Differs".
