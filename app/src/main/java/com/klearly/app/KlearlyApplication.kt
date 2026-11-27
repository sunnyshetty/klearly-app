package com.klearly.app

import android.app.Application
import com.klearly.app.di.appModules
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import timber.log.Timber

class KlearlyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Release builds plant no tree for now, so nothing is logged there.
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        startKoin {
            androidContext(this@KlearlyApplication)
            modules(appModules)
        }
    }
}
