package com.calculatorvault.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.calculatorvault.app.domain.CalculatorEngine
import com.calculatorvault.app.ui.calculator.CalculatorScreen
import com.calculatorvault.app.ui.calculator.CalculatorUiState
import com.calculatorvault.app.ui.theme.CalculatorVaultTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalculatorUiInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun calculatorRendersAndHandlesDigitPress() {
        var expr = ""
        composeRule.setContent {
            CalculatorVaultTheme {
                CalculatorScreen(
                    uiState = CalculatorUiState(expression = expr),
                    onDigit = { expr = CalculatorEngine.appendDigit(expr, it, false) },
                    onDecimal = {},
                    onOperator = {},
                    onPercent = {},
                    onToggleSign = {},
                    onDelete = {},
                    onClear = {},
                    onEquals = {},
                    onRequestBiometricUnlock = {},
                )
            }
        }

        composeRule.onNodeWithText("7").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("=").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Delete").assertIsDisplayed()
    }
}
