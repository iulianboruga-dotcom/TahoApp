# Arhitectura aplicației Android

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Autor:** Boruga Iulian Constantin
**Etapa:** Săptămâna 2, ziua 2 — proiectarea aplicației mobile
**Data:** 07.07.2026

---

## 1. Scopul documentului

Documentul stabilește structura internă a aplicației Android: împărțirea pe straturi, regulile de dependență, abstracțiile principale și fluxul datelor de la senzor până la ecran. Prototipul existent este restructurat conform acestei arhitecturi.

---

## 2. Principiul de organizare

Aplicația e împărțită în trei straturi, cu o singură regulă de dependență: **stratul interior nu știe nimic despre cele exterioare.**

```mermaid
flowchart TB
    UI["<b>presentation</b><br/>Compose, ViewModel<br/><i>depinde de Android</i>"]
    DOM["<b>domain</b><br/>modele, reguli, cazuri de utilizare<br/><i>Kotlin pur, zero Android</i>"]
    DATA["<b>data</b><br/>Room, Retrofit, senzori<br/><i>depinde de Android</i>"]

    UI --> DOM
    DATA --> DOM

    style DOM fill:#1F3864,color:#fff
```

Săgețile arată în ambele cazuri **spre interior**. Stratul `data` nu este folosit direct de `domain`; în schimb, `domain` declară interfețele de care are nevoie, iar `data` le implementează. Este inversarea dependenței, și are o consecință concretă:

**`domain` nu importă nicio clasă Android, deci se compilează și se testează pe JVM obișnuită**, fără emulator. Motorul de reguli — partea cea mai greu de verificat manual, pentru că presupune scenarii de ore și zile — devine testabil în milisecunde.

---

## 3. Structura pachetelor

```
ro.upt.tahoapp/
├── domain/
│   ├── model/          Event, Activity, DriverStatus, ComplianceState, Violation
│   ├── detection/      SegmentTracker — automatul de stări
│   ├── rules/          RuleEngine561 — limitele din regulament
│   └── repository/     interfețele EventRepository, ActivityProjection, SettingsRepository
│
├── data/
│   ├── local/          Room: jurnalul de evenimente, proiecția, DAO-uri
│   ├── remote/         Retrofit: API, DTO-uri, sincronizare
│   ├── vehicle/        VehicleDataSource → PhoneSensorSource | ObdBluetoothSource
│   └── export/         generarea fișierelor CSV
│
├── service/            TrackingService, NotificationScheduler, SyncWorker
│
├── ui/
│   ├── dashboard/      ecranul principal
│   ├── history/        istoricul activităților
│   ├── onboarding/     introducerea orelor anterioare (CF28–CF32)
│   └── settings/
│
└── di/                 modulele Hilt
```

---

## 4. Abstracțiile principale

### 4.1. Sursa de date despre vehicul

```kotlin
interface VehicleDataSource {
    val samples: Flow<VehicleSample>
    suspend fun start()
    suspend fun stop()
}

data class VehicleSample(
    val time: Instant,
    val speedKmh: Double,
    val position: GeoPoint?,
    val accuracyMeters: Float?,
    val inVehicle: Boolean?   // null dacă sursa nu poate raporta
)
```

O singură interfață, două implementări prevăzute: `PhoneSensorSource` (GPS + Activity Recognition) și, ulterior, `ObdBluetoothSource`. Nimic din restul aplicației nu știe de unde vin datele — cerința DA-3 din documentul de arhitectură.

### 4.2. Detectarea stării

```kotlin
class SegmentTracker(
    private val movingThresholdKmh: Double = 5.0,
    private val startConfirmMs: Long = 60_000,
    private val stopConfirmMs: Long = 5 * 60_000
) {
    fun onSample(timeMillis: Long, speedKmh: Double): Transition?
}
```

Clasa există deja în prototip și se mută, neschimbată, în `domain/detection`. Nu depinde de Android, deci este testabilă direct.

### 4.3. Motorul de reguli

```kotlin
interface ComplianceCalculator {
    fun evaluate(
        activities: List<Activity>,
        carriedOver: CarriedOverHours,
        now: Instant
    ): ComplianceState
}

class RuleEngine561 : ComplianceCalculator
```

`CarriedOverHours` conține orele introduse manual la prima pornire (CF28–CF32); fără ele, contorul săptămânal ar porni greșit de la zero.

