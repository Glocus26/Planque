package io.github.glocus26.planque.data

import android.app.DownloadManager
import android.content.Context
import android.os.Environment
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * L'app vantée par la pub. Android la télécharge lui-même, même en partie et écran éteint, et c'est sa
 * notification qui propose l'installation : rien ne surgit pendant la chasse.
 */
class AdAppDownload @Inject constructor(@param:ApplicationContext private val context: Context) {

    /** false si le téléphone n'a pas de quoi télécharger. */
    fun start(): Boolean {
        val manager = context.getSystemService<DownloadManager>() ?: return false
        return try {
            if (!isRunning(manager)) {
                val request = DownloadManager.Request(URL.toUri())
                    .setTitle(NAME)
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "Ddc_Chat.apk")
                manager.enqueue(request)
            }
            true
        } catch (_: IllegalStateException) {
            false // Pas de stockage.
        } catch (_: IllegalArgumentException) {
            false // Gestionnaire de téléchargements désactivé.
        }
    }

    /** Efface au passage les anciens téléchargements, finis ou ratés, et leur fichier. */
    private fun isRunning(manager: DownloadManager): Boolean {
        val old = mutableListOf<Long>()
        manager.query(DownloadManager.Query())?.use { rows ->
            val id = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val status = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            while (rows.moveToNext()) {
                when (rows.getInt(status)) {
                    DownloadManager.STATUS_SUCCESSFUL, DownloadManager.STATUS_FAILED -> old += rows.getLong(id)
                    else -> return true
                }
            }
        }
        if (old.isNotEmpty()) manager.remove(*old.toLongArray())
        return false
    }

    private companion object {
        const val NAME = "Ddc Chat"
        const val URL = "https://raw.githubusercontent.com/Ddc-Apps/ddc-store-assets/main/apps_apk/Ddc_Chat_stable.apk"
    }
}
