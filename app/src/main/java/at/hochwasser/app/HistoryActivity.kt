package at.hochwasser.app

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import at.hochwasser.core.FlowClass
import at.hochwasser.core.LoadError
import at.hochwasser.core.Station
import at.hochwasser.core.TimeValue
import at.hochwasser.core.VowisHistory
import at.hochwasser.core.VowisClient
import com.google.android.material.button.MaterialButtonToggleGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.time.Duration
import java.time.Instant

/** Verlauf einer Station: Abfluss als eigenes Diagramm, Wasserstand als Grafik von vowis. */
class HistoryActivity : AppCompatActivity() {
    private lateinit var chart: ChartView
    private lateinit var levelImage: ImageView
    private lateinit var progress: ProgressBar
    private lateinit var info: TextView
    private val client = VowisClient(StationRepository.USER_AGENT)
    private var job: Job? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(FontScale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        chart = findViewById(R.id.chart)
        levelImage = findViewById(R.id.level_image)
        progress = findViewById(R.id.progress)
        info = findViewById(R.id.info)

        findViewById<TextView>(R.id.title).text = intent.getStringExtra(EXTRA_NAME)
        findViewById<View>(R.id.back).setOnClickListener { finish() }

        val toggle = findViewById<MaterialButtonToggleGroup>(R.id.range)
        toggle.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            when (id) {
                R.id.range_3d -> load(Duration.ofDays(3), "dd.MM. HH:mm")
                R.id.range_30d -> load(Duration.ofDays(30), "dd.MM.")
                R.id.range_1y -> load(Duration.ofDays(365), "MM.yy")
            }
        }
        toggle.check(R.id.range_3d)
    }

    private fun load(span: Duration, pattern: String) {
        levelHistory()?.let { all -> showLevel(all, span, pattern); return }
        val wisId = intent.getStringExtra(EXTRA_WISID) ?: run {
            info.text = "Für diese Station ist kein Verlauf verfügbar."
            return
        }
        val to = Instant.now()
        val from = to.minus(span)
        job?.cancel()
        progress.visibility = View.VISIBLE
        info.text = if (span > Duration.ofDays(60)) "Lade ein Jahr Daten (einige MB) …" else "Lade Verlauf …"
        job = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { client.fetchDischargeHistory(wisId, from, to) }
            }
            progress.visibility = View.GONE
            result.onSuccess { values ->
                chart.setData(values, thresholds(), pattern)
                info.text = if (values.isEmpty()) "Keine Abflussdaten für diesen Zeitraum."
                else "Abfluss in m³/s · ${values.size} Werte" +
                    if (span > Duration.ofDays(4)) " (Höchstwert je ${if (span > Duration.ofDays(60)) "6 Stunden" else "Stunde"})" else ""
            }.onFailure {
                // Sonst bliebe die Kurve des vorher gewählten Zeitraums stehen
                chart.placeholder = "Verlauf konnte nicht geladen werden"
                chart.setData(emptyList(), thresholds(), pattern)
                info.text = LoadError.describe(it)
            }

            // Wasserstand: vowis liefert dafür nur eine Grafik, keine Zahlen
            val bmp = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = Jsoup.connect(VowisClient.waterLevelChartUrl(wisId, from, to))
                        .userAgent(StationRepository.USER_AGENT).ignoreContentType(true).maxBodySize(0)
                        .timeout(30_000).execute().bodyAsBytes()
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull()
            }
            levelImage.setImageBitmap(bmp)
            levelImage.visibility = if (bmp != null) View.VISIBLE else View.GONE
        }
    }

    /** Wasserstand-Verlauf der eigenen Messstation (kam mit ihrem JSON), sonst null. */
    private fun levelHistory(): List<TimeValue>? {
        val times = intent.getLongArrayExtra(EXTRA_LEVEL_TIMES) ?: return null
        val values = intent.getDoubleArrayExtra(EXTRA_LEVEL_VALUES) ?: return null
        return times.zip(values.toList()).map { (t, v) -> TimeValue(Instant.ofEpochMilli(t), v) }
    }

    private fun showLevel(all: List<TimeValue>, span: Duration, pattern: String) {
        val values = VowisHistory.filterRange(all, Instant.now().minus(span), Instant.now())
        // Die vowis-Grafik gibt es für die eigene Station nicht, der Wasserstand steht schon oben
        levelImage.visibility = View.GONE
        findViewById<View>(R.id.level_title).visibility = View.GONE
        chart.setData(values, thresholds(), pattern)
        info.text = if (values.isEmpty()) "Keine Werte für diesen Zeitraum. Die Station liefert ${all.size} Werte mit."
        else "Wasserstand in cm · ${values.size} Werte"
    }

    private fun thresholds(): List<ChartView.Threshold> {
        val list = mutableListOf<ChartView.Threshold>()
        val levelKeys = intent.getStringArrayExtra(EXTRA_LEVEL_LINE_NAMES) ?: emptyArray()
        val levelValues = intent.getDoubleArrayExtra(EXTRA_LEVEL_LINE_VALUES) ?: DoubleArray(0)
        val levelColors = intent.getIntArrayExtra(EXTRA_LEVEL_LINE_COLORS) ?: IntArray(0)
        levelKeys.indices.forEach { i -> list += ChartView.Threshold(levelKeys[i], levelValues[i], levelColors[i]) }
        intent.getDoubleExtra(EXTRA_MQ, Double.NaN).takeUnless { it.isNaN() }?.let {
            list += ChartView.Threshold("MQ", it, FlowColors.color(FlowClass.NORMAL))
        }
        val hqKeys = intent.getIntArrayExtra(EXTRA_HQ_KEYS) ?: IntArray(0)
        val hqValues = intent.getDoubleArrayExtra(EXTRA_HQ_VALUES) ?: DoubleArray(0)
        hqKeys.zip(hqValues.toList()).forEach { (k, v) ->
            list += ChartView.Threshold("HQ$k", v, FlowColors.color(FlowClass.forReturnPeriod(k)))
        }
        return list
    }

    companion object {
        private const val EXTRA_NAME = "name"
        private const val EXTRA_WISID = "wisId"
        private const val EXTRA_MQ = "mq"
        private const val EXTRA_HQ_KEYS = "hqKeys"
        private const val EXTRA_HQ_VALUES = "hqValues"
        private const val EXTRA_LEVEL_TIMES = "levelTimes"
        private const val EXTRA_LEVEL_VALUES = "levelValues"
        private const val EXTRA_LEVEL_LINE_NAMES = "levelLineNames"
        private const val EXTRA_LEVEL_LINE_VALUES = "levelLineValues"
        private const val EXTRA_LEVEL_LINE_COLORS = "levelLineColors"

        fun intent(context: Context, s: Station): Intent {
            if (s.details?.level != null) {
                // Eigene Messstation: Wasserstand in cm mit den Stufen als Linien
                val lines = StationWidget.chartThresholds(s)
                return Intent(context, HistoryActivity::class.java)
                    .putExtra(EXTRA_NAME, "${s.reading.river} (${s.reading.name})")
                    .putExtra(EXTRA_LEVEL_TIMES, s.levelHistory.map { it.time.toEpochMilli() }.toLongArray())
                    .putExtra(EXTRA_LEVEL_VALUES, s.levelHistory.map { it.value }.toDoubleArray())
                    .putExtra(EXTRA_LEVEL_LINE_NAMES, lines.map { it.label }.toTypedArray())
                    .putExtra(EXTRA_LEVEL_LINE_VALUES, lines.map { it.value }.toDoubleArray())
                    .putExtra(EXTRA_LEVEL_LINE_COLORS, lines.map { it.color }.toIntArray())
            }
            val hq = s.details?.hq?.toSortedMap() ?: sortedMapOf()
            return Intent(context, HistoryActivity::class.java)
                .putExtra(EXTRA_NAME, "${s.reading.river} (${s.reading.name})")
                .putExtra(EXTRA_WISID, s.reading.wisId)
                .putExtra(EXTRA_MQ, s.details?.meanDischargeM3s ?: Double.NaN)
                .putExtra(EXTRA_HQ_KEYS, hq.keys.toIntArray())
                .putExtra(EXTRA_HQ_VALUES, hq.values.toDoubleArray())
        }
    }
}
