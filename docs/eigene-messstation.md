# Eigene Messstation in Flüssle

Flüssle kann neben den Landespegeln eine (oder mehrere) eigene Messstationen zeigen,
zum Beispiel einen Radar-Pegel an einem kleinen Bach. Die App liest dafür ein JSON
unter einer frei wählbaren Adresse: **Einstellungen → Eigene Messstation**.
Mit „Beispiel“ lädt die App [beispiel-messstation.json](beispiel-messstation.json) aus diesem Repo.

Die eigene Station erscheint auf der Karte, in der Liste, im Widget und lässt sich für Alarme wählen.
Ihre Klasse richtet sich nach dem Wasserstand (nicht nach dem Abfluss):

| Wasserstand | Anzeige | Farbe |
|---|---|---|
| bis `dry_cm` (Standard 0,5 cm) | trocken, ohne Wassertemperatur | hellblau |
| unter `warn_cm` | normal | grün |
| ab `warn_cm` (Standard 75 cm) | Vorwarnung | gelb |
| ab `alarm_cm` (Standard 100 cm) | Alarm | rot |
| ab `critical_cm` (ohne Standard) | kritisch | violett |
| keine neue Meldung seit `3 × interval_min` (mind. 30 min) | „Veraltet“ wie bei den Landespegeln, dazu ein Hinweis oben auf der Karte | blass gezeichnet |

Die Tendenz ergibt sich aus dem Verlauf: mindestens 1 cm höher oder tiefer als vor einer Stunde.

## Format

```json
{
  "version": 1,
  "stations": [
    {
      "id": "bach",
      "name": "Brücke",
      "water": "Mühlbach",
      "lat": 47.385,
      "lon": 9.700,
      "time": "2026-12-27T18:00:00Z",
      "interval_min": 10,
      "level_cm": 8.4,
      "water_temp_c": 4.2,
      "battery_pct": 93,
      "thresholds": { "warn_cm": 75, "alarm_cm": 100, "critical_cm": 140, "dry_cm": 0.5 },
      "history": [
        { "time": "2026-12-27T17:50:00Z", "level_cm": 8.1 },
        { "time": "2026-12-27T18:00:00Z", "level_cm": 8.4 }
      ]
    }
  ]
}
```

| Feld | Pflicht | Bedeutung |
|---|---|---|
| `id` | ja | Eindeutige Kennung, bleibt gleich (Alarme und Widget hängen daran) |
| `name` | | Ort der Station, klein angezeigt (Standard: `id`) |
| `water` | | Name des Gewässers, groß angezeigt (Standard: „Eigene Station“) |
| `lat`, `lon` | | Lage in WGS84; ohne Lage fehlt die Station auf der Karte |
| `time` | | Zeit der letzten Messung, ISO 8601 mit `Z` oder Zeitzone |
| `interval_min` | | Messintervall in Minuten, für den Hinweis „keine neuen Daten“ |
| `level_cm` | | Wasserstand über der Sohle in cm (Zahl oder Text mit Komma) |
| `water_temp_c` | | Wassertemperatur in °C |
| `battery_pct` | | Batteriestand in %, ab 20 % und weniger in der Stationskarte |
| `thresholds` | | Stufen in cm; fehlt eine, gilt der Standard, `null` schaltet sie ab |
| `history` | | Verlauf (`time`, `level_cm`), Reihenfolge egal; für Kurve und Tendenz |

Statt `{"stations": [...]}` darf das JSON auch direkt ein einzelnes Stationsobjekt sein.
Unbekannte Felder werden ignoriert. Für die Kurve in der App reichen die letzten 3 Tage;
für den großen Verlauf (30 Tage) entsprechend mehr, am besten auf Stundenwerte ausgedünnt.

## Woher kommt das JSON?

Die App rechnet nichts um. Den Wasserstand aus der Radar-Distanz (`Nullpunkt − Distanz`)
berechnet der kleine Dienst, der die LoRaWAN-Meldungen entgegennimmt und dieses JSON ablegt.
Er sollte es über HTTPS bereitstellen.
