package io.github.messosfear.littlegit.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.Settings
import java.io.File

/**
 * Turns a Storage Access Framework folder selection into a real filesystem path,
 * because JGit needs direct file access.
 */
object StorageAccess {

    fun defaultRepoRoot(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "repos").apply { mkdirs() }
    }

    fun resolveTreeUri(context: Context, uri: Uri): File? {
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        val separator = documentId.indexOf(':')
        val volumeId = if (separator >= 0) documentId.substring(0, separator) else documentId
        val relative = if (separator >= 0) documentId.substring(separator + 1) else ""

        val base = when {
            volumeId.equals("primary", ignoreCase = true) -> Environment.getExternalStorageDirectory()
            volumeId.equals("home", ignoreCase = true) -> Environment.getExternalStorageDirectory()
            else -> storageVolumeDirectory(context, volumeId)
        } ?: return null
        return if (relative.isBlank()) base else File(base, relative)
    }

    private fun storageVolumeDirectory(context: Context, volumeId: String): File? {
        val manager = context.getSystemService(StorageManager::class.java) ?: return null
        val volume = manager.storageVolumes.firstOrNull { volume ->
            volume.uuid?.equals(volumeId, ignoreCase = true) == true
        } ?: return null
        // getDirectory() only exists on API 30+, and only then can a removable
        // volume be mapped back to a filesystem path.
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) volume.directory else null
    }

    fun isWritable(directory: File): Boolean {
        if (!directory.exists() && !directory.mkdirs()) return false
        if (!directory.isDirectory || !directory.canWrite()) return false
        return runCatching {
            val probe = File(directory, ".littlegit_write_test")
            probe.writeText("ok")
            probe.delete()
            true
        }.getOrDefault(false)
    }

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

    fun allFilesAccessIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun isInsideAppSandbox(context: Context, directory: File): Boolean {
        val roots = listOfNotNull(
            context.filesDir,
            context.cacheDir,
            context.getExternalFilesDir(null),
            context.externalCacheDir,
        )
        return roots.any { directory.absolutePath.startsWith(it.absolutePath) }
    }
}
