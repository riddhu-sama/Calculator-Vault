# TODO — Calculator Vault

- [ ] Push repository to GitHub
- [ ] Run GitHub Actions workflow **Build Calculator Vault APK** (or run `bash scripts/build-apk.sh` inside GitHub Codespaces)
- [ ] Resolve any compile, KSP, Lint, or unit-test findings reported by Gradle and record them in `BUILD_ERRORS.md`
- [ ] Download and install `app-debug.apk` on a physical Android device or emulator
- [ ] Run `./gradlew connectedDebugAndroidTest` on a real device/emulator
- [ ] Manually test airplane-mode operation, Photo Picker/SAF imports, large video playback, PDF paging, rotation with `Immediate` lock timeout, background auto-lock, biometric enrollment invalidation, and PIN change
- [ ] Generate a production upload keystore outside source control and configure GitHub Secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) before Play Store submission
- [ ] Review and host finalized privacy policy based on `docs/PRIVACY_POLICY_TEMPLATE.md`
- [ ] Verify Google Play's current `targetSdk` requirement in Play Console at submission time
