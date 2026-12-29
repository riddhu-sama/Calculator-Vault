package com.calculatorvault.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.calculatorvault.app.domain.LockTimeout
import com.calculatorvault.app.domain.SortOrder
import com.calculatorvault.app.domain.ThemeMode
import com.calculatorvault.app.domain.UserPreferences
import com.calculatorvault.app.security.LockoutStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.vaultPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "calculator_vault_prefs",
)

/**
 * Stores ONLY non-secret preferences and rate-limiting counters.
 * NEVER store plaintext PINs, hashes, encryption keys, or vault filenames here.
 */
class PreferencesRepository(private val context: Context) : LockoutStore {
    private object Keys {
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LOCK_TIMEOUT_SECONDS = intPreferencesKey("lock_timeout_seconds")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val FAILED_PIN_ATTEMPTS = intPreferencesKey("failed_pin_attempts")
        val LOCKOUT_UNTIL_EPOCH_MS = longPreferencesKey("lockout_until_epoch_ms")
    }

    val preferences: Flow<UserPreferences> = context.vaultPreferencesDataStore.data
        .catch { ex ->
            if (ex is IOException) emit(emptyPreferences()) else throw ex
        }
        .map { prefs ->
            UserPreferences(
                hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
                themeMode = ThemeMode.safeValueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name),
                lockTimeout = LockTimeout.fromSeconds(prefs[Keys.LOCK_TIMEOUT_SECONDS] ?: LockTimeout.SECONDS_30.seconds),
                biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
                sortOrder = SortOrder.safeValueOf(prefs[Keys.SORT_ORDER] ?: SortOrder.DATE_DESC.name),
                failedPinAttempts = prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0,
                lockoutUntilEpochMs = prefs[Keys.LOCKOUT_UNTIL_EPOCH_MS] ?: 0L,
            )
        }

    suspend fun current(): UserPreferences = preferences.first()

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.vaultPreferencesDataStore.edit { it[Keys.HAS_COMPLETED_ONBOARDING] = completed }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.vaultPreferencesDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLockTimeout(timeout: LockTimeout) {
        context.vaultPreferencesDataStore.edit { it[Keys.LOCK_TIMEOUT_SECONDS] = timeout.seconds }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.vaultPreferencesDataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setSortOrder(order: SortOrder) {
        context.vaultPreferencesDataStore.edit { it[Keys.SORT_ORDER] = order.name }
    }

    override suspend fun getFailedAttempts(): Int = current().failedPinAttempts

    override suspend fun getLockoutUntilEpochMs(): Long = current().lockoutUntilEpochMs

    override suspend fun recordFailure(attempts: Int, lockoutUntilEpochMs: Long) {
        context.vaultPreferencesDataStore.edit {
            it[Keys.FAILED_PIN_ATTEMPTS] = attempts
            it[Keys.LOCKOUT_UNTIL_EPOCH_MS] = lockoutUntilEpochMs
        }
    }

    override suspend fun clear() {
        context.vaultPreferencesDataStore.edit {
            it[Keys.FAILED_PIN_ATTEMPTS] = 0
            it[Keys.LOCKOUT_UNTIL_EPOCH_MS] = 0L
        }
    }
}
