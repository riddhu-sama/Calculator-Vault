package com.calculatorvault.app.security

import com.calculatorvault.app.core.VaultResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinManagerTest {
    private class FakeDeviceKeyWrapper : DeviceKeyWrapper {
        override fun wrap(plaintext: ByteArray): VaultResult<ByteArray> = VaultResult.Success(plaintext.copyOf())
        override fun unwrap(blob: ByteArray): VaultResult<ByteArray> = VaultResult.Success(blob.copyOf())
        override fun deleteKey() = Unit
    }

    private class InMemoryEnvelopeStorage : PinEnvelopeStorage {
        var bytes: ByteArray? = null
        override fun exists(): Boolean = bytes != null
        override fun read(): VaultResult<ByteArray> =
            bytes?.let { VaultResult.Success(it.copyOf()) }
                ?: VaultResult.Failure(com.calculatorvault.app.core.VaultError.DecryptionError("Missing"))
        override fun writeAtomic(bytes: ByteArray): VaultResult<Unit> {
            this.bytes = bytes.copyOf()
            return VaultResult.Success(Unit)
        }
        override fun delete(): VaultResult<Unit> {
            bytes = null
            return VaultResult.Success(Unit)
        }
    }

    private class InMemoryLockoutStore : LockoutStore {
        var attempts = 0
        var until = 0L
        override suspend fun getFailedAttempts(): Int = attempts
        override suspend fun getLockoutUntilEpochMs(): Long = until
        override suspend fun recordFailure(attempts: Int, lockoutUntilEpochMs: Long) {
            this.attempts = attempts
            this.until = lockoutUntilEpochMs
        }
        override suspend fun clear() {
            attempts = 0
            until = 0L
        }
    }

    @Test
    fun setupVerifyAndChangePinPreserveSameMasterKey() = runTest {
        var now = 1_000_000L
        val storage = InMemoryEnvelopeStorage()
        val lockout = InMemoryLockoutStore()
        val manager = PinManager(
            deviceKeyWrapper = FakeDeviceKeyWrapper(),
            envelopeStorage = storage,
            lockoutStore = lockout,
            pbkdf2Iterations = 10_000,
            clockEpochMs = { now },
        )

        val setup = (manager.setupNewPin("482917".toCharArray()) as VaultResult.Success).value
        val originalMaster = setup.masterKey.copyOf()
        setup.close()

        // Stored envelope must never contain plaintext PIN bytes.
        val rawStr = String(storage.bytes!!, Charsets.UTF_8)
        assertFalse(rawStr.contains("482917"))

        // Correct PIN unwraps identical master key.
        val verified = (manager.verifyPin("482917".toCharArray(), isCalculatorEntry = true) as VaultResult.Success).value
        assertArrayEquals(originalMaster, verified.masterKey)
        verified.close()

        // Change PIN preserves exact master key and invalidates old PIN.
        val changed = (manager.changePin("482917".toCharArray(), "917364".toCharArray()) as VaultResult.Success).value
        assertArrayEquals(originalMaster, changed.masterKey)
        changed.close()

        assertTrue(manager.verifyPin("482917".toCharArray(), isCalculatorEntry = true) is VaultResult.Failure)
        val newVerify = (manager.verifyPin("917364".toCharArray(), isCalculatorEntry = true) as VaultResult.Success).value
        assertArrayEquals(originalMaster, newVerify.masterKey)
        newVerify.close()
    }

    @Test
    fun rateLimitsRepeatedWrongPinsAndSkipsMismatchedLengthOnCalculator() = runTest {
        var now = 10_000L
        val lockout = InMemoryLockoutStore()
        val manager = PinManager(
            deviceKeyWrapper = FakeDeviceKeyWrapper(),
            envelopeStorage = InMemoryEnvelopeStorage(),
            lockoutStore = lockout,
            pbkdf2Iterations = 10_000,
            clockEpochMs = { now },
        )
        (manager.setupNewPin("482917".toCharArray()) as VaultResult.Success).value.close()

        // Typing 4-digit year "2026" on calculator when PIN is 6 digits must NOT increment lockout.
        repeat(6) {
            assertTrue(manager.verifyPin("2026".toCharArray(), isCalculatorEntry = true) is VaultResult.Failure)
        }
        assertEquals(0, lockout.attempts)

        // 5 wrong 6-digit attempts trigger 30-second cooldown.
        repeat(5) {
            assertTrue(manager.verifyPin("000000".toCharArray(), isCalculatorEntry = true) is VaultResult.Failure)
        }
        assertEquals(30L, manager.getRemainingLockoutSeconds())

        // Even correct PIN is rejected until cooldown expires.
        assertTrue(manager.verifyPin("482917".toCharArray(), isCalculatorEntry = true) is VaultResult.Failure)

        now += 31_000L
        assertEquals(0L, manager.getRemainingLockoutSeconds())
        val unlocked = manager.verifyPin("482917".toCharArray(), isCalculatorEntry = true)
        assertTrue(unlocked is VaultResult.Success)
        (unlocked as VaultResult.Success).value.close()
        assertEquals(0, lockout.attempts)
    }
}
