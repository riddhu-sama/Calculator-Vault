# Security Architecture & Residual Risks

## Key Hierarchy
1. **Vault Master Key (VMK):** Random 32-byte value generated via `SecureRandom` during first-launch setup. The PIN is **never** used directly as an AES key.
2. **PIN Wrapping Layer:** `PBKDF2WithHmacSHA256` (210,000 iterations, 32-byte random salt) derives a 256-bit key-wrapping key that encrypts the VMK using AES-256-GCM (`CVE1`) with versioned metadata (`formatVersion`, `keyVersion`, `pinLength`, `iterations`, `salt`) authenticated as AAD.
3. **Device Keystore Layer:** The serialized PIN envelope is encrypted a second time using a device-bound 256-bit AES-GCM key (`calculator_vault_device_kek_v1`) stored inside `AndroidKeyStore`.
4. **Domain-Separated Subkeys (HKDF-SHA256 / RFC 5869):**
   - `fileEncryptionKey` (`info="CalculatorVault/v1/file-aes-256-gcm"`)
   - `databaseKey` (`info="CalculatorVault/v1/room-sqlcipher"`)
5. **Optional Biometric Key:** When enabled in Settings, a separate `BIOMETRIC_STRONG` Android Keystore key (`calculator_vault_bio_kek_v1`, `setUserAuthenticationRequired(true)`, `setInvalidatedByBiometricEnrollment(true)`) wraps a copy of the VMK for `BiometricPrompt` + `CryptoObject`.

## File & Database Encryption
- **Room + SQLCipher 4.10.0 (`net.zetetic:sqlcipher-android`):** Database stored in `noBackupFilesDir/vault_metadata_v1.db` using `SupportOpenHelperFactory(keyCopy, null, true)` (`clearPassphrase = true`). Startup refuses to open any pre-existing file whose header matches plaintext SQLite (`"SQLite format 3\u0000"`).
- **Chunked Streaming Files (`CVF1`):** 64 KiB chunks encrypted with AES-256-GCM, per-file random 12-byte base nonce XORed with big-endian `chunkIndex`, and AAD binding `header || chunkIndex || isFinal`. Empty files emit an authenticated final chunk. Truncated files, trailing bytes, modified tags, and cross-file chunk swaps fail authentication.
- **Thumbnails:** Downsampled JPEGs encrypted with AES-256-GCM (`CVE1`) bound to `fileId` as AAD.
- **Transient Previews:** Photos and notes decrypt strictly in RAM. Videos and PDFs decrypt to a private cache directory (`cacheDir/preview_tmp`) required by Android's `VideoView`/`PdfRenderer`, deleted on preview exit, vault lock, and app startup.

## Secret PIN Entry Rule
Vault authentication runs **only** when raw calculator input contains strictly ASCII digits (`0–9`), length `4–8`, with no operators, decimal point, parentheses, or prior-evaluation flag, and `=` is pressed. Inputs whose length differs from the encrypted envelope's PIN length return silently without incrementing lockout (so typing `2026=` does not lock out a 6-digit PIN). Failed attempts of matching length persist backoff in DataStore (`5 -> 30s`, `8 -> 120s`, `10+ -> 300s`).

## Android Platform Safeguards
- No `INTERNET` permission, no cloud SDKs, no broad storage permissions (`READ_MEDIA_*` / `READ_EXTERNAL_STORAGE` / `MANAGE_EXTERNAL_STORAGE`).
- `allowBackup="false"` plus explicit `backup_rules.xml` and `data_extraction_rules.xml` excluding all domains from cloud backup and device transfer.
- Only `MainActivity` is `exported="true"`.
- `FLAG_SECURE` enabled on onboarding, vault dashboard, preview, and settings screens.
- Release builds strip `Log.v`, `Log.d`, and `Log.i` via ProGuard/R8.

## OWASP MASVS Notes & Honest Residual Risks
- **No app is unhackable.** A rooted device, OS vulnerability, malicious accessibility service, live memory dump while unlocked, or shoulder-surfing can still expose decrypted content or PIN entry.
- **Preview cache window:** While actively watching a decrypted video or viewing a PDF, a transient plaintext copy exists in app-private `cacheDir/preview_tmp/` until the viewer closes, the vault locks, or the app restarts.
- **Source originals:** Importing via Photo Picker / SAF copies files into the vault; originals remain in the gallery/Downloads until the user deletes them manually.
- **Data loss / recovery:** Because no cloud backup or master reset PIN exists, forgetting the PIN, uninstalling, clearing app data, or factory-resetting permanently destroys access to vault contents.
- **PIN entropy:** 4–8 digit numeric PINs have low raw entropy; protection relies on Keystore binding, PBKDF2 work factor, and persistent lockout throttling. Users should pick 6–8 non-sequential digits.
