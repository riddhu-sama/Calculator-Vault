# Play Store Release Checklist — Calculator Vault

> Verify Google Play Console's current target API level, policy disclosures, and review requirements at submission time. A built AAB is **not** proof of Play Store approval.

## Technical Checks
- [ ] Application ID confirmed: `com.calculatorvault.app`
- [ ] `versionCode` and `versionName` bumped for release
- [ ] `compileSdk = 36`, `targetSdk = 36` verified against current Play Console requirement
- [ ] Release build runs R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) and SQLCipher still opens cleanly on a real device after minification!
- [ ] Release APK/AAB signed with a securely stored upload keystore (never committed to Git)
- [ ] Android App Bundle (`bundleRelease`) generated and tested via Play Internal Testing / `bundletool`
- [ ] Confirmed merged `AndroidManifest.xml` has NO `INTERNET`, NO `READ_MEDIA_*`, NO `READ_EXTERNAL_STORAGE`, NO `ACCESSIBILITY`, and NO `DEVICE_ADMIN`
- [ ] 16 KB memory page-size check passes (`net.zetetic:sqlcipher-android:4.10.0` aligns native libs)

## Store Listing & Accurate Disclosure
- **Disclose vault functionality honestly.** Do **not** describe the app as "unhackable", "undetectable", or "100% secure".
- **Suggested Short Description:** Offline calculator with a local AES-256-GCM encrypted vault for private files and notes.
- **Suggested Full Description Highlights:**
  - Full-featured Material 3 calculator (arithmetic, %, decimals, negatives, dark/light theme).
  - Secret numeric PIN opens a private, offline encrypted vault (photos, videos, PDFs, documents, notes).
  - Explain clearly that uninstalling, clearing app data, or forgetting the PIN permanently loses access to encrypted files (no cloud recovery).
  - Explain clearly that importing copies files into the vault; originals are not automatically deleted.

## Data Safety Guidance
- **Data collected / shared with developer or third parties:** None (offline app, zero `INTERNET` permission).
- **Encryption in transit:** Not applicable (no network transmission).
- **Data deletion:** Users can delete individual files, clear the entire vault in Settings, or uninstall the app.

## Screenshot Checklist
1. Calculator light & dark themes showing an ordinary calculation
2. Onboarding screen explaining offline encryption and permanent data-loss limitations
3. Vault Dashboard with sample non-sensitive placeholder photos/notes/folders
4. File preview (photo or note)
5. Vault Settings (auto-lock, theme, biometric option, privacy & recovery notes)

## Policy Links
- [ ] Public HTTPS URL hosting finalized privacy policy (`docs/PRIVACY_POLICY_TEMPLATE.md`)
- [ ] Content rating questionnaire completed
- [ ] App Access instructions provided to Play reviewers explaining how to set up and unlock the vault
