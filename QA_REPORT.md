# QA Report — Calculator Vault

**Status: NOT YET EXECUTED**

No Gradle build, unit test suite, Android Lint run, or connected instrumentation test suite has been executed on this machine. Do **not** treat any check below as passed until executed in GitHub Codespaces, GitHub Actions, or on a real Android device/emulator.

## Planned Checks & Written Automated Tests
| Suite / Check | Location | Status |
| --- | --- | --- |
| `gradle testDebugUnitTest` | `app/src/test/java/com/calculatorvault/app/` (`CalculatorEngineTest`, `PinEntryEvaluatorTest`, `CryptoEngineTest`, `PinManagerTest`) | Written — NOT RUN |
| `gradle lintDebug` | `app/build.gradle.kts` (`abortOnError = true`) | Configured — NOT RUN |
| `gradle assembleDebug` | `app/build/outputs/apk/debug/` | Configured — NOT RUN |
| `gradle assembleRelease bundleRelease` | `app/build/outputs/apk/release/`, `app/build/outputs/bundle/release/` | Configured — NOT RUN |
| `connectedDebugAndroidTest` | `app/src/androidTest/java/com/calculatorvault/app/` (`VaultEncryptionInstrumentedTest`, `CalculatorUiInstrumentedTest`) | Written — NOT RUN (requires device/emulator) |

## Manual QA Checklist (Run After Installing APK)
- [ ] First-launch onboarding creates and confirms a 6-digit PIN and rejects mismatched PINs
- [ ] Ordinary arithmetic (`2+3×4`, `0.1+0.2`, `200+10%`, `5+(-3)×2`, `42÷0`) works accurately
- [ ] `1234+0`, `0+1234`, `1234.0`, `-1234`, `1234%`, and re-pressing `=` on a result never unlock the vault
- [ ] Entering the exact PIN and pressing `=` unlocks the vault
- [ ] 5 wrong PIN attempts trigger 30s lockout while normal arithmetic keeps working
- [ ] Vault operates fully in airplane mode
- [ ] Import photo, video, PDF, generic document, and private note; verify encrypted blobs under app-private storage (no public copies)
- [ ] Verify video and PDF preview work and temp cache files disappear after exiting preview and after locking
- [ ] Rotate device inside vault with `Immediate` auto-lock without spurious lock
- [ ] Press Home / switch apps and verify Recents screenshot is blocked (`FLAG_SECURE`) and vault locks per timeout
- [ ] Verify Change PIN works without losing existing files and invalidates old PIN
- [ ] Verify optional biometric unlock works and safely falls back to PIN after enrolling a new fingerprint
- [ ] Verify Clear Vault requires current PIN + typing `DELETE`
