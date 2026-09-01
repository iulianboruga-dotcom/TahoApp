# TahoApp — Tahograf digital pentru șoferi
## Plan de proiect și arhitectură
**Practică anul 2 — Automatică și Calculatoare ID, UPT**
Autor: Iulian Boruga · Data: iulie 2026

---

> **Document istoric.** Aceasta este prima schiță de arhitectură, redactată înaintea proiectării detaliate.
> Este **depășită** de documentele din `docs/04` – `docs/08`, care au modificat între timp modelul de date
> (evenimente în loc de sesiuni), contractul API și regulile de acces. Se păstrează pentru a arăta evoluția
> proiectului; pentru starea curentă, vezi `docs/`.

---


## 1. Descrierea proiectului

TahoApp este un sistem care ține locul unui tahograf pentru șoferi. Aplicația mobilă (Kotlin/Android) monitorizează timpul de condus folosind senzorii telefonului (GPS + recunoaștere activitate), calculează orele conform Regulamentului UE 561/2006, trimite notificări înainte de pauzele obligatorii și arată cât timp de condus mai are șoferul azi, săptămâna asta și în ultimele două săptămâni. Datele se sincronizează cu un backend găzduit pe Microsoft Azure, iar un site web (React) permite vizualizarea mai multor șoferi — util pentru un dispecer sau o firmă mică de transport.

### Componente

| Componentă | Tehnologie | Rol |
|---|---|---|
| Aplicație mobilă | Kotlin, Android (Jetpack Compose) | Detectare condus, calcul ore, notificări, sincronizare |
| Backend | ASP.NET Core Web API pe Azure App Service | API REST, autentificare, stocare, agregări |
| Bază de date | Azure SQL Database (tier gratuit/student) | Sesiuni de condus, șoferi, vehicule |
| Site web | React (Vite) pe Azure Static Web Apps | Dashboard șoferi, istoric, alerte |

### Surse de date despre vehicul (design extensibil)

1. **Faza 1 — senzori telefon (implementarea principală):** GPS (viteză, distanță) + Google Activity Recognition API (`IN_VEHICLE`) pentru a detecta automat începutul/sfârșitul condusului.
2. **Faza 2 (opțional) — dongle OBD-II ELM327 Bluetooth:** citire viteză/RPM direct din vehicul, mai precis decât GPS. Conectarea directă la tahograf nu e fezabilă (cere SDK licențiat de producător + card de companie), dar arhitectura folosește o interfață `VehicleDataSource` cu două implementări (`PhoneSensorSource`, `ObdBluetoothSource`), deci schimbarea sursei nu afectează restul aplicației.

---

## 2. Regulile de calcul — Regulamentul (CE) 561/2006

Motorul de reguli (modul Kotlin pur, fără dependențe Android — testabil cu unit tests) aplică:

| Regulă | Limită |
|---|---|
| Condus continuu | max **4h30**, apoi pauză de **45 min** (sau 15 + 30 min) |
| Condus zilnic | max **9h** (de 2× pe săptămână se poate extinde la **10h**) |
| Condus săptămânal | max **56h** |
| Condus pe 2 săptămâni consecutive | max **90h** |
| Repaus zilnic | min **11h** (redus: 9h, max 3× între două repausuri săptămânale) |
| Repaus săptămânal | min **45h** (redus: 24h, cu compensare) |

### Stările șoferului (ca la tahograful real)

`DRIVING` · `WORK` (altă muncă) · `AVAILABILITY` (disponibilitate) · `REST` (pauză/odihnă)

Tranzițiile DRIVING↔REST se detectează automat (vehicul oprit > 5 min ⇒ propunem trecerea în REST); WORK și AVAILABILITY se setează manual din aplicație.

### Notificări

- ⚠️ cu **30 min** și **15 min** înainte de limita de condus continuu (4h30);
- ⚠️ cu **1h** și **30 min** înainte de limita zilnică;
- ✅ confirmare când pauza de 45 min s-a încheiat;
- 🔴 alertă de depășire (se înregistrează ca eveniment, vizibil și în dashboard).

---

## 3. Arhitectura aplicației Android (Kotlin)

**Stack:** Kotlin, Jetpack Compose, MVVM + Clean Architecture, Room (stocare locală offline-first), WorkManager (sincronizare), Foreground Service (tracking), Hilt (DI), Retrofit (API).

```
app/
├── ui/            # Compose: ecrane Dashboard, Istoric, Setări
├── domain/
│   ├── model/     # DrivingSession, DriverStatus, Violation
│   └── rules/     # RuleEngine561 — calcul limite, pur Kotlin, unit-testat
├── data/
│   ├── local/     # Room: sesiuni, evenimente (offline-first)
│   ├── remote/    # Retrofit: sync cu Azure
│   └── vehicle/   # VehicleDataSource → PhoneSensorSource | ObdBluetoothSource
└── service/       # TrackingService (foreground), NotificationScheduler
```

