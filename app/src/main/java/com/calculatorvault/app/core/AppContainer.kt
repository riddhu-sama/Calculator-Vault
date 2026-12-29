package com.calculatorvault.app.core

import android.content.Context
import com.calculatorvault.app.data.PreferencesRepository
import com.calculatorvault.app.data.VaultRepository
import com.calculatorvault.app.database.VaultDatabaseProvider
import com.calculatorvault.app.security.AndroidKeystoreKeyWrapper
import com.calculatorvault.app.security.AtomicFilePinEnvelopeStorage
import com.calculatorvault.app.security.BiometricBlobCodec
import com.calculatorvault.app.security.PinManager
import com.calculatorvault.app.storage.EncryptedFileStorage
import javax.crypto.Cipher

/**
 * Manual dependency injection container initialized once per process.
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val preferencesRepository = PreferencesRepository(appContext)
    val keystoreWrapper = AndroidKeystoreKeyWrapper()
    val pinEnvelopeStorage = AtomicFilePinEnvelopeStorage(appContext, "vault_key_envelope_v1.bin")
    val biometricEnvelopeStorage = AtomicFilePinEnvelopeStorage(appContext, "vault_bio_envelope_v1.bin")
    val pinManager = PinManager(
        deviceKeyWrapper = keystoreWrapper,
        envelopeStorage = pinEnvelopeStorage,
        lockoutStore = preferencesRepository,
    )

    val fileStorage = EncryptedFileStorage(appContext)
    val databaseProvider = VaultDatabaseProvider(appContext)
    val sessionManager = VaultSessionManager(databaseProvider, fileStorage)
    val vaultRepository = VaultRepository(sessionManager, fileStorage)

    fun saveBiometricWrappedMasterKey(authenticatedCipher: Cipher): VaultResult<Unit> {
        val masterKey = sessionManager.copyMasterKey()
            ?: return VaultResult.Failure(VaultError.AuthenticationError("Vault is locked."))
        return try {
            val iv = authenticatedCipher.iv
            val ciphertext = authenticatedCipher.doFinal(masterKey)
            val encoded = BiometricBlobCodec.encode(iv, ciphertext)
            biometricEnvelopeStorage.writeAtomic(encoded)
        } catch (e: Throwable) {
            VaultResult.Failure(VaultError.EncryptionError("Could not save biometric unlock key.", e))
        } finally {
            SensitiveBuffer.clear(masterKey)
        }
    }

    fun prepareBiometricDecryptCipher(): VaultResult<Cipher> {
        val encoded = when (val read = biometricEnvelopeStorage.read()) {
            is VaultResult.Success -> read.value
            is VaultResult.Failure -> return read
        }
        val decoded = BiometricBlobCodec.decode(encoded)
            ?: return VaultResult.Failure(VaultError.AuthenticationError("Biometric key data is invalid. Use your PIN."))
        return try {
            keystoreWrapper.createBiometricDecryptCipher(decoded.first)
        } finally {
            BiometricBlobCodec.wipePair(decoded)
        }
    }

    fun decryptMasterKeyWithBiometric(authenticatedCipher: Cipher): VaultResult<ByteArray> {
        val encoded = when (val read = biometricEnvelopeStorage.read()) {
            is VaultResult.Success -> read.value
            is VaultResult.Failure -> return read
        }
        val decoded = BiometricBlobCodec.decode(encoded)
            ?: return VaultResult.Failure(VaultError.AuthenticationError("Biometric key data is invalid."))
        return try {
            val master = authenticatedCipher.doFinal(decoded.second)
            VaultResult.Success(master)
        } catch (e: Throwable) {
            VaultResult.Failure(VaultError.AuthenticationError("Biometric decryption failed. Use your PIN.", causeThrowable = e))
        } finally {
            BiometricBlobCodec.wipePair(decoded)
        }
    }

    fun disableBiometricKey() {
        biometricEnvelopeStorage.delete()
        keystoreWrapper.deleteAlias(AndroidKeystoreKeyWrapper.DEFAULT_BIO_KEK_ALIAS)
    }
}
