package com.calculatorvault.app.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.calculatorvault.app.core.AppContainer
import com.calculatorvault.app.core.SensitiveBuffer
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.domain.PinEntryEvaluator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class OnboardingStep { WELCOME, CREATE_PIN, CONFIRM_PIN }

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val enteredPin: String = "",
    val confirmPin: String = "",
    val weakPinWarning: Boolean = false,
    val errorMessage: String? = null,
    val isSaving: Boolean = false,
)

class OnboardingViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    fun startPinSetup() {
        _uiState.update { it.copy(step = OnboardingStep.CREATE_PIN, errorMessage = null) }
    }

    fun onPinChanged(value: String) {
        if (value.length > PinEntryEvaluator.MAX_PIN_LENGTH || !value.all { it in '0'..'9' }) return
        val weak = value.length >= PinEntryEvaluator.MIN_PIN_LENGTH && PinEntryEvaluator.isWeakPin(value.toCharArray())
        _uiState.update {
            it.copy(enteredPin = value, weakPinWarning = weak, errorMessage = null)
        }
    }

    fun onConfirmPinChanged(value: String) {
        if (value.length > PinEntryEvaluator.MAX_PIN_LENGTH || !value.all { it in '0'..'9' }) return
        _uiState.update { it.copy(confirmPin = value, errorMessage = null) }
    }

    fun proceedToConfirm() {
        val pin = _uiState.value.enteredPin
        if (pin.length !in PinEntryEvaluator.MIN_PIN_LENGTH..PinEntryEvaluator.MAX_PIN_LENGTH) {
            _uiState.update {
                it.copy(
                    errorMessage = "Enter ${PinEntryEvaluator.MIN_PIN_LENGTH} to ${PinEntryEvaluator.MAX_PIN_LENGTH} digits."
                )
            }
            return
        }
        _uiState.update { it.copy(step = OnboardingStep.CONFIRM_PIN, confirmPin = "", errorMessage = null) }
    }

    fun backToCreatePin() {
        _uiState.update { it.copy(step = OnboardingStep.CREATE_PIN, confirmPin = "", errorMessage = null) }
    }

    fun completeSetup(onFinished: () -> Unit) {
        val state = _uiState.value
        if (state.isSaving) return
        val first = state.enteredPin.toCharArray()
        val second = state.confirmPin.toCharArray()
        if (!SensitiveBuffer.constantTimeEquals(first, second)) {
            SensitiveBuffer.clear(first)
            SensitiveBuffer.clear(second)
            _uiState.update { it.copy(errorMessage = "PINs do not match. Please try again.") }
            return
        }
        SensitiveBuffer.clear(second)
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }

        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.Default) {
                    container.pinManager.setupNewPin(first)
                }
            } finally {
                SensitiveBuffer.clear(first)
            }
            when (result) {
                is VaultResult.Success -> {
                    // Close newly generated bundle immediately so the user experiences unlocking via Calculator.
                    result.value.close()
                    container.preferencesRepository.setOnboardingCompleted(true)
                    _uiState.value = OnboardingUiState()
                    onFinished()
                }
                is VaultResult.Failure -> {
                    _uiState.update {
                        it.copy(isSaving = false, errorMessage = result.error.userMessage)
                    }
                }
            }
        }
    }

    override fun onCleared() {
        _uiState.value = OnboardingUiState()
        super.onCleared()
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return OnboardingViewModel(container) as T
                }
            }
    }
}
