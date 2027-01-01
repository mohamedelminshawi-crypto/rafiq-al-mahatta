package com.rafiqalmahatta.app

import android.app.Application
import com.rafiqalmahatta.app.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RafiqApplication : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            container.database.seedInitialDataIfEmpty()
        }
    }

    override fun onTerminate() {
        container.alertAudioManager.shutdown()
        super.onTerminate()
    }
}
