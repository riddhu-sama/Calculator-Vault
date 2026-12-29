# Project Status — Calculator Vault

> **Important honesty notice:** All source files, Gradle build configuration, Codespaces devcontainer, GitHub Actions workflow, tests, and documentation have been written locally, **but Gradle compilation, unit tests, lint, and instrumentation tests have NOT been executed yet** on this machine. Run them in GitHub Codespaces (`bash scripts/build-apk.sh`) or GitHub Actions to verify and download the APK.

## Phase Progress
| Phase | Task | Status | Notes |
| --- | --- | --- | --- |
| 1 | Project initialization | Code complete (unbuilt) | Gradle 8.13, AGP 8.13.0, Kotlin 2.2.21, KSP 2.2.21-2.0.4, Compose BOM 2025.12.00, compileSdk/targetSdk 36, minSdk 26, manual DI |
| 2 | Calculator module | Code complete (untested) | Safe `BigDecimal` parser, precedence, %, decimals, negatives, dark/light M3 UI, unit tests |
| 3 | Secret PIN system | Code complete (untested) | Onboarding setup/confirm, unambiguous digit-only rule, PBKDF2-HMAC-SHA256, rate limiting, buffer clearing, unit tests |
| 4 | Cryptographic engine | Code complete (untested) | AES-256-GCM single + chunked streaming `CVF1`, HKDF-SHA256 subkeys, Android Keystore KEK + optional `BIOMETRIC_STRONG` key, unit tests |
| 5 | Encrypted local DB | Code complete (untested) | Room 2.8.4 + SQLCipher 4.10.0 (`SupportOpenHelperFactory`), plaintext header guard, 4 entities, DAOs, indexes, transactions, `exportSchema=true` |
| 6 | Encrypted file storage | Code complete (untested) | Photo Picker + SAF import, streaming encryption, atomic temp+sync+rename, encrypted thumbnails, safe export, private preview cache cleanup |
| 7 | Vault UI integration | Code complete (unbuilt) | Dashboard, categories, folders, search, sort, storage bar, previews (photo/video/PDF/note/doc), `FLAG_SECURE`, auto-lock |
| 8 | Security hardening | Code complete (unverified) | No `INTERNET`/storage permissions, backup/transfer exclusions, R8 SQLCipher rules, typed `VaultError`, honest residual risk docs |
| 9 | Settings & onboarding | Code complete (unbuilt) | Change PIN, biometric toggle, lock timeout, theme, storage cleanup, privacy/recovery notes, PIN-verified Clear Vault |
| 10 | QA & regression | Pending execution | Unit + instrumentation tests written; not yet executed |
| 11 | Play Store prep | Templates complete | Signing via env/`keystore.properties`, `docs/PRIVACY_POLICY_TEMPLATE.md`, `docs/PLAY_STORE_CHECKLIST.md`, `docs/SECURITY.md` |
| CI | GitHub Codespaces & Actions | Ready | `.devcontainer/devcontainer.json`, `scripts/setup-android-sdk.sh`, `scripts/build-apk.sh`, `.github/workflows/build-apk.yml` |