Funcția este **pură**: aceleași intrări produc întotdeauna aceeași ieșire, nu citește ceasul intern și nu atinge baza de date. Momentul curent se transmite ca parametru, tocmai ca testele să poată simula orice moment.

### 4.4. Depozitele

Declarate în `domain`, implementate în `data`:

```kotlin
/** Jurnalul de evenimente. Singurele operații sunt adăugarea și citirea (DA-7). */
interface EventRepository {
    suspend fun append(event: Event)
    fun observeSince(moment: Instant): Flow<List<Event>>

    suspend fun unsynced(limit: Int): List<Event>
    suspend fun markSynced(uuids: List<String>)
}

/** Perioadele reconstruite din jurnal. Cache derivat, regenerabil oricând. */
interface ActivityProjection {
    fun observeSince(moment: Instant): Flow<List<Activity>>
    suspend fun currentOpen(): Activity?
    suspend fun rebuild()
}
```

Nu există `update` și nu există `delete`. Închiderea unei perioade nu este o modificare, ci adăugarea evenimentului următor — de aceea perioadele sunt o proiecție, nu o entitate stocată.

---

## 5. Fluxul unei sesiuni de condus

```mermaid
sequenceDiagram
    participant V as VehicleDataSource
    participant S as TrackingService
    participant T as SegmentTracker
    participant R as EventRepository
    participant P as ActivityProjection
    participant E as RuleEngine561
    participant N as NotificationScheduler
    participant U as Dashboard

    V->>S: VehicleSample (10 s)
    S->>T: onSample(timp, viteză)
    alt tranziție confirmată
        T-->>S: Transition(DRIVING, la momentul t)
        S->>R: append(STATUS_CHANGED, DRIVING, t)
        R->>P: reconstruire perioade
    end
    P-->>E: Flow<List<Activity>>
    E->>E: evaluate(...)
    E-->>N: ComplianceState
    N->>N: programează avertizările
    E-->>U: ComplianceState
    U->>U: actualizare afișaj
```

Jurnalul de evenimente din Room este **unica sursă de adevăr**. Serviciul adaugă un singur eveniment; proiecția se reconstruiește din el, iar interfața și motorul de reguli observă proiecția printr-un `Flow`. Nu există stare duplicată în memorie care ar putea diverge — o cauză frecventă de erori în aplicațiile cu serviciu de fundal.

---

## 6. Modelul de execuție

| Element | Fir de execuție | Motiv |
|---|---|---|
| Callback-urile de poziție | firul principal | impus de API-ul Google |
| Scriere în Room, evaluare reguli | `Dispatchers.IO`, în scope-ul serviciului | operații de I/O, nu trebuie să blocheze interfața |
| Colectarea în `ViewModel` | `viewModelScope` | se anulează automat la distrugerea ecranului |
| Sincronizarea cu serverul | `WorkManager` | supraviețuiește închiderii aplicației și repornirii telefonului |

Serviciul de monitorizare și sincronizarea sunt **complet independente**. O eroare de rețea nu poate opri înregistrarea, iar oprirea înregistrării nu blochează sincronizarea datelor deja acumulate.

---

## 7. Ciclul de viață și persistența

**Perioada în curs** este cea deschisă de ultimul eveniment de schimbare a stării, fără un eveniment ulterior care să o încheie. La pornirea serviciului — inclusiv după o repornire a telefonului sau după ce sistemul a oprit procesul — proiecția se reconstruiește din jurnal, iar monitorizarea continuă de acolo. Aceasta acoperă cerința CN3, fără nicio operație de modificare.

**Serviciul de tip foreground**, cu `foregroundServiceType="location"` și `START_STICKY`, este singura formă în care Android permite monitorizarea continuă a poziției. Notificarea permanentă nu este opțională: sistemul o impune, iar dispariția ei este semnalul că serviciul a fost oprit.

**Sincronizarea** este programată printr-un `WorkManager` cu condiția de rețea disponibilă, deci pornește singură la revenirea conexiunii (CN5).

---

## 8. Strategia de testare

| Nivel | Ce se testează | Unde rulează |
|---|---|---|
| Unitar | `RuleEngine561`, `SegmentTracker` | JVM, fără emulator, milisecunde |
| Integrare | DAO-uri Room, serializarea DTO-urilor | emulator sau Robolectric |
| Instrumentat | fluxul complet cu poziții simulate | emulator |

