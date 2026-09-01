# Arhitectura sistemului

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Autor:** Boruga Iulian Constantin
**Etapa:** Săptămâna 2, ziua 1 — proiectarea arhitecturii generale
**Data:** 06.07.2026

---

## 1. Scopul documentului

Documentul stabilește structura de ansamblu a sistemului: ce componente există, ce responsabilitate are fiecare, cum comunică între ele și de ce au fost alese aceste tehnologii. Detaliile interne ale aplicației mobile, modelul de date și specificația API sunt tratate în documentele următoare.

Baza o constituie cerințele din `03-Specificatia-cerintelor.md`. Fiecare decizie arhitecturală de aici trebuie să poată fi urmărită până la o cerință.

---

## 2. Contextul sistemului

```mermaid
flowchart LR
    Sofer([Șofer]) -->|folosește| TahoApp
    Dispecer([Dispecer]) -->|consultă| TahoApp
    TahoApp -->|citește poziția| GNSS[Sateliți GNSS<br/>GPS, Galileo]
    TahoApp -->|detectează activitatea| ActRec[Activity Recognition<br/>Google Play Services]
    TahoApp -.->|extensie viitoare| OBD[Adaptor OBD-II<br/>Bluetooth]

    style TahoApp fill:#1F3864,color:#fff
```

| Actor / sistem | Rol |
|---|---|
| **Șofer** | Utilizatorul principal. Conduce vehiculul, consultă timpul rămas, primește avertizări |
| **Dispecer** | Coordonează mai mulți șoferi. Nu interacționează cu aplicația mobilă |
| **Sateliți GNSS** | Sursa de poziție și viteză. Nu necesită internet |
| **Activity Recognition** | Serviciu Google care raportează starea `IN_VEHICLE` |
| **Adaptor OBD-II** | Sursă alternativă de date, prevăzută arhitectural, neimplementată în prima versiune |

---

## 3. Descompunerea în componente

```mermaid
flowchart TB
    subgraph Mobil["Telefonul șoferului"]
        App[Aplicație Android<br/>Kotlin, Jetpack Compose]
        Local[(Room<br/>SQLite local)]
        App <--> Local
    end

    subgraph Azure["Microsoft Azure"]
        API[API REST<br/>ASP.NET Core 8]
        DB[(Azure SQL<br/>Database)]
        Web[Site web<br/>React + Vite]
        API <--> DB
    end

    App -->|HTTPS, JSON<br/>sincronizare în loturi| API
    Web -->|HTTPS, JSON| API
    Dispecer([Dispecer]) --> Web
    Sofer([Șofer]) --> App

    style App fill:#1F3864,color:#fff
    style API fill:#1F3864,color:#fff
    style Web fill:#1F3864,color:#fff
```

| Componentă | Tehnologie | Responsabilitate | Cerințe acoperite |
|---|---|---|---|
| **Aplicație Android** | Kotlin, Compose, Room | Detectare, calcul conformitate, notificare, stocare locală | CF1–CF21, CF28–CF33, CF38–CF41 |
| **API REST** | ASP.NET Core 8, App Service | Autentificare, primire evenimente, agregare, expunere date | CF22–CF24, CF34 |
| **Bază de date** | Azure SQL Database | Stocare persistentă centralizată | CF23 |
| **Site web** | React, Static Web Apps | Vizualizare flotă, istoric, corecții, administrare vehicule | CF25–CF27, CF35–CF36, CF42 |

**Observația arhitecturală centrală:** calculul de conformitate se face **în aplicația mobilă**, nu pe server. Serverul recalculează agregatele independent, ca verificare și pentru dashboard, dar nu este niciodată pe calea critică. Consecința e că aplicația rămâne complet funcțională fără internet (CN2), ceea ce nu e o comoditate, ci o cerință: un șofer nu poate rămâne fără avertizarea de pauză pentru că a intrat într-o zonă fără semnal.

---

## 4. Decizii arhitecturale

Fiecare decizie e consemnată cu alternativele luate în calcul și motivul alegerii.

### DA-1. Calculul conformității se execută local, pe dispozitiv

**Alternative:** calcul pe server, cu aplicația ca simplu terminal de afișare.

**Decizie:** calcul local, în modul `domain/rules`.

**Motiv:** dependența de rețea ar face aplicația inutilizabilă exact acolo unde e cel mai necesară — pe drumuri fără acoperire. În plus, latența unei cereri de rețea la fiecare recalculare ar face imposibilă actualizarea continuă a numărătorii inverse. Serverul rămâne sursa de adevăr pentru raportare, nu pentru avertizare.

