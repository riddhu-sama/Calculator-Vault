package com.calculatorvault.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculatorEngineTest {
    @Test
    fun respectsOperatorPrecedence() {
        val result = CalculatorEngine.evaluate("2+3×4")
        assertTrue(result is CalculationResult.Success)
        assertEquals("14", (result as CalculationResult.Success).displayValue)
    }

    @Test
    fun handlesDecimalsWithoutFloatingPointDrift() {
        val result = CalculatorEngine.evaluate("0.1+0.2")
        assertTrue(result is CalculationResult.Success)
        assertEquals("0.3", (result as CalculationResult.Success).displayValue)
    }

    @Test
    fun handlesPercentageSemantics() {
        val standalone = CalculatorEngine.evaluate("50%") as CalculationResult.Success
        assertEquals("0.5", standalone.displayValue)

        val addPercent = CalculatorEngine.evaluate("200+10%") as CalculationResult.Success
        assertEquals("220", addPercent.displayValue)

        val subPercent = CalculatorEngine.evaluate("200-10%") as CalculationResult.Success
        assertEquals("180", subPercent.displayValue)

        val mulPercent = CalculatorEngine.evaluate("100×25%") as CalculationResult.Success
        assertEquals("25", mulPercent.displayValue)
    }

    @Test
    fun handlesNegativesAndParentheses() {
        val result = CalculatorEngine.evaluate("5+(-3)×2") as CalculationResult.Success
        assertEquals("-1", result.displayValue)

        val toggled = CalculatorEngine.toggleSign("5+3")
        assertEquals("5+(-3)", toggled)
        val unToggled = CalculatorEngine.toggleSign(toggled)
        assertEquals("5+3", unToggled)
    }

    @Test
    fun rejectsDivisionByZero() {
        val result = CalculatorEngine.evaluate("42÷0")
        assertTrue(result is CalculationResult.Error)
        assertEquals("Cannot divide by zero", (result as CalculationResult.Error).message)
    }

    @Test
    fun rejectsMalformedAndOversizedExpressions() {
        assertTrue(CalculatorEngine.evaluate("5++") is CalculationResult.Error)
        assertTrue(CalculatorEngine.evaluate("1.2.3+1") is CalculationResult.Error)
        assertTrue(CalculatorEngine.evaluate("".padEnd(CalculatorEngine.MAX_EXPRESSION_LENGTH + 1, '1')) is CalculationResult.Error)
    }

    @Test
    fun previewSkipsBareNumbersAndTrailingOperators() {
        assertNull(CalculatorEngine.evaluatePreview("1234"))
        assertNull(CalculatorEngine.evaluatePreview("12+"))
        assertEquals("15", CalculatorEngine.evaluatePreview("10+5"))
    }

    @Test
    fun buttonHelpersPreventDuplicateDecimalsAndLeadingZeroes() {
        assertEquals("0", CalculatorEngine.appendDigit("0", '0', false))
        assertEquals("7", CalculatorEngine.appendDigit("0", '7', false))
        assertEquals("1.5", CalculatorEngine.appendDecimal("1.5", false))
        assertEquals("0.", CalculatorEngine.appendDecimal("", false))
        assertEquals("4×", CalculatorEngine.appendOperator("4+", '×'))
    }
}
