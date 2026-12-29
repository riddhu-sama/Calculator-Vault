package com.calculatorvault.app.domain

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

sealed interface CalculationResult {
    data class Success(val displayValue: String, val value: BigDecimal) : CalculationResult
    data class Error(val message: String) : CalculationResult
}

/**
 * Pure-Kotlin safe recursive-descent arithmetic expression parser.
 * Never evaluates arbitrary code. Uses BigDecimal with DECIMAL128 precision.
 */
object CalculatorEngine {
    const val MAX_EXPRESSION_LENGTH = 64
    private const val MAX_PARENTHESIS_DEPTH = 16
    private const val MAX_MAGNITUDE_DIGITS = 12
    private val MATH_CTX = MathContext.DECIMAL128
    private val DISPLAY_CTX = MathContext(12, RoundingMode.HALF_UP)
    private val UPPER_PLAIN_THRESHOLD = BigDecimal("1E12")
    private val LOWER_PLAIN_THRESHOLD = BigDecimal("1E-8")
    private val HUNDRED = BigDecimal("100")

    private val OPERATORS = setOf('+', '-', '×', '÷', '*', '/')

    fun evaluate(rawExpression: String): CalculationResult {
        val cleaned = rawExpression
            .trim()
            .replace(" ", "")
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')

        if (cleaned.isEmpty()) {
            return CalculationResult.Error("Enter an expression")
        }
        if (cleaned.length > MAX_EXPRESSION_LENGTH) {
            return CalculationResult.Error("Expression too long")
        }

        val parser = Parser(cleaned)
        return try {
            val result = parser.parseExpression()
            if (!parser.isAtEnd()) {
                return CalculationResult.Error("Malformed expression")
            }
            if (result.scale() < -1000 || result.precision() - result.scale() > 1000) {
                return CalculationResult.Error("Value out of range")
            }
            CalculationResult.Success(format(result), result)
        } catch (_: DivisionByZeroException) {
            CalculationResult.Error("Cannot divide by zero")
        } catch (_: ParseException) {
            CalculationResult.Error("Malformed expression")
        } catch (_: ArithmeticException) {
            CalculationResult.Error("Value out of range")
        } catch (_: NumberFormatException) {
            CalculationResult.Error("Malformed number")
        }
    }

    fun evaluatePreview(rawExpression: String): String? {
        if (rawExpression.isBlank()) return null
        val trimmed = rawExpression.trim().replace('×', '*').replace('÷', '/').replace('−', '-')
        if (trimmed.last() in OPERATORS || trimmed.last() == '(' || trimmed.last() == '.') {
            return null
        }
        if (trimmed.all { it.isDigit() || it == '.' }) {
            return null
        }
        return when (val result = evaluate(rawExpression)) {
            is CalculationResult.Success -> result.displayValue
            is CalculationResult.Error -> null
        }
    }

