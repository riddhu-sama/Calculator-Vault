package com.calculatorvault.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.calculatorvault.app.core.VaultSessionState
import com.calculatorvault.app.ui.navigation.CalculatorVaultNavGraph
import com.calculatorvault.app.ui.theme.CalculatorVaultTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val container by lazy { (application as CalculatorVaultApp).container }
    private var currentTimeoutSeconds: Int = 30

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        lifecycleScope.launch {
            container.preferencesRepository.preferences.collect { prefs ->
                currentTimeoutSeconds = prefs.lockTimeout.seconds
            }
        }

        // Periodic inactivity lock watcher while app stays in the foreground.
        lifecycleScope.launch {
            while (isActive) {
                delay(5_000L)
                if (container.sessionManager.sessionState.value is VaultSessionState.Unlocked) {
                    container.sessionManager.checkInactivityTimeout(currentTimeoutSeconds)
                }
            }
        }

        setContent {
            val prefs by container.preferencesRepository.preferences.collectAsState(
                initial = com.calculatorvault.app.domain.UserPreferences()
            )
            CalculatorVaultTheme(themeMode = prefs.themeMode) {
                CalculatorVaultNavGraph(
                    activity = this,
                    container = container,
                )
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        container.sessionManager.recordUserActivity()
    }

    override fun onStart() {
        super.onStart()
        container.sessionManager.onAppForegrounded(currentTimeoutSeconds)
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            container.sessionManager.onAppBackgrounded(currentTimeoutSeconds)
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing) {
            container.fileStorage.cleanupTempFiles()
        }
        super.onDestroy()
    }
}
