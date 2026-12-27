package at.hochwasser.app

import android.content.Context
import at.hochwasser.core.AlarmRule
import at.hochwasser.core.FlowClass
import org.json.JSONArray
import org.json.JSONObject

/** Speichert die eingestellten Alarme und welche Pegel schon gemeldet wurden. */
class AlarmStore(context: Context) {
    private val prefs = context.getSharedPreferences("alarms", Context.MODE_PRIVATE)

    fun rules(): List<AlarmRule> {
        val arr = JSONArray(prefs.getString(KEY_RULES, "[]"))
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            runCatching {
                AlarmRule(
                    scope = AlarmRule.Scope.valueOf(o.getString("scope")),
                    key = o.getString("key"),
                    minClass = o.optString("minClass").takeIf { it.isNotEmpty() }?.let { FlowClass.valueOf(it) },
                    minLevelCm = if (o.has("minLevelCm")) o.getInt("minLevelCm") else null,
                )
            }.getOrNull()
        }
    }

    /** Ersetzt einen bestehenden Alarm für denselben Pegel/Fluss; null-Schwellen entfernen ihn. */
    fun put(rule: AlarmRule) {
        val others = rules().filterNot { it.scope == rule.scope && it.key == rule.key }
        val keep = if (rule.minClass == null && rule.minLevelCm == null) others else others + rule
        save(keep)
    }

    fun remove(rule: AlarmRule) = save(rules() - rule)

    fun find(scope: AlarmRule.Scope, key: String): AlarmRule? =
        rules().firstOrNull { it.scope == scope && it.key == key }

    /** Schon gemeldete Pegel (hzbNr) mit der Klasse bei der letzten Meldung. */
    var alerted: Map<String, FlowClass>
        get() {
            val o = JSONObject(prefs.getString(KEY_ALERTED_CLASSES, "{}") ?: "{}")
            return o.keys().asSequence().mapNotNull { k ->
                runCatching { k to FlowClass.valueOf(o.getString(k)) }.getOrNull()
            }.toMap()
        }
        set(value) {
            val o = JSONObject()
            value.forEach { (k, v) -> o.put(k, v.name) }
            prefs.edit().putString(KEY_ALERTED_CLASSES, o.toString()).remove(KEY_ALERTED_OLD).apply()
        }

    /** Zeitpunkt (ms) der letzten erfolgreichen Prüfung im Hintergrund, 0 = noch nie. */
    var lastCheckOk: Long
        get() = prefs.getLong(KEY_LAST_OK, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_OK, value).apply()

    /** Wurde schon gemeldet, dass die Prüfung seit Längerem nicht klappt? */
    var failureNotified: Boolean
        get() = prefs.getBoolean(KEY_FAILURE_NOTIFIED, false)
        set(value) = prefs.edit().putBoolean(KEY_FAILURE_NOTIFIED, value).apply()

    /**
     * Nach jeder Änderung an den Alarmen neu beginnen: Wer z.B. die Schwelle senkt,
     * soll für einen Pegel, der schon darüber liegt, gleich eine Meldung bekommen.
     */
    private fun save(rules: List<AlarmRule>) {
        prefs.edit().remove(KEY_ALERTED_CLASSES).remove(KEY_ALERTED_OLD).apply()
        val arr = JSONArray()
        rules.forEach { r ->
            val o = JSONObject().put("scope", r.scope.name).put("key", r.key)
            r.minClass?.let { o.put("minClass", it.name) }
            r.minLevelCm?.let { o.put("minLevelCm", it) }
            arr.put(o)
        }
        prefs.edit().putString(KEY_RULES, arr.toString()).apply()
    }

    companion object {
        private const val KEY_RULES = "rules"
        /** Alte Fassung (nur die Menge der Pegel), wird beim ersten Speichern entfernt. */
        private const val KEY_ALERTED_OLD = "alerted"
        private const val KEY_ALERTED_CLASSES = "alerted_classes"
        private const val KEY_LAST_OK = "last_check_ok"
        private const val KEY_FAILURE_NOTIFIED = "failure_notified"
    }
}
