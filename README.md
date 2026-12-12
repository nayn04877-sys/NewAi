# ForgeLab AI

Native Android (Kotlin) control plane for a Linux VPS: AI chat through the ForgeLab AI
gateway, real SSH/SFTP, monitoring, file management, an owner-only secret manager,
verified backups and role-based access control.

**ForgeLab Team · Developer @RED_M00N_LIG4T · Power By ForgeLab Team**

## Requirements

- Android Studio Koala (or newer), JDK 17, Android SDK 34
- minSdk 26 (Android 8.0), targetSdk 34
- A VPS with SSH password authentication
- An AI gateway exposing either an OpenAI-compatible `/v1/chat/completions`
  or an Ollama-native `/api/chat`

## Build

```sh
./build.sh          # debug APK, runs unit tests first
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease   # needs keystore.properties
```

Windows: `build.bat` or `gradlew.bat :app:assembleDebug`.

For a signed release, create `keystore.properties` in the repo root (never commit it,
and never ship the keystore in the source archive):

```
storeFile=forgelab-release.jks
storePassword=***
keyAlias=forgelab
keyPassword=***
```

Output: `app/build/outputs/apk/debug/app-debug.apk`.

## First run

1. Create the Owner account. No default credentials ship with the app; passwords are
   hashed with Argon2id (32 MiB, t=3, p=2).
2. Settings → VPS servers → Add: host, port, username, password. The password is
   encrypted with Android Keystore (AES-256-GCM) and never logged.
3. The first connection pins the host-key SHA-256 fingerprint. A later mismatch is
   rejected instead of silently trusted.
4. Settings → AI gateway: base URL, API key, model. **Test gateway** probes the real
   endpoints and lists only the models the backend actually reports.
5. If the gateway stays bound to `127.0.0.1:8000`, enable the SSH tunnel in Settings.
   Do not expose that port publicly without TLS termination and authentication.

The app never modifies `/opt/forgelab-ai-api` or its database on its own.

## Features

| Area | Implemented |
| --- | --- |
| Auth | Owner bootstrap, login, logout, password change, owner reset, login history, device revocation, Argon2id, hashed session tokens |
| Roles | Owner / Admin / VIP enforced by `Authorizer` in every repository, not by UI visibility |
| AI chat | Model discovery, streaming (SSE + Ollama NDJSON), non-streaming fallback, history, delete, per-model prompts, timeouts, retry-safe errors |
| Command assistant | Shell blocks extracted from model output, deterministic risk gate, explicit confirmation, backup-before-change, exit code + timeout + output cap, audit log |
| SSH terminal | JSch PTY shell, ANSI colours, history, resize, reconnect, cancellation |
| Monitoring | CPU, RAM, disk, network rates, processes, services, uptime, Ollama status + models, gateway listener, Telegram bot, journal logs |
| Files | Browse, preview/edit, create, rename, delete (typed confirmation), upload/download, zip/unzip with traversal checks, sizes, permissions |
| Secrets | Owner-only `.env` discovery, masked view, re-auth reveal, line-preserving edit, per-key rotation, access audit |
| Backups | tar.gz create, `tar -tzf` integrity check, SHA-256, safety backup before restore, entry-path validation, download |
| Settings | Gateway, model/temperature/tokens/timeout, servers, restricted roots, backup directory, scheduled backup |

## Architecture

```
core/        pure Kotlin: roles, command policy, path guard, redaction, dotenv, ANSI, crypto, graph
data/db/     Room entities, DAOs, database
auth/        sessions, auth repository, audit
ai/          gateway client, chat + prompt repositories
ssh/         JSch transport, server + command repositories
monitoring/  parsers and live snapshot repository
files/       scoped SFTP file repository
secrets/     owner-only secret repository
backup/      verified backup/restore repository
users/       user management repository
settings/    DataStore settings
ui/          Compose theme, components, screens
work/        scheduled backup worker
```

Business rules live in `core/` as pure Kotlin so they are unit-testable on the JVM
without an emulator.

## Security model

- Argon2id password hashes with constant-time verification; legacy PBKDF2 hashes are
  upgraded on successful login.
- Session tokens are random 256-bit values stored only as SHA-256 hashes; revocable per
  device and expired after 30 days.
- AES-256-GCM via Android Keystore for SSH passwords and the API key; keys are
  non-exportable and excluded from backup.
- HTTPS enforced by `network_security_config`; cleartext is permitted only for
  `127.0.0.1`/`localhost`, which is the SSH-tunnel case.
- Every remote command is segmented and matched against a deny list. Fork bombs,
  `rm -rf /`, `mkfs`, raw `dd` to a block device and `curl … | sh` are always denied.
  Deletions, restarts, firewall/account changes, DB destruction and shutdown require an
  explicit Owner confirmation phrase and trigger a backup when a path is supplied.
- Remote paths are normalised and confined to the caller's scope; `..` escapes,
  backslashes and NUL bytes are rejected. Archive entries are validated before extraction.
- Secrets are masked by default, revealed only after Owner re-authentication, redacted
  from logs, command history and AI context.

## Tests

```sh
./gradlew :app:testDebugUnitTest
```

`app/src/test` covers the command policy, path guard, secret redaction, `.env` editing,
ANSI parsing, metric parsers and command extraction. See `docs/TEST-REPORT.md` for the
verified run in this workspace.

## Known limits

- The full Gradle/Android build was not executed in this workspace (no Android SDK);
  only the pure-Kotlin core was compiled and tested with kotlinc + JUnit.
- Scheduled backup uses WorkManager and is best effort — Android may defer it.
- File upload/download works through app storage; a Storage Access Framework picker is
  not implemented yet.
- Monitoring samples on demand (manual refresh); no background polling service.
