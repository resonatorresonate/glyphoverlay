# GlyphOverlay – selbst kompilieren

## Voraussetzungen

| Tool | Version |
|---|---|
| Android Studio | Hedgehog (2023.1.1) oder neuer |
| Android SDK | Platform **34** installieren (compileSdk 34) |
| JDK | 17 oder neuer (Android Studio bringt einen mit) |
| Android NDK | nicht benötigt |

Build-Werkzeuge: Gradle **8.4** (kommt per Wrapper, keine Installation nötig),
Android Gradle Plugin 8.2.0, Kotlin 1.9.0. Alle Abhängigkeiten liegen auf Maven Central
und im Google-Repository – kein privates Repository erforderlich.

## Klonen und öffnen

```bash
git clone <URL-dieses-Repos>
cd <name-des-repos>        # der Ordner bekommt den Namen des Repos
```

In Android Studio: **File → Open** und den Ordner auswählen.
`local.properties` legt Android Studio selbst mit deinem SDK-Pfad an; die Datei ist
bewusst nicht eingecheckt, weil sie einen Rechner-Pfad enthält.

### Bauen über die Kommandozeile

Ohne `local.properties` braucht Gradle den SDK-Pfad als Umgebungsvariable, sonst kommt
„SDK location not found":

```bash
# Windows (PowerShell)
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:JAVA_HOME    = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug

# Linux / macOS
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew assembleDebug
```

Ein fest voreingestelltes `org.gradle.java.home` gibt es nicht mehr – das hat auf
fremden Rechnern sofort abgebrochen.

## Debug-Build (kein Keystore nötig)

```bash
./gradlew assembleDebug
```

Ergebnis: `app/build/outputs/apk/debug/app-debug.apk`.

Direkt installieren (Gerät per USB, USB-Debugging an):

```bash
./gradlew installDebug
```

## Release-Build (eigener Keystore)

Ohne `keystore.properties` baut `assembleRelease` trotzdem, liefert aber eine
**unsignierte** APK (`app-release-unsigned.apk`). Die Signierkonfiguration in
`app/build.gradle` ist bedingt und wird nur gesetzt, wenn die Datei existiert.

1. Keystore anlegen (einmalig):
   ```bash
   keytool -genkey -v -keystore app/keystore/keystore `
     -alias key0 -keyalg RSA -keysize 2048 -validity 10000
   ```
2. `keystore.properties.example` nach `keystore.properties` kopieren und ausfüllen:
   ```
   storeFile=keystore/keystore
   storePassword=<dein Passwort>
   keyAlias=key0
   keyPassword=<dein Passwort>
   ```
3. Bauen:
   ```bash
   ./gradlew assembleRelease
   ```

`keystore.properties`, `app/keystore/` und `local.properties` stehen in `.gitignore`
und landen nie im Repository.

## Geräteprofil laden

Die App enthält kein eingebbautes Geräteprofil. Beim ersten Start – oder wenn kein
Profil geladen ist – öffnet der START-Knopf eine Dateiauswahl; alternativ
Einstellungen → GERÄTEPROFIL → IMPORT.

Fertige Profile für bekannte Geräte liegen in `device_profiles/`. Format und alle
Felder: [device_profiles/README.md](device_profiles/README.md).

Profil vorab auf das Gerät legen (schnellster Weg beim Entwickeln):

```bash
adb push device_profiles/pixel9a.json /sdcard/Download/pixel9a.json
# dann in der App: Einstellungen → GERÄTEPROFIL → IMPORT → die Datei waehlen
```

## Paketname ändern

Zwei Wege:

**In der App** – Einstellungen → PAKETNAME → APP UMBENENNEN. Die App baut eine Kopie
mit dem gewählten Namen, signiert sie mit einem auf dem Gerät erzeugten Schlüssel und
öffnet den Installationsdialog. Der Name ist frei wählbar; nach der Installation sind
Overlay-, Bedienungshilfen- und Benachrichtigungs-Freigabe sowie das Geräteprofil in der
neuen App erneut zu setzen.

**Beim Bauen** – in `app/build.gradle`:

```groovy
applicationId project.findProperty('appId') ?: 'com.aol.example'
```

```bash
./gradlew assembleRelease -PappId=de.beispiel.zufall
```

Der Code ist paketneutral gehalten (`packageName` statt `BuildConfig.APPLICATION_ID`,
Helfer in `config/AppIdentity.kt`), beide Wege funktionieren ohne weitere Änderung.

## Wichtige Ordner

```
app/src/main/java/com/aol/calculator/   Kotlin-Quellen inkl. Autodraw-Dienst
app/src/main/res/                       Layouts, Strings (en/de), Zeichenflaechen
app/src/main/AndroidManifest.xml        Deklaration aller Komponenten
device_profiles/                        Beispielprofile als JSON
```

Es gibt nur noch einen Quellensatz. Der fruehere Ordner `src/a11y` (Bedienungshilfen)
ist vollstaendig nach `src/main` umgezogen; damit gibt es keine zweite Variante und
keinen `sourceSets`-Umbau mehr.
