# AI Pulse（AI 脉搏）设计文档

日期：2026-12-09
状态：已确认
目标仓库：`Henanshuaibi/AIPulse`（本地路径 `/root/AIPulse`）
包名：`cn.aipulse.app`

---

## 1. 背景与目标（Intent & Why）

用户平时高度关注 AI 动态，日常主力模型固定使用 Gemini，短期内不打算频繁切换主力模型。因此本软件的核心定位为：

1. **首要日常习惯（首页）**：每天打开手机顺畅浏览 **每日 AI 快报**，聚合中文 AI 日报/快讯与海外 AI 社区/X（Twitter）热议聚合源；英文快报**默认保留英文原文**，并提供**按需一键机翻成中文 / 切回原文**的能力。
2. **次要核心需求（第二页）**：将**多个主流 AI 智能榜单结合起来看**（AA 榜 + LMArena + LiveBench + SWE-bench），对齐同一模型在不同榜单上的表现，一眼看清各家模型在综合智能、人类体感、客观推理与真实工程编程上的强弱格局。

---

## 2. 目标、非目标与底线

### Goals
- **首页「每日快报」**：聚合实测可用的中文 AI 源、X/社区聚合源与海外英文 AI 日报/大厂官方博客；支持分类筛选、搜索、已读置灰、站内阅读详情与浏览器打开原文。
- **英文原文 + 可选机翻**：英文条目默认展示英文原文，每条卡片和阅读页提供独立「译/原」切换，顶部栏提供全局快捷切换；全程零 API Key。
- **第二页「综合榜单」**：融合 **Artificial Analysis（AA 榜）**、**LMArena（人类盲测）**、**LiveBench（防刷题客观榜）**、**SWE-bench Verified（真实编程）**；提供综合总榜、单榜视图与 4 榜对比详情页。
- **云端定时抓取 + 零重装维护**：GitHub Actions 每 3 小时在海外服务器定时抓取并发布至孤儿 `data` 分支（配合 GitHub Pages），上游改版只改脚本无需重装 APK。
- **轻量原生安卓 APK**：沿用 `aapt2 + javac + D8 + zipalign + apksigner` 零 Gradle 构建方案，APK 控制在 ~1MB 以内，冷启动秒读本地缓存与 `assets/` 初始快照。

### Non-Goals
- 不直爬 X 受限接口、不接入付费 X API。
- 不依赖付费或必填大模型 API Key（如 Gemini/OpenAI Key）。
- 不做用户账号、云端已读同步、后台推送或 API 比价计算器。
- 不引入 Gradle / Jetpack Compose / Tauri。

### Anti-Goals
- 绝不接入已停更的历史镜像（如停在 2025 年的 `nakasyou` / `kevinschaul` 或停更的 `smol.ai` RSS）。
- 绝不默认覆盖英文原文，也不因单一免费翻译接口 429 导致翻译完全不可用。
- 绝不因单一上游源报错导致整体同步失败或清空历史有效数据。
- 绝不在主线程发起网络请求导致启动白屏或 ANR。

---

## 3. 约束与方案选定

- **选定方案：方案 A**（轻量原生安卓 APK + GitHub Actions 定时聚合 `data` 分支 JSON）。
  - *弃用方案 B（纯本地直连抓取）*：并发抓 10+ 国内外站点慢且挑代理，站点改版即需重装 APK。
  - *弃用方案 C（GitHub Pages 网页/PWA）*：离线缓存、切页手感与系统原生体验不如独立 APK。
- **本机构建约束**：纯 Java 8 原生 Android SDK（`minSdk 26`、`targetSdk 34`），复用 `/root/TiangongLite/.build-tools/{android.jar,r8.jar}`；签名密钥独立保存于 `~/.local/share/aipulse-signing/aipulse.keystore`，指纹写入 `android/signing-certificate.sha256`。
- **数据拉取优先级（解决 CDN 分支缓存延迟）**：
  1. `https://henanshuaibi.github.io/AIPulse/data/<file>`（GitHub Pages，推送后秒级生效，强刷可绕缓存）
  2. `https://raw.githubusercontent.com/Henanshuaibi/AIPulse/data/data/<file>`
  3. `https://cdn.jsdelivr.net/gh/Henanshuaibi/AIPulse@data/data/<file>`

---

## 4. 数据源与核心规则

