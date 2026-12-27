package at.hochwasser.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.View
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import at.hochwasser.core.DataAge
import at.hochwasser.core.FlowClass
import at.hochwasser.core.StationLabels
import at.hochwasser.core.isStale
import at.hochwasser.core.Station
import at.hochwasser.core.TimeValue
import at.hochwasser.core.VowisClient
import at.hochwasser.core.WidgetLayout
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Widget für den Startbildschirm, das einen Pegel zeigt. Welcher, wird beim Hinzufügen gewählt
 * (vorausgewählt ist der Hauptpegel). Android aktualisiert es etwa alle 30 Minuten.
 */
class StationWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // Android ruft onUpdate auch bei Paketänderungen auf, darum höchstens alle 5 Minuten neu laden
        // Nach einem App-Update immer laden, sonst bliebe das neue Widget auf „Lade Pegeldaten …“ stehen
        val last = prefs(context).getLong(KEY_LAST, 0L)
        val updated = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        if (System.currentTimeMillis() - last > 5 * 60_000L || updated > last) refreshAll(context)
    }

    /** Größe geändert: neu zeichnen, damit der Verlauf je nach Höhe erscheint oder verschwindet. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        // Mit den zuletzt geladenen Daten sofort neu zeichnen, das Nachladen dauert sonst einige Sekunden
        lastData[id]?.let { (station, history) -> render(context, id, station, null, history) }
        refreshAll(context)
    }

    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(KEEPALIVE_NAME)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val edit = prefs(context).edit()
        ids.forEach { edit.remove(key(it)).remove(subKey(it)).remove(measuredKey(it)) }
        edit.apply()
    }

    companion object {
        private const val PREFS = "widgets"
        private const val WORK_NAME = "widget-update"
        private const val KEEPALIVE_NAME = "widget-keepalive"
        private const val KEY_LAST = "last_refresh"
        const val EXTRA_HZB = "hzb"
        private const val STALE_PREFIX = "veraltet · "
        private val STALE_COLOR = Color.parseColor("#B71C1C")

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        private fun key(id: Int) = "station_$id"
        private fun subKey(id: Int) = "sub_$id"
        private fun measuredKey(id: Int) = "measured_$id"

        fun stationFor(context: Context, id: Int): String? = prefs(context).getString(key(id), null)

        fun setStation(context: Context, id: Int, hzbNr: String) {
            prefs(context).edit().putString(key(id), hzbNr).apply()
        }

        /** Holt die Daten im Hintergrund und zeichnet danach alle Widgets neu. */
        fun refreshAll(context: Context) {
            prefs(context).edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
            val wm = WorkManager.getInstance(context)
            // Bekanntes WorkManager-Problem: ist keine Arbeit mehr geplant, schaltet WorkManager einen
            // eigenen Empfänger ab, das gilt als Paketänderung und löst wieder onUpdate aus (Endlosschleife).
            // Eine weit in der Zukunft geplante Arbeit hält den Empfänger aktiv.
            wm.enqueueUniqueWork(
                KEEPALIVE_NAME, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<WidgetWorker>().setInitialDelay(3650, TimeUnit.DAYS).build(),
            )
            val request = OneTimeWorkRequestBuilder<WidgetWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, StationWidget::class.java))

        /** Zeichnet ein Widget; ohne [station] bleibt nur der Hinweis [message] stehen. */
        /** Zuletzt gezeichnete Daten pro Widget, solange die App im Speicher ist. */
        private val lastData = ConcurrentHashMap<Int, Pair<Station, List<TimeValue>>>()

        fun render(context: Context, id: Int, station: Station?, message: String? = null, history: List<TimeValue> = emptyList()) {
            if (station != null) lastData[id] = station to history
            val views = RemoteViews(context.packageName, R.layout.widget_station)

            val hzb = station?.reading?.hzbNr ?: stationFor(context, id)
            val open = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_HZB, hzb)
            views.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )

            if (station == null) {
                setTextScale(views, FontScale.get(context))
                views.setViewVisibility(R.id.widget_chart, View.GONE)
                views.setViewVisibility(R.id.widget_chart_inline, View.GONE)
                views.setViewVisibility(R.id.widget_meta, View.GONE)
                views.setTextViewText(R.id.widget_value, "–")
                views.setTextViewText(R.id.widget_sub, message ?: context.getString(R.string.loading))
            } else {
                val r = station.reading
                val cls = station.flowClass
                // vowis: älter als 2 Stunden; eigene Station: nach ihrem Messintervall
                val stale = station.isStale()
                val density = context.resources.displayMetrics.density

                // Durchfluss groß (der Verlauf zeigt ihn auch), sonst der Wasserstand
                val (number, unit) = when {
                    // Kleiner Bach: Zentimeter lesen sich besser als 0,12 m
                    r.isPrivate && r.waterLevelCm != null -> "${r.waterLevelCm}" to " cm"
                    r.dischargeM3s != null -> String.format(Locale.GERMAN, "%.1f", r.dischargeM3s) to " m³/s"
                    r.waterLevelCm != null -> String.format(Locale.GERMAN, "%.2f", r.waterLevelCm!! / 100.0) to " m"
                    else -> "–" to ""
                }
                val value = SpannableString(number + unit).apply {
                    setSpan(RelativeSizeSpan(WidgetLayout.UNIT_SIZE), number.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                // Alte Werte sollen nicht wie aktuelle aussehen (Pegel ausgefallen oder lange kein Netz)
                val prefix = if (stale) STALE_PREFIX else ""
                val baseSub = "${trendLabel(r.trend)} · ${StationLabels.classLabel(station, cls)}"
                val sub = prefix + baseSub
                views.setTextViewText(R.id.widget_value, value)
                views.setTextViewText(R.id.widget_sub, sub)
                views.setTextColor(R.id.widget_sub, when {
                    stale -> STALE_COLOR
                    cls.isFlood -> FlowColors.color(cls)
                    else -> Color.parseColor("#52606D")
                })
                views.setImageViewBitmap(R.id.widget_icon, FlowColors.markerBitmap(cls, density * 1.4f, r.trend, stale))
                // Ort und Uhrzeit sind nebensächlich, man weiß ja, welchen Pegel man gewählt hat
                views.setTextViewText(R.id.widget_meta, buildString {
                    append(r.river)
                    append(" · ")
                    append(r.name)
                    r.measuredAt?.let { append(" · ${DataAge.timeLabel(it)}") }
                    if (message != null) append(" · $message")
                })

                val (widthDp, heightDp) = sizeDp(context, id)
                val systemScale = context.resources.configuration.fontScale
                var plan = WidgetLayout.plan(widthDp, heightDp, FontScale.get(context), systemScale, number, sub, unit)
                var shownBase = baseSub
                if (!plan.showMeta) {
                    // Keine Zeile für Fluss und Ort: den Fluss dann vor die Tendenz stellen
                    shownBase = "${r.river} · $baseSub"
                    plan = WidgetLayout.plan(widthDp, heightDp, FontScale.get(context), systemScale, number, prefix + shownBase, unit)
                    views.setTextViewText(R.id.widget_sub, prefix + shownBase)
                }
                // Für markStale: was gerade dasteht (ohne „veraltet“) und wie alt der Messwert ist
                prefs(context).edit()
                    .putString(subKey(id), shownBase)
                    .putLong(measuredKey(id), r.measuredAt?.toEpochMilli() ?: 0L)
                    .apply()
                setTextScale(views, plan.textScale)
                val chart = if (plan.chart == WidgetLayout.Chart.NONE) null
                    else chartBitmap(context, station, history, plan.chartWidth, plan.chartHeight)
                val below = chart != null && plan.chart == WidgetLayout.Chart.BELOW
                val inline = chart != null && plan.chart == WidgetLayout.Chart.INLINE
                if (below) views.setImageViewBitmap(R.id.widget_chart, chart)
                if (inline) views.setImageViewBitmap(R.id.widget_chart_inline, chart)
                // Immer ausdrücklich setzen: der Launcher behält sonst die alte Kurve
                views.setViewVisibility(R.id.widget_chart, if (below) View.VISIBLE else View.GONE)
                views.setViewVisibility(R.id.widget_chart_inline, if (inline) View.VISIBLE else View.GONE)
                views.setViewVisibility(R.id.widget_meta, if (plan.showMeta) View.VISIBLE else View.GONE)
            }
            AppWidgetManager.getInstance(context).updateAppWidget(id, views)
        }

        /**
         * Laden fehlgeschlagen: die alten Werte bleiben stehen. Sind sie inzwischen zu alt,
         * wenigstens „veraltet“ dazuschreiben, damit niemand sie für aktuell hält.
         */
        fun markStale(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            for (id in ids(context)) {
                val measured = prefs(context).getLong(measuredKey(id), 0L)
                val sub = prefs(context).getString(subKey(id), null) ?: continue
                if (measured == 0L || !DataAge.isStale(Instant.ofEpochMilli(measured))) continue
                val views = RemoteViews(context.packageName, R.layout.widget_station)
                views.setTextViewText(R.id.widget_sub, STALE_PREFIX + sub)
                views.setTextColor(R.id.widget_sub, STALE_COLOR)
                manager.partiallyUpdateAppWidget(id, views)
            }
        }

        private fun setTextScale(views: RemoteViews, scale: Float) {
            views.setTextViewTextSize(R.id.widget_value, TypedValue.COMPLEX_UNIT_SP, WidgetLayout.VALUE_SP * scale)
            views.setTextViewTextSize(R.id.widget_sub, TypedValue.COMPLEX_UNIT_SP, WidgetLayout.SUB_SP * scale)
            views.setTextViewTextSize(R.id.widget_meta, TypedValue.COMPLEX_UNIT_SP, WidgetLayout.META_SP * scale)
        }

        private fun trendLabel(trend: Int?) = when {
            trend == null -> "Tendenz ?"
            trend > 0 -> "steigend"
            trend < 0 -> "fallend"
            else -> "gleichbleibend"
        }

        /** Tatsächliche Widget-Größe in dp. Hochformat: schmalste Breite und größte Höhe, Querformat umgekehrt. */
        private fun sizeDp(context: Context, id: Int): Pair<Int, Int> {
            val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
            val portrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            val widthDp = options.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 250)
            val heightDp = options.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
            return widthDp to heightDp
        }

        /** Zeichnet den Verlauf mit der kompakten Diagrammansicht der App in der gewünschten Größe (dp). */
        private fun chartBitmap(context: Context, station: Station, history: List<TimeValue>, widthDp: Int, heightDp: Int): Bitmap? {
            if (history.size < 2) return null
            val density = context.resources.displayMetrics.density
            val w = (widthDp * density).toInt()
            val h = (heightDp * density).toInt()
            val chart = ChartView(context)
            chart.compact = true
            chart.setData(hourly(history), chartThresholds(station), "dd.MM.")
            chart.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            chart.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            chart.draw(Canvas(bmp))
            return bmp
        }

        /** Stundenmittel statt 5-Minuten-Werten, sonst wird die kleine Kurve zu einem zackigen Band. */
        private fun hourly(values: List<TimeValue>): List<TimeValue> {
            val buckets = values.groupBy { it.time.epochSecond / 3600 }
            val smoothed = buckets.toSortedMap().map { (hour, list) ->
                TimeValue(Instant.ofEpochSecond(hour * 3600 + 1800), list.sumOf { it.value } / list.size)
            }
            // Der letzte Punkt soll der aktuelle Wert sein
            return smoothed.dropLast(1) + values.last()
        }

        /** Mittelwasser und HQ-Linien wie in der Stationskarte. */
        fun chartThresholds(s: Station): List<ChartView.Threshold> {
            val list = mutableListOf<ChartView.Threshold>()
            // Eigene Messstation: Stufen über den Wasserstand (cm) statt MQ/HQ
            s.details?.level?.let { l ->
                l.warnCm?.let { list += ChartView.Threshold("Vorwarnung", it, FlowColors.color(FlowClass.HQ1)) }
                l.alarmCm?.let { list += ChartView.Threshold("Alarm", it, FlowColors.color(FlowClass.HQ10)) }
                l.criticalCm?.let { list += ChartView.Threshold("kritisch", it, FlowColors.color(FlowClass.HQ100)) }
            }
            s.details?.meanDischargeM3s?.let { list += ChartView.Threshold("MQ", it, FlowColors.color(FlowClass.NORMAL)) }
            s.details?.hq?.forEach { (k, v) ->
                list += ChartView.Threshold("HQ$k", v, FlowColors.color(FlowClass.forReturnPeriod(k)))
            }
            return list
        }
    }
}

