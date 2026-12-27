package at.hochwasser.core

import org.jsoup.HttpStatusException
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertTrue

class LoadErrorTest {
    @Test
    fun readableTexts() {
        assertTrue(LoadError.describe(UnknownHostException("vowis.vorarlberg.at")).startsWith("Keine Verbindung"))
        assertTrue(LoadError.describe(HttpStatusException("x", 503, "u")).contains("Fehler 503"))
        assertTrue(LoadError.describe(IllegalStateException("json")).contains("nicht gelesen"))
    }
}
