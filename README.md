# Hermes Inbox Android

Standalone native Kotlin + Jetpack Compose + Material 3 Android client for [hermes-inbox](https://github.com/jcrabapple/hermes-inbox) (`v2.7.0+`).

Turn your phone into a dedicated notification hub and reading room for everything your [Hermes Agent](https://github.com/NousResearch/hermes-agent) runs — with per-job notification rules, Quiet Hours, Digest windows, Kanban separation, rich HTML/CSS/Markdown rendering, and zero Google Play Services.

## How the Pieces Fit Together

```text
Hermes Agent (~/.hermes)
   ├── read-only indexing (cron runs, jobs.json, state.db, kanban, processes)
   └── [optional] hermes-inbox-delivery plugin (--deliver hermes_inbox:digest)
                │
                ▼
      hermes-inbox server (REQUIRED, v2.7.0+)
      inbox.db + notification rules + SSE + UnifiedPush sender
                │  HTTPS (Tailscale Serve / Cloudflare Tunnel) or LAN/Tailscale HTTP
                ▼
      Hermes Inbox Android app
```

- **`hermes-inbox` server (required):** Even if you never open the web UI in a browser, the `hermes-inbox` server must be running on the machine where Hermes Agent runs. It indexes `~/.hermes` read-only into `inbox.db`, evaluates your notification rules/Quiet Hours/Digests, serves the delta sync + SSE API, and sends encrypted push notifications.
- **`hermes-inbox-delivery` Hermes plugin (optional):** Only needed if you want Hermes Agent cron jobs or scripts to deliver full HTML/CSS or Markdown reports directly into the app's **Digests** tab (kept separate from cron run logs and delivery confirmations).

## Features

- **5-tab Switchboard & Ledger UI:**
  - **Inbox** — Explicit job results, alerts, delivery confirmations, notes, files, and a dedicated **Kanban** category filter.
  - **Digests** — Dedicated reading room for delivered HTML/CSS and Markdown digests, reports, and briefings (`All / Digests / Reports / Briefings / Starred / Archive`).
  - **Activity** — Quiet ledger for silent background cron runs and `[SILENT]`/skipped/unchanged runs (never badged).
  - **Jobs** — All scheduled cron jobs with schedule, streak, 30-day cost, external delivery targets, and a 1-tap Rule Sheet.
  - **Rules** — 24h Quiet Hours bar, Digest windows + Deliver Now, Global Quick Mute (`1h / 4h / Until 8:00 AM`), Delivery Audit Log, and UnifiedPush health.
- **Rich HTML/CSS & GFM Markdown Reader:** Sandboxed zero-JS, zero-cookie, network-blocked WebView with luminance-aware dark-mode color adaptation for light-authored HTML emails (plus a **View on Light Paper** and **View Raw Source** toggle).
- **FOSS Push & Offline-First Sync:** UnifiedPush (`ntfy` or any compatible distributor) with RFC 8291 `aes128gcm` end-to-end encryption (or stdlib HMAC wake-tickle fallback), foreground SSE (`/api/events`), 15-minute WorkManager reconciliation, local Room/FTS4 cache, and offline mutation outbox.
- **Security & Privacy:** 5-minute single-use pairing codes mint scoped per-device tokens stored in Android Keystore (master token never enters the phone). `~/.hermes` remains strictly read-only from `hermes-inbox`.

---

## Setup Guide

### 1. Install and Run the `hermes-inbox` Server (Required)

On the machine running Hermes Agent (Python 3.10+):

```bash
# Install with optional RFC 8291 E2EE push encryption (recommended)
pipx install "hermes-inbox[push] @ git+https://github.com/jcrabapple/hermes-inbox.git"
# Or zero-dependency install (uses stdlib HMAC wake-tickles):
# pipx install git+https://github.com/jcrabapple/hermes-inbox.git

hermes-inbox serve            # listens on http://127.0.0.1:8941
```

Run it as a background systemd user service (see [`deploy/hermes-inbox.service`](https://github.com/jcrabapple/hermes-inbox/blob/main/deploy/hermes-inbox.service)) and expose it securely to your phone via:

1. **Tailscale Serve (recommended):** `tailscale serve --bg 8941` (gives you an automatic HTTPS URL on your tailnet).
2. **Cloudflare Tunnel + Cloudflare Access:** Point your tunnel hostname to `http://127.0.0.1:8941` (the app supports `CF-Access-Client-Id` / `CF-Access-Client-Secret` service token headers over HTTPS).
3. **Private LAN / Tailscale HTTP (opt-in):** Allowed when **Allow Tailscale / LAN HTTP** is toggled on during pairing (guarded post-DNS to RFC1918 and `100.64.0.0/10` only).

### 2. Build and Install the Android App

Requires **JDK 17+**, **Android SDK (API 35)**, and **Gradle 8.9**:

```bash
git clone https://github.com/jcrabapple/hermes-inbox-android.git
cd hermes-inbox-android

# Run unit tests, Android Lint, and build the FOSS debug APK
gradle :core:network:test :core:database:testDebugUnitTest :app:testFossDebugUnitTest \
       :app:lintFossDebug :app:assembleFossDebug --no-daemon

# Install onto a connected phone (USB or wireless ADB)
adb install -r app/build/outputs/apk/foss/debug/app-foss-debug.apk
```

### 3. Pair Your Phone

On the `hermes-inbox` server, generate a 5-minute single-use pairing code:

```bash
hermes-inbox pair-qr --url https://your-inbox-host.example.com
```

Open **Hermes Inbox** on your phone, paste the server URL and single-use pairing code (or the full `hermesinbox://pair?...` URI), name your device, and tap **Pair Device**.

### 4. Enable FOSS Push Notifications (UnifiedPush)

1. Install a UnifiedPush distributor such as **[ntfy](https://ntfy.sh/)** (F-Droid / GitHub) on your phone.
2. Open the **Rules** tab in Hermes Inbox, grant Android notification permission when prompted, and select your UnifiedPush distributor.
3. Verify push status on the server with `hermes-inbox doctor` and `hermes-inbox devices list`.

### 5. (Optional) Deliver Cron Reports Directly from Hermes Agent

If you want Hermes Agent cron jobs (such as email digests or scheduled reports) to deliver the **actual formatted HTML/Markdown report** straight into the **Digests** tab — separate from cron delivery confirmation messages in **Inbox** — install the `hermes-inbox-delivery` plugin bundled in the [`hermes-inbox`](https://github.com/jcrabapple/hermes-inbox) repository:

```bash
# 1. Symlink (or copy) the plugin directory from your hermes-inbox checkout
ln -sfn /path/to/hermes-inbox/plugin ~/.hermes/plugins/hermes-inbox-delivery

# 2. Enable the plugin in Hermes Agent
hermes plugins enable hermes-inbox-delivery

# 3. Point the plugin at your local hermes-inbox server in ~/.hermes/.env
#    (The bearer token is auto-read from ~/.config/hermes-inbox/token if HERMES_INBOX_TOKEN is unset.)
cat <<'EOF' >> ~/.hermes/.env
HERMES_INBOX_URL=http://127.0.0.1:8941
HERMES_INBOX_HOME_CHANNEL=report
EOF

# 4. Verify Hermes sees the new delivery target
hermes send --list
```

Once enabled, you can deliver directly into the **Digests** tab in three ways:

1. **Cron delivery target (`--deliver`):**
   ```bash
   hermes cron edit <job_id> --deliver hermes_inbox:digest
   # Also supports: hermes_inbox, hermes_inbox:report, hermes_inbox:briefing,
   #                hermes_inbox:alert, hermes_inbox:digest/Weekly HN Report
   ```
   Cron jobs targeting `hermes_inbox` automatically switch their raw `source=cron` log to `failures`-only mode so you never get double-pinged on success, while failures still alert immediately.
2. **Agent tool (`hermes_inbox_deliver`):** Instruct any agent-driven job to call `hermes_inbox_deliver(title=..., body=..., content_type="html"|"markdown", category="digest", group=...)`.
3. **Scripts / CLI:**
   ```bash
   # Via Hermes CLI:
   hermes send --to "hermes_inbox:digest/Weekly HN Report" --file ./digest.html

   # Or directly via hermes-inbox CLI:
   hermes-inbox deliver "Weekly HN Report" --file ./digest.html --html --category digest --group "Weekly HN Report"
   ```

---

## Architecture

- **`:core:network`** — Pure JVM module: OkHttp 4.12, `kotlinx.serialization`, SSE client, RFC 8291 `aes128gcm` / HMAC-SHA256 crypto, post-DNS Tailscale/LAN HTTP guard.
- **`:core:database`** — Room 2.7.2 + `sqlite-bundled` + FTS4 search + offline mutation outbox + cross-transport delivery deduplication.
- **`:app`** — Jetpack Compose Material 3 UI, Android Keystore AES-256-GCM credential & push key stores, UnifiedPush receiver, offline-first shade actions, WorkManager reconciliation, and sandboxed HTML/CSS/Markdown reader.

## License

MIT. See [hermes-inbox](https://github.com/jcrabapple/hermes-inbox) for server license and details.
