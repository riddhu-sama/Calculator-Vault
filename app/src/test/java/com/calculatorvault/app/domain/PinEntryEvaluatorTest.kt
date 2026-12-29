package com.calculatorvault.app.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinEntryEvaluatorTest {
    @Test
    fun acceptsFreshDigitsOnlyWithinPinLengthRange() {
        assertTrue(PinEntryEvaluator.isPinCandidate("1234", hasEvaluatedResult = false))
        assertTrue(PinEntryEvaluator.isPinCandidate("004819", hasEvaluatedResult = false))
        assertTrue(PinEntryEvaluator.isPinCandidate("98765432", hasEvaluatedResult = false))
    }

    @Test
    fun rejectsOrdinaryMathExpressionsAndEvaluatedResults() {
        assertFalse(PinEntryEvaluator.isPinCandidate("1234+0", hasEvaluatedResult = false))
        assertFalse(PinEntryEvaluator.isPinCandidate("0+1234", hasEvaluatedResult = false))
        assertFalse(PinEntryEvaluator.isPinCandidate("1234.0", hasEvaluatedResult = false))
        assertFalse(PinEntryEvaluator.isPinCandidate("-1234", hasEvaluatedResult = false))
        assertFalse(PinEntryEvaluator.isPinCandidate("1234%", hasEvaluatedResult = false))
        assertFalse(PinEntryEvaluator.isPinCandidate("(1234)", hasEvaluatedResult = false))
        assertFalse(PinEntryEvaluator.isPinCandidate("1234", hasEvaluatedResult = true))
        assertFalse(PinEntryEvaluator.isPinCandidate("123", hasEvaluatedResult = false))
        assertFalse(PinEntryEvaluator.isPinCandidate("123456789", hasEvaluatedResult = false))
    }

    @Test
    fun detectsWeakPins() {
        assertTrue(PinEntryEvaluator.isWeakPin("1111".toCharArray()))
        assertTrue(PinEntryEvaluator.isWeakPin("123456".toCharArray()))
        assertTrue(PinEntryEvaluator.isWeakPin("9876".toCharArray()))
        assertFalse(PinEntryEvaluator.isWeakPin("482917".toCharArray()))
    }
}