**Consecință:** logica de reguli trebuie să fie deterministă și testabilă izolat, pentru că nu poate fi corectată printr-o actualizare de server.

### DA-2. Sincronizare în loturi, nu în timp real

**Alternative:** transmiterea fiecărei poziții pe măsură ce apare; conexiune permanentă WebSocket.

**Decizie:** aplicația acumulează local și trimite loturi de sesiuni când există conexiune, prin `WorkManager`.

**Motiv:** transmiterea continuă ar consuma baterie și date mobile fără niciun beneficiu — dispecerul nu are nevoie de poziție la secundă. Sincronizarea la interval permite și repornirea aplicației fără pierdere de date.

**Consecință:** operațiunea de sincronizare trebuie să fie **idempotentă** — retrimiterea aceluiași lot, după o întrerupere de rețea, nu are voie să dubleze înregistrările.

**Mecanismul de idempotență** rezultă direct din decizia DA-7: se transmit doar evenimente imuabile, identificate printr-un `UUID` generat pe client. Serverul are constrângere de unicitate pe acest identificator, deci o a doua inserare a aceluiași eveniment eșuează la nivel de bază de date și se raportează ca succes. Nu există actualizări, deci nu există conflicte de versiune.

Clientul marchează local evenimentele ca sincronizate **numai după primirea confirmării**, care conține lista identificatorilor acceptați. Dacă răspunsul se pierde, evenimentele rămân nemarcate și se retrimit la următoarea ocazie — fără efect advers.

### DA-3. Sursa de date despre vehicul este abstractizată

**Alternative:** legarea directă a codului de `FusedLocationProviderClient`.

**Decizie:** interfața `VehicleDataSource`, cu implementarea `PhoneSensorSource` în prima versiune și `ObdBluetoothSource` prevăzută ulterior.

**Motiv:** conectarea directă la tahograful vehiculului nu este fezabilă — necesită un kit de dezvoltare licențiat de producător și un card de societate. Adaptorul OBD-II rămâne o extensie realistă, iar abstractizarea o face posibilă fără rescriere.

### DA-4. ASP.NET Core pe Azure App Service, nu funcții serverless

**Alternative:** Azure Functions, containere pe Container Apps.

**Decizie:** aplicație web clasică pe App Service.

**Motiv:** volumul de trafic e mic și previzibil, iar App Service e cel mai simplu de configurat și de depanat. Funcțiile serverless ar introduce latență la pornirea la rece, fără beneficii la această scară. Contul Azure for Students acoperă costul.

### DA-5. Baza de date relațională

**Alternative:** Cosmos DB, stocare NoSQL.

**Decizie:** Azure SQL Database.

**Motiv:** datele sunt intrinsec relaționale — șoferi, vehicule, sesiuni, agregate — iar interogările necesare sunt agregări pe intervale de timp, la care SQL e potrivit. Nu există cerință de scalare orizontală care să justifice altceva.

### DA-6. Timpul se stochează și se calculează exclusiv în UTC

**Alternative:** stocarea în ora locală a dispozitivului; stocarea cu fus orar atașat fiecărei înregistrări.

**Decizie:** toate marcajele de timp sunt milisecunde de la epoca Unix, deci UTC. Conversia la ora locală se face **numai la afișare**.

**Motiv:** este soluția impusă și tahografelor digitale, care înregistrează obligatoriu în UTC. Un vehicul de transport internațional traversează mai multe fusuri într-o singură zi de condus; dacă marcajele ar fi în ora locală, o perioadă care începe în România și se termină în Ungaria ar avea durată calculată greșit cu o oră. Trecerea la ora de vară ar produce, de două ori pe an, perioade de durată negativă sau dublată.

**Consecință asupra regulii săptămânale.** Regulamentul definește săptămâna ca intervalul de luni 00:00 până duminică 24:00. Măsurată în UTC — la fel ca la tahograful real — granița cade în România **luni la ora 03:00 locală** vara și 02:00 iarna. Contorul săptămânal se resetează la acel moment, nu la miezul nopții locale.

Comportamentul este corect, dar contraintuitiv pentru utilizator. Interfața trebuie să indice explicit că perioadele de referință sunt calculate în UTC, iar orele afișate sunt convertite local.

### DA-7. Datele sunt un jurnal cu adăugare exclusivă; modificarea se face doar din interfața web

**Alternative:** perioade modificabile, cu actualizare la închidere și posibilitate de corecție din aplicație.

**Decizie:** aplicația mobilă poate **doar insera** evenimente imuabile. Nu poate modifica și nu poate șterge. Corecțiile se fac exclusiv din interfața web, de către dispecer, și se înregistrează tot prin adăugarea unui eveniment de tip `CORRECTION`, care nu suprascrie originalul.

