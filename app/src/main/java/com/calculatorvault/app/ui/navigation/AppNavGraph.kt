package com.calculatorvault.app.ui.navigation

import android.net.Uri
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.calculatorvault.app.core.AppContainer
import com.calculatorvault.app.core.VaultResult
import com.calculatorvault.app.core.VaultSessionState
import com.calculatorvault.app.security.BiometricHelper
import com.calculatorvault.app.ui.calculator.CalculatorScreen
import com.calculatorvault.app.ui.calculator.CalculatorViewModel
import com.calculatorvault.app.ui.onboarding.OnboardingScreen
import com.calculatorvault.app.ui.onboarding.OnboardingViewModel
import com.calculatorvault.app.ui.preview.FilePreviewScreen
import com.calculatorvault.app.ui.settings.SettingsScreen
import com.calculatorvault.app.ui.settings.SettingsViewModel
import com.calculatorvault.app.ui.vault.VaultDashboardScreen
import com.calculatorvault.app.ui.vault.VaultViewModel

object Routes {
    const val ONBOARDING = "onboarding"
    const val CALCULATOR = "calculator"
    const val VAULT = "vault"
    const val PREVIEW = "preview/{fileId}"
    const val SETTINGS = "settings"

    fun previewRoute(fileId: String): String = "preview/${Uri.encode(fileId)}"
}

@Composable
fun CalculatorVaultNavGraph(
    activity: FragmentActivity,
    container: AppContainer,
) {
    val navController = rememberNavController()
    val sessionState by container.sessionManager.sessionState.collectAsState()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val startDestination = remember {
        if (container.pinManager.hasConfiguredPin()) {
            Routes.CALCULATOR
        } else {
            Routes.ONBOARDING
        }
    }

    // Apply FLAG_SECURE whenever any sensitive screen (onboarding, vault, preview, settings) is visible.
    val view = LocalView.current
    DisposableEffect(currentRoute, view) {
        val window = activity.window
        val isSensitive = currentRoute != Routes.CALCULATOR
        if (isSensitive) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose { }
    }

    // Immediately evacuate vault routes whenever session locks.
    LaunchedEffect(sessionState, currentRoute) {
        val inProtectedArea = currentRoute == Routes.VAULT ||
            currentRoute == Routes.SETTINGS ||
            currentRoute?.startsWith("preview/") == true
        if (sessionState is VaultSessionState.Locked && inProtectedArea) {
            navController.navigate(Routes.CALCULATOR) {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
    ) {
        composable(Routes.ONBOARDING) {
            val vm: OnboardingViewModel = viewModel(factory = OnboardingViewModel.factory(container))
            val state by vm.uiState.collectAsState()
            OnboardingScreen(
                uiState = state,
                onStartSetup = vm::startPinSetup,
                onPinChanged = vm::onPinChanged,
                onConfirmPinChanged = vm::onConfirmPinChanged,
                onProceedToConfirm = vm::proceedToConfirm,
                onBackToCreate = vm::backToCreatePin,
                onCompleteSetup = {
                    vm.completeSetup {
                        navController.navigate(Routes.CALCULATOR) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                },
            )
        }

        composable(Routes.CALCULATOR) {
            val vm: CalculatorViewModel = viewModel(factory = CalculatorViewModel.factory(container))
            val state by vm.uiState.collectAsState()
            CalculatorScreen(
                uiState = state,
                onDigit = vm::onDigit,
                onDecimal = vm::onDecimal,
                onOperator = vm::onOperator,
                onPercent = vm::onPercent,
                onToggleSign = vm::onToggleSign,
                onDelete = vm::onDelete,
                onClear = vm::onClear,
                onEquals = {
                    vm.onEquals {
                        navController.navigate(Routes.VAULT) {
                            popUpTo(Routes.CALCULATOR) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                },
                onRequestBiometricUnlock = {
                    val cipherRes = container.prepareBiometricDecryptCipher()
                    if (cipherRes is VaultResult.Success) {
                        container.sessionManager.suppressNextBackgroundLock()
                        BiometricHelper.authenticate(
                            activity = activity,
                            cipher = cipherRes.value,
                            title = "Unlock Vault",
                            subtitle = "Verify your identity to access encrypted files",
                            onResult = { authed ->
                                container.sessionManager.clearBackgroundLockSuppression()
                                if (authed is VaultResult.Success) {
                                    vm.unlockWithBiometricCipher(authed.value) {
                                        navController.navigate(Routes.VAULT) {
                                            popUpTo(Routes.CALCULATOR) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                }
                            },
                        )
                    }
                },
            )
        }

        composable(Routes.VAULT) {
            if (sessionState is VaultSessionState.Unlocked) {
                val vm: VaultViewModel = viewModel(factory = VaultViewModel.factory(container))
                VaultDashboardScreen(
                    viewModel = vm,
                    onSuppressAutoLockOnce = { container.sessionManager.suppressNextBackgroundLock() },
                    onClearAutoLockSuppression = { container.sessionManager.clearBackgroundLockSuppression() },
                    onOpenFile = { fileId ->
                        container.sessionManager.recordUserActivity()
                        navController.navigate(Routes.previewRoute(fileId))
                    },
                    onOpenSettings = {
                        container.sessionManager.recordUserActivity()
                        navController.navigate(Routes.SETTINGS)
                    },
                    onLockVault = {
                        container.sessionManager.lock()
                    },
                )
            }
        }

        composable(
            route = Routes.PREVIEW,
            arguments = listOf(navArgument("fileId") { type = NavType.StringType }),
        ) { entry ->
            val fileId = entry.arguments?.getString("fileId").orEmpty()
            if (sessionState is VaultSessionState.Unlocked && fileId.isNotBlank()) {
                FilePreviewScreen(
                    fileId = fileId,
                    container = container,
                    onSuppressAutoLockOnce = { container.sessionManager.suppressNextBackgroundLock() },
                    onBack = {
                        container.sessionManager.recordUserActivity()
                        navController.popBackStack()
                    },
                )
            }
        }

        composable(Routes.SETTINGS) {
            if (sessionState is VaultSessionState.Unlocked) {
                val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
                SettingsScreen(
                    activity = activity,
                    viewModel = vm,
                    container = container,
                    onBack = {
                        container.sessionManager.recordUserActivity()
                        navController.popBackStack()
                    },
                    onVaultCleared = {
                        container.sessionManager.lock()
                    },
                )
            }
        }
    }
}
