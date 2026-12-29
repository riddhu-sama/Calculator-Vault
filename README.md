# Calculator Vault

Offline-first native Android calculator (`com.calculatorvault.app`) with a PIN-gated, locally encrypted vault for photos, videos, PDFs, documents, and private notes.

## Key Features
- **Full Material 3 Calculator:** Safe `BigDecimal` recursive-descent parser (precedence, percentage, decimals, negative values, clear/delete, error states, light/dark themes, portrait & landscape).
- **Secret PIN Access:** Configure a 4–8 digit numeric PIN (6+ recommended) on first launch. Entering only those exact digits with no operators and pressing `=` unlocks the vault; ordinary calculations never unlock it. Failed attempts on the calculator evaluate normally with persistent exponential backoff.
- **Local Encrypted Storage:**
  - Random 256-bit Vault Master Key (VMK) wrapped by PBKDF2-HMAC-SHA256 (210,000 iterations) + AES-256-GCM, then wrapped a second time by a device-bound Android Keystore AES-256-GCM key.
  - HKDF-SHA256 domain-separated subkeys for Room/SQLCipher metadata and AES-256-GCM chunked file encryption (`CVF1`, 64 KiB chunks, per-file random base nonce, AAD binding header + file ID + chunk index + final flag).
  - Zero `INTERNET` permission, zero broad storage permissions (uses Photo Picker + Storage Access Framework), zero cloud sync, and explicit Auto Backup / device-transfer exclusions.
- **Vault Experience:** Categories, folders, search, sorting, encrypted thumbnails, storage usage indicator, in-app previews (zoomable photos, video playback, PDF paging, editable encrypted notes), safe SAF export, optional `BIOMETRIC_STRONG` Keystore unlock, `FLAG_SECURE` screen protection, and automatic background/inactivity locking.

## Build & Download APK via GitHub Codespaces (No Android Studio Needed)

### Option A: One-Click Cloud Build with GitHub Actions
1. Push this folder to a GitHub repository.
2. Open the **Actions** tab → select **Build Calculator Vault APK** (runs automatically on push to `main`/`master`, or click **Run workflow**).
3. When the job finishes, download **`calculator-vault-debug-apk`** (installable APK) or **`calculator-vault-release-artifacts`** (APK + AAB) from the Artifacts section.

### Option B: Interactive Build inside GitHub Codespaces
1. Push this folder to GitHub → **Code → Codespaces → Create codespace on main**.
2. Wait for the devcontainer to finish running `scripts/setup-android-sdk.sh` (installs JDK 17, Gradle 8.13, Android SDK Platform 36, and Build Tools 36.0.0).
3. Run:
   ```bash
   bash scripts/build-apk.sh
   ```
   (Or pass `--release` to also build `assembleRelease` and `bundleRelease`.)
4. In the Codespaces Explorer, right-click `app/build/outputs/apk/debug/app-debug.apk` → **Download…**.

## Project Website (GitHub Pages)
Static landing page and privacy policy live in `site/` (`index.html`, `privacy.html`, `styles.css`, `script.js`, `favicon.svg`) and deploy automatically via `.github/workflows/deploy-pages.yml`.

1. On GitHub, open **Settings → Pages → Build and deployment → Source** and choose **GitHub Actions**.
2. Push to `main` (or trigger **Deploy Calculator Vault Website** in the **Actions** tab).
3. Your site will be published at:
   `https://riddhu-sama.github.io/Calculator-Vault/` (and privacy policy at `/privacy.html`).
4. To make the **Download APK** button point directly to a public installable APK (no GitHub login required), create a **GitHub Release** (`Releases → Draft a new release`) and attach `app-debug.apk` or a signed `app-release.apk`.

## Project Layout
- `site/` — GitHub Pages landing website & hosted privacy policy
- `app/src/main/java/com/calculatorvault/app/core/` — typed errors, session manager, DI container, buffer clearing, formatters
- `app/src/main/java/com/calculatorvault/app/domain/` — models, `CalculatorEngine`, `PinEntryEvaluator`
- `app/src/main/java/com/calculatorvault/app/security/` — `CryptoEngine`, `VaultKeyHierarchy`, `KeystoreKeyManager`, `PinManager`, `BiometricHelper`
- `app/src/main/java/com/calculatorvault/app/database/` — Room entities, DAOs, SQLCipher `VaultDatabaseProvider`
- `app/src/main/java/com/calculatorvault/app/storage/` — streaming `EncryptedFileStorage`
- `app/src/main/java/com/calculatorvault/app/data/` — `PreferencesRepository` (DataStore), `VaultRepository`
- `app/src/main/java/com/calculatorvault/app/ui/` — Material 3 theme, calculator, onboarding, vault dashboard, file preview, settings, navigation
- `docs/` — security architecture, privacy policy template, Play Store release checklist

## Release Signing (Never Hardcode Secrets)
Set either environment variables (`KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) or an untracked `keystore.properties` file. For GitHub Actions, add `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` as repository secrets.

## Security & Recovery Disclaimer
No local app is impossible to compromise on a rooted, malware-infected, or unlocked device. Forgetting your PIN, uninstalling the app, clearing app data, or factory-resetting permanently destroys access to encrypted files. See [docs/SECURITY.md](docs/SECURITY.md).
