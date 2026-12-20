package com.tiviinc.stream

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File

/**
 * One-time copy from the previous package ([OLD_PACKAGE]) into this one.
 * Runs before settings and playlists are read. Never deletes the old files.
 * A file that already exists here is left alone. When nothing old is readable, nothing is written
 * except the done flag, so the copy does not run again.
 */
object PackageMigrate {
    const val OLD_PACKAGE = "com.ipvio.stream"
    private const val PREFS = "ipvio_migrate"
    private const val DONE = "done"

    fun run(ctx: Context) {
        val app = ctx.applicationContext
        val mark = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (mark.getBoolean(DONE, false)) return
        val copied = runCatching { copyAll(app) }.getOrDefault(0)
        mark.edit().putBoolean(DONE, true).putInt("files", copied).apply()
    }

    private fun copyAll(app: Context): Int {
        if (!installed(app)) return 0
        val old = runCatching { app.createPackageContext(OLD_PACKAGE, 0) }.getOrNull() ?: return 0
        var n = 0
        n += copyRoots(old, app)
        val oldDirect = runCatching { old.createDeviceProtectedStorageContext() }.getOrNull()
        if (oldDirect != null && oldDirect.applicationInfo.dataDir != old.applicationInfo.dataDir) {
            n += copyRoots(oldDirect, app.createDeviceProtectedStorageContext())
        }
        if (n == 0) n += copyRootsFrom(File("/data/user/0/$OLD_PACKAGE"), app)
        return n
    }

    private fun copyRoots(old: Context, app: Context): Int {
        var n = 0
        n += PackageMigrateLogic.copyTree(
            File(old.applicationInfo.dataDir, "shared_prefs"),
            File(app.applicationInfo.dataDir, "shared_prefs"),
            PackageMigrateLogic.SKIP
        )
        n += PackageMigrateLogic.copyTree(old.filesDir, app.filesDir, PackageMigrateLogic.SKIP)
        n += PackageMigrateLogic.copyTree(
            File(old.applicationInfo.dataDir, "databases"),
            File(app.applicationInfo.dataDir, "databases"),
            PackageMigrateLogic.SKIP
        )
        n += PackageMigrateLogic.copyTree(
            File(old.applicationInfo.dataDir, "no_backup"),
            File(app.applicationInfo.dataDir, "no_backup"),
            PackageMigrateLogic.SKIP
        )
        val oldExt = runCatching { old.getExternalFilesDir(null) }.getOrNull()
        val newExt = runCatching { app.getExternalFilesDir(null) }.getOrNull()
        if (oldExt != null && newExt != null) n += PackageMigrateLogic.copyTree(oldExt, newExt, PackageMigrateLogic.SKIP)
        return n
    }

    private fun copyRootsFrom(root: File, app: Context): Int {
        if (!root.isDirectory || !root.canRead()) return 0
        var n = 0
        n += PackageMigrateLogic.copyTree(File(root, "shared_prefs"), File(app.applicationInfo.dataDir, "shared_prefs"), PackageMigrateLogic.SKIP)
        n += PackageMigrateLogic.copyTree(File(root, "files"), app.filesDir, PackageMigrateLogic.SKIP)
        n += PackageMigrateLogic.copyTree(File(root, "databases"), File(app.applicationInfo.dataDir, "databases"), PackageMigrateLogic.SKIP)
        n += PackageMigrateLogic.copyTree(File(root, "no_backup"), File(app.applicationInfo.dataDir, "no_backup"), PackageMigrateLogic.SKIP)
        return n
    }

    private fun installed(app: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 33) {
            app.packageManager.getPackageInfo(OLD_PACKAGE, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            app.packageManager.getPackageInfo(OLD_PACKAGE, 0)
        }
        true
    }.getOrDefault(false)
}

/** Copy rules with no Android types, so they can be checked on their own. */
object PackageMigrateLogic {
    val SKIP: Set<String> = setOf("ipvio_migrate.xml")

    /** Copies files that are missing here. Existing non-empty files stay. Returns how many files were written. */
    fun copyTree(src: File?, dest: File, skip: Set<String> = SKIP): Int {
        if (src == null || !src.exists() || !src.canRead()) return 0
        if (src.name in skip) return 0
        if (src.isFile) {
            if (dest.exists() && dest.length() > 0L) return 0
            dest.parentFile?.mkdirs()
            src.copyTo(dest, overwrite = true)
            return 1
        }
        val kids = src.listFiles() ?: return 0
        var n = 0
        for (child in kids) n += copyTree(child, File(dest, child.name), skip)
        return n
    }
}
