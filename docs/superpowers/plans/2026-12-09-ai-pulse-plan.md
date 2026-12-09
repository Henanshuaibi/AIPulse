# AI Pulse Implementation Plan

**Goal:** Build and ship **AI Pulse** (`cn.aipulse.app`, repo `Henanshuaibi/AIPulse`) — an ultra-lightweight native Android APK backed by a 3-hourly GitHub Actions data pipeline providing daily AI briefings (original English + optional instant/on-demand Chinese translation) and a 4-leaderboard combined AI intelligence ranking.

**Architecture:** Pure-stdlib Python 3.11+ scraper suite running on GitHub Actions every 3 hours (and locally on Termux), publishing fault-isolated `data/{meta,news,leaderboards}.json` to an orphan `data` branch served via GitHub Pages (with Raw + jsDelivr fallback). Pure native Android Java 8 (`minSdk 26`, `targetSdk 34`) built locally with `aapt2 + javac + D8 (r8.jar) + zipalign + apksigner`.

**Spec:** `docs/superpowers/specs/2026-12-09-ai-pulse-design.md`

## Tasks
1. Project scaffold, approved spec & plan commit, and outside-repo release keystore (`~/.local/share/aipulse-signing/`).
2. HTTP helper + 4-leaderboard fetcher, canonicalizer & P10–Max composite engine (`scraper/http_util.py`, `scraper/leaderboards.py`, `unittest`).
3. 12+ source daily AI news aggregator, HTML-to-plain-text cleaner & deduplicator (`scraper/news.py`, `unittest`).
4. Incremental free pre-translator with chunking, cache & non-blocking fallback (`scraper/translator.py`, `unittest`).
5. Fault-isolated sync orchestrator with carry-forward fallback + GitHub Actions workflow (`scraper/sync_all.py`, `.github/workflows/sync-data.yml`, `unittest`).
6. Android core layer: resources, `build.sh`, `Models`, `ThemePalette`, `DataRepository`, `TranslatorClient`, and bundled seed snapshots.
7. Android UI layer: `NewsViewController`, `LeaderboardViewController`, `MainActivity`, APK build/verify & device smoke-test.
8. GitHub repo publish, `data` branch + GitHub Pages + Actions live verification, Release `v1.0.0` APK upload & Termux local cleanup.
