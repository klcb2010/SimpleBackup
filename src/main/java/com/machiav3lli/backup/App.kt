package com.machiav3lli.backup

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Logging.init(this)
        // the backup dir may be on shared storage and not exist yet
        Thread {
            runCatching {
                val dir = Prefs.backupDir
                if (dir.isNotEmpty()) Shell.run("mkdir -p '$dir'", 60)
                if (!Prefs.legacyMigrated) {
                    val old = Prefs.legacyBackupDir(this)
                    if (old != dir && Shell.isDir(old) && Shell.list(old).isNotEmpty()) {
                        Shell.run(
                            "mkdir -p '$dir' && mv '$old'/* '$dir'/ 2>/dev/null; rmdir '$old' 2>/dev/null",
                            600
                        )
                    }
                    Prefs.legacyMigrated = true
                }
            }
        }.start()
    }
}
