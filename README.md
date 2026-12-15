# Cielo ☀️🌧️

App Android di previsioni meteo con due modalità:

- **Semplice** – per tutti: temperatura, percepita, consigli in linguaggio chiaro (ombrello, abbigliamento, vento, UV, gelo, nebbia), prossime 24 ore, 10 giorni, qualità dell'aria.
- **Pro** – per appassionati ed esperti: punto di rugiada e spread, pressione e tendenza barica, vento a 10/80/120 m, nubi per livello, CAPE / Lifted Index / CIN, zero termico, strato limite, T850 / T500 / Z500, grafici interattivi, confronto tra 6 modelli numerici, inquinanti e pollini, tabella oraria a 48 h.

## Dati

Tutti i dati arrivano dalle API gratuite di [Open-Meteo](https://open-meteo.com) (licenza CC BY 4.0), senza chiave API:

| Uso | Fonte |
|---|---|
| Previsioni | Open-Meteo Forecast API (best match) |
| Confronto modelli | ECMWF IFS, DWD ICON, ItaliaMeteo ICON-2I, NOAA GFS, Météo-France, UK Met Office |
| Qualità dell'aria e pollini | Open-Meteo Air Quality API (CAMS Europa) |
| Ricerca città | Open-Meteo Geocoding API |

## Tecnologie

- Kotlin, Jetpack Compose, Material 3
- Nessuna libreria di rete esterna (`HttpURLConnection` + `org.json`)
- Posizione con `LocationManager` di sistema (funziona anche senza Google Play Services)
- Grafici disegnati con Compose `Canvas`
- minSdk 26 (Android 8.0), targetSdk 33

## Compilare

Servono JDK 17 e l'Android SDK (platform 33).

```bash
./gradlew assembleRelease
```

L'APK viene creato in `app/build/outputs/apk/release/app-release.apk`. La build release è firmata con la chiave di debug: va bene per installarla sul proprio telefono, non per il Play Store.

## Struttura

```
app/src/main/java/it/cielo/meteo/
├── MainActivity.kt        barra superiore, selettore Semplice/Pro, ricerca città, impostazioni
├── data/
│   ├── Models.kt          modelli dati e unità di misura
│   ├── WeatherApi.kt      client Open-Meteo con cache offline
│   ├── Insights.kt        codici WMO, consigli semplici e analisi tecnica
│   └── Prefs.kt           preferenze e posizione GPS
└── ui/
    ├── WeatherViewModel.kt
    ├── SimpleScreen.kt
    ├── ProScreen.kt
    ├── Charts.kt          grafici temporali interattivi
    └── Components.kt      tema, icone meteo disegnate, bussola
```