### 4.1 4 个实测活榜单（免 Key）
1. **Artificial Analysis（AA 榜）**：`Maicarons/artificial-analysis-leaderboards`（`data/latest.json` -> `llms.json`）。
2. **LMArena（人类盲测）**：HuggingFace 官方数据集 `lmarena-ai/leaderboard-dataset`（`text/latest`、`webdev/latest`、`vision/latest`；Actions 使用 `pyarrow` 读 parquet，本机无依赖回退 `datasets-server` JSON API）。
3. **LiveBench**：官方 `livebench/livebench.github.io/public` 动态发现最新 `table_*.csv` + `categories_*.json`。
4. **SWE-bench Verified**：官方 `SWE-bench/swe-bench.github.io/master/data/leaderboards.json` 的 `Verified` 分榜。

### 4.2 跨榜对齐与综合算分（已敲定规则）
- **模型名归一化**：归并 AA 同一基础模型的多 reasoning effort 档位（`Max/Xhigh/High/Medium/Low`）在综合总榜中取最高智能分档位代表（并记录 `aa_tier` 供详情页展示）；严格区分产品层级（`Claude Opus` vs `Sonnet`、`Gemini 4 Carbon` vs `Neon`）及 `non-reasoning` 变体。AA 单榜完整展示所有活跃档位，默认隐藏 `deprecated`。
- **0–100 归一化**：各榜活跃模型集合内取 P10 到 Max 线性映射并 clamp 至 `[0, 100]`。
- **加权综合与防单榜虚高**：权重为 AA 35% + LMArena Text Overall 35% + LiveBench 15% + SWE-bench Verified 15%（缺失项按已有权重重归一）。综合总榜默认开启 **「仅看多榜交叉（≥2 榜）」**，切换「显示全部」时单榜模型排在多榜模型之后并清晰标出 `1/4 榜`。
- **单榜子维度**：AA 单榜支持切换 `智能 / 编程 / Agent` 排序；LMArena 单榜内置 `综合 Text / WebDev / 视觉 Vision` 子切页；详情弹窗展示 4 榜全维度指标。

### 4.3 每日 AI 快报源与阅读/翻译边界（已敲定规则）
- **12+ 实测活源**：
  - `digest`（每日汇总）：AIbase 每日简报（zh）、The Rundown AI（en）、TLDR AI（en）
  - `community`（X 与社区）：Buzzing（zh, AI过滤）、BestBlogs（zh/en, AI过滤）、Hacker News AI（en, points≥30）、Simon Willison（en, AI过滤）、The Verge AI（en）
  - `labs`（大厂与论文）：Google DeepMind Blog、OpenAI News、Anthropic News（`Olshansk/rss-feeds`）、HuggingFace Blog & Daily Papers（均为 en）
  - `cn`（中文快讯）：量子位 QbitAI（zh）
- **正文深度**：仅提取 RSS/API 及 AIbase 日报页的清洗后纯文本（`summary <= 240` 字，`content <= 2500` 字），日报类保留为单张结构化要点卡片；看完整图文一键浏览器打开原文。保留近 7 天、去重上限 150 条。
- **双层免费机翻**：
  - 层 1（GitHub Actions 增量预译）：对新增英文条目的 `title`/`summary`/`content` 调用免费翻译（Google gtx -> MyMemory 带邮箱参数），按 `(id, hash)` 跨次缓存复用，绝不覆盖英文原文且失败不阻塞同步。
  - 层 2（Android 客户端按需兜底）：优先 MyMemory（带 `de=` 提升至 5 万字/天，国内免代理可达）-> Google gtx，自动 ≤450 字分块，结果持久化至 `translation_cache.json`。

---

## 5. 数据契约（`data` 分支）

- `data/meta.json`：`generated_at`、`schema_version`、`leaderboards{}`、`news_sources{}`（各源状态 `ok` / `cached_fallback` / `error`、条数、源更新时间）。
- `data/news.json`：`updated_at`、`items[]`（`id`, `title`, `title_zh`, `summary`, `summary_zh`, `content`, `content_zh`, `url`, `source_id`, `source_name`, `category`, `lang`, `published_at`, `tags[]`）。
- `data/leaderboards.json`：`updated_at`、`boards_meta{}`、`composite[]`、`boards{aa[], lmarena_text[], lmarena_webdev[], lmarena_vision[], livebench[], swebench[]}`。
