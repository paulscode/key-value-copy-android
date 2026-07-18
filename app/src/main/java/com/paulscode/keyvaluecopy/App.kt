package com.paulscode.keyvaluecopy

import android.app.Application
import com.paulscode.keyvaluecopy.sync.SyncWorker

class App : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        if (container.isPaired) SyncWorker.schedulePeriodic(this)
    }
}
