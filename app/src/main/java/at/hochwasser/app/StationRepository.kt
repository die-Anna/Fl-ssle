package at.hochwasser.app

import android.content.Context
import at.hochwasser.core.PrivateClient
import at.hochwasser.core.Station
import at.hochwasser.core.VowisClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Holt alle Stationen: die Pegel von vowis (Lage, aktuelle Werte, HQ-Kennwerte)
 * und, falls eingestellt, die eigene Messstation aus ihrem JSON.
 * Fällt eine der beiden Quellen aus, kommen die Stationen der anderen trotzdem.
 */
class StationRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val client = VowisClient(USER_AGENT)
    private val privateClient = PrivateClient(USER_AGENT)

    /** Fehler der eigenen Messstation beim letzten Laden, sonst null. */
    var privateError: String? = null
        private set

    /** Fehler von vowis beim letzten Laden, wenn trotzdem die eigene Station kam. */
    var vowisError: String? = null
        private set

    suspend fun load(): List<Station> = withContext(Dispatchers.IO) {
        coroutineScope {
            val url = privateUrl(prefs)
            val vowis = async { runCatching { client.fetchStations() } }
            val own = url?.let { async { runCatching { privateClient.fetch(it) } } }
            val official = vowis.await()
            val mine = own?.await()
            vowisError = official.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
            privateError = mine?.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
                ?: if (mine?.getOrNull()?.isEmpty() == true) "keine Station im JSON gefunden" else null
            // Ohne vowis und ohne eigene Station: Fehler wie bisher weitergeben
            if (official.isFailure && mine?.getOrNull().isNullOrEmpty()) throw official.exceptionOrNull()!!
            official.getOrDefault(emptyList()) + mine?.getOrNull().orEmpty()
        }
    }

    companion object {
        val USER_AGENT = "Fluessle/${BuildConfig.VERSION_NAME} (Android; privat)"
        private const val PREFS = "settings"
        private const val KEY_PRIVATE_URL = "private_url"

        fun privateUrl(context: Context): String? =
            privateUrl(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

        private fun privateUrl(prefs: android.content.SharedPreferences) =
            prefs.getString(KEY_PRIVATE_URL, null)?.trim()?.takeIf { it.isNotEmpty() }

        fun setPrivateUrl(context: Context, url: String?) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_PRIVATE_URL, url?.trim()?.takeIf { it.isNotEmpty() }).apply()
        }
    }
}
