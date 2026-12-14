package com.machiav3lli.backup

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import java.io.File

/**
 * All persistent settings of the app. Deliberately a tiny SharedPreferences
 * wrapper: nothing is imported from any other backup project.
 */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        if (!::sp.isInitialized) {
            sp = context.getSharedPreferences("cloud_backup", Context.MODE_PRIVATE)
            val saved = sp.getString(KEY_BACKUP_DIR, "") ?: ""
            // move users who still sit on the old default (Android/data/.../Backups)
            if (saved.isEmpty() || saved == legacyBackupDir(context)) {
                sp.edit().putString(KEY_BACKUP_DIR, defaultBackupDir(context)).apply()
            }
        }
    }

    fun defaultBackupDir(context: Context): String =
        Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') + "/backups"

    /** Old default location (app specific dir), only used to migrate old installs. */
    fun legacyBackupDir(context: Context): String =
        (context.getExternalFilesDir(null) ?: context.filesDir)
            .absolutePath + "/Backups"

    var legacyMigrated: Boolean
        get() = sp.getBoolean(KEY_LEGACY_MIGRATED, false)
        set(value) = sp.edit().putBoolean(KEY_LEGACY_MIGRATED, value).apply()

    /** Legacy external path, only used for display hints. */
    val legacyPublicDir: String
        get() = Environment.getExternalStorageDirectory().absolutePath + "/backups"

    var backupDir: String
        get() = sp.getString(KEY_BACKUP_DIR, "") ?: ""
        set(value) = sp.edit().putString(KEY_BACKUP_DIR, value.trim()).apply()

    /** how many backups to keep per package (1..10) */
    var maxBackupsPerApp: Int
        get() = sp.getInt(KEY_MAX_BACKUPS, 1)
        set(value) = sp.edit().putInt(KEY_MAX_BACKUPS, value).apply()

    /** device | cloud | both */
    var backupTarget: String
        get() = sp.getString(KEY_BACKUP_TARGET, "device") ?: "device"
        set(value) = sp.edit().putString(KEY_BACKUP_TARGET, value).apply()

    /** Returns an error message when [path] must not be used as backup dir. */
    fun backupDirError(path: String): String? {
        val cleaned = path.trim().trimEnd('/')
        if (cleaned.isEmpty()) return "路径不能为空"
        val storage = android.os.Environment.getExternalStorageDirectory()
            .absolutePath.trimEnd('/')
        val forbidden = setOf(
            "", "/", "/storage", "/sdcard", "/data", "/data/data", "/system",
            storage, "$storage/Android", "$storage/Android/data", "$storage/DCIM", "$storage/Download"
        )
        if (cleaned in forbidden) {
            return "这是系统目录，请选择或填写一个子目录，例如 $storage/backups"
        }
        return null
    }

    var backupApk: Boolean
        get() = sp.getBoolean(KEY_BACKUP_APK, true)
        set(value) = sp.edit().putBoolean(KEY_BACKUP_APK, value).apply()

    var backupData: Boolean
        get() = sp.getBoolean(KEY_BACKUP_DATA, true)
        set(value) = sp.edit().putBoolean(KEY_BACKUP_DATA, value).apply()

    var encryptData: Boolean
        get() = sp.getBoolean(KEY_ENCRYPT_DATA, false)
        set(value) = sp.edit().putBoolean(KEY_ENCRYPT_DATA, value).apply()

    var encryptPassword: String
        get() = sp.getString(KEY_ENCRYPT_PASS, "") ?: ""
        set(value) = sp.edit().putString(KEY_ENCRYPT_PASS, value).apply()

    /** gzip level: 1 fastest, 6 normal, 9 best */
    var compressionLevel: Int
        get() = sp.getInt(KEY_COMPRESSION, 1)
        set(value) = sp.edit().putInt(KEY_COMPRESSION, value).apply()

    var restorePermissions: Boolean
        get() = sp.getBoolean(KEY_RESTORE_PERMS, true)
        set(value) = sp.edit().putBoolean(KEY_RESTORE_PERMS, value).apply()

    var restoreSpecial: Boolean
        get() = sp.getBoolean(KEY_RESTORE_SPECIAL, true)
        set(value) = sp.edit().putBoolean(KEY_RESTORE_SPECIAL, value).apply()

    /** skip an app whose APK cannot be installed and carry on with the next */
    var skipInstallFailure: Boolean
        get() = sp.getBoolean(KEY_SKIP_INSTALL_FAIL, true)
        set(value) = sp.edit().putBoolean(KEY_SKIP_INSTALL_FAIL, value).apply()

    var restoreSsaid: Boolean
        get() = sp.getBoolean(KEY_RESTORE_SSAID, false)
        set(value) = sp.edit().putBoolean(KEY_RESTORE_SSAID, value).apply()

    /** 0 = unlimited, otherwise MB */
    var dataSizeLimitMb: Int
        get() = sp.getInt(KEY_DATA_LIMIT, 0)
        set(value) = sp.edit().putInt(KEY_DATA_LIMIT, value).apply()

    /** stop the app before archiving its data (consistent archives, no stale locks) */
    var stopBeforeBackup: Boolean
        get() = sp.getBoolean(KEY_STOP_BEFORE_BACKUP, true)
        set(value) = sp.edit().putBoolean(KEY_STOP_BEFORE_BACKUP, value).apply()

    var backupCache: Boolean
        get() = sp.getBoolean(KEY_BACKUP_CACHE, false)
        set(value) = sp.edit().putBoolean(KEY_BACKUP_CACHE, value).apply()

    var allowDowngrade: Boolean
        get() = sp.getBoolean(KEY_ALLOW_DOWNGRADE, true)
        set(value) = sp.edit().putBoolean(KEY_ALLOW_DOWNGRADE, value).apply()

    /** keep the screen on while a backup/restore task is running */
    var keepAwake: Boolean
        get() = sp.getBoolean(KEY_KEEP_AWAKE, false)
        set(value) = sp.edit().putBoolean(KEY_KEEP_AWAKE, value).apply()

    var includeSystem: Boolean
        get() = sp.getBoolean(KEY_INCLUDE_SYSTEM, false)
        set(value) = sp.edit().putBoolean(KEY_INCLUDE_SYSTEM, value).apply()

    /** 0 = keep forever, otherwise days */
    var logRetentionDays: Int
        get() = sp.getInt(KEY_LOG_RETENTION, 3)
        set(value) = sp.edit().putInt(KEY_LOG_RETENTION, value).apply()

    /** none | webdav | smb */
    var cloudType: String
        get() = sp.getString(KEY_CLOUD_TYPE, "none") ?: "none"
        set(value) = sp.edit().putString(KEY_CLOUD_TYPE, value).apply()

    var cloudFolder: String
        get() = sp.getString(KEY_CLOUD_FOLDER, "CloudBackup") ?: "CloudBackup"
        set(value) = sp.edit().putString(KEY_CLOUD_FOLDER, value.trim()).apply()

    var webdavUrl: String
        get() = sp.getString(KEY_WEBDAV_URL, "") ?: ""
        set(value) = sp.edit().putString(KEY_WEBDAV_URL, value.trim()).apply()

    var webdavUser: String
        get() = sp.getString(KEY_WEBDAV_USER, "") ?: ""
        set(value) = sp.edit().putString(KEY_WEBDAV_USER, value.trim()).apply()

    var webdavPassword: String
        get() = sp.getString(KEY_WEBDAV_PASS, "") ?: ""
        set(value) = sp.edit().putString(KEY_WEBDAV_PASS, value).apply()

    var smbHost: String
        get() = sp.getString(KEY_SMB_HOST, "") ?: ""
        set(value) = sp.edit().putString(KEY_SMB_HOST, value.trim()).apply()

    var smbShare: String
        get() = sp.getString(KEY_SMB_SHARE, "") ?: ""
        set(value) = sp.edit().putString(KEY_SMB_SHARE, value.trim()).apply()

    var smbPath: String
        get() = sp.getString(KEY_SMB_PATH, "") ?: ""
        set(value) = sp.edit().putString(KEY_SMB_PATH, value.trim()).apply()

    var smbUser: String
        get() = sp.getString(KEY_SMB_USER, "") ?: ""
        set(value) = sp.edit().putString(KEY_SMB_USER, value.trim()).apply()

    var smbPassword: String
        get() = sp.getString(KEY_SMB_PASS, "") ?: ""
        set(value) = sp.edit().putString(KEY_SMB_PASS, value).apply()

    var smbDomain: String
        get() = sp.getString(KEY_SMB_DOMAIN, "") ?: ""
        set(value) = sp.edit().putString(KEY_SMB_DOMAIN, value.trim()).apply()

    /** True when a cloud target is fully configured. */
    val cloudReady: Boolean
        get() = when (cloudType) {
            "webdav" -> webdavUrl.isNotEmpty()
            "smb"    -> smbHost.isNotEmpty() && smbShare.isNotEmpty()
            else     -> false
        }

    fun cloudSummary(): String = when (cloudType) {
        "webdav" -> "WebDAV · " + webdavUrl
        "smb"    -> "SMB · smb://" + smbHost + "/" + smbShare +
                (if (smbPath.isNotEmpty()) "/" + smbPath.trim('/') else "")
        else     -> "未配置"
    }

    /** Makes sure the configured directory exists on disk (best effort). */
    fun ensureBackupDir(): String {
        val dir = backupDir
        if (dir.isNotEmpty()) {
            runCatching { File(dir).mkdirs() }
        }
        return dir
    }

    private const val KEY_BACKUP_DIR = "backup.dir"
    private const val KEY_LEGACY_MIGRATED = "backup.dir.migrated"
    private const val KEY_BACKUP_TARGET = "backup.target"
    private const val KEY_MAX_BACKUPS = "backup.maxcount"
    private const val KEY_BACKUP_APK = "backup.apk"
    private const val KEY_BACKUP_DATA = "backup.data"
    private const val KEY_INCLUDE_SYSTEM = "backup.system"
    private const val KEY_KEEP_AWAKE = "task.keepAwake"
    private const val KEY_ENCRYPT_DATA = "backup.encrypt"
    private const val KEY_ENCRYPT_PASS = "backup.encrypt.pass"
    private const val KEY_COMPRESSION = "backup.compression"
    private const val KEY_RESTORE_PERMS = "restore.perms"
    private const val KEY_RESTORE_SPECIAL = "restore.special"
    private const val KEY_RESTORE_SSAID = "restore.ssaid"
    private const val KEY_DATA_LIMIT = "backup.datalimit"
    private const val KEY_STOP_BEFORE_BACKUP = "backup.stopBefore"
    private const val KEY_BACKUP_CACHE = "backup.cache"
    private const val KEY_ALLOW_DOWNGRADE = "restore.downgrade"
    private const val KEY_SKIP_INSTALL_FAIL = "restore.skipInstallFailure"
    private const val KEY_LOG_RETENTION = "log.retention"
    private const val KEY_CLOUD_TYPE = "cloud.type"
    private const val KEY_CLOUD_FOLDER = "cloud.folder"
    private const val KEY_WEBDAV_URL = "webdav.url"
    private const val KEY_WEBDAV_USER = "webdav.user"
    private const val KEY_WEBDAV_PASS = "webdav.pass"
    private const val KEY_SMB_HOST = "smb.host"
    private const val KEY_SMB_SHARE = "smb.share"
    private const val KEY_SMB_PATH = "smb.path"
    private const val KEY_SMB_USER = "smb.user"
    private const val KEY_SMB_PASS = "smb.pass"
    private const val KEY_SMB_DOMAIN = "smb.domain"
}
