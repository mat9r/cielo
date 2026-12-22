# Cielo ☀️🌧️

App Android di previsioni meteo con due modalità:

- **Semplice** – per tutti: temperatura, percepita, consigli in linguaggio chiaro (ombrello, abbigliamento, vento, UV, gelo, nebbia), prossime 24 ore, 10 giorni, qualità dell'aria.
- **Pro** – per appassionati ed esperti: punto di rugiada e spread, pressione e tendenza barica, vento a 10/80/120 m, nubi per livello, CAPE / Lifted Index / CIN, zero termico, strato limite, T850 / T500 / Z500, grafici interattivi, confronto tra 14 fonti, anomalie rispetto al clima, inquinanti e pollini, tabella oraria a 48 h.

Altre funzioni:

- **Media di 14 fonti** ("consenso"): le previsioni di 13 modelli numerici e di MET Norway vengono unite ora per ora. Si può anche scegliere una sola fonte.
- **Dettaglio per giorno**: toccando un giorno o un riquadro si apre una schermata con grafico, statistiche, confronto tra le fonti, tabella oraria e spiegazione (temperatura, pioggia, vento, umidità, UV e sole, pressione, nuvole, aria).
- **Rispetto alla norma**: ogni giorno previsto è confrontato con la media, la variabilità (10°-90° percentile) e i record degli ultimi 30 anni.
- **Widget** per la schermata Home, in tre formati secondo lo spazio: adesso, prossima pioggia, prossime 6 ore. Si aggiorna ogni ora.
- **Notifiche meteo**: riepilogo del mattino all'ora scelta e avvisi per pioggia, temporali, vento forte e gelo, con soglie regolabili. Silenzio dalle 22:30 alle 7:00 e nessun avviso ripetuto per lo stesso fenomeno.
- **Aggiornamento in app**: l'app controlla la pagina Releases di GitHub, scarica il nuovo APK e apre l'installazione; una volta al giorno avvisa con una notifica.

## Dati

I dati arrivano da API gratuite e senza chiave: [Open-Meteo](https://open-meteo.com) e [MET Norway](https://api.met.no), entrambe con licenza CC BY 4.0.

| Uso | Fonte |
|---|---|
| Previsioni | Open-Meteo Forecast API (best match) |
| Media e confronto fonti | ECMWF IFS, ECMWF AIFS, DWD ICON, ItaliaMeteo ICON-2I, MeteoSwiss ICON-CH, Météo-France, UK Met Office, KNMI e DMI Harmonie (prime 60 h), NOAA GFS, GEM, JMA, CMA GRAPES via Open-Meteo, più [MET Norway](https://api.met.no) |
| Clima (ultimi 30 anni) | Open-Meteo Historical API (ERA5) |
| Qualità dell'aria e pollini | Open-Meteo Air Quality API (CAMS Europa) |
| Ricerca città | Open-Meteo Geocoding API |

## Tecnologie

- Kotlin, Jetpack Compose, Material 3
- Nessuna libreria di rete esterna (`HttpURLConnection` + `org.json`)
- Posizione con `LocationManager` di sistema (funziona anche senza Google Play Services)
- Grafici disegnati con Compose `Canvas`
- minSdk 26 (Android 8.0), targetSdk 33

## Come funziona la media delle fonti

Per ogni ora: media di temperatura, umidità, vento, nuvole e pressione delle fonti disponibili; direzione del vento come media vettoriale; probabilità di pioggia = quota di fonti che prevedono almeno 0,1 mm; il tempo (sereno, pioggia, neve…) è ricavato dai valori medi, mentre temporali e nebbia vengono "votati" dalle fonti. I valori giornalieri sono ricalcolati dalle ore mediate. KNMI e DMI sono limitati alle prime 60 ore perché oltre ripetono ECMWF.

## Pubblicare una nuova versione

Ogni push su `main` avvia GitHub Actions (`.github/workflows/build.yml`): test, compilazione, firma con la chiave di Cielo (secret `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) e pubblicazione nella pagina Releases come `v1.N`, dove N è il numero di versione letto dall'app.

## Compilare in locale

Servono JDK 17 e l'Android SDK (platform 33).

```bash
./gradlew assembleRelease
./gradlew testReleaseUnitTest
```

L'APK viene creato in `app/build/outputs/apk/release/app-release.apk`. Se esiste `~/.android/cielo-release.properties` (con `storeFile`, `storePassword`, `keyAlias`, `keyPassword`) viene firmato con la chiave di Cielo, altrimenti con quella di debug.

## Struttura

```
app/src/main/java/it/cielo/meteo/
├── MainActivity.kt        barra superiore, selettore Semplice/Pro, ricerca città, impostazioni
├── background/
│   ├── Background.kt      aggiornamento orario, sveglia del mattino
│   ├── Notifications.kt   canali e notifiche meteo
│   └── WeatherWidget.kt   widget della schermata Home
├── data/
│   ├── Alerts.kt          regole degli avvisi e testo del riepilogo
│   ├── Models.kt          modelli dati e unità di misura
│   ├── WeatherApi.kt      client Open-Meteo con cache offline
│   ├── Insights.kt        codici WMO, consigli semplici e analisi tecnica
│   ├── Blend.kt           media delle fonti
│   ├── Climate.kt         statistiche climatiche (30 anni)
│   ├── SelfUpdate.kt      aggiornamento in app da GitHub Releases
│   └── Prefs.kt           preferenze e posizione GPS
└── ui/
    ├── WeatherViewModel.kt
    ├── SimpleScreen.kt
    ├── ProScreen.kt
    ├── AlertsSheet.kt     impostazioni di avvisi e widget
    ├── DetailScreen.kt    dettaglio per giorno e argomento
    ├── Charts.kt          grafici temporali interattivi
    └── Components.kt      tema, icone meteo disegnate, bussola
```
