# Modelul de date

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Autor:** Boruga Iulian Constantin
**Etapa:** Săptămâna 2, ziua 3 — proiectarea modelului de date
**Data:** 08.07.2026

---

## 1. Scopul documentului

Documentul stabilește ce date se stochează, unde, sub ce formă și cine are dreptul să le modifice. Sunt tratate separat schema locală (Room, pe telefon) și schema centrală (Azure SQL).

---

## 2. Principiul fundamental: jurnal cu adăugare exclusivă

Un tahograf real nu permite ștergerea sau rescrierea înregistrărilor. Memoria lui este un jurnal în care se poate doar adăuga, iar orice corecție rămâne vizibilă alături de datele originale. Fără această proprietate, aparatul nu ar avea nicio valoare probatorie — orice șofer și-ar putea ajusta orele după fapt.

TahoApp preia același principiu:

> **Aplicația mobilă poate doar adăuga înregistrări. Nu poate modifica și nu poate șterge.**
> **Corecțiile se fac exclusiv din interfața web, de către dispecer, și se înregistrează tot prin adăugare.**

Consecința asupra structurii datelor este majoră. Nu se stochează *perioade* — care ar trebui modificate la închidere — ci **evenimente de schimbare a stării**, care sunt imuabile din momentul creării. Perioadele devin un rezultat calculat, nu o entitate stocată.

Aceasta corespunde și modului real de funcționare al tahografului: aparatul înregistrează *momentul în care șoferul a trecut din condus în repaus*, nu *durata perioadei de condus*. Durata se deduce.

### Ce câștigăm

| Aspect | Model cu perioade modificabile | Jurnal cu adăugare exclusivă |
|---|---|---|
| Integritatea datelor | Orice eroare de cod poate corupe istoricul | Datele scrise nu se mai schimbă niciodată |
| Sincronizare | Necesită contor de versiune și rezolvare de conflicte | **Doar inserări.** Idempotența rezultă din unicitatea identificatorului |
| Audit | Corecțiile suprascriu originalul | Corecția și originalul coexistă, cu autor și motiv |
| Fraudă | Ștergerea datelor e posibilă din aplicație | Imposibilă din aplicație |

Câmpul `revision`, introdus în varianta anterioară a acestui document pentru a rezolva loturile întârziate, **devine inutil**. Nimic nu se actualizează, deci nu există lot întârziat care să suprascrie ceva mai nou. Problema dispare odată cu categoria din care făcea parte.

---

## 3. Schema locală (Room)

```mermaid
erDiagram
    EVENT ||--o{ LOCATION_POINT : contextualizeaza
    EVENT {
        long id PK
        string uuid UK
        string type
        long occurredUtc
        long recordedUtc
        string payload
        string deviceId
        boolean synced
    }
    LOCATION_POINT {
        long id PK
        long timeUtc
        double latitude
        double longitude
        double speedKmh
        float accuracyMeters
        double altitude
        float bearing
    }
    ACTIVITY_PROJECTION {
        long id PK
        string startEventUuid
        string status
        long startUtc
        long endUtc
        double distanceMeters
        double maxSpeedKmh
        int pointCount
    }
```

### 3.1. `events` — singura sursă de adevăr

| Coloană | Tip | Rol |
|---|---|---|
| `id` | `INTEGER` PK | Index intern, autoincrementat. Nu părăsește dispozitivul |
| `uuid` | `TEXT` unic | Identificator global, generat la creare |
| `type` | `TEXT` | Tipul evenimentului (vezi mai jos) |
| `occurredUtc` | `INTEGER` | Momentul în care s-a produs faptul |
| `recordedUtc` | `INTEGER` | Momentul în care a fost scris în baza de date |
| `payload` | `TEXT` | JSON cu datele specifice tipului |
| `deviceId` | `TEXT` | Ce dispozitiv l-a generat |
| `synced` | `INTEGER` | Confirmat de server. Singurul câmp actualizabil |

**Tipurile de evenimente:**

| Tip | Emis de | Conținut |
|---|---|---|
| `SHIFT_STARTED` | aplicație, la pornirea monitorizării | `driverId`, `vehicleId`, `odometerKm` |
| `SHIFT_ENDED` | aplicație, la oprire | `odometerKm` |
| `STATUS_CHANGED` | aplicație, automat sau manual | noua stare, sursa detectării |
| `HISTORY_DECLARED` | aplicație, la prima pornire | ore declarate pentru săptămânile anterioare |
| `CORRECTION` | **doar server**, prin interfața web | evenimentul corectat, valoarea nouă, autor, motiv |

Evenimentele `SHIFT_STARTED` și `SHIFT_ENDED` înlocuiesc perechea `TRACKING_STARTED` / `TRACKING_STOPPED` din varianta anterioară: pornirea monitorizării nu mai este un simplu comutator, ci deschiderea unei ture identificate prin șofer, vehicul și kilometraj (CF38–CF40).

