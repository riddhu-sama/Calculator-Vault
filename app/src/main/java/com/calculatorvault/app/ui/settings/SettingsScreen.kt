package com.calculatorvault.app.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.calculatorvault.app.R
import com.calculatorvault.app.core.AppContainer
import com.calculatorvault.app.core.Formatters
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.domain.LockTimeout
import com.calculatorvault.app.domain.PinEntryEvaluator
import com.calculatorvault.app.domain.ThemeMode
import com.calculatorvault.app.security.BiometricHelper
import com.calculatorvault.app.security.BiometricStatus
import com.calculatorvault.app.ui.components.ErrorBanner

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    activity: FragmentActivity,
    viewModel: SettingsViewModel,
    container: AppContainer,
    onBack: () -> Unit,
    onVaultCleared: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var showClearVaultDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearFeedback()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Vault Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            state.error?.let {
                ErrorBanner(message = it, onDismiss = viewModel::clearFeedback)
            }

            SettingsSectionCard(title = "Security & Access") {
                Button(
                    onClick = { showChangePinDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Change Secret PIN")
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Biometric Unlock", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = when (state.biometricStatus) {
                                BiometricStatus.AVAILABLE -> "Uses BIOMETRIC_STRONG Android Keystore key"
                                BiometricStatus.NONE_ENROLLED -> "No biometric enrolled in Android Settings"
                                BiometricStatus.UNAVAILABLE -> "Strong biometrics unavailable on this device"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.prefs.biometricEnabled,
                        enabled = state.biometricStatus == BiometricStatus.AVAILABLE || state.prefs.biometricEnabled,
                        onCheckedChange = { enable ->
                            if (!enable) {
                                viewModel.disableBiometric()
                            } else {
                                val cipherRes = container.keystoreWrapper.createBiometricEncryptCipher()
                                if (cipherRes is VaultResult.Success) {
                                    container.sessionManager.suppressNextBackgroundLock()
                                    BiometricHelper.authenticate(
                                        activity = activity,
                                        cipher = cipherRes.value,
                                        title = "Enable Biometric Unlock",
                                        subtitle = "Protect a Keystore copy of your vault master key",
                                        onResult = { res ->
                                            container.sessionManager.clearBackgroundLockSuppression()
                                            if (res is VaultResult.Success) {
                                                viewModel.enableBiometricWithCipher(res.value)
                                            }
                                        },
                                    )
                                }
                            }
                        },
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text("Auto-Lock Timeout", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LockTimeout.entries.forEach { timeout ->
                        val chipLabel = when (timeout) {
                            LockTimeout.IMMEDIATE -> "Immediate"
                            LockTimeout.SECONDS_30 -> "30s"
                            LockTimeout.MINUTE_1 -> "1m"
                            LockTimeout.MINUTES_5 -> "5m"
                        }
                        FilterChip(
                            selected = state.prefs.lockTimeout == timeout,
                            onClick = { viewModel.setLockTimeout(timeout) },
                            label = { Text(chipLabel) },
                        )
                    }
                }
            }

            SettingsSectionCard(title = "Appearance") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.prefs.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = { Text(mode.label.substringBefore(" ")) },
                        )
                    }
                }
            }

            SettingsSectionCard(title = "Storage") {
                val storage = state.storageSummary
                if (storage != null) {
                    Text(
                        text = "Vault encrypted disk size: ${Formatters.formatBytes(storage.encryptedDiskBytes)}",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "${storage.fileCount} files • ${storage.folderCount} folders • ${Formatters.formatBytes(storage.deviceAvailableBytes)} free",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = viewModel::cleanTempCache, modifier = Modifier.fillMaxWidth()) {
                    Text("Clean Temporary Preview Files")
                }
            }

            SettingsSectionCard(title = "Privacy & Recovery Limitations") {
                Text(
                    text = "• Fully offline: no cloud database, no sync, and no INTERNET permission.\n" +
                        "• Encryption: AES-256-GCM chunked files + SQLCipher encrypted Room metadata + Android Keystore wrapper.\n" +
                        "• Backups: excluded from Android Auto Backup and device-to-device transfer.\n" +
                        "• Recovery limit: losing your PIN, uninstalling, clearing app data, or factory-resetting permanently loses access to encrypted files.\n" +
                        "• Security note: local encryption reduces casual exposure, but rooted or compromised devices remain out of scope.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SettingsSectionCard(title = "Danger Zone") {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = { showClearVaultDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Delete All Vault Files & Folders")
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showChangePinDialog) {
        var currentPin by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!state.isBusy) showChangePinDialog = false },
            title = { Text("Change Secret PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { if (it.length <= PinEntryEvaluator.MAX_PIN_LENGTH && it.all(Char::isDigit)) currentPin = it },
                        label = { Text("Current PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= PinEntryEvaluator.MAX_PIN_LENGTH && it.all(Char::isDigit)) newPin = it },
                        label = { Text("New PIN (4–8 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { if (it.length <= PinEntryEvaluator.MAX_PIN_LENGTH && it.all(Char::isDigit)) confirmPin = it },
                        label = { Text("Confirm New PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !state.isBusy && currentPin.length >= 4 && newPin.length >= 4 && confirmPin.length >= 4,
                    onClick = {
                        val c = currentPin.toCharArray()
                        val n = newPin.toCharArray()
                        val cf = confirmPin.toCharArray()
                        currentPin = ""
                        newPin = ""
                        confirmPin = ""
                        viewModel.changePin(c, n, cf) { showChangePinDialog = false }
                    },
                ) { Text(if (state.isBusy) "Updating…" else "Update PIN") }
            },
            dismissButton = {
                TextButton(enabled = !state.isBusy, onClick = { showChangePinDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showClearVaultDialog) {
        var pin by remember { mutableStateOf("") }
        var confirmWord by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!state.isBusy) showClearVaultDialog = false },
            title = { Text("Clear Entire Vault?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "This permanently deletes ALL encrypted files, thumbnails, notes, and folders. Your PIN remains configured.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= PinEntryEvaluator.MAX_PIN_LENGTH && it.all(Char::isDigit)) pin = it },
                        label = { Text("Current PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = confirmWord,
                        onValueChange = { confirmWord = it.uppercase() },
                        label = { Text("Type DELETE to confirm") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    enabled = !state.isBusy && confirmWord == "DELETE" && pin.length >= 4,
                    onClick = {
                        val chars = pin.toCharArray()
                        pin = ""
                        confirmWord = ""
                        viewModel.clearEntireVault(chars) {
                            showClearVaultDialog = false
                            onVaultCleared()
                        }
                    },
                ) { Text(if (state.isBusy) "Deleting…" else "Delete Everything") }
            },
            dismissButton = {
                TextButton(enabled = !state.isBusy, onClick = { showClearVaultDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(2.dp))
            content()
        }
    }
}
