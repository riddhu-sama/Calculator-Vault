package com.calculatorvault.app.core

sealed interface VaultResult<out T> {
    data class Success<out T>(val value: T) : VaultResult<T>
    data class Failure(val error: VaultError) : VaultResult<Nothing>
}

inline fun <T, R> VaultResult<T>.map(transform: (T) -> R): VaultResult<R> = when (this) {
    is VaultResult.Success -> VaultResult.Success(transform(value))
    is VaultResult.Failure -> this
}

inline fun <T> VaultResult<T>.onSuccess(action: (T) -> Unit): VaultResult<T> {
    if (this is VaultResult.Success) action(value)
    return this
}

inline fun <T> VaultResult<T>.onFailure(action: (VaultError) -> Unit): VaultResult<T> {
    if (this is VaultResult.Failure) action(error)
    return this
}

sealed class VaultError(
    val userMessage: String,
    val causeThrowable: Throwable? = null,
) {
    class AuthenticationError(
        userMessage: String = "Authentication failed. Please try again.",
        val remainingLockoutSeconds: Long = 0L,
        causeThrowable: Throwable? = null,
    ) : VaultError(userMessage, causeThrowable)

    class EncryptionError(
        userMessage: String = "Could not encrypt this item safely.",
        causeThrowable: Throwable? = null,
    ) : VaultError(userMessage, causeThrowable)

    class DecryptionError(
        userMessage: String = "Could not verify or decrypt this item. The data or key may be corrupted.",
        causeThrowable: Throwable? = null,
    ) : VaultError(userMessage, causeThrowable)

    class StorageError(
        userMessage: String = "Storage operation failed. Check available device space.",
        causeThrowable: Throwable? = null,
    ) : VaultError(userMessage, causeThrowable)

    class DatabaseError(
        userMessage: String = "Vault database error occurred. Existing files were left untouched.",
        causeThrowable: Throwable? = null,
    ) : VaultError(userMessage, causeThrowable)

    class ImportError(
        userMessage: String = "Import was cancelled or interrupted. No partial file was saved.",
        causeThrowable: Throwable? = null,
    ) : VaultError(userMessage, causeThrowable)

    class ExportError(
        userMessage: String = "Export failed. No vault data was removed.",
        causeThrowable: Throwable? = null,
    ) : VaultError(userMessage, causeThrowable)

    class FileFormatError(
        userMessage: String = "This file format is unsupported or malformed.",
        causeThrowable: Throwable? = null,
    ) : VaultError(userMessage, causeThrowable)

    class PermissionError(
        userMessage: String = "Access to the selected file was denied or revoked.",
        causeThrowable: Throwable? = null,
    ) : VaultError(userMessage, causeThrowable)

    class UnexpectedError(
        userMessage: String = "An unexpected error occurred.",
        causeThrowable: Throwable? = null,
    ) : VaultError(userMessage, causeThrowable)
}

class VaultException(val error: VaultError) : Exception(error.userMessage, error.causeThrowable)
