package at.hochwasser.core

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VowisClientTest {
    private val wfs = """
        {"type":"FeatureCollection","features":[{"type":"Feature",
         "geometry":{"type":"Point","coordinates":[9.8759,47.2267]},
         "properties":{"HZBNR":"200105","WISID":"V334648","STATIONSNAME":"Garsella, 200105",
          "MQ":"5.73","HQ1":"45.0","Q":"5.46","W":"67.9","HQKLASSE":"MJNQ-MQ"}}]}
    """.trimIndent()

    private val table = """
        <table>
          <tr><td><b>Flussgebiet: Ill</b></td><td></td><td></td><td></td><td></td><td></td></tr>
          <tr><td><a href="javascript:oeffnefenster(&quot;./_Abfluss/ofwStation.aspx?hzbnr=200105&amp;Webgrafik=Garsella&amp;Status=yes&quot;)">Garsella, 200105</a> / Lutz</td>
              <td>25.10.26 18:45</td><td>25,9</td><td>104</td><td>7,4</td><td>MQ-HQ1</td></tr>
        </table>
    """.trimIndent()

    @Test
    fun mergesRiverAndBasinFromTable() {
        val client = VowisClient(fetchText = { url -> if (url == VowisClient.WFS_URL) wfs else table })
        val s = client.fetchStations().single()
        // Fluss und Flussgebiet aus der Tabelle, Messwerte aus dem WFS
        assertEquals("Lutz", s.reading.river)
        assertEquals("Ill", s.reading.basin)
        assertEquals("Garsella", s.reading.webGrafik)
        assertEquals(7.4, s.reading.waterTempC)
        assertEquals(5.46, s.reading.dischargeM3s)
        assertEquals(FlowClass.BELOW_MEAN, s.reading.flowClass)
    }

    @Test
    fun mapStillWorksWithoutTable() {
        val client = VowisClient(fetchText = { url -> if (url == VowisClient.WFS_URL) wfs else throw IOException("weg") })
        val s = client.fetchStations().single()
        assertEquals("200105", s.reading.hzbNr)
        assertNull(s.reading.basin)
    }
}
