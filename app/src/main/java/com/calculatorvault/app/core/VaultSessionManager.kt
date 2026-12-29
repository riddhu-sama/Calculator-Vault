package com.calculatorvault.app.core

import android.os.SystemClock
import com.calculatorvault.app.database.VaultDatabase
import com.calculatorvault.app.database.VaultDatabaseProvider
import com.calculatorvault.app.security.VaultKeyBundle
import com.calculatorvault.app.storage.EncryptedFileStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

sealed interface VaultSessionState {
    data object Locked : VaultSessionState
    data object Unlocked : VaultSessionState
}

/**
 * Holds active encryption keys strictly in RAM for the duration of an unlocked session.
 * Wipes key material and closes SQLCipher database immediately on lock.
 */
class VaultSessionManager(
    private val databaseProvider: VaultDatabaseProvider,
    private val fileStorage: EncryptedFileStorage,
) {
    private val lock = Any()
    private var activeKeys: VaultKeyBundle? = null
    private var activeDb: VaultDatabase? = null
    private var lastActivityElapsedMs: Long = 0L
    private var backgroundedAtElapsedMs: Long? = null
    private val suppressNextBackgroundLock = AtomicBoolean(false)

    private val _sessionState = MutableStateFlow<VaultSessionState>(VaultSessionState.Locked)
    val sessionState: StateFlow<VaultSessionState> = _sessionState.asStateFlow()

    fun openSession(keyBundle: VaultKeyBundle): VaultResult<Unit> {
        synchronized(lock) {
            closeInternal()
            val dbResult = databaseProvider.open(keyBundle.databaseKey)
            return when (dbResult) {
                is VaultResult.Failure -> {
                    keyBundle.close()
                    dbResult
                }
                is VaultResult.Success -> {
                    activeKeys = keyBundle.copyOf()
                    keyBundle.close()
                    activeDb = dbResult.value
                    lastActivityElapsedMs = SystemClock.elapsedRealtime()
                    backgroundedAtElapsedMs = null
                    _sessionState.value = VaultSessionState.Unlocked
                    VaultResult.Success(Unit)
                }
            }
        }
    }

    fun lock() {
        synchronized(lock) {
            closeInternal()
            fileStorage.cleanupTempFiles()
            _sessionState.value = VaultSessionState.Locked
        }
    }

    fun isUnlocked(): Boolean = synchronized(lock) { activeKeys != null && activeDb != null }

    fun getDatabase(): VaultDatabase? = synchronized(lock) { activeDb }

    fun withFileKeyCopy(block: (ByteArray) -> VaultResult<*>): VaultResult<Any?> {
        val copy = synchronized(lock) { activeKeys?.fileEncryptionKey?.copyOf() }
            ?: return VaultResult.Failure(VaultError.AuthenticationError("Vault is locked."))
        return try {
            @Suppress("UNCHECKED_CAST")
            block(copy) as VaultResult<Any?>
        } finally {
            SensitiveBuffer.clear(copy)
        }
    }

    fun copyFileKey(): ByteArray? = synchronized(lock) { activeKeys?.fileEncryptionKey?.copyOf() }

    fun copyMasterKey(): ByteArray? = synchronized(lock) { activeKeys?.masterKey?.copyOf() }

    fun keyVersion(): Int = synchronized(lock) { activeKeys?.keyVersion ?: 1 }

    fun recordUserActivity() {
        synchronized(lock) {
            if (activeKeys != null) {
                lastActivityElapsedMs = SystemClock.elapsedRealtime()
            }
        }
    }

    /**
     * Suppresses locking across a single system picker / biometric overlay transition so selecting
     * a file to import does not lock the vault prematurely.
     */
    fun suppressNextBackgroundLock() {
        suppressNextBackgroundLock.set(true)
    }

    fun clearBackgroundLockSuppression() {
        suppressNextBackgroundLock.set(false)
    }

    fun onAppBackgrounded(timeoutSeconds: Int) {
        if (suppressNextBackgroundLock.getAndSet(false)) {
            return
        }
        synchronized(lock) {
            if (activeKeys == null) return
            if (timeoutSeconds <= 0) {
                closeInternal()
                fileStorage.cleanupTempFiles()
                _sessionState.value = VaultSessionState.Locked
            } else {
                backgroundedAtElapsedMs = SystemClock.elapsedRealtime()
            }
        }
    }

    fun onAppForegrounded(timeoutSeconds: Int): Boolean {
        val shouldLock = synchronized(lock) {
            if (activeKeys == null) return@synchronized false
            val bgAt = backgroundedAtElapsedMs
            backgroundedAtElapsedMs = null
            if (bgAt != null && timeoutSeconds >= 0) {
                val awayMs = SystemClock.elapsedRealtime() - bgAt
                awayMs >= timeoutSeconds * 1000L
            } else {
                false
            }
        }
        if (shouldLock) lock()
        return shouldLock
    }

    fun checkInactivityTimeout(timeoutSeconds: Int): Boolean {
        if (timeoutSeconds <= 0) return false
        val timedOut = synchronized(lock) {
            if (activeKeys == null) return@synchronized false
            val idleMs = SystemClock.elapsedRealtime() - lastActivityElapsedMs
            idleMs >= timeoutSeconds * 1000L
        }
        if (timedOut) lock()
        return timedOut
    }

    private fun closeInternal() {
        activeKeys?.close()
        activeKeys = null
        databaseProvider.close()
        activeDb = null
        backgroundedAtElapsedMs = null
    }
}
