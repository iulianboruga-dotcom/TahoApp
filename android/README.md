# TahoApp — aplicația Android

Aplicație care înregistrează automat timpul de conducere din viteza măsurată prin GPS, aplică regulile Regulamentului (CE) nr. 561/2006 și avertizează șoferul înainte de limite. Funcționează integral offline.

## Ce face

- serviciu de tip foreground care primește poziții de la `FusedLocationProviderClient`, cu interval adaptiv;
- salvează fiecare poziție brută (coordonate, viteză, precizie, altitudine, direcție);
- scrie un **jurnal de evenimente** în care se poate doar adăuga; perioadele de condus și repaus sunt o proiecție calculată din jurnal, nu un tabel separat;
- calculează condusul continuu, zilnic, săptămânal și bisăptămânal, repausurile zilnice și săptămânale și compensarea repausului săptămânal redus;
- afișează starea curentă cu cronometru, contoarele și lista încălcărilor;
- notifică înainte de atingerea limitelor, cu cooldown, ca să nu repete aceeași avertizare;
- generează două fișiere CSV — activitățile și pozițiile brute — salvate direct în Descărcări.

## Instalare

APK-ul se compilează automat pe GitHub la fiecare modificare a codului. Se descarcă direct de pe telefon, fără cont GitHub:

**https://github.com/iulianboruga-dotcom/TahoApp/releases/latest/download/TahoApp.apk**

Linkul este permanent — indică întotdeauna ultima versiune compilată.

La instalare, Android va cere permisiunea de a instala aplicații din surse necunoscute — este normal pentru un APK nedistribuit prin Play Store.

## Dezvoltare locală (opțional)

1. Android Studio → **Open** → selectează folderul `android/`.
2. La primul sync, Android Studio descarcă Gradle și dependențele.
3. Rulează pe un telefon fizic. **Emulatorul nu produce date reale de viteză** — dacă totuși îl folosești, poți simula o rută din *Extended controls → Location → Routes*.

Cerințe: JDK 17, `compileSdk` 34, dispozitiv cu Android 8.0 (API 26) sau mai nou.
Stive: Kotlin 2.0.20, Jetpack Compose (BOM 2024.09.02), Room 2.6.1, WorkManager 2.9.1, Play Services Location 21.3.0.

## Permisiuni

La prima pornire aplicația cere localizarea, apoi separat localizarea în fundal (așa cere Android începând cu versiunea 10) și, pe Android 13+, permisiunea de notificare.

Pentru înregistrare corectă pe traseu lung: **Setări → Aplicații → TahoApp → Baterie → Nerestricționat**. Fără aceasta, unele telefoane (Samsung, Xiaomi, Huawei) opresc serviciul după câteva minute cu ecranul stins. Un watchdog îl repornește, dar abia după maximum 15 minute — timp în care nu se înregistrează nimic.

## Logica de detectare

| Tranziție | Condiție | Motiv |
|---|---|---|
| Repaus → Condus | viteză > 5 km/h menținută 60 s | pragul de 5 km/h filtrează zgomotul GPS din staționare (1–3 km/h); cele 60 s elimină manevrele de parcare |
| Condus → Repaus | viteză < 5 km/h menținută 5 min | evită fragmentarea perioadei la semafoare și în trafic congestionat |
| anularea unei opriri în curs | mișcare > 5 km/h menținută 60 s | **un singur eșantion nu este suficient** |

Ultima regulă e cea care contează cel mai mult și a fost adăugată abia după analiza datelor de teren. Măsurătorile pe zece zile au arătat că 3,5% dintre pozițiile înregistrate în staționare raportează viteze peste prag — un vârf fals la fiecare 5–6 minute, comparabil cu fereastra de oprire însăși. Cât timp un singur eșantion anula fereastra, aceasta nu apuca niciodată să se închidă și o perioadă de condus rămânea deschisă la nesfârșit. Două treimi dintre vârfuri sunt puncte izolate, deci cerința de persistență le elimină fără să piardă vreo deplasare reală.

Momentul înregistrat al tranziției este cel în care **a început** condiția, nu cel în care s-a confirmat — altfel fiecare perioadă ar pierde timpul de confirmare.

### Parametri

| Parametru | Valoare |
|---|---|
| Interval GPS în condus | 10 s |
| Interval GPS în repaus | 30 s |
| Evaluare periodică independentă de poziții | 30 s |
| Precizie maximă acceptată la stocare | 50 m |
| Precizie maximă acceptată la decizie | 25 m |
| Cooldown între notificări de același tip | 30 min |
| Perioadă watchdog | 15 min |

Intervalul adaptiv este motivul pentru care numărul de poziții pe zi a scăzut de la ~7.100 la ~3.170 fără pierdere de informație: în repaus nu e nimic de eșantionat des.

