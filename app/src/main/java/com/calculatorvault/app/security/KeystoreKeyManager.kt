package com.calculatorvault.app.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultError
import com.calculatorvault.app.core.VaultResult
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface DeviceKeyWrapper {
    fun wrap(plaintext: ByteArray): VaultResult<ByteArray>
    fun unwrap(blob: ByteArray): VaultResult<ByteArray>
    fun deleteKey()
}

interface PinEnvelopeStorage {
    fun exists(): Boolean
    fun read(): VaultResult<ByteArray>
    fun writeAtomic(bytes: ByteArray): VaultResult<Unit>
    fun delete(): VaultResult<Unit>
}

interface LockoutStore {
    suspend fun getFailedAttempts(): Int
    suspend fun getLockoutUntilEpochMs(): Long
    suspend fun recordFailure(attempts: Int, lockoutUntilEpochMs: Long)
    suspend fun clear()
}

/**
 * Device-bound AES-256-GCM Key Encryption Key backed by Android Keystore.
 * Key material never leaves Keystore hardware/TEE backing when available.
 */
class AndroidKeystoreKeyWrapper(
    private val keyAlias: String = DEFAULT_DEVICE_KEK_ALIAS,
) : DeviceKeyWrapper {

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun getOrCreateKey(): SecretKey {
        val ks = loadKeyStore()
        val existing = ks.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun wrap(plaintext: ByteArray): VaultResult<ByteArray> {
        return try {
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext)
            val out = ByteArrayOutputStream(1 + iv.size + ciphertext.size)
            DataOutputStream(out).apply {
                writeByte(1)
                writeByte(iv.size)
                write(iv)
                writeInt(ciphertext.size)
                write(ciphertext)
                flush()
            }
            VaultResult.Success(out.toByteArray())
        } catch (e: KeyPermanentlyInvalidatedException) {
            VaultResult.Failure(VaultError.DecryptionError("Device keystore key was invalidated.", e))
        } catch (e: GeneralSecurityException) {
            VaultResult.Failure(VaultError.EncryptionError("Device keystore encryption failed.", e))
        }
    }

    override fun unwrap(blob: ByteArray): VaultResult<ByteArray> {
        return try {
            val ks = loadKeyStore()
            val key = ks.getKey(keyAlias, null) as? SecretKey
                ?: return VaultResult.Failure(VaultError.DecryptionError("Device keystore key is missing."))
            val dis = DataInputStream(blob.inputStream())
            val version = dis.readUnsignedByte()
            if (version != 1) {
                return VaultResult.Failure(VaultError.DecryptionError("Unsupported device envelope version."))
            }
            val ivLen = dis.readUnsignedByte()
            if (ivLen != CryptoEngine.GCM_IV_SIZE_BYTES) {
                return VaultResult.Failure(VaultError.DecryptionError("Invalid device envelope IV length."))
            }
            val iv = ByteArray(ivLen)
            dis.readFully(iv)
            val cipherLen = dis.readInt()
            if (cipherLen < CryptoEngine.GCM_TAG_BYTES || cipherLen > 16 * 1024) {
                return VaultResult.Failure(VaultError.DecryptionError("Invalid device envelope ciphertext length."))
            }
            val ciphertext = ByteArray(cipherLen)
            dis.readFully(ciphertext)
            if (dis.read() != -1) {
                return VaultResult.Failure(VaultError.DecryptionError("Corrupted device envelope trailing bytes."))
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(CryptoEngine.GCM_TAG_BITS, iv))
            VaultResult.Success(cipher.doFinal(ciphertext))
        } catch (e: KeyPermanentlyInvalidatedException) {
            VaultResult.Failure(VaultError.DecryptionError("Device keystore key was invalidated.", e))
        } catch (e: GeneralSecurityException) {
            VaultResult.Failure(VaultError.DecryptionError("Device keystore decryption failed.", e))
        } catch (e: IOException) {
            VaultResult.Failure(VaultError.DecryptionError("Device envelope is unreadable.", e))
        }
    }

    override fun deleteKey() {
        runCatching {
            val ks = loadKeyStore()
            if (ks.containsAlias(keyAlias)) {
                ks.deleteEntry(keyAlias)
            }
        }
    }

    /**
     * Separate BIOMETRIC_STRONG Android Keystore key used ONLY when the user opts in to
     * biometric unlock. Invalidated automatically if new biometrics are enrolled.
     */
    fun createBiometricEncryptCipher(alias: String = DEFAULT_BIO_KEK_ALIAS): VaultResult<Cipher> {
        return try {
            val ks = loadKeyStore()
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias)
            }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val builder = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
            generator.init(builder.build())
            val key = generator.generateKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            VaultResult.Success(cipher)
        } catch (e: GeneralSecurityException) {
            VaultResult.Failure(VaultError.EncryptionError("Could not initialize biometric key.", e))
        }
    }

    fun createBiometricDecryptCipher(
        iv: ByteArray,
        alias: String = DEFAULT_BIO_KEK_ALIAS,
    ): VaultResult<Cipher> {
        return try {
            val ks = loadKeyStore()
            val key = ks.getKey(alias, null) as? SecretKey
                ?: return VaultResult.Failure(VaultError.AuthenticationError("Biometric key is unavailable. Use your PIN."))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(CryptoEngine.GCM_TAG_BITS, iv))
            VaultResult.Success(cipher)
        } catch (e: KeyPermanentlyInvalidatedException) {
            deleteAlias(alias)
            VaultResult.Failure(VaultError.AuthenticationError("Biometrics changed on this device. Unlock with your PIN.", causeThrowable = e))
        } catch (e: GeneralSecurityException) {
            VaultResult.Failure(VaultError.AuthenticationError("Biometric unlock is unavailable. Use your PIN.", causeThrowable = e))
        }
    }

    fun deleteAlias(alias: String) {
        runCatching {
            val ks = loadKeyStore()
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias)
            }
        }
    }

    companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_DEVICE_KEK_ALIAS = "calculator_vault_device_kek_v1"
        const val DEFAULT_BIO_KEK_ALIAS = "calculator_vault_bio_kek_v1"
    }
}