/** Lädt die Pegel einmal und zeichnet alle Widgets damit neu. */
class WidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ids = StationWidget.ids(applicationContext)
        if (ids.isEmpty()) return Result.success()
        val client = VowisClient(StationRepository.USER_AGENT)
        val stations = runCatching { StationRepository(applicationContext).load() }
            .getOrElse {
                // Die alten Werte bleiben bis zum nächsten Versuch stehen, sind sie zu alt, steht „veraltet“ dabei
                StationWidget.markStale(applicationContext)
                return Result.retry()
            }
        ids.forEach { id ->
            val hzb = StationWidget.stationFor(applicationContext, id)
            val station = stations.firstOrNull { it.reading.hzbNr == hzb }
            // Verlauf der letzten 3 Tage; fehlt er (manche Pegel haben keinen), bleibt die Kurve weg
            // Die eigene Messstation liefert ihren Wasserstand-Verlauf gleich im JSON mit
            val history = station?.levelHistory?.takeIf { it.isNotEmpty() } ?: station?.reading?.wisId?.let { wisId ->
                val to = Instant.now()
                runCatching { client.fetchDischargeHistory(wisId, to.minus(Duration.ofDays(3)), to) }.getOrDefault(emptyList())
            } ?: emptyList()
            StationWidget.render(applicationContext, id, station, if (station == null) "Pegel nicht gefunden" else null, history)
        }
        return Result.success()
    }
}
