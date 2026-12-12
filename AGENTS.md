# Project notes

ForgeLab AI — native Android Kotlin app (Compose, Room, JSch, OkHttp, DataStore).
minSdk 26 / target 34. Package `com.forgelab.ai`.

- Security logic lives in `core/` as pure Kotlin so it can be JVM unit-tested without Android.
- Authorization must stay enforced in repositories via `Authorizer`, never UI-only.
- Never hardcode credentials; SSH password + API key use `KeystoreCipher`.
- Full Gradle build is NOT verified in this workspace (no Android SDK). Core is compiled
  and unit-tested with kotlinc + JUnit downloaded to `~/.cache/tools`.
- Deliverable ZIP is built with `./scripts/package.sh` into `dist/`.
