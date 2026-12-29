package com.calculatorvault.app.security

import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultError
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.domain.PinEntryEvaluator

/**
 * Manages PIN setup, verification, PIN rotation, and rate limiting.
 *
 * Security design:
 * - Raw PIN is NEVER stored on disk, in Room, in DataStore, or in logs.
 * - Master key is cryptographically random (32 bytes), NEVER derived from the PIN.
 * - PIN derives a KEK via PBKDF2WithHmacSHA256 (210,000 iterations) to AES-256-GCM wrap the VMK.
 * - The wrapped envelope is then wrapped a second time by the device-bound Android Keystore KEK.
 * - No master PIN, recovery backdoor, or developer bypass exists.
 */
class PinManager(
    private val deviceKeyWrapper: DeviceKeyWrapper,
    private val envelopeStorage: PinEnvelopeStorage,
    private val lockoutStore: LockoutStore,
    private val pbkdf2Iterations: Int = CryptoEngine.DEFAULT_PBKDF2_ITERATIONS,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
    fun hasConfiguredPin(): Boolean = envelopeStorage.exists()

    suspend fun getRemainingLockoutSeconds(): Long {
        val until = lockoutStore.getLockoutUntilEpochMs()
        val now = clockEpochMs()
        return if (until > now) ((until - now) + 999L) / 1000L else 0L
    }

    suspend fun setupNewPin(pin: CharArray): VaultResult<VaultKeyBundle> {
        val pinCopy = pin.copyOf()
        return try {
            if (!PinEntryEvaluator.isValidPinFormat(pinCopy)) {
                return VaultResult.Failure(
                    VaultError.AuthenticationError(
                        "PIN must be ${PinEntryEvaluator.MIN_PIN_LENGTH} to ${PinEntryEvaluator.MAX_PIN_LENGTH} digits."
                    )
                )
            }
            val masterKey = VaultKeyHierarchy.generateMasterKey()
            try {
                when (val saveResult = wrapAndPersistMasterKey(masterKey, pinCopy, VaultKeyHierarchy.CURRENT_KEY_VERSION)) {
                    is VaultResult.Failure -> saveResult
                    is VaultResult.Success -> {
                        lockoutStore.clear()
                        VaultResult.Success(VaultKeyHierarchy.deriveBundle(masterKey, VaultKeyHierarchy.CURRENT_KEY_VERSION))
                    }
                }
            } finally {
                SensitiveBuffer.clear(masterKey)
            }
        } finally {
            SensitiveBuffer.clear(pinCopy)
        }
    }

    /**
     * Verifies a PIN attempt. When [isCalculatorEntry] is true, inputs whose length does not
     * match the encrypted envelope's configured PIN length are rejected silently without
     * incrementing the failed-attempt counter so ordinary numbers like "2026=" do not cause lockout.
     */
    suspend fun verifyPin(
        pin: CharArray,
        isCalculatorEntry: Boolean = false,
    ): VaultResult<VaultKeyBundle> {
        val pinCopy = pin.copyOf()
        return try {
            if (!envelopeStorage.exists()) {
                return VaultResult.Failure(VaultError.AuthenticationError("Vault is not configured."))
            }
            val remainingSec = getRemainingLockoutSeconds()
            if (remainingSec > 0L) {
                return VaultResult.Failure(
                    VaultError.AuthenticationError(
                        userMessage = "Too many attempts. Try again in ${remainingSec}s.",
                        remainingLockoutSeconds = remainingSec,
                    )
                )
            }
            if (!PinEntryEvaluator.isValidPinFormat(pinCopy)) {
                return VaultResult.Failure(VaultError.AuthenticationError("Incorrect PIN."))
            }

            val envelope = when (val envResult = loadEnvelope()) {
                is VaultResult.Failure -> return envResult
                is VaultResult.Success -> envResult.value
            }

            if (isCalculatorEntry && pinCopy.size != envelope.pinLength) {
                return VaultResult.Failure(VaultError.AuthenticationError("Incorrect PIN."))
            }

            val pdk = when (val kdfResult = CryptoEngine.derivePinKey(pinCopy, envelope.salt, envelope.iterations)) {
                is VaultResult.Failure -> return kdfResult
                is VaultResult.Success -> kdfResult.value
            }

            val masterKey = try {
                when (val unwrapResult = CryptoEngine.decryptBytes(envelope.wrappedMasterKey, pdk, envelope.metadataAad())) {
                    is VaultResult.Success -> unwrapResult.value
                    is VaultResult.Failure -> {
                        val nextAttempt = recordFailedAttempt()
                        return VaultResult.Failure(
                            VaultError.AuthenticationError(
                                userMessage = if (nextAttempt > 0L) {
                                    "Too many attempts. Try again in ${nextAttempt}s."
                                } else {
                                    "Incorrect PIN."
                                },
                                remainingLockoutSeconds = nextAttempt,
                            )
                        )
                    }
                }
            } finally {
                SensitiveBuffer.clear(pdk)
            }

            try {
                if (masterKey.size != CryptoEngine.AES_KEY_SIZE_BYTES) {
                    return VaultResult.Failure(VaultError.DecryptionError("Unwrapped vault key is invalid."))
                }
                lockoutStore.clear()
                VaultResult.Success(VaultKeyHierarchy.deriveBundle(masterKey, envelope.keyVersion))
            } finally {
                SensitiveBuffer.clear(masterKey)
            }
        } finally {
            SensitiveBuffer.clear(pinCopy)
        }
    }

    suspend fun changePin(
        currentPin: CharArray,
        newPin: CharArray,
    ): VaultResult<VaultKeyBundle> {
        val currentCopy = currentPin.copyOf()
        val newCopy = newPin.copyOf()
        return try {
            if (!PinEntryEvaluator.isValidPinFormat(newCopy)) {
                return VaultResult.Failure(
                    VaultError.AuthenticationError(
                        "New PIN must be ${PinEntryEvaluator.MIN_PIN_LENGTH} to ${PinEntryEvaluator.MAX_PIN_LENGTH} digits."
                    )
                )
            }
            val bundle = when (val verify = verifyPin(currentCopy, isCalculatorEntry = false)) {
                is VaultResult.Failure -> return verify
                is VaultResult.Success -> verify.value
            }
            try {
                // Re-wrap the SAME master key so encrypted files and database remain valid atomically.
                when (val save = wrapAndPersistMasterKey(bundle.masterKey, newCopy, bundle.keyVersion)) {
                    is VaultResult.Failure -> save
                    is VaultResult.Success -> VaultResult.Success(bundle.copyOf())
                }
            } finally {
                bundle.close()
            }
        } finally {
            SensitiveBuffer.clear(currentCopy)
            SensitiveBuffer.clear(newCopy)
        }
    }

    suspend fun wipeKeyMaterial(): VaultResult<Unit> {
        val deleteResult = envelopeStorage.delete()
        deviceKeyWrapper.deleteKey()
        lockoutStore.clear()
        return deleteResult
    }

    private fun wrapAndPersistMasterKey(
        masterKey: ByteArray,
        pin: CharArray,
        keyVersion: Int,
    ): VaultResult<Unit> {
        val salt = CryptoEngine.generateRandomBytes(CryptoEngine.SALT_SIZE_BYTES)
        val pdk = when (val derived = CryptoEngine.derivePinKey(pin, salt, pbkdf2Iterations)) {
            is VaultResult.Failure -> return derived
            is VaultResult.Success -> derived.value
        }
        return try {
            val draft = VaultKeyHierarchy.PinWrappedEnvelope(
                formatVersion = 1,
                keyVersion = keyVersion,
                pinLength = pin.size,
                iterations = pbkdf2Iterations,
                salt = salt,
                wrappedMasterKey = ByteArray(0),
            )
            val wrappedMaster = when (val enc = CryptoEngine.encryptBytes(masterKey, pdk, draft.metadataAad())) {
                is VaultResult.Failure -> return enc
                is VaultResult.Success -> enc.value
            }
            val serialized = draft.copy(wrappedMasterKey = wrappedMaster).serialize()
            val deviceWrapped = when (val wrap = deviceKeyWrapper.wrap(serialized)) {
                is VaultResult.Failure -> return wrap
                is VaultResult.Success -> wrap.value
            }
            envelopeStorage.writeAtomic(deviceWrapped)
        } finally {
            SensitiveBuffer.clear(pdk)
        }
    }

    private fun loadEnvelope(): VaultResult<VaultKeyHierarchy.PinWrappedEnvelope> {
        val raw = when (val read = envelopeStorage.read()) {
            is VaultResult.Failure -> return read
            is VaultResult.Success -> read.value
        }
        val unwrapped = when (val dec = deviceKeyWrapper.unwrap(raw)) {
            is VaultResult.Failure -> return dec
            is VaultResult.Success -> dec.value
        }
        return try {
            VaultKeyHierarchy.PinWrappedEnvelope.deserialize(unwrapped)
        } finally {
            SensitiveBuffer.clear(unwrapped)
        }
    }

    private suspend fun recordFailedAttempt(): Long {
        val attempts = lockoutStore.getFailedAttempts() + 1
        val cooldownSec = lockoutSecondsForAttempts(attempts)
        val until = if (cooldownSec > 0L) clockEpochMs() + cooldownSec * 1000L else 0L
        lockoutStore.recordFailure(attempts, until)
        return cooldownSec
    }

    companion object {
        fun lockoutSecondsForAttempts(attempts: Int): Long = when {
            attempts >= 10 -> 300L
            attempts >= 8 -> 120L
            attempts >= 5 -> 30L
            else -> 0L
        }
    }
}