> **De ce două marcaje de timp.** `occurredUtc` spune când s-a întâmplat, `recordedUtc` când s-a scris. În funcționare normală diferă cu milisecunde. O diferență mare, sau o ordine inversată față de `id`, indică fie o perioadă offline lungă, fie **un ceas manipulat**. Riscul semnalat în documentul de arhitectură devine astfel detectabil, nu doar teoretic.

**Indici:** unic pe `uuid`; pe `occurredUtc`; parțial pe `synced = 0`.

**Nu există operații `UPDATE` sau `DELETE` pe acest tabel**, cu unica excepție a marcării `synced`. Regula se impune tehnic printr-un declanșator SQLite care respinge orice altă modificare, nu doar prin disciplină în cod.

### 3.2. `location_points`

Pozițiile brute, exclusiv locale. Aproximativ 8.600 de rânduri pe zi la un interval de 10 secunde, adică ~2,6 MB.

Acesta este singurul tabel din care **se șterge**, prin politica de retenție de **30 de zile**. Ștergerea e admisibilă pentru că pozițiile sunt date de diagnostic, nu evidență de timp de muncă: nicio afirmație despre orele conduse nu depinde de existența lor. Distanța și viteza maximă sunt deja consolidate în proiecție.

### 3.3. `vehicles` — copie locală

Lista vehiculelor firmei, administrată de dispecer și sincronizată pe dispozitiv (CF42). Este singurul tabel al cărui conținut vine **de la server către telefon**, nu invers.

| Coloană | Rol |
|---|---|
| `id` | Identificator central |
| `plateNumber` | Număr de înmatriculare |
| `type` | `CAR` sau `TRUCK` — determină dacă regulile 561/2006 se aplică sau au caracter informativ |
| `lastOdometerKm` | Ultimul kilometraj cunoscut, pentru avertizarea din CF44 |

Fiind o copie a datelor centrale, tabelul se poate suprascrie liber la sincronizare, spre deosebire de `events`.

### 3.4. `activity_projection` — cache derivat

Perioadele de condus și repaus, obținute prin parcurgerea evenimentelor în ordine cronologică: fiecare `STATUS_CHANGED` închide perioada precedentă și o deschide pe următoarea.

Tabelul este **integral reconstruibil**. Poate fi șters și regenerat oricând din `events`, fără pierdere de informație. Tocmai de aceea are voie să fie modificat: nu conține date, ci un rezultat.

Distanța, viteza maximă și numărul de puncte se calculează aici, din pozițiile brute atribuite intervalului — ceea ce elimină problema de atribuire corectată în prototip, pentru că atribuirea nu se mai face în timp real, ci la reconstrucție, când granițele sunt deja cunoscute cu certitudine.

---

## 4. Schema centrală (Azure SQL)

```mermaid
erDiagram
    COMPANY ||--o{ DRIVER : angajeaza
    DRIVER ||--o{ EVENT : genereaza
    DRIVER ||--o{ DAILY_SUMMARY : are
    DRIVER ||--o{ VIOLATION : acumuleaza
    COMPANY ||--o{ VEHICLE : detine

    DRIVER {
        int id PK
        string email UK
        string passwordHash
        string fullName
        string role
        int companyId FK
    }
    VEHICLE {
        int id PK
        string plateNumber
        string type
        int companyId FK
    }
    EVENT {
        uniqueidentifier uuid PK
        int driverId FK
        int vehicleId FK
        string type
        datetime2 occurredUtc
        datetime2 recordedUtc
        datetime2 receivedUtc
        string payload
        string deviceId
        uniqueidentifier correctsUuid FK
        int correctedByUserId FK
    }
    DAILY_SUMMARY {
        int id PK
        int driverId FK
        date day
        int drivingMinutes
        int workMinutes
        int restMinutes
        int violationsCount
    }
    VIOLATION {
        int id PK
        int driverId FK
        string type
        datetime2 occurredUtc
        int exceededByMinutes
    }
```

Diferențele față de schema locală:

**`uuid` este cheie primară.** Constrângerea de unicitate este exact mecanismul care face inserarea idempotentă.

**`receivedUtc`** — momentul primirii pe server, al treilea marcaj de timp. Distanța față de `occurredUtc` arată cât a stat șoferul fără acoperire.

**`correctsUuid` și `correctedByUserId`** — un eveniment de tip `CORRECTION` indică evenimentul pe care îl înlocuiește și utilizatorul care l-a emis. Originalul rămâne în tabel, nemodificat. La calcul, un eveniment corectat este ignorat în favoarea corecției sale, dar rămâne vizibil în istoricul complet.

**Nu se stochează pozițiile brute.**

---

## 5. Drepturile de acces

| Operație | Aplicație mobilă (rol `driver`) | Interfață web (rol `dispatcher`) |
|---|---|---|
| Inserare evenimente proprii | **Da** | Nu |
| Citire evenimente proprii | Da | — |
| Citire evenimente ale altor șoferi | **Nu** | Da, din propria firmă |
| Corectarea unui eveniment | **Nu** | Da, prin adăugarea unui `CORRECTION` |
| Ștergere | **Nu** | **Nu** |