    fun format(value: BigDecimal): String {
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            return "0"
        }
        val rounded = value.round(DISPLAY_CTX).stripTrailingZeros()
        val abs = rounded.abs()
        return if (abs < UPPER_PLAIN_THRESHOLD && abs >= LOWER_PLAIN_THRESHOLD) {
            val plain = rounded.toPlainString()
            if (plain.length <= MAX_MAGNITUDE_DIGITS + 6) plain else rounded.toString()
        } else {
            rounded.toString()
        }
    }

    fun appendDigit(current: String, digit: Char, afterEvaluation: Boolean): String {
        if (digit !in '0'..'9') return current
        val base = if (afterEvaluation) "" else current
        if (base.length >= MAX_EXPRESSION_LENGTH) return base
        val lastNumber = currentNumberToken(base)
        if (lastNumber == "0" && digit == '0') return base
        if (lastNumber == "0") return base.dropLast(1) + digit
        return base + digit
    }

    fun appendDecimal(current: String, afterEvaluation: Boolean): String {
        val base = if (afterEvaluation) "" else current
        if (base.length >= MAX_EXPRESSION_LENGTH) return base
        val lastNumber = currentNumberToken(base)
        if (lastNumber.contains('.')) return base
        return if (base.isEmpty() || base.last() in OPERATORS || base.last() == '(') {
            base + "0."
        } else if (base.last() == '%' || base.last() == ')') {
            base
        } else {
            base + "."
        }
    }

    fun appendOperator(current: String, operator: Char): String {
        val normalized = when (operator) {
            '*' -> '×'
            '/' -> '÷'
            else -> operator
        }
        if (normalized !in setOf('+', '-', '×', '÷')) return current
        if (current.isEmpty()) {
            return if (normalized == '-') "-" else ""
        }
        if (current == "-") {
            return if (normalized == '-') "-" else ""
        }
        val last = current.last()
        return when {
            last in OPERATORS -> {
                if (current.length >= MAX_EXPRESSION_LENGTH) current
                else current.dropLast(1) + normalized
            }
            last == '.' -> current.dropLast(1) + normalized
            current.length >= MAX_EXPRESSION_LENGTH -> current
            else -> current + normalized
        }
    }

    fun appendPercent(current: String): String {
        if (current.isEmpty() || current.length >= MAX_EXPRESSION_LENGTH) return current
        val last = current.last()
        if (last.isDigit() || last == ')') {
            return "$current%"
        }
        return current
    }

    fun toggleSign(current: String): String {
        if (current.isEmpty()) return "-"
        if (current == "-") return ""
        if (current.endsWith(")")) {
            val openIdx = current.lastIndexOf("(-")
            if (openIdx >= 0) {
                val inner = current.substring(openIdx + 2, current.length - 1)
                if (inner.isNotEmpty() && inner.all { it.isDigit() || it == '.' }) {
                    return current.substring(0, openIdx) + inner
                }
            }
        }
        val tokenStart = currentNumberStartIndex(current)
        if (tokenStart == 0) {
            return if (current.startsWith("-")) current.drop(1) else "-$current"
        }
        val beforeToken = current.substring(0, tokenStart)
        val token = current.substring(tokenStart)
        if (token.isEmpty()) {
            return current
        }
        return when {
            beforeToken.endsWith("(-") -> beforeToken.dropLast(2) + token
            beforeToken.last() in OPERATORS || beforeToken.last() == '(' -> {
                "$beforeToken(-$token)"
            }
            else -> current
        }
    }

    fun deleteLast(current: String): String =
        if (current.isEmpty()) "" else current.dropLast(1)

    private fun currentNumberToken(expr: String): String =
        expr.substring(currentNumberStartIndex(expr))

    private fun currentNumberStartIndex(expr: String): Int {
        var idx = expr.length
        while (idx > 0 && (expr[idx - 1].isDigit() || expr[idx - 1] == '.')) {
            idx--
        }
        return idx
    }

    private class DivisionByZeroException : RuntimeException()
    private class ParseException : RuntimeException()

    private data class TermValue(val value: BigDecimal, val isStandalonePercent: Boolean)

    private class Parser(private val input: String) {
        private var pos = 0
        private var depth = 0

        fun isAtEnd(): Boolean = pos >= input.length

        private fun peek(): Char? = if (pos < input.length) input[pos] else null

        private fun advance(): Char = input[pos++]

        fun parseExpression(): BigDecimal {
            var left = parseTerm().value
            while (!isAtEnd()) {
                val op = peek() ?: break
                if (op != '+' && op != '-') break
                advance()
                val rightTerm = parseTerm()
                val right = if (rightTerm.isStandalonePercent) {
                    left.multiply(rightTerm.value, MATH_CTX)
                } else {
                    rightTerm.value
                }
                left = if (op == '+') {
                    left.add(right, MATH_CTX)
                } else {
                    left.subtract(right, MATH_CTX)
                }
            }
            return left
        }

        private fun parseTerm(): TermValue {
            val first = parseFactor()
            var value = first.value
            var standalonePercent = first.isStandalonePercent
            while (!isAtEnd()) {
                val op = peek() ?: break
                if (op != '*' && op != '/') break
                advance()
                standalonePercent = false
                val right = parseFactor().value
                value = if (op == '*') {
                    value.multiply(right, MATH_CTX)
                } else {
                    if (right.compareTo(BigDecimal.ZERO) == 0) {
                        throw DivisionByZeroException()
                    }
                    value.divide(right, MATH_CTX)
                }
            }
            return TermValue(value, standalonePercent)
        }

        private fun parseFactor(): TermValue {
            val c = peek() ?: throw ParseException()
            return when (c) {
                '+' -> {
                    advance()
                    parseFactor()
                }
                '-' -> {
                    advance()
                    val inner = parseFactor()
                    TermValue(inner.value.negate(), inner.isStandalonePercent)
                }
                else -> parsePrimaryWithPercent()
            }
        }

        private fun parsePrimaryWithPercent(): TermValue {
            var value = parsePrimary()
            var appliedPercent = false
            while (peek() == '%') {
                advance()
                value = value.divide(HUNDRED, MATH_CTX)
                appliedPercent = true
            }
            return TermValue(value, appliedPercent)
        }

        private fun parsePrimary(): BigDecimal {
            val c = peek() ?: throw ParseException()
            return if (c == '(') {
                if (++depth > MAX_PARENTHESIS_DEPTH) throw ParseException()
                advance()
                val value = parseExpression()
                if (peek() != ')') throw ParseException()
                advance()
                depth--
                value
            } else {
                parseNumber()
            }
        }

        private fun parseNumber(): BigDecimal {
            val start = pos
            var hasDigits = false
            var hasDot = false
            while (!isAtEnd()) {
                val ch = input[pos]
                if (ch.isDigit()) {
                    hasDigits = true
                    pos++
                } else if (ch == '.') {
                    if (hasDot) throw ParseException()
                    hasDot = true
                    pos++
                } else {
                    break
                }
            }
            if (!hasDigits) throw ParseException()
            val token = input.substring(start, pos)
            if (token == ".") throw ParseException()
            return BigDecimal(token, MATH_CTX)
        }
    }
}
