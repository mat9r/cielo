# Cielo ☀️🌧️

App Android di previsioni meteo con due modalità:

- **Semplice** – per tutti: temperatura, percepita, consigli in linguaggio chiaro (ombrello, abbigliamento, vento, UV, gelo, nebbia), prossime 24 ore, 10 giorni, qualità dell'aria.
- **Pro** – per appassionati ed esperti: punto di rugiada e spread, pressione e tendenza barica, vento a 10/80/120 m, nubi per livello, CAPE / Lifted Index / CIN, zero termico, strato limite, T850 / T500 / Z500, grafici interattivi, confronto tra 14 fonti, anomalie rispetto al clima, inquinanti e pollini, tabella oraria a 48 h.

Altre funzioni:

- **Media di 14 fonti** ("consenso"): le previsioni di 13 modelli numerici e di MET Norway vengono unite ora per ora, dando più peso a chi ha sbagliato meno vicino a te. Si può anche scegliere una sola fonte.
- **Dettaglio per giorno**: toccando un giorno o un riquadro si apre una schermata con grafico, statistiche, confronto tra le fonti, tabella oraria e spiegazione (temperatura, pioggia, vento, umidità, UV e sole, pressione, nuvole, aria).
- **Rispetto alla norma**: ogni giorno previsto è confrontato con la media, la variabilità (10°-90° percentile) e i record degli ultimi 30 anni.
- **Località**: ricerca di comuni e frazioni, preferiti con la stella (con il tempo di adesso e l'ordine che si vuole), ultime aperte.
- **Radar pioggia**: mappa dell'Italia con la pioggia misurata negli ultimi minuti e nell'ultima ora, e la distanza della pioggia più vicina.
- **Quando mi conviene?**: le ore migliori dei prossimi giorni per correre, stendere i panni, andare in moto e guardare le stelle.
- **Accessibilità**: icone, grafici e pulsanti sono descritti per il lettore di schermo.
- **Widget** per la schermata Home: previsioni, solo adesso, orologio e meteo. Testo e icone crescono con lo spazio, e per ognuno si scelgono contenuto (ore, giorni o entrambi), località, sfondo, trasparenza, dimensione e colore del testo, icone e righe da mostrare. Si aggiorna ogni ora.
- **Notifiche meteo**: riepilogo del mattino all'ora scelta e avvisi per pioggia, temporali, vento forte e gelo, con soglie regolabili. Silenzio dalle 22:30 alle 7:00 e nessun avviso ripetuto per lo stesso fenomeno.
- **Aggiornamento in app**: l'app controlla la pagina Releases di GitHub, scarica il nuovo APK e apre l'installazione; una volta al giorno avvisa con una notifica.

## Dati

I dati arrivano da API gratuite e senza chiave: [Open-Meteo](https://open-meteo.com) e [MET Norway](https://api.met.no), entrambe con licenza CC BY 4.0, e la piattaforma [Radar-DPC](https://radar.protezionecivile.it) del Dipartimento della Protezione Civile, con licenza [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/deed.it).

| Uso | Fonte |
|---|---|
| Previsioni | Open-Meteo Forecast API (best match) |
| Media e confronto fonti | ECMWF IFS, ECMWF AIFS, DWD ICON, ItaliaMeteo ICON-2I, MeteoSwiss ICON-CH, Météo-France, UK Met Office, KNMI e DMI Harmonie (prime 60 h), NOAA GFS, GEM, JMA, CMA GRAPES via Open-Meteo, più [MET Norway](https://api.met.no) |
| Previsioni passate, per i pesi | Open-Meteo Previous Runs API |
| Misure degli aeroporti (METAR) | [Iowa Environmental Mesonet](https://mesonet.agron.iastate.edu) |
| Clima (ultimi 30 anni) | Open-Meteo Historical API (ERA5) |
| Qualità dell'aria e pollini | Open-Meteo Air Quality API (CAMS Europa) |
| Ricerca città | Open-Meteo Geocoding API |
| Radar pioggia | Protezione Civile, Radar-DPC, prodotto SRI (mm/h, 1 km, ogni 5 minuti) |
| Mappa di base del radar | [Natural Earth](https://www.naturalearthdata.com) (pubblico dominio), semplificata in `assets/italia.txt` |

## Tecnologie

- Kotlin, Jetpack Compose, Material 3
- Nessuna libreria di rete esterna (`HttpURLConnection` + `org.json`)
- Posizione con `LocationManager` di sistema (funziona anche senza Google Play Services)
- Grafici disegnati con Compose `Canvas`
- minSdk 26 (Android 8.0), targetSdk 36 (Android 16)

## Come funziona la media delle fonti

Per ogni ora si uniscono le fonti disponibili. Il tempo (sereno, pioggia, neve…) è ricavato dai valori medi, mentre temporali e nebbia vengono "votati". La direzione del vento è una media vettoriale. I valori giornalieri sono ricalcolati dalle ore mediate. KNMI e DMI sono limitati alle prime 60 ore perché oltre ripetono ECMWF.

- **Pesi locali.** Una volta a settimana l'app confronta le previsioni fatte il giorno prima (ultimi 45 giorni) con le misure dell'aeroporto più vicino (entro 60 km e 300 m di quota). Per temperatura, umidità e vento chi ha sbagliato meno pesa di più: peso = 1/(errore quadratico + costante)², tra 0,2 e 3. Senza un aeroporto adatto la media è semplice.
- **Probabilità di pioggia.** Tiene conto di quante fonti la vedono e di quanta ne vedono, ed è tarata sulla pioggia segnalata davvero dagli aeroporti.
- **Affidabilità del giorno** (Sicura, Probabile, Incerta). Dipende soprattutto da quanto le fonti sono d'accordo sulla pioggia.

Verifica su aeroporti italiani nel 2026, previsioni del giorno prima:

| | Prima | Ora |
|---|---|---|
| Errore medio temperatura (pesi imparati su un periodo e provati sul successivo, 10 prove in 6 città) | 1,04° | 0,95° |
| Errore medio vento (stesse prove) | 3,65 km/h | 3,56 km/h |
| Probabilità di pioggia oraria, punteggio di Brier (0 = perfetta; ogni città esclusa a turno) | 0,036 | 0,032 |

## Pubblicare una nuova versione

Ogni push su `main` avvia GitHub Actions (`.github/workflows/build.yml`): test, compilazione, firma con la chiave di Cielo (secret `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) e pubblicazione nella pagina Releases come `v1.N`, dove N è il numero di versione letto dall'app.

## Compilare in locale

Servono JDK 17 e l'Android SDK (platform 36).

```bash
./gradlew assembleRelease
./gradlew testReleaseUnitTest
```

L'APK viene creato in `app/build/outputs/apk/release/app-release.apk`. Se esiste `~/.android/cielo-release.properties` (con `storeFile`, `storePassword`, `keyAlias`, `keyPassword`) viene firmato con la chiave di Cielo, altrimenti con quella di debug.

## Struttura

```
app/src/main/java/it/cielo/meteo/
├── MainActivity.kt        barra superiore, selettore Semplice/Pro, impostazioni
├── background/
│   ├── Background.kt      aggiornamento orario, sveglia del mattino
│   ├── Notifications.kt   canali e notifiche meteo
│   ├── WeatherWidget.kt   widget della schermata Home
│   ├── WidgetPlan.kt      misure del widget secondo lo spazio
│   └── WidgetIcons.kt     icone piatte del widget
├── data/
│   ├── Alerts.kt          regole degli avvisi e testo del riepilogo
│   ├── Models.kt          modelli dati e unità di misura
│   ├── WeatherApi.kt      client Open-Meteo con cache offline
│   ├── Insights.kt        codici WMO, consigli semplici e analisi tecnica
│   ├── Blend.kt           media delle fonti
│   ├── Skill.kt           pagella delle fonti, pesi, probabilità di pioggia tarata
│   ├── Trust.kt           affidabilità del giorno
│   ├── Radar.kt           radar della Protezione Civile, lettore TIFF, mappa di base
│   ├── Moments.kt         "Quando mi conviene?"
│   ├── Astro.kt           altezza di Sole e Luna
│   ├── Climate.kt         statistiche climatiche (30 anni)
│   ├── SelfUpdate.kt      aggiornamento in app da GitHub Releases
│   └── Prefs.kt           preferenze e posizione GPS
└── ui/
    ├── WeatherViewModel.kt
    ├── SimpleScreen.kt
    ├── ProScreen.kt
    ├── PlacesScreen.kt    ricerca, preferiti, recenti
    ├── RadarScreen.kt     mappa del radar (stato in RadarState.kt)
    ├── MomentsScreen.kt   "Quando mi conviene?"
    ├── AlertsSheet.kt     impostazioni di avvisi e widget
    ├── WidgetConfigActivity.kt  personalizzazione di un widget, con anteprima
    ├── DetailScreen.kt    dettaglio per giorno e argomento
    ├── Charts.kt          grafici temporali interattivi
    └── Components.kt      tema, icone meteo disegnate, bussola
```