Restricția se aplică **pe server**, prin verificarea rolului din token, nu prin absența butoanelor din interfață. O aplicație modificată sau o cerere construită manual trebuie respinsă cu `403`, indiferent ce conține.

Sunt necesare, în consecință, două cerințe noi în specificație — introducerea rolurilor și interdicția de modificare din aplicație.

---

## 6. Ciclul de viață al unui eveniment

```mermaid
stateDiagram-v2
    [*] --> Creat: faptul s-a produs
    Creat --> Trimis: WorkManager, când există rețea
    Trimis --> Confirmat: server răspunde cu uuid acceptat
    Trimis --> Creat: eroare de rețea, se reia
    Confirmat --> [*]

    note right of Confirmat
        conținutul nu se schimbă
        niciodată; doar marcajul
        „sincronizat"
    end note
```

Comparat cu varianta anterioară, dispar complet stările intermediare legate de perioade deschise și reînchise. Un eveniment se produce o singură dată, se trimite până reușește, și nu se mai atinge.

---

## 7. Rezolvarea conflictelor

Categoria aproape dispare, ceea ce este principalul beneficiu practic al acestui model.

| Situație | Rezolvare |
|---|---|
| Același `uuid` primit de două ori | A doua inserare eșuează pe cheia primară și se raportează ca succes. Idempotență obținută din constrângere, nu din cod |
| Evenimente sosite în altă ordine decât s-au produs | Irelevant. Ordinea de calcul e dată de `occurredUtc`, nu de ordinea sosirii |
| Două dispozitive ale aceluiași șofer | Ambele inserează; `deviceId` permite identificarea sursei. Suprapunerile se semnalează, nu se resping |
| Ceas manipulat | Detectat prin discordanța dintre `occurredUtc`, `recordedUtc` și ordinea `id`. Se marchează, nu se șterge |
| Eveniment eronat | Nu se corectează din aplicație. Dispecerul adaugă un `CORRECTION`; ambele rămân în istoric |

Principiul: **nimic nu se pierde în tăcere.** Un sistem de evidență a timpului de muncă nu are voie să elimine informație fără urmă.

---

## 8. Consecințe asupra prototipului

| Element din prototip | Situație |
|---|---|
| Tabelul `segments` cu `UPDATE` la fiecare poziție | **Se elimină.** Devine proiecție reconstruibilă |
| Butonul „Șterge istoricul" | **Se elimină.** Contrazice direct principiul de mai sus |
| Actualizarea distanței pe rândul segmentului | Se mută în reconstrucția proiecției |
| Câmpul `revision` | Nu mai e necesar |
| Migrarea distructivă a bazei | Acceptabilă acum; inadmisibilă după prima instalare reală |

Butonul de ștergere a istoricului merită o remarcă separată: era util cât timp aplicația era un instrument de test, dar într-un tahograf existența lui anulează întregul scop. Se înlocuiește cu exportul CSV, care oferă aceeași utilitate practică — a scăpa de datele de test — fără a compromite modelul.

---

## 9. Ce urmează

**Ziua 4** — specificația API: endpoint-urile, autentificarea pe roluri, contractul de inserare idempotentă și cel de corecție.

---

## 10. Schema implementată (decembrie 2026)

Jurnalul cu adăugare exclusivă (§2) e implementat ca în proiect: tabelul `events`, inserare idempotentă pe `uuid`, fără `UPDATE` și fără `DELETE`; perioadele se calculează la citire (`ActivityProjector`), nu se stochează — tabelul `activity_projection` (§3.4) nu a fost necesar. Nici `vehicles` (§3.3) nu există încă: numărul de înmatriculare și kilometrajul stau în evenimentul `SHIFT_STARTED`.

Schema locală actuală, versiunea 6:

| Tabel | Rol | Se poate șterge? |
|---|---|---|
| `events` | jurnalul — singura sursă de adevăr | nu |
| `location_points` | pozițiile brute, cu modul GPS și nivelul bateriei | da (date de diagnostic) |
| `sensor_seconds` | agregatele de accelerometru și giroscop, pe secundă | da |
| `places` | locurile salvate (parcare, depozit) | da |

Tipurile de evenimente folosite: `SHIFT_STARTED`, `SHIFT_ENDED` (cu marcajul `automatic` pentru tura închisă după o întrerupere), `STATUS_CHANGED` (cu sursa `GPS` sau `MANUAL`; `OBD` e rezervată), `HISTORY_DECLARED`, `CORRECTION`. Golurile dintre ture se completează cu `STATUS_CHANGED` manuale datate la începutul golului — tot prin adăugare.

Coloanele, migrările și formatele de export: [docs/10 §5–§6](10-Parametrii-sistemului.md).
