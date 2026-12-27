<p align="center">
  <img src="app/src/main/res/drawable-nodpi/logo.png" width="120" alt="Flüssle-Logo">
</p>

<h1 align="center">Flüssle</h1>

<p align="center">
  <em>Flüsse. Werte. Sicherheit.</em><br>
  Die Flusspegel von Vorarlberg auf einen Blick, mit Hochwasser-Alarm aufs Handy.
</p>

<p align="center">
  <a href="https://github.com/die-Anna/Fl-ssle/releases/latest"><img src="https://img.shields.io/github/v/release/die-Anna/Fl-ssle?label=APK&color=1565C0" alt="Neueste Version"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-43A047" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/Kotlin-native-7F52FF" alt="Kotlin">
  <a href="LICENSE"><img src="https://img.shields.io/badge/Lizenz-MIT-FB8C00" alt="MIT-Lizenz"></a>
</p>

<p align="center">
  <img src="docs/screenshots/karte.png" width="260" alt="Karte mit Pegeln und Stationskarte">
  &nbsp;
  <img src="docs/screenshots/liste.png" width="260" alt="Liste aller Pegel">
  &nbsp;
  <img src="docs/screenshots/karte-gelaende.png" width="260" alt="Karte im Stil Gelände">
</p>

## Was kann Flüssle?

| | |
|---|---|
| 🗺️ **Karte** | Alle 45 Pegel des Landes auf einer OpenStreetMap-Karte, eingefärbt nach Abflussklasse von „niedrig“ bis HQ300. Der Pfeil im Punkt zeigt, ob der Fluss steigt oder fällt. Wahlweise im Kartenstil Standard oder Gelände. |
| 📈 **Stationskarte** | Antippen zeigt Wasserstand, Abfluss, Klasse, Tendenz und den Verlauf der letzten 3 Tage. Ein weiterer Tipp öffnet das große Diagramm. |
| ⭐ **Hauptpegel** | Mit dem Stern wird dein Fluss zum Hauptpegel und öffnet sich beim Start. |
| 📱 **Widget** | Dein Lieblingspegel direkt am Startbildschirm, mit Durchfluss, Tendenz, Klasse und dem Verlauf der letzten 3 Tage. Antippen öffnet die App bei diesem Pegel. |
| 🔔 **Alarme** | Benachrichtigung, sobald ein Pegel oder ein ganzer Fluss eine Hochwasserstufe erreicht, und noch einmal, wenn er weiter steigt. Geprüft wird alle 15 Minuten im Hintergrund; klappt das länger als 3 Stunden nicht, sagt die App Bescheid. Veraltete Messwerte sind blass und mit „veraltet“ markiert. |
| 🔠 **Gut lesbar** | Die Schriftgröße lässt sich in der App bis „Riesig“ einstellen. |
| 👆 **Leicht zu treffen** | Pegel-Punkte lassen sich größer stellen, ein Tipp in die Nähe genügt, und liegen mehrere Pegel unter dem Finger, fragt die App nach. |
| 🏠 **Eigene Messstation** | Ein eigener Pegel, z. B. am Bach hinterm Haus, erscheint neben den Landespegeln, mit Stufen über den Wasserstand, „trocken“ und Hinweis, wenn er sich nicht meldet. Siehe [docs/eigene-messstation.md](docs/eigene-messstation.md). |
| 🔒 **Ohne Server** | Die App liest die öffentlichen Daten des Landes direkt. Kein Konto, keine Werbung, kein Tracking. |

### Widget für den Startbildschirm

Lange auf den Startbildschirm drücken, dann **Widgets → Flüssle** wählen und den Pegel aussuchen (mit Suche, der Hauptpegel steht oben). Ist das Widget mindestens 2 Zeilen hoch, steht der Verlauf groß unter dem Wert, bei einer Zeile klein daneben. Bei sehr großer Schrift verkleinert das Widget die Schrift nur so weit, dass der Verlauf sichtbar bleibt.

<p align="center">
  <img src="docs/screenshots/widget.png" width="420" alt="Flüssle-Widget am Startbildschirm">
</p>

<p align="center">
  <img src="docs/screenshots/alarme.png" width="260" alt="Alarme">
  &nbsp;
  <img src="docs/screenshots/einstellungen.png" width="260" alt="Einstellungen">
</p>

## Installieren

1. Die neueste APK unter **[Releases](https://github.com/die-Anna/Fl-ssle/releases/latest)** herunterladen.
2. Am Handy öffnen und die Installation aus dieser Quelle erlauben.
3. Fertig. Beim ersten Alarm fragt die App, ob sie Benachrichtigungen schicken darf.

> [!WARNING]
> Flüssle ist ein privates Projekt und **keine offizielle App** des Landes Vorarlberg. Die Werte sind ungeprüfte Rohdaten.
> Bei Hochwasser gelten immer die offiziellen Warnungen von Land, Gemeinde und Einsatzkräften.

## Woher kommen die Daten?

Alle Pegeldaten stammen von **[vowis.vorarlberg.at](https://vowis.vorarlberg.at/stationswrapper)**, dem Wasserinformationssystem des Landes Vorarlberg:

- **Aktuelle Werte, Lage, HQ-Kennwerte, Klasse und Tendenz:** GeoServer-Dienst (`/geoserver/owf/ows`, Layer `owf:Pegel`, GeoJSON).
- **Fluss und Flussgebiet:** Stationstabelle `tbl_Abflussstationen.aspx`.
- **Abfluss-Verlauf:** CSV-Download `charts/dlt_DownloadAbfluss.php` (5-Minuten-Werte, für 30 Tage und 1 Jahr ausgedünnt).
- Für Lorüns-Äule, Lorüns (Restwasser) und Beschling stellt vowis keinen Verlauf bereit.

Kartenkacheln: © OpenStreetMap-Mitwirkende bzw. OpenTopoMap (CC-BY-SA).

<details>
<summary><strong>Für Entwickler: Aufbau und Bauen</strong></summary>

### Aufbau

- `core/`: reine Kotlin-Datenlogik ohne Android (Abruf, JSON/CSV/HTML-Auswertung, Abflussklassen, Alarm-Regeln), mit Unit-Tests.
- `app/`: Android-Oberfläche mit osmdroid-Karte, Liste, Alarmen (WorkManager) und Einstellungen.

### Bauen

1. Ordner in **Android Studio** öffnen und den Gradle-Sync abwarten.
2. Emulator anlegen oder Handy per USB verbinden, dann ▶ Run.
3. Auf der Kommandozeile mit JDK 21 (nicht dem Java 25 aus Android Studio): `gradlew assembleDebug`.
   Nur die Datenlogik testen, ohne Android SDK: `gradlew -PcoreOnly :core:test`.

Jeder Push auf `main` baut die APK automatisch (Actions → Artefakt). Ein Release entsteht über
Actions → „APK bauen“ → *Run workflow* mit einer Versionsnummer wie `v0.6`.

### Nächste Schritte

- Weitere Regionen über den Bundes-Datensatz „Aktuelle Pegelstände Österreich“ (eHYD, CC BY 4.0).

</details>

## Lizenz

Code unter der [MIT-Lizenz](LICENSE). Das Logo wurde mit ChatGPT erstellt.
Pegeldaten: Land Vorarlberg (vowis).