**Motiv:** un tahograf fără garanția că datele nu pot fi rescrise nu are nicio valoare. Un șofer care își poate ajusta orele după fapt anulează scopul aparatului. Separarea drepturilor — șoferul produce date, dispecerul le corectează — reproduce modelul real, în care corecțiile sunt operate de altcineva decât cel evaluat, și rămân trasabile.

**Consecințe:**

- Nu se stochează *perioade* de condus, care ar trebui modificate la închidere, ci **evenimente de schimbare a stării**. Perioadele devin o proiecție calculată, reconstruibilă oricând.
- Restricția se aplică **pe server**, prin verificarea rolului din token. Absența unui buton din interfață nu este o măsură de securitate.
- Sincronizarea se simplifică radical: doar inserări, idempotente prin constrângerea de unicitate. Contorul de versiune din DA-2 devine inutil.
- Butonul „Șterge istoricul" din prototip se elimină.

---

## 5. Fluxul principal

```mermaid
sequenceDiagram
    participant S as Senzori
    participant T as TrackingService
    participant R as Room
    participant M as RuleEngine561
    participant N as Notificări
    participant W as WorkManager
    participant A as API Azure

    S->>T: poziție (10 s)
    T->>T: detectare stare
    T->>R: salvare activitate
    R->>M: activități recente
    M->>M: recalculare limite
    M->>N: prag atins?
    N-->>S: avertizare șofer
    Note over W,A: independent de fluxul de mai sus
    W->>R: citește evenimente nesincronizate
    W->>A: POST /api/v1/events
    A-->>W: lista identificatorilor acceptați
    W->>R: marchează sincronizat
```

Se observă cele două bucle independente: bucla de **timp real**, care nu atinge niciodată rețeaua, și bucla de **sincronizare**, care poate eșua sau întârzia oricât fără să afecteze funcționarea.

---

## 6. Atribute de calitate și cum sunt susținute

| Cerință | Mecanism arhitectural |
|---|---|
| **CN1** — consum de baterie sub 8%/oră | Interval GPS adaptiv; GPS oprit în starea `REST`; sincronizare grupată, nu continuă |
| **CN2** — funcționare fără internet | DA-1: calculul nu traversează rețeaua |
| **CN3** — persistență la închidere forțată | Scriere imediată în Room; perioada în curs are `endUtc` nul și se reia la repornire |
| **CN4** — recalculare sub 100 ms | Motor de reguli pur în memorie, fără I/O; agregate precalculate pe zi |
| **CN5** — sincronizare în 60 s | `WorkManager` cu declanșator pe disponibilitatea rețelei |
| **CN7** — securitate | HTTPS obligatoriu; JWT cu durată limitată; parole stocate ca amprentă |
| **CN9** — testabilitate | `RuleEngine561` fără dependențe Android, testabil pe JVM |

---

## 7. Desfășurarea pe Azure

| Serviciu | Plan | Rol |
|---|---|---|
| App Service | B1 | Găzduiește API-ul |
| Azure SQL Database | Basic | Baza de date |
| Static Web Apps | Free | Site-ul React, cu livrare continuă din GitHub |
| Application Insights | Free | Jurnalizare și diagnosticare |

Livrarea se face prin GitHub Actions, la fiecare modificare a ramurii principale — același mecanism folosit deja pentru compilarea aplicației Android.

---

## 8. Riscuri arhitecturale

| Risc | Impact | Atenuare |
|---|---|---|
| Sistemul de operare oprește serviciul de monitorizare | Pierdere de date, contoare greșite | Serviciu foreground cu notificare permanentă; instrucțiuni de excludere din optimizarea bateriei; `START_STICKY` |
| Ceasul dispozitivului este modificat manual | Perioade cu durate absurde | Marcaje de timp stocate în UTC; verificarea continuității; comparație cu ora primită de la GNSS |
| Sincronizare dublă a acelorași sesiuni | Ore contorizate de două ori | DA-2: identificator unic generat pe client, operațiune idempotentă pe server |
| Contul Azure for Students expiră | Serverul devine indisponibil | Aplicația funcționează integral offline; doar dashboard-ul web e afectat |

---

## 9. Ce urmează

- **ziua 2** — arhitectura internă a aplicației Android: straturi, module, dependențe
- **ziua 3** — modelul de date, local și central
- **ziua 4** — specificația API, inclusiv contractul de sincronizare idempotentă
- **ziua 5** — structura repository-ului și verificarea trasabilității cerințelor