Ținta este acoperirea de minimum 80% pe stratul `domain` (CN9). Straturile `data` și `ui` nu au ținte de acoperire — acolo costul testării automate depășește beneficiul la scara acestui proiect.

Cerințele care se traduc direct în teste unitare sunt cele derivate din regulament: CF6–CF11, verificate prin scenariile ST2–ST7 și ST10.

---

## 9. Injectarea dependențelor

Se folosește **Hilt**. Modulele furnizează: baza de date Room, implementările depozitelor, `VehicleDataSource` (legat la `PhoneSensorSource` în varianta curentă) și clientul Retrofit.

Beneficiul concret pentru acest proiect: schimbarea sursei de date pe adaptorul OBD-II se reduce la modificarea unei singure legături din modulul Hilt, fără să atingă restul codului.

---

## 10. Raportul cu prototipul existent

| Din prototip | Destinație | Modificare |
|---|---|---|
| `SegmentTracker` | `domain/detection` | mutat, neschimbat |
| `TrackingService` | `service` | folosește `VehicleDataSource` în loc de apeluri directe la Location API |
| `data/Entities`, `Daos` | `data/local` | tabelul `segments` devine jurnal de evenimente plus proiecție; se adaugă `uuid` și `synced` |
| `CsvExporter` | `data/export` | neschimbat |
| `MainScreen`, `MainViewModel` | `ui/dashboard` | se împart pe ecrane |
| — | `domain/rules` | **nou** — motorul de reguli, elementul central care lipsește |

Prototipul măsoară corect timpul, dar nu îl interpretează. Adăugarea stratului `domain/rules` este pasul care transformă un înregistrator de deplasări într-un tahograf.

---

## 11. Ce urmează

**Ziua 3** — modelul de date: entitățile Room, câmpurile de sincronizare, schema bazei centrale și strategia de rezolvare a conflictelor.

---

## 12. Starea implementării (decembrie 2026)

Secțiunile de mai sus sunt proiectul din iulie. Implementarea a păstrat principiul — `domain/` fără nicio dependență Android, testat direct pe JVM — dar a simplificat structura: fără Hilt, fără modul de rețea (backend-ul nu e început), cu pachete după funcție.

```
ro.upt.tahoapp/
├── domain/                     fără Android — 212 teste unitare
│   ├── model/                  Event, Activity, DriverStatus, ComplianceState, Violation
│   ├── projection/             ActivityProjector (jurnal → perioade), Gaps (golurile de completat)
│   ├── detection/              MinuteTracker (detectarea curentă), SegmentTracker (vechi, pentru comparații)
│   ├── rules/                  RuleEngine561 și analizoarele articolelor 6–8
│   ├── notifications/          WarningEvaluator, DriverWarning
│   ├── gps/                    GpsMode, BatteryPolicy
│   ├── sensors/                SensorWindow (agregatele pe secundă)
│   ├── sprint/                 SprintTimer, LaunchDetector (ecranul Sprint)
│   └── repository/             EventRepository
├── data/                       Room: AppDatabase (v6), entități, DAO-uri; AppPreferences; SprintStore
├── export/                     formatele de fișiere: CSV, jurnal (import/export), KML, GPX, brut, sprint
├── tracking/                   TrackingService, SensorCollector, RawRecorder, watchdog, notificări
└── ui/                         Compose: Tahograf, Locuri, Sprint, Senzori, Setări, dialogurile
```

| Proiectat | Implementat |
|---|---|
| `VehicleDataSource` cu `PhoneSensorSource` / `ObdBluetoothSource` | nerealizat; `TrackingService` citește direct `FusedLocationProviderClient` |
| `SegmentTracker` (fereastră 60 s / 5 min) | înlocuit de `MinuteTracker` (minut cu minut, plus veto din giroscop) — docs/10 §2, docs/12 |
| Activity Recognition | scos din plan (12.2026); rolul de veto îl are giroscopul — docs/08 §5.2, docs/11 §6 |
| `data/remote`, `SyncWorker` | neîncepute (fără backend) |
| Hilt | nefolosit; dependențele se creează direct (aplicație mică, fără variante de test pe Android) |
| — | în plus: modurile GPS, înregistrările brute de senzori, locurile salvate, ecranele Sprint și Senzori, exportul GPX |

Compilarea se face pe GitHub Actions (`.github/workflows/build-apk.yml`); APK-ul semnat se publică în Releases, la eticheta `latest`.
