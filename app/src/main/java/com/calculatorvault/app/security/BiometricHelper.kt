package com.calculatorvault.app.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.calculatorvault.app.core.VaultError
import com.calculatorvault.app.core.VaultResult
import javax.crypto.Cipher

enum class BiometricStatus {
    AVAILABLE,
    NONE_ENROLLED,
    UNAVAILABLE,
}

object BiometricHelper {
    private const val ALLOWED_AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_STRONG

    fun checkStatus(context: Context): BiometricStatus {
        val manager = BiometricManager.from(context)
        return when (manager.canAuthenticate(ALLOWED_AUTHENTICATORS)) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricStatus.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricStatus.NONE_ENROLLED
            else -> BiometricStatus.UNAVAILABLE
        }
    }

    fun authenticate(
        activity: FragmentActivity,
        cipher: Cipher,
        title: String,
        subtitle: String,
        negativeButtonText: String = "Use PIN",
        onResult: (VaultResult<Cipher>) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authedCipher = result.cryptoObject?.cipher
                    if (authedCipher != null) {
                        onResult(VaultResult.Success(authedCipher))
                    } else {
                        onResult(VaultResult.Failure(VaultError.AuthenticationError("Biometric cipher unavailable.")))
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    val message = if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_USER_CANCELED
                    ) {
                        "Biometric prompt cancelled."
                    } else {
                        errString.toString().ifBlank { "Biometric authentication failed." }
                    }
                    onResult(VaultResult.Failure(VaultError.AuthenticationError(message)))
                }

                override fun onAuthenticationFailed() {
                    // System keeps prompt open for retry until error/cancel/success.
                }
            },
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeButtonText)
            .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
            .setConfirmationRequired(true)
            .build()
        prompt.authenticate(promptInfo, BiometricPrompt.CryptoObject(cipher))
    }
}
