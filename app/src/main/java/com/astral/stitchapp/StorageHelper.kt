package com.astral.stitchapp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import java.io.File

object StorageHelper {

    fun hasAllFilesAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun openAllFilesAccessSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                } catch (_: Exception) {}
            }
        } else {
            try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {}
        }
    }

    /**
     * Resolves a SAF DocumentTree URI (e.g. content://com.android.externalstorage.documents/tree/primary%3ADownload%2FManga)
     * to a real filesystem [File] when All Files Access is granted and the directory is directly readable/writable.
     * Returns null if direct access is unavailable so callers can cleanly fall back to SAF.
     */
    fun resolveTreeUriToFile(context: Context, treeUri: Uri?): File? {
        if (treeUri == null || !hasAllFilesAccess(context)) return null
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri) ?: return null
            val target = when {
                docId.startsWith("primary:") -> {
                    val rel = docId.removePrefix("primary:").trimStart('/')
                    val base = Environment.getExternalStorageDirectory()
                    if (rel.isEmpty()) base else File(base, rel)
                }
                docId.contains(":") -> {
                    val parts = docId.split(":", limit = 2)
                    val volumeId = parts[0]
                    val rel = parts[1].trimStart('/')
                    if (volumeId.equals("home", ignoreCase = true)) {
                        val docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                        if (rel.isEmpty()) docsDir else File(docsDir, rel)
                    } else {
                        val volRoot = File("/storage/$volumeId")
                        if (rel.isEmpty()) volRoot else File(volRoot, rel)
                    }
                }
                else -> null
            }
            if (target != null && target.exists() && target.isDirectory && target.canRead() && target.canWrite()) {
                target
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getDirectDownloadsDir(context: Context): File? {
        if (!hasAllFilesAccess(context)) return null
        return try {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "AstralStitch"
            )
            if (!dir.exists()) dir.mkdirs()
            if (dir.exists() && dir.isDirectory && dir.canWrite()) dir else null
        } catch (_: Exception) {
            null
        }
    }
}