## Robustețe

Patru mecanisme adăugate după prima campanie de teren:

- **Evaluare periodică** (`SegmentTracker.onTick`) — fără ea, condiția de oprire se verifica doar la sosirea unei poziții noi. Dacă semnalul se pierdea, perioada rămânea deschisă deși vehiculul staționa de mult.
- **Restaurare din jurnal la pornire** — serviciul citește ultima stare consemnată și sincronizează automatul cu ea. Altfel automatul pornea din repaus în timp ce jurnalul spunea „condus", iar cele două nu mai ajungeau niciodată la acord.
- **Watchdog** (`TrackingWatchdogWorker`) — repornește serviciul dacă a fost omorât de sistem, dar numai dacă utilizatorul chiar ceruse urmărirea.
- **Notificări persistente și cu cooldown** — setul de avertizări deja afișate se ține în `SharedPreferences`, deci supraviețuiește repornirii procesului.

## Structura

```
app/src/main/java/ro/upt/tahoapp/
├── domain/                     Kotlin pur — zero importuri Android
│   ├── model/                  Activity, Event, DriverStatus, Violation, ComplianceState
│   ├── detection/              SegmentTracker — automatul de stări
│   ├── projection/             ActivityProjector — jurnal → perioade
│   ├── rules/                  RuleEngine561 și analizoarele pe articole
│   ├── notifications/          WarningEvaluator
│   └── repository/             interfața EventRepository
├── data/
│   └── local/                  Room: jurnalul de evenimente, DAO-uri, preferințe
├── tracking/                   serviciul foreground, watchdog, notificări
├── export/                     generarea fișierelor CSV
└── ui/                         ecranul principal (Compose), dialoguri, ViewModel
```

Regula de dependență e strictă: `domain/` nu importă nimic din Android. De asta se poate testa pe JVM simplu.

## Testare

```
./gradlew test
```

**104 de teste** în 12 clase:

| Clasă | Teste | Acoperă |
|---|---|---|
| `DrivingLimitsAnalyzerTest` | 16 | limitele zilnice, săptămânale, bisăptămânale |
| `ContinuousDrivingAnalyzerTest` | 13 | 4h30, pauza de 45 min, fracționarea 15+30 |
| `WeeklyRestCompensationTest` | 10 | compensarea repausului săptămânal redus |
| `ActivityProjectorTest` | 9 | proiecția jurnalului în perioade |
| `WarningEvaluatorTest` | 9 | pragurile de avertizare |
| `CalendarWeekTest` | 8 | săptămâna calendaristică în UTC |
| `RuleEngine561Test` | 8 | integrarea analizoarelor |
| `SegmentTrackerNoiseTest` | 8 | zgomotul GPS măsurat pe teren |
| `ViolationIdentityTest` | 7 | aceeași încălcare, același moment, oricând ar fi evaluată |
| `RestAnalyzerTest` | 7 | repausul zilnic de 11h/9h și cel săptămânal |
| `ActivityTest` | 5 | intersecția perioadelor cu un interval |
| `SegmentTrackerTest` | 4 | tranzițiile de bază |

Testele rulează automat la fiecare push, în fluxul de compilare.

## Formatul CSV

Separator `;`, zecimale cu virgulă, marcaj BOM — deschidere directă în Excel cu setare românească.

**TahoApp-activitati-AAAALLZZ-HHMMSS.csv**

```
nr;stare;inceput;sfarsit;durata;durata_minute;distanta_km;viteza_max_kmh;puncte
1;Condus;2026-09-14 04:48:48;2026-09-14 05:06:35;00:17:47;17;19,13;106,5;95
```

**TahoApp-pozitii-AAAALLZZ-HHMMSS.csv**

```
id;timp;latitudine;longitudine;viteza_kmh;pas_m;precizie_m;altitudine_m;directie
```

Distanța și viteza maximă din fișierul de activități nu se stochează: se calculează la export, interogând pozițiile care cad în intervalul fiecărei perioade.

## Limitări cunoscute

- **Nu distinge șoferul de pasager.** Comutarea manuală a stării rămâne singura corecție.
- **Munca și disponibilitatea nu se pot detecta din senzori** — se consemnează manual de către șofer.
- **O întrerupere lungă a înregistrării rămâne contabilizată ca activitate.** Dacă serviciul e omorât în timpul unei perioade de condus, la repornire perioada continuă de unde a rămas. Măsurat o dată în 17 zile, cu efect de 4h35. Vezi [TODO.md](../TODO.md).
- **Viteza nu se înregistrează continuu**, cum face tahograful real. Vezi [TODO.md](../TODO.md).
