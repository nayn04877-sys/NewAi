# ForgeLab AI — Verified Test Report

Date: 2026-12-09 · Workspace: Linux x64, JDK 17.0.21 (Temurin), kotlinc 1.9.24, JUnit 4.13.2.

## What was actually executed

1. `kotlinc` compiled the pure-Kotlin security/parsing core plus the JVM test sources.
   Result: **compile OK**, 0 errors (1 non-blocking warning in `Ansi.kt`).
2. `org.junit.runner.JUnitCore` ran 4 test classes.
   Result: **OK (39 tests)**, 0 failures, 0 errors, 0 skipped.

```
JUnit version 4.13.2
.......................................
Time: 0.075

OK (39 tests)
```

## Coverage per class

| Class | Tests | What it proves |
| --- | --- | --- |
| `CommandPolicyTest` | 12 | Read-only commands allowed for Owner/Admin; VIP denied; Admin blocked on elevated/destructive; Owner must confirm deletion, restart and DB destruction; fork bomb, `rm -rf /`, `mkfs`, `dd` to block device and `curl … \| sh` denied; chained segments inspected; empty/oversized/NUL rejected; long-running timeout selection |
| `PathGuardTest` | 7 | Dot-segment normalisation; `..`/relative/NUL/backslash rejection; scope confinement; escape attempt in `join`; archive traversal rejection |
| `SecretAndEnvTest` | 9 | Key-value, Telegram, AWS, GitHub, OpenAI and PEM masking; secret-kind detection; `.env` edits preserve comments, blank lines and unrelated keys; newline injection rejected; known values redacted from AI context |
| `FormattingTest` | 11 | ANSI strip/parse including backspace, OSC and unknown sequences; CPU delta; MemAvailable; `df` with tmpfs filtering; network rate calculation; `ollama list`; `systemctl` units; byte formatting; shell-block extraction; POSIX quoting |

## Not performed (no Android SDK in this workspace)

- Gradle configuration and `assembleDebug` / `assembleRelease`
- Kotlin compilation of the Android/Compose layer
- Instrumented tests, app launch on device or emulator
- Real SSH/VPS connection and live AI gateway calls (require the user's credentials and network)

These are **not** claimed as working. Run `./build.sh` on a machine with Android SDK 34
to verify the Android build; the app has no simulated feature paths.