class AtomicFilePinEnvelopeStorage(
    private val targetFile: File,
) : PinEnvelopeStorage {
    constructor(context: Context, fileName: String) : this(File(context.noBackupFilesDir, fileName))

    override fun exists(): Boolean = targetFile.exists() && targetFile.length() > 0L

    override fun read(): VaultResult<ByteArray> {
        if (!targetFile.exists()) {
            return VaultResult.Failure(VaultError.DecryptionError("Vault key file not found."))
        }
        return try {
            VaultResult.Success(targetFile.readBytes())
        } catch (e: IOException) {
            VaultResult.Failure(VaultError.StorageError("Unable to read vault key file.", e))
        }
    }

    override fun writeAtomic(bytes: ByteArray): VaultResult<Unit> {
        val parent = targetFile.parentFile ?: return VaultResult.Failure(VaultError.StorageError("Invalid storage path."))
        if (!parent.exists() && !parent.mkdirs()) {
            return VaultResult.Failure(VaultError.StorageError("Cannot create private key directory."))
        }
        val tmpFile = File(parent, "${targetFile.name}.${UUID.randomUUID()}.tmp")
        return try {
            FileOutputStream(tmpFile).use { fos ->
                fos.write(bytes)
                fos.flush()
                fos.fd.sync()
            }
            if (targetFile.exists() && !targetFile.delete()) {
                // Attempt direct rename override on POSIX filesystems.
            }
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            VaultResult.Success(Unit)
        } catch (e: IOException) {
            tmpFile.delete()
            VaultResult.Failure(VaultError.StorageError("Unable to save vault key file safely.", e))
        }
    }

    override fun delete(): VaultResult<Unit> {
        return try {
            if (targetFile.exists()) {
                val len = targetFile.length().coerceAtMost(4096L).toInt()
                if (len > 0) {
                    runCatching {
                        FileOutputStream(targetFile).use { fos ->
                            val zeros = ByteArray(len)
                            fos.write(zeros)
                            fos.flush()
                            fos.fd.sync()
                        }
                    }
                }
                if (!targetFile.delete()) {
                    return VaultResult.Failure(VaultError.StorageError("Could not delete key envelope."))
                }
            }
            VaultResult.Success(Unit)
        } catch (e: IOException) {
            VaultResult.Failure(VaultError.StorageError("Failed deleting key envelope.", e))
        }
    }
}

/**
 * Helper to serialize/deserialize the biometric-protected copy of the Vault Master Key.
 */
object BiometricBlobCodec {
    fun encode(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        return ByteBuffer.allocate(1 + 1 + iv.size + 4 + ciphertext.size)
            .put(1.toByte())
            .put(iv.size.toByte())
            .put(iv)
            .putInt(ciphertext.size)
            .put(ciphertext)
            .array()
    }

    fun decode(bytes: ByteArray): Pair<ByteArray, ByteArray>? {
        return try {
            val dis = DataInputStream(bytes.inputStream())
            val version = dis.readUnsignedByte()
            if (version != 1) return null
            val ivLen = dis.readUnsignedByte()
            if (ivLen != CryptoEngine.GCM_IV_SIZE_BYTES) return null
            val iv = ByteArray(ivLen)
            dis.readFully(iv)
            val ctLen = dis.readInt()
            if (ctLen < CryptoEngine.GCM_TAG_BYTES || ctLen > 4096) return null
            val ct = ByteArray(ctLen)
            dis.readFully(ct)
            if (dis.read() != -1) return null
            iv to ct
        } catch (_: IOException) {
            null
        }
    }

    fun wipePair(pair: Pair<ByteArray, ByteArray>?) {
        SensitiveBuffer.clear(pair?.first)
        SensitiveBuffer.clear(pair?.second)
    }
}
