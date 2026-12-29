package com.calculatorvault.app.ui.calculator

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calculatorvault.app.R

private enum class CalcKeyStyle { NUMBER, FUNCTION, OPERATOR, EQUALS }

@Composable
fun CalculatorScreen(
    uiState: CalculatorUiState,
    onDigit: (Char) -> Unit,
    onDecimal: () -> Unit,
    onOperator: (Char) -> Unit,
    onPercent: () -> Unit,
    onToggleSign: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    onEquals: () -> Unit,
    onRequestBiometricUnlock: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val exprScroll = rememberScrollState()

    LaunchedEffect(uiState.expression) {
        exprScroll.scrollTo(exprScroll.maxValue)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val isLandscape = maxWidth > maxHeight
        val spacing = if (isLandscape) 8.dp else 12.dp
        val buttonCorner = if (isLandscape) 18.dp else 26.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Subtle top bar (no vault labeling)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (uiState.showBiometricButton) {
                    IconButton(onClick = onRequestBiometricUnlock) {
                        Icon(
                            painter = painterResource(R.drawable.ic_fingerprint),
                            contentDescription = "Unlock with biometrics",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            // Display area
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(if (isLandscape) 0.34f else 0.38f)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Bottom,
            ) {
                if (uiState.lastHistory.isNotBlank()) {
                    Text(
                        text = uiState.lastHistory,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(exprScroll),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    val displayText = uiState.expression.ifEmpty { "0" }
                    val fontSize = when {
                        displayText.length > 18 -> 32.sp
                        displayText.length > 12 -> 42.sp
                        isLandscape -> 44.sp
                        else -> 58.sp
                    }
                    Text(
                        text = displayText,
                        fontSize = fontSize,
                        fontWeight = FontWeight.Light,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        modifier = Modifier.semantics { contentDescription = "Calculator display $displayText" },
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Box(modifier = Modifier.height(28.dp), contentAlignment = Alignment.CenterEnd) {
                    when {
                        uiState.errorMessage != null -> {
                            Text(
                                text = uiState.errorMessage,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                            )
                        }
                        uiState.previewResult.isNotBlank() -> {
                            Text(
                                text = "= ${uiState.previewResult}",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Tactile 5x4 keypad
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(if (isLandscape) 0.66f else 0.62f)
                    .padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(spacing),
            ) {
                val rowMod = Modifier
                    .fillMaxWidth()
                    .weight(1f)

                Row(modifier = rowMod, horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    CalcKey("AC", CalcKeyStyle.FUNCTION, buttonCorner, Modifier.weight(1f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClear()
                    }
                    CalcIconKey(
                        iconRes = R.drawable.ic_backspace,
                        contentDescription = "Delete",
                        corner = buttonCorner,
                        modifier = Modifier.weight(1f),
                    ) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDelete()
                    }
                    CalcKey("%", CalcKeyStyle.FUNCTION, buttonCorner, Modifier.weight(1f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPercent()
                    }
                    CalcKey("÷", CalcKeyStyle.OPERATOR, buttonCorner, Modifier.weight(1f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOperator('÷')
                    }
                }

                Row(modifier = rowMod, horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    listOf('7', '8', '9').forEach { d ->
                        CalcKey(d.toString(), CalcKeyStyle.NUMBER, buttonCorner, Modifier.weight(1f)) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDigit(d)
                        }
                    }
                    CalcKey("×", CalcKeyStyle.OPERATOR, buttonCorner, Modifier.weight(1f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOperator('×')
                    }
                }

                Row(modifier = rowMod, horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    listOf('4', '5', '6').forEach { d ->
                        CalcKey(d.toString(), CalcKeyStyle.NUMBER, buttonCorner, Modifier.weight(1f)) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDigit(d)
                        }
                    }
                    CalcKey("−", CalcKeyStyle.OPERATOR, buttonCorner, Modifier.weight(1f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOperator('-')
                    }
                }

                Row(modifier = rowMod, horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    listOf('1', '2', '3').forEach { d ->
                        CalcKey(d.toString(), CalcKeyStyle.NUMBER, buttonCorner, Modifier.weight(1f)) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDigit(d)
                        }
                    }
                    CalcKey("+", CalcKeyStyle.OPERATOR, buttonCorner, Modifier.weight(1f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOperator('+')
                    }
                }

                Row(modifier = rowMod, horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    CalcKey("±", CalcKeyStyle.NUMBER, buttonCorner, Modifier.weight(1f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleSign()
                    }
                    CalcKey("0", CalcKeyStyle.NUMBER, buttonCorner, Modifier.weight(1f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDigit('0')
                    }
                    CalcKey(".", CalcKeyStyle.NUMBER, buttonCorner, Modifier.weight(1f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDecimal()
                    }
                    CalcKey("=", CalcKeyStyle.EQUALS, buttonCorner, Modifier.weight(1f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onEquals()
                    }
                }
            }
        }
    }
}

@Composable
private fun CalcKey(
    label: String,
    style: CalcKeyStyle,
    corner: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg: Color
    val fg: Color
    when (style) {
        CalcKeyStyle.NUMBER -> {
            bg = MaterialTheme.colorScheme.surface
            fg = MaterialTheme.colorScheme.onSurface
        }
        CalcKeyStyle.FUNCTION -> {
            bg = MaterialTheme.colorScheme.surfaceVariant
            fg = MaterialTheme.colorScheme.secondary
        }
        CalcKeyStyle.OPERATOR -> {
            bg = MaterialTheme.colorScheme.surfaceContainerHigh
            fg = MaterialTheme.colorScheme.primary
        }
        CalcKeyStyle.EQUALS -> {
            bg = MaterialTheme.colorScheme.primary
            fg = MaterialTheme.colorScheme.onPrimary
        }
    }
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = if (style == CalcKeyStyle.OPERATOR || style == CalcKeyStyle.EQUALS) 30.sp else 25.sp,
            fontWeight = if (style == CalcKeyStyle.NUMBER) FontWeight.Normal else FontWeight.Medium,
            color = fg,
        )
    }
}

@Composable
private fun CalcIconKey(
    iconRes: Int,
    contentDescription: String,
    corner: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(26.dp),
        )
    }
}
