# Hermes Inbox Android

Standalone native Kotlin + Jetpack Compose + Material 3 Android client for [hermes-inbox](https://github.com/jcrabapple/hermes-inbox) (`v2.7.0+`).

## Architecture
- **3 Gradle modules:** `:core:network` (pure JVM OkHttp 4.12 + `kotlinx.serialization` + SSE + RFC 8291/HMAC crypto + post-DNS LAN/Tailscale guard), `:core:database` (Room 2.7.2 + `sqlite-bundled` + FTS4 + offline outbox), `:app` (Compose M3 Switchboard & Ledger UI, Keystore AES-256-GCM credentials, UnifiedPush FOSS transport, WorkManager, AST Markdown renderer).
- **FOSS-first:** Zero Google Play Services; UnifiedPush (`ntfy` / compatible distributor) + foreground SSE + 15-minute WorkManager reconciliation.
- **Read-only `~/.hermes` boundary:** Rules, schedules, and device tokens live strictly in `inbox.db`.

## Build & Test
```bash
JAVA_HOME=/home/jason/.jdks/ms-21.0.9 ANDROID_HOME=/home/jason/Android/Sdk \
  gradle :core:network:test :core:database:testDebugUnitTest :app:testFossDebugUnitTest :app:lintFossDebug :app:assembleFossDebug \
  --offline --no-daemon --max-workers=1 -Dorg.gradle.parallel=false
```
