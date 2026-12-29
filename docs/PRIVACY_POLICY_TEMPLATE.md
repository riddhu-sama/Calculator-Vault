# Privacy Policy Template — Calculator Vault

*Replace bracketed fields before publishing. This template is not legal advice.*

**App Name:** [Calculator Vault / Your Store Listing Name]  
**Developer:** [Your Legal Name or Organization]  
**Contact Email:** [support@example.com]  
**Effective Date:** [YYYY-MM-DD]

## 1. Summary
Calculator Vault is an offline-only Android application. It does not require an account, does not request the `INTERNET` permission, and does not transmit, upload, or sell your personal files or calculations.

## 2. Data Stored Locally on Your Device
- **Imported Files & Notes:** Photos, videos, PDFs, documents, and notes that you explicitly choose via Android's Photo Picker or Storage Access Framework are copied into app-private storage and encrypted locally with AES-256-GCM.
- **Metadata Database:** File names, folder organization, sizes, timestamps, and thumbnails are stored locally in an encrypted SQLCipher database.
- **Settings & Lockout State:** Non-secret preferences (theme, auto-lock timeout, sort order, biometric toggle, and failed-attempt cooldown timestamp) are stored locally in Android DataStore.
- **Security Keys:** Cryptographic keys are protected locally using Android Keystore and your chosen PIN. Your plaintext PIN is never stored.

## 3. Permissions Used
- **No Internet Access:** The app cannot transmit data over the network.
- **No Broad Storage Permissions:** File imports and exports occur strictly when you select files using system pickers (Photo Picker and Storage Access Framework).
- **Optional Biometrics:** Used only if you explicitly enable biometric unlock in Vault Settings.

## 4. Backups, Retention & Deletion
Vault data is excluded from Android Auto Backup and device-to-device transfers. You may export or delete individual items or clear all vault contents from Vault Settings. Uninstalling the app or clearing app storage permanently deletes all locally stored vault data and encryption keys.

## 5. Changes to This Policy
Updates will be published at [Policy URL] with an updated effective date.
