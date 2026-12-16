package io.github.glocus26.planque.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import io.github.glocus26.planque.domain.Release
import io.github.glocus26.planque.domain.ReleaseInstaller
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Android refuse de lui-même un APK qui n'a pas la signature de l'app installée. */
class ApkInstaller(private val context: Context, private val client: OkHttpClient) : ReleaseInstaller {

    override suspend fun install(release: Release, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "planque.apk")
        try {
            download(release, file, onProgress)
            askAndroid(file)
        } finally {
            file.delete()
        }
    }

    private suspend fun download(release: Release, file: File, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        client.newCall(Request.Builder().url(release.apkUrl).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Téléchargement refusé : ${response.code}")
            file.outputStream().use { output ->
                val input = response.body.byteStream()
                val buffer = ByteArray(BUFFER)
                var total = 0L
                var shown = 0
                while (true) {
                    ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > release.sizeBytes) throw IOException("Fichier plus gros que prévu")
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                    val percent = (total * 100 / release.sizeBytes).toInt()
                    if (percent != shown) onProgress(percent.also { shown = it })
                }
            }
        }
        val found = digest.digest().joinToString("") { "%02x".format(it) }
        if (found != release.sha256) throw IOException("Empreinte incorrecte")
    }

    private fun askAndroid(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(file.length())
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("planque", 0, file.length()).use { output ->
                file.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            listenForConfirmation()
            val answer = Intent(ACTION).setPackage(context.packageName)
            // Android y ajoute l'écran de confirmation : l'intention doit rester modifiable.
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or mutable
            session.commit(PendingIntent.getBroadcast(context, id, answer, flags).intentSender)
        }
    }

    private fun listenForConfirmation() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    context.unregisterReceiver(this)
                    return
                }
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private companion object {
        const val ACTION = "io.github.glocus26.planque.INSTALL_STATUS"
        const val BUFFER = 64 * 1024
    }
}
