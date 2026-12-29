package com.calculatorvault.app.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.calculatorvault.app.R
import com.calculatorvault.app.domain.PinEntryEvaluator

@Composable
fun OnboardingScreen(
    uiState: OnboardingUiState,
    onStartSetup: () -> Unit,
    onPinChanged: (String) -> Unit,
    onConfirmPinChanged: (String) -> Unit,
    onProceedToConfirm: () -> Unit,
    onBackToCreate: () -> Unit,
    onCompleteSetup: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        when (uiState.step) {
            OnboardingStep.WELCOME -> {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_shield),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Text(
                        text = "Private Local Vault",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = "Calculator Vault works as an everyday calculator. Type your secret numeric PIN and press = to open an encrypted, offline-only vault on this device.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    InfoBulletCard(
                        title = "Offline & Encrypted",
                        body = "Files and database metadata are encrypted locally with AES-256-GCM and SQLCipher using Android Keystore protection. No cloud sync, no accounts, and no INTERNET permission.",
                    )
                    InfoBulletCard(
                        title = "Important Recovery Limitation",
                        body = "There is no cloud backup or master reset PIN. Forgetting your PIN, uninstalling the app, factory-resetting the device, or clearing app data permanently destroys access to encrypted files.",
                    )
                    InfoBulletCard(
                        title = "Honest Security Note",
                        body = "Local encryption protects against casual access and backup extraction, but no app is impossible to compromise on a rooted, malware-infected, or unlocked device.",
                    )
                }

                Column(modifier = Modifier.fillMaxWidth().padding(top = 24.dp)) {
                    Button(
                        onClick = onStartSetup,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Create Secret PIN")
                    }
                }
            }

            OnboardingStep.CREATE_PIN -> {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Set Your Secret PIN", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "Choose ${PinEntryEvaluator.MIN_PIN_LENGTH} to ${PinEntryEvaluator.MAX_PIN_LENGTH} digits (${PinEntryEvaluator.RECOMMENDED_PIN_LENGTH}+ recommended). Type these exact digits with no operators and press = on the calculator to unlock.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = uiState.enteredPin,
                        onValueChange = onPinChanged,
                        label = { Text("Secret PIN (digits only)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (uiState.weakPinWarning) {
                        Text(
                            text = "Tip: Avoid repeated or sequential digits like 1111 or 1234 for stronger protection.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    uiState.errorMessage?.let {
                        Text(text = it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(
                        onClick = onProceedToConfirm,
                        enabled = uiState.enteredPin.length in PinEntryEvaluator.MIN_PIN_LENGTH..PinEntryEvaluator.MAX_PIN_LENGTH,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Continue")
                    }
                }
            }

            OnboardingStep.CONFIRM_PIN -> {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Confirm Your PIN", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "Re-enter the same PIN to make sure you can unlock the vault. Remember: lost PINs cannot be recovered.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = uiState.confirmPin,
                        onValueChange = onConfirmPinChanged,
                        label = { Text("Confirm PIN") },
                        singleLine = true,
                        enabled = !uiState.isSaving,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    uiState.errorMessage?.let {
                        Text(text = it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onCompleteSetup,
                        enabled = !uiState.isSaving && uiState.confirmPin.length in PinEntryEvaluator.MIN_PIN_LENGTH..PinEntryEvaluator.MAX_PIN_LENGTH,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(if (uiState.isSaving) "Securing Key Material…" else "Finish Setup")
                    }
                    TextButton(
                        onClick = onBackToCreate,
                        enabled = !uiState.isSaving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Go Back")
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoBulletCard(title: String, body: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(text = body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
