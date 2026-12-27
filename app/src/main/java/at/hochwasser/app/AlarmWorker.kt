package at.hochwasser.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import at.hochwasser.core.AlarmEvaluator
import at.hochwasser.core.DataAge
import at.hochwasser.core.StationLabels
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Prüft alle 15 Minuten (kürzer erlaubt Android nicht) die Pegel gegen die eingestellten Alarme.
 * Android kann die Prüfung im Energiesparmodus verzögern.
 */
class AlarmWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val store = AlarmStore(applicationContext)
        val rules = store.rules()
        if (rules.isEmpty()) return Result.success()

        // vowis und, falls eingestellt, die eigene Messstation
        val stations = runCatching { StationRepository(applicationContext).load() }
            .getOrElse {
                warnIfFailingTooLong(store)
                return Result.retry()
            }
        store.lastCheckOk = System.currentTimeMillis()
        if (store.failureNotified) {
            store.failureNotified = false
            NotificationManagerCompat.from(applicationContext).cancel(FAILURE_ID)
        }
        val (hits, active) = AlarmEvaluator.evaluate(rules, stations.map { it.reading }, store.alerted)
        store.alerted = active

        hits.forEach { hit ->
            val r = hit.reading
            val levelBased = r.isPrivate
            val text = buildString {
                append("${r.river}: ${if (levelBased) StationLabels.classLabel(hit.flowClass, true) else hit.flowClass.label}")
                r.waterLevelCm?.let { append(", $it cm") }
                r.dischargeM3s?.let { append(", ${String.format(Locale.GERMAN, "%.1f", it)} m³/s") }
                r.measuredAt?.let { append(" (${DataAge.timeLabel(it)})") }
            }
            val title = if (hit.escalated) "Hochwasser steigt: ${r.name}" else "Hochwasser-Alarm: ${r.name}"
            notify(applicationContext, r.hzbNr.hashCode(), title, text)
        }
        return Result.success()
    }

    /** Klappt die Prüfung seit [FAILURE_AFTER] nicht, einmal leise Bescheid geben: sonst wiegt man sich in Sicherheit. */
    private fun warnIfFailingTooLong(store: AlarmStore) {
        val now = System.currentTimeMillis()
        if (store.lastCheckOk == 0L) { store.lastCheckOk = now; return }
        if (store.failureNotified || now - store.lastCheckOk < FAILURE_AFTER.toMillis()) return
        store.failureNotified = true
        val since = DataAge.timeLabel(Instant.ofEpochMilli(store.lastCheckOk))
        notify(
            applicationContext, FAILURE_ID, "Pegel konnten nicht geprüft werden",
            "Seit $since konnte Flüssle keine Pegeldaten laden, Alarme kommen gerade nicht an. " +
                "Bitte Internet prüfen oder die offiziellen Warnungen im Blick behalten.",
            channel = STATUS_CHANNEL_ID,
        )
    }

    companion object {
        private const val WORK_NAME = "alarm-check"
        const val CHANNEL_ID = "alarms"
        private const val STATUS_CHANNEL_ID = "check-status"
        private const val FAILURE_ID = 1
        private val FAILURE_AFTER: Duration = Duration.ofHours(3)

        /** Startet oder stoppt die Hintergrundprüfung, je nachdem ob Alarme eingestellt sind. */
        fun sync(context: Context) {
            val wm = WorkManager.getInstance(context)
            val store = AlarmStore(context)
            if (store.rules().isEmpty()) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            // Erst ab jetzt zählt, wie lange die Prüfung schon nicht klappt
            if (store.lastCheckOk == 0L) store.lastCheckOk = System.currentTimeMillis()
            val request = PeriodicWorkRequestBuilder<AlarmWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL_ID, "Hochwasser-Alarme", NotificationManager.IMPORTANCE_HIGH)
            channel.description = "Meldungen, wenn ein Pegel die eingestellte Schwelle erreicht"
            val status = NotificationChannel(STATUS_CHANNEL_ID, "Prüfung der Pegel", NotificationManager.IMPORTANCE_DEFAULT)
            status.description = "Hinweis, wenn die Pegel länger nicht geprüft werden konnten"
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
            nm.createNotificationChannel(status)
        }

        fun notify(context: Context, id: Int, title: String, text: String, channel: String = CHANNEL_ID) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            createChannel(context)
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(if (channel == CHANNEL_ID) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(id, n)
        }
    }
}
