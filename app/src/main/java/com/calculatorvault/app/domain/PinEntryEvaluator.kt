package com.calculatorvault.app.domain

/**
 * Defines the unambiguous rule distinguishing a secret PIN-entry attempt from an ordinary
 * mathematical calculation.
 *
 * Rule:
 * 1. The entry must be a fresh manual input (not the result of a previous calculation).
 * 2. The raw buffer must contain ONLY ASCII digits ('0'..'9') — no '+', '-', '×', '÷', '%',
 *    decimal point '.', or parentheses.
 * 3. Length must be within [MIN_PIN_LENGTH..MAX_PIN_LENGTH] (4..8 digits).
 *
 * Examples that CAN trigger PIN verification:
 *   "1234", "0042", "918273"
 * Examples that will NEVER trigger PIN verification:
 *   "1234+0", "0+1234", "1234.0", "-1234", "1234%", "(1234)", "123", "123456789"
 *   or pressing '=' on a previously evaluated result "1234".
 */
object PinEntryEvaluator {
    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 8
    const val RECOMMENDED_PIN_LENGTH = 6

    fun isValidPinFormat(pin: CharArray): Boolean =
        pin.size in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it in '0'..'9' }

    fun isPinCandidate(
        rawExpression: String,
        hasEvaluatedResult: Boolean,
    ): Boolean {
        if (hasEvaluatedResult) return false
        if (rawExpression.length !in MIN_PIN_LENGTH..MAX_PIN_LENGTH) return false
        return rawExpression.all { it in '0'..'9' }
    }

    fun isWeakPin(pin: CharArray): Boolean {
        if (pin.size < MIN_PIN_LENGTH) return true
        val allSame = pin.all { it == pin[0] }
        if (allSame) return true
        val ascending = (1 until pin.size).all { pin[it] - pin[it - 1] == 1 }
        val descending = (1 until pin.size).all { pin[it - 1] - pin[it] == 1 }
        return ascending || descending
    }
}
