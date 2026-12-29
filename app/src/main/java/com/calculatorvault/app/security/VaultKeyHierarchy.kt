package com.calculatorvault.app.security

import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultError
import com.calculatorvault.app.core.VaultResult
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * In-memory derived key bundle for an active unlocked vault session.
 * Call [close] when locking to zero all raw key arrays.
 */
class VaultKeyBundle(
    val masterKey: ByteArray,
    val fileEncryptionKey: ByteArray,
    val databaseKey: ByteArray,
    val keyVersion: Int,
) : Closeable {
    fun copyOf(): VaultKeyBundle = VaultKeyBundle(
        masterKey = masterKey.copyOf(),
        fileEncryptionKey = fileEncryptionKey.copyOf(),
        databaseKey = databaseKey.copyOf(),
        keyVersion = keyVersion,
    )

    override fun close() {
        SensitiveBuffer.clear(masterKey)
        SensitiveBuffer.clear(fileEncryptionKey)
        SensitiveBuffer.clear(databaseKey)
    }
}

object VaultKeyHierarchy {
    const val CURRENT_KEY_VERSION = 1

    private val ENVELOPE_MAGIC = byteArrayOf('C'.code.toByte(), 'V'.code.toByte(), 'K'.code.toByte(), '1'.code.toByte())
    private val FILE_KEY_INFO = "CalculatorVault/v1/file-aes-256-gcm".toByteArray(StandardCharsets.UTF_8)
    private val DB_KEY_INFO = "CalculatorVault/v1/room-sqlcipher".toByteArray(StandardCharsets.UTF_8)

    fun generateMasterKey(): ByteArray = CryptoEngine.generateRandomBytes(CryptoEngine.AES_KEY_SIZE_BYTES)

    fun deriveBundle(masterKey: ByteArray, keyVersion: Int = CURRENT_KEY_VERSION): VaultKeyBundle {
        require(masterKey.size == CryptoEngine.AES_KEY_SIZE_BYTES) { "Master key must be 32 bytes" }
        val versionSalt = ByteBuffer.allocate(4).putInt(keyVersion).array()
        val fileKey = CryptoEngine.hkdfSha256(
            ikm = masterKey,
            salt = versionSalt,
            info = FILE_KEY_INFO,
            outputLength = CryptoEngine.AES_KEY_SIZE_BYTES,
        )
        val dbKey = CryptoEngine.hkdfSha256(
            ikm = masterKey,
            salt = versionSalt,
            info = DB_KEY_INFO,
            outputLength = CryptoEngine.AES_KEY_SIZE_BYTES,
        )
        return VaultKeyBundle(
            masterKey = masterKey.copyOf(),
            fileEncryptionKey = fileKey,
            databaseKey = dbKey,
            keyVersion = keyVersion,
        )
    }

    data class PinWrappedEnvelope(
        val formatVersion: Byte,
        val keyVersion: Int,
        val pinLength: Int,
        val iterations: Int,
        val salt: ByteArray,
        val wrappedMasterKey: ByteArray,
    ) {
        fun metadataAad(): ByteArray {
            return ByteBuffer.allocate(4 + 1 + 4 + 1 + 4 + 1 + salt.size)
                .put(ENVELOPE_MAGIC)
                .put(formatVersion)
                .putInt(keyVersion)
                .put(pinLength.toByte())
                .putInt(iterations)
                .put(salt.size.toByte())
                .put(salt)
                .array()
        }

        fun serialize(): ByteArray {
            val out = ByteArrayOutputStream()
            val dos = DataOutputStream(out)
            dos.write(ENVELOPE_MAGIC)
            dos.writeByte(formatVersion.toInt())
            dos.writeInt(keyVersion)
            dos.writeByte(pinLength)
            dos.writeInt(iterations)
            dos.writeByte(salt.size)
            dos.write(salt)
            dos.writeInt(wrappedMasterKey.size)
            dos.write(wrappedMasterKey)
            dos.flush()
            return out.toByteArray()
        }

        companion object {
            fun deserialize(bytes: ByteArray): VaultResult<PinWrappedEnvelope> {
                return try {
                    val dis = DataInputStream(ByteArrayInputStream(bytes))
                    val magic = ByteArray(4)
                    dis.readFully(magic)
                    if (!SensitiveBuffer.constantTimeEquals(magic, ENVELOPE_MAGIC)) {
                        return VaultResult.Failure(VaultError.DecryptionError("Unrecognized key envelope format."))
                    }
                    val formatVersion = dis.readByte()
                    if (formatVersion != 1.toByte()) {
                        return VaultResult.Failure(VaultError.DecryptionError("Unsupported key envelope version."))
                    }
                    val keyVersion = dis.readInt()
                    val pinLength = dis.readUnsignedByte()
                    val iterations = dis.readInt()
                    val saltLen = dis.readUnsignedByte()
                    if (pinLength !in 4..8 || iterations < 10_000 || saltLen !in 16..64) {
                        return VaultResult.Failure(VaultError.DecryptionError("Corrupted key envelope parameters."))
                    }
                    val salt = ByteArray(saltLen)
                    dis.readFully(salt)
                    val wrappedLen = dis.readInt()
                    if (wrappedLen < 32 || wrappedLen > 4096) {
                        return VaultResult.Failure(VaultError.DecryptionError("Invalid wrapped key length."))
                    }
                    val wrapped = ByteArray(wrappedLen)
                    dis.readFully(wrapped)
                    if (dis.read() != -1) {
                        return VaultResult.Failure(VaultError.DecryptionError("Unexpected trailing data in key envelope."))
                    }
                    VaultResult.Success(
                        PinWrappedEnvelope(
                            formatVersion = formatVersion,
                            keyVersion = keyVersion,
                            pinLength = pinLength,
                            iterations = iterations,
                            salt = salt,
                            wrappedMasterKey = wrapped,
                        )
                    )
                } catch (e: EOFException) {
                    VaultResult.Failure(VaultError.DecryptionError("Key envelope is truncated.", e))
                }
            }
        }
    }
}
