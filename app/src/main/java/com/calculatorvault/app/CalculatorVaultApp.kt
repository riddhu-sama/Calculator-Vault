package com.calculatorvault.app

import android.app.Application
import com.calculatorvault.app.core.AppContainer

class CalculatorVaultApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Always sweep any leftover temp/preview files from interrupted sessions.
        container.fileStorage.cleanupTempFiles()
    }
}
