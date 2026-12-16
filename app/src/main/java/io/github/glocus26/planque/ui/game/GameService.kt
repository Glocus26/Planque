package io.github.glocus26.planque.ui.game

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import dagger.hilt.android.AndroidEntryPoint
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.GameRepository
import io.github.glocus26.planque.domain.GameSession
import io.github.glocus26.planque.domain.GameState
import io.github.glocus26.planque.domain.ServerClock
import io.github.glocus26.planque.domain.Timeline
import io.github.glocus26.planque.ui.MainActivity
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Garde la partie active écran éteint. Lancé pendant que l'app est visible, il n'a pas besoin de la
 * localisation « tout le temps », et s'arrête avec la partie.
 */
@AndroidEntryPoint
class GameService : Service() {

    @Inject lateinit var session: GameSession
    @Inject lateinit var games: GameRepository
    @Inject lateinit var clock: ServerClock

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val timeline = (games.state.value as? GameState.Joined)?.lobby?.timeline
        // Android exige la notification même si la partie vient de s'arrêter.
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(timeline),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
        )
        if (work?.isActive != true) {
            work = scope.launch {
                keepingAwake(timeline) { session.run() }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /** Une révélation manquée parce que le processeur dort fausserait la partie. */
    private suspend fun keepingAwake(timeline: Timeline?, action: suspend () -> Unit) {
        val remaining = timeline?.let { it.endAt - it.gameTime(clock.now()) } ?: 0
        if (remaining <= 0) return
        val lock = getSystemService<PowerManager>()?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "planque:game")
        lock?.acquire(remaining + AWAKE_MARGIN_MILLIS)
        try {
            action()
        } finally {
            if (lock?.isHeld == true) lock.release()
        }
    }

    private fun notification(timeline: Timeline?): Notification {
        val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.game_notification_title))
            .build()
        NotificationManagerCompat.from(this).createNotificationChannel(channel)
        val open = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(getColor(R.color.hunter))
            .setContentTitle(getString(R.string.game_notification_title))
            .setContentText(getString(R.string.game_notification_detail))
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
        if (timeline != null) {
            builder.setWhen(System.currentTimeMillis() + timeline.endAt - clock.now())
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        }
        return builder.build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "game"
        private const val NOTIFICATION_ID = 1
        private const val AWAKE_MARGIN_MILLIS = 60_000L

        /** À appeler app visible, avec la permission de position précise. */
        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, GameService::class.java))
    }
}
