# Mana@Home Volunteer Clients

Volunteer compute clients for **Mana@Home**, the distributed self-play and evaluation swarm for Playmat's AI.

- Live tracker & contributor signup: https://playmat.deimos.studio/swarm
- Coordinator API: https://mana.deimos.studio
- Signed releases (CLI, desktop UI/service, WASM, Android APK): https://github.com/arcanite24/mana-at-home/releases/latest
- Core engine & coordinator source: https://github.com/arcanite24/playmat

## Quickstart

### 1. Create a volunteer worker token

Visit https://playmat.deimos.studio/swarm/contribute or run:

```bash
curl -sS -X POST https://mana.deimos.studio/api/v1/register \
  -H 'Content-Type: application/json' \
  -d '{"name":"your-handle"}'
```

### 2. Run on Desktop (macOS / Linux / Windows)

**macOS & Linux one-line installer (downloads signed strict binary and installs user background service):**

```bash
curl -fsSL https://raw.githubusercontent.com/arcanite24/mana-at-home/main/scripts/install.sh | bash
```

**Windows PowerShell:**

```powershell
irm https://raw.githubusercontent.com/arcanite24/mana-at-home/main/scripts/install.ps1 | iex
```

The worker installs as a user-scoped background service (macOS LaunchAgent, Linux systemd user unit, or Windows Scheduled Task), binds its local control panel strictly to `http://127.0.0.1:17195`, runs at lowest OS priority when your machine is idle, and verifies Ed25519 signatures on automatic updates (`playmat-worker self-update`).

### 3. Run with Docker (CPU or NVIDIA CUDA GPU)

```bash
cp .env.example .env
# edit .env with your MANA_TOKEN and MANA_NAME
docker compose up -d
# or with an NVIDIA GPU (requires nvidia-container-toolkit):
docker compose -f docker-compose.gpu.yml up -d
```

Both Docker images enable verified in-place auto-updates (`MANA_AUTO_UPDATE=1`) by default: every 2 hours the worker checks signed releases on `arcanite24/mana-at-home`, verifies the Ed25519 signature and SHA-256 checksums, updates the binary, pinned card suites, and GPU inference scripts inside the mounted `/work` volume, and re-execs in-place without needing `docker pull`. Containers created before `v0.1.10` need one pull to pick up the writable `/work` entrypoint; set `MANA_AUTO_UPDATE=0` in `.env` to opt out.

### 4. Run in Browser (WASM) or on Android

- **Browser**: Open https://playmat.deimos.studio/swarm/contribute and click **Start browser worker** to run the `strict-1` WebAssembly worker in a background Web Worker.
- **Android**: Download `mana-at-home-android-arm64.apk` from [Releases](https://github.com/arcanite24/mana-at-home/releases/latest). The Android app runs `playmat-worker` (`aarch64-linux-android`, `strict-1`) inside a Foreground Service that respects charging-only and unmetered Wi-Fi constraints.

## Release Signing Verification

Every release ships `SHA256SUMS.txt` and `SHA256SUMS.txt.sig` signed with the Mana@Home Ed25519 release key:

```text
6f6dfe3870e00761d4af3bed5a4f658d4f6f3fd99aec687096593912dec1c298
```

Verify any downloaded release locally:

```bash
./playmat-worker verify-sig --sums SHA256SUMS.txt --sig SHA256SUMS.txt.sig
```
