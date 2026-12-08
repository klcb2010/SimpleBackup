package com.machiav3lli.backup

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Logging.init(this)
    }
}