**Flux principal:** Activity Recognition detectează `IN_VEHICLE` → pornește `TrackingService` (foreground, GPS la 10s) → sesiunea se scrie în Room → `RuleEngine561` recalculează limitele la fiecare minut → `NotificationScheduler` programează alertele → WorkManager sincronizează cu backend-ul când există rețea.

**Ecrane:** Dashboard (timp condus azi/continuu/săptămână, timp rămas, countdown până la pauză), Istoric (zile + sesiuni, ca un raport de tahograf), Setări (cont, vehicul, sursă de date).

**Permisiuni necesare:** `ACCESS_FINE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`, `ACTIVITY_RECOGNITION`, `POST_NOTIFICATIONS`, (faza 2: `BLUETOOTH_CONNECT`).

---

## 4. Backend — Microsoft Azure

**Servicii (toate acoperite de Azure for Students):**

| Serviciu | Utilizare |
|---|---|
| Azure App Service (F1/B1) | ASP.NET Core 8 Web API |
| Azure SQL Database (Basic) | date relaționale |
| Microsoft Entra External ID / JWT propriu | autentificare șoferi + dispeceri |
| Azure Notification Hubs (opțional) | push server-side; în faza 1 notificările sunt locale, pe telefon |
| Azure Static Web Apps (Free) | site-ul React |

### Model de date

```
Driver(id, name, email, passwordHash, role[driver|dispatcher], companyId)
Vehicle(id, plateNumber, type[car|truck], driverId?)
DrivingSession(id, driverId, vehicleId, startUtc, endUtc, status[DRIVING|WORK|AVAILABILITY|REST], distanceKm, source[GPS|OBD])
DailySummary(id, driverId, date, drivingMinutes, restMinutes, violationsCount)   -- agregat, calculat de backend
Violation(id, driverId, type, occurredUtc, details)
```

### API REST (principalele endpoint-uri)

```
POST /api/auth/register | /api/auth/login          → JWT
POST /api/sessions/sync                            → upload batch sesiuni din aplicație
GET  /api/drivers/me/summary?period=day|week|2weeks
GET  /api/drivers                                  → listă șoferi + status curent (dispecer)
GET  /api/drivers/{id}/history?from=&to=
GET  /api/drivers/{id}/violations
```

Sincronizarea e **offline-first**: aplicația funcționează complet fără internet (calculele se fac local), iar backend-ul primește sesiunile în batch și recalculează agregatele — sursa de adevăr pentru dashboard-ul web.

---

## 5. Site-ul web (React)

**Stack:** React + Vite, React Router, TanStack Query, Recharts, deploy pe Azure Static Web Apps (CI/CD din GitHub, ca la SmartLink).

**Pagini:** Login → **Flota** (carduri șoferi: status live, timp condus azi, badge de alertă) → **Detaliu șofer** (grafic ore/zi pe săptămână, cronologie sesiuni tip diagramă de tahograf, listă încălcări) → **Rapoarte** (export CSV pe perioadă).

---

## 6. Plan de implementare (≈ 6 săptămâni)

| Săpt. | Livrabil |
|---|---|
| 1 | Setup: repo GitHub, proiect Android + backend + React scheletice; `RuleEngine561` cu unit tests |
| 2 | App: tracking GPS + Activity Recognition, Room, detectare sesiuni |
| 3 | App: dashboard Compose, notificări pauze; motor reguli integrat |
| 4 | Backend: API + SQL + JWT, deploy pe Azure; sync din aplicație |
| 5 | Site React: login, flotă, detaliu șofer; deploy Static Web Apps |
| 6 | Testare end-to-end, (opțional) ELM327, documentația de practică |

**Ordinea recomandată de dezvoltare:** motorul de reguli primul (e inima proiectului și se testează ușor), apoi aplicația, apoi backend + web.

---

## 7. Riscuri și limitări

- **Consum baterie:** GPS continuu e costisitor → interval adaptiv (10s în mișcare, oprit în REST) + foreground service corect configurat.
- **Detectarea condusului nu e perfectă:** pasagerul dintr-o mașină e detectat tot `IN_VEHICLE` → butonul manual Start/Stop rămâne mereu disponibil; dongle-ul OBD (faza 2) elimină ambiguitatea.
- **Nu este dispozitiv omologat:** aplicația e educațională/asistivă, nu înlocuiește legal tahograful — de menționat în documentație.
- **Background restrictions Android 14+:** foreground service de tip `location` cu notificare persistentă, altfel sistemul oprește tracking-ul.
