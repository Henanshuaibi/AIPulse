# AI Pulse（AI 脉搏）

面向 AI 关注者的轻量级安卓原生应用：**首页每日 AI 快报（英文源默认保留原文 + 一键机翻切换）** + **第二页 4 榜合一智能模型综合排行**，全程零付费、免 API Key。

## 核心特性

- **每日 AI 快报（首页）**：每 3 小时由 GitHub Actions 定时聚合 12+ 活跃中英文与 X/社区聚合源（AIbase 每日简报、The Rundown AI、TLDR AI、Buzzing、BestBlogs、Hacker News AI、Simon Willison、The Verge AI、Google DeepMind、OpenAI、Anthropic、HuggingFace Blog/Daily Papers、量子位）。
- **英文原文 + 可选机翻**：英文快报默认展示原文，支持单卡和全局一键切换「译 / 原」；云端增量预译（0ms 秒切）+ 客户端免 Key 免费机翻兜底与本地缓存。
- **4 榜合一综合排行**：合并 Artificial Analysis（AA 榜）、LMArena（HuggingFace 官方 `lmarena-ai/leaderboard-dataset` Text/WebDev/Vision）、LiveBench 与 SWE-bench Verified；支持跨榜融合总榜（默认仅看 ≥2 榜交叉，防单榜虚高）、单榜视图与 4 榜对比详情弹窗。
- **轻量原生安卓 APK**：采用 `aapt2 + javac + D8 (r8.jar) + zipalign + apksigner` 零 Gradle 直出构建，离线缓存秒开，GitHub Pages 优先拉取（附 Raw / jsDelivr 容灾）。

## 本地开发与构建

```bash
# 运行 Python 单元测试（纯标准库，零额外依赖）
python3 -m unittest discover -s scraper/tests -v

# 本地全量抓取测试
python3 scraper/sync_all.py --out-dir data

# 构建并签名安卓 APK
bash android/build.sh
```
