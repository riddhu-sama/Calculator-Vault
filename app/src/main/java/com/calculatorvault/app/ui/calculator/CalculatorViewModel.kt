package com.calculatorvault.app.ui.calculator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.calculatorvault.app.core.AppContainer
import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.domain.CalculationResult
import com.calculatorvault.app.domain.CalculatorEngine
import com.calculatorvault.app.domain.PinEntryEvaluator
import com.calculatorvault.app.security.VaultKeyHierarchy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.crypto.Cipher

data class CalculatorUiState(
    val expression: String = "",
    val previewResult: String = "",
    val errorMessage: String? = null,
    val hasEvaluatedResult: Boolean = false,
    val isCheckingUnlock: Boolean = false,
    val showBiometricButton: Boolean = false,
    val lastHistory: String = "",
)

class CalculatorViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val _uiState = MutableStateFlow(CalculatorUiState())
    val uiState: StateFlow<CalculatorUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            container.preferencesRepository.preferences.collect { prefs ->
                val bioReady = prefs.biometricEnabled && container.biometricEnvelopeStorage.exists()
                _uiState.update { it.copy(showBiometricButton = bioReady) }
            }
        }
    }

    fun onDigit(digit: Char) {
        _uiState.update { state ->
            val updated = CalculatorEngine.appendDigit(state.expression, digit, state.hasEvaluatedResult)
            state.copy(
                expression = updated,
                previewResult = CalculatorEngine.evaluatePreview(updated).orEmpty(),
                errorMessage = null,
                hasEvaluatedResult = false,
            )
        }
    }

    fun onDecimal() {
        _uiState.update { state ->
            val updated = CalculatorEngine.appendDecimal(state.expression, state.hasEvaluatedResult)
            state.copy(
                expression = updated,
                previewResult = CalculatorEngine.evaluatePreview(updated).orEmpty(),
                errorMessage = null,
                hasEvaluatedResult = false,
            )
        }
    }

    fun onOperator(op: Char) {
        _uiState.update { state ->
            val updated = CalculatorEngine.appendOperator(state.expression, op)
            state.copy(
                expression = updated,
                previewResult = CalculatorEngine.evaluatePreview(updated).orEmpty(),
                errorMessage = null,
                hasEvaluatedResult = false,
            )
        }
    }

    fun onPercent() {
        _uiState.update { state ->
            val updated = CalculatorEngine.appendPercent(state.expression)
            state.copy(
                expression = updated,
                previewResult = CalculatorEngine.evaluatePreview(updated).orEmpty(),
                errorMessage = null,
                hasEvaluatedResult = false,
            )
        }
    }

    fun onToggleSign() {
        _uiState.update { state ->
            val updated = CalculatorEngine.toggleSign(state.expression)
            state.copy(
                expression = updated,
                previewResult = CalculatorEngine.evaluatePreview(updated).orEmpty(),
                errorMessage = null,
                hasEvaluatedResult = false,
            )
        }
    }

    fun onDelete() {
        _uiState.update { state ->
            val updated = CalculatorEngine.deleteLast(state.expression)
            state.copy(
                expression = updated,
                previewResult = CalculatorEngine.evaluatePreview(updated).orEmpty(),
                errorMessage = null,
                hasEvaluatedResult = false,
            )
        }
    }

    fun onClear() {
        _uiState.value = _uiState.value.copy(
            expression = "",
            previewResult = "",
            errorMessage = null,
            hasEvaluatedResult = false,
            lastHistory = "",
        )
    }

    fun onEquals(onVaultUnlocked: () -> Unit) {
        val current = _uiState.value
        if (current.expression.isBlank() || current.isCheckingUnlock) return

        val rawExpression = current.expression
        val shouldTryPin = PinEntryEvaluator.isPinCandidate(
            rawExpression = rawExpression,
            hasEvaluatedResult = current.hasEvaluatedResult,
        )

        if (shouldTryPin && container.pinManager.hasConfiguredPin()) {
            _uiState.update { it.copy(isCheckingUnlock = true, errorMessage = null) }
            val candidateChars = rawExpression.toCharArray()
            viewModelScope.launch {
                val result = try {
                    withContext(Dispatchers.Default) {
                        container.pinManager.verifyPin(candidateChars, isCalculatorEntry = true)
                    }
                } finally {
                    SensitiveBuffer.clear(candidateChars)
                }

                when (result) {
                    is VaultResult.Success -> {
                        val openResult = withContext(Dispatchers.IO) {
                            container.sessionManager.openSession(result.value)
                        }
                        if (openResult is VaultResult.Success) {
                            _uiState.update {
                                it.copy(
                                    expression = "",
                                    previewResult = "",
                                    lastHistory = "",
                                    errorMessage = null,
                                    hasEvaluatedResult = false,
                                    isCheckingUnlock = false,
                                )
                            }
                            onVaultUnlocked()
                        } else {
                            // Never leak vault existence loudly on the calculator screen.
                            applyArithmeticEvaluation(rawExpression)
                        }
                    }
                    is VaultResult.Failure -> {
                        // Stealth: failed PIN candidates evaluate silently as ordinary numbers.
                        applyArithmeticEvaluation(rawExpression)
                    }
                }
            }
        } else {
            applyArithmeticEvaluation(rawExpression)
        }
    }

    fun unlockWithBiometricCipher(cipher: Cipher, onVaultUnlocked: () -> Unit) {
        viewModelScope.launch {
            val masterResult = withContext(Dispatchers.IO) {
                container.decryptMasterKeyWithBiometric(cipher)
            }
            when (masterResult) {
                is VaultResult.Success -> {
                    val master = masterResult.value
                    val openResult = try {
                        val bundle = VaultKeyHierarchy.deriveBundle(master, VaultKeyHierarchy.CURRENT_KEY_VERSION)
                        withContext(Dispatchers.IO) {
                            container.sessionManager.openSession(bundle)
                        }
                    } finally {
                        SensitiveBuffer.clear(master)
                    }
                    if (openResult is VaultResult.Success) {
                        _uiState.update {
                            it.copy(expression = "", previewResult = "", lastHistory = "", errorMessage = null)
                        }
                        onVaultUnlocked()
                    }
                }
                is VaultResult.Failure -> {
                    // Leave user on normal calculator; PIN unlock remains available.
                }
            }
        }
    }

    private fun applyArithmeticEvaluation(rawExpression: String) {
        when (val calc = CalculatorEngine.evaluate(rawExpression)) {
            is CalculationResult.Success -> {
                _uiState.update {
                    it.copy(
                        lastHistory = rawExpression,
                        expression = calc.displayValue,
                        previewResult = "",
                        errorMessage = null,
                        hasEvaluatedResult = true,
                        isCheckingUnlock = false,
                    )
                }
            }
            is CalculationResult.Error -> {
                _uiState.update {
                    it.copy(
                        errorMessage = calc.message,
                        previewResult = "",
                        isCheckingUnlock = false,
                    )
                }
            }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return CalculatorViewModel(container) as T
                }
            }
    }
}
