package at.hochwasser.core

import org.jsoup.HttpStatusException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Macht aus technischen Fehlern einen Satz, den man auch ohne Programmierkenntnisse versteht. */
object LoadError {
    fun describe(t: Throwable): String = when (t) {
        is UnknownHostException, is ConnectException ->
            "Keine Verbindung zu vowis. Bitte Internet prüfen und später nochmal versuchen."
        is SocketTimeoutException ->
            "vowis antwortet gerade nicht (Zeitüberschreitung). Bitte später nochmal versuchen."
        is HttpStatusException ->
            "vowis antwortet gerade nicht (Fehler ${t.statusCode}). Bitte später nochmal versuchen."
        is SSLException ->
            "Die Verbindung zu vowis ist fehlgeschlagen. Bitte später nochmal versuchen."
        is IOException ->
            "Die Daten von vowis konnten nicht geladen werden. Bitte später nochmal versuchen."
        else ->
            "Die Daten von vowis konnten nicht gelesen werden. Vielleicht hat sich die Seite geändert."
    }
}
