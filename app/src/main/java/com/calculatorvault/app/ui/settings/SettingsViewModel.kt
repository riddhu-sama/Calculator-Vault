package com.calculatorvault.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.calculatorvault.app.core.AppContainer
import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.domain.LockTimeout
import com.calculatorvault.app.domain.PinEntryEvaluator
import com.calculatorvault.app.domain.StorageSummary
import com.calculatorvault.app.domain.ThemeMode
import com.calculatorvault.app.domain.UserPreferences
import com.calculatorvault.app.security.BiometricHelper
import com.calculatorvault.app.security.BiometricStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.crypto.Cipher

data class SettingsUiState(
    val prefs: UserPreferences = UserPreferences(),
    val storageSummary: StorageSummary? = null,
    val biometricStatus: BiometricStatus = BiometricStatus.UNAVAILABLE,
    val isBusy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
)

class SettingsViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val isBusy = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        container.preferencesRepository.preferences,
        container.vaultRepository.observeStorageSummary(),
        isBusy,
        message,
        error,
    ) { prefs, storage, busy, msg, err ->
        SettingsUiState(
            prefs = prefs,
            storageSummary = storage,
            biometricStatus = BiometricHelper.checkStatus(container.appContext),
            isBusy = busy,
            message = msg,
            error = err,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(biometricStatus = BiometricHelper.checkStatus(container.appContext)),
    )

    fun clearFeedback() {
        message.value = null
        error.value = null
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { container.preferencesRepository.setThemeMode(mode) }
    }

    fun setLockTimeout(timeout: LockTimeout) {
        viewModelScope.launch { container.preferencesRepository.setLockTimeout(timeout) }
    }

    fun enableBiometricWithCipher(authenticatedCipher: Cipher) {
        viewModelScope.launch {
            isBusy.value = true
            when (val res = withContext(Dispatchers.IO) { container.saveBiometricWrappedMasterKey(authenticatedCipher) }) {
                is VaultResult.Success -> {
                    container.preferencesRepository.setBiometricEnabled(true)
                    message.value = "Biometric unlock enabled using Android Keystore."
                }
                is VaultResult.Failure -> error.value = res.error.userMessage
            }
            isBusy.value = false
        }
    }

    fun disableBiometric() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.disableBiometricKey() }
            container.preferencesRepository.setBiometricEnabled(false)
            message.value = "Biometric unlock disabled."
        }
    }

    fun changePin(currentPin: CharArray, newPin: CharArray, confirmPin: CharArray, onSuccess: () -> Unit) {
        viewModelScope.launch {
            isBusy.value = true
            error.value = null
            if (!SensitiveBuffer.constantTimeEquals(newPin, confirmPin)) {
                SensitiveBuffer.clear(currentPin)
                SensitiveBuffer.clear(newPin)
                SensitiveBuffer.clear(confirmPin)
                isBusy.value = false
                error.value = "New PINs do not match."
                return@launch
            }
            SensitiveBuffer.clear(confirmPin)
            if (!PinEntryEvaluator.isValidPinFormat(newPin)) {
                SensitiveBuffer.clear(currentPin)
                SensitiveBuffer.clear(newPin)
                isBusy.value = false
                error.value = "PIN must be ${PinEntryEvaluator.MIN_PIN_LENGTH} to ${PinEntryEvaluator.MAX_PIN_LENGTH} digits."
                return@launch
            }

            val result = try {
                withContext(Dispatchers.Default) {
                    container.pinManager.changePin(currentPin, newPin)
                }
            } finally {
                SensitiveBuffer.clear(currentPin)
                SensitiveBuffer.clear(newPin)
            }
            isBusy.value = false
            when (result) {
                is VaultResult.Success -> {
                    result.value.close()
                    message.value = "PIN updated safely without re-encrypting files."
                    onSuccess()
                }
                is VaultResult.Failure -> error.value = result.error.userMessage
            }
        }
    }

    fun cleanTempCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.vaultRepository.cleanupTempFiles() }
            message.value = "Temporary preview/import files cleaned."
        }
    }

    fun clearEntireVault(currentPin: CharArray, onCleared: () -> Unit) {
        viewModelScope.launch {
            isBusy.value = true
            error.value = null
            val verify = try {
                withContext(Dispatchers.Default) {
                    container.pinManager.verifyPin(currentPin, isCalculatorEntry = false)
                }
            } finally {
                SensitiveBuffer.clear(currentPin)
            }
            when (verify) {
                is VaultResult.Failure -> {
                    isBusy.value = false
                    error.value = verify.error.userMessage
                }
                is VaultResult.Success -> {
                    verify.value.close()
                    when (val wipe = container.vaultRepository.clearAllContents()) {
                        is VaultResult.Success -> {
                            isBusy.value = false
                            onCleared()
                        }
                        is VaultResult.Failure -> {
                            isBusy.value = false
                            error.value = wipe.error.userMessage
                        }
                    }
                }
            }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SettingsViewModel(container) as T
                }
            }
    }
}
