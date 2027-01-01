# Parametrii sistemului — fișă de referință

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Actualizat:** 28.12.2026 · versiunea aplicației 0.2.26+ (detectarea minut cu minut, modurile GPS, ecranele Sprint și Senzori)

Documentul adună într-un singur loc valorile numerice concrete ale sistemului: cât de des se citește poziția, ce praguri declanșează schimbările de stare, ce conțin fișierele exportate. Este fișa la care se revine când o cifră trebuie verificată sau schimbată.

---

## 1. Achiziția poziției

### Modurile GPS

Intervalul este **fix**, dat de modul ales de șofer, indiferent de stare. Se schimbă **numai manual** — de pe ecranul principal sau din Setări. Intervalul fiecărui mod se poate modifica din Setări, între 1 și 600 de secunde.

| Mod | Interval implicit | Frecvență |
|---|---|---|
| **Maxim** | 1 s | 1 Hz |
| **Moderat** | 2 s | 0,5 Hz |
| **Night** | 5 s | 0,2 Hz |
| **Custom** | 3 s | ales de șofer |

**De ce nu mai e adaptiv.** Până la versiunea 0.2.23 intervalul era 30 s în repaus și 10 s în conducere. Comparația cu tahograful (14.09–02.10.2026) a arătat că aplicația pierdea în medie ~30 de minute de condus pe zi, mai ales la începutul perioadelor: la pornirea camionului era încă în ritmul rar, iar 14% din primele două minute ale perioadelor nu aveau nicio poziție.

**Singura schimbare automată: bateria.** Sub prag (implicit **40%**, reglabil) și cu telefonul neconectat la încărcător, se trece pe **Night**. Revenirea la modul ales se face peste **prag + 10 puncte** sau la conectarea încărcătorului; diferența împiedică comutarea în jurul pragului. Un mod care cere poziții mai rar decât Night nu este schimbat. Logica: `BatteryPolicy`.

Fiecare poziție salvată poartă modul aplicat efectiv și nivelul bateriei, pentru măsurarea consumului fiecărui mod.

### Parametri

| Parametru | Valoare | Unde este definit |
|---|---|---|
| Interval de solicitare | fix pe mod (Maxim 1 s, Moderat 2 s, Night 5 s); doar Custom se alege din Setări (1–600 s); cu 0–100 pornit, mereu Maxim | `GpsMode`, `AppPreferences.intervalMs` |
| Tact de evaluare, independent de poziții | **30 s** | `TICK_INTERVAL_MS` |
| Prioritate | `PRIORITY_HIGH_ACCURACY` | cerere GNSS, precizie maximă |
| Așteptare poziție precisă | dezactivată | `setWaitForAccurateLocation(false)` |
| Precizie peste care poziția **nu se salvează** | **50 m** | `MAX_STORED_ACCURACY_METERS` |
| Precizie peste care poziția **nu influențează starea** | **25 m** | `MinuteTracker.MAX_ACCURACY_M` |

Pozițiile cu precizie între 25 și 50 m se păstrează pentru analiză, dar nu participă la deciziile de stare: o măsurătoare în care nu ai încredere este mai rea decât lipsa ei.

Notificarea și avertizările se recalculează la fiecare tranziție și la fiecare tact, nu la fiecare poziție — la 1 Hz ar însemna o evaluare completă pe secundă.

### Pornirea și oprirea — modelul cartelei de tahograf

**Oprește** corespunde scoaterii cartelei: tura se închide, GPS-ul se oprește, drumul spre casă nu se înregistrează. **Pornește** corespunde introducerii ei: dacă de la oprire a trecut cel puțin un minut, aplicația cere, ca tahograful, ce a făcut șoferul între timp — repaus (implicit), altă muncă sau disponibilitate, într-una sau mai multe bucăți. Condusul nu se poate declara.

Fără această completare, intervalul rămânea gol: motorul de reguli numără ca repaus doar perioadele marcate explicit, deci a doua zi contorul de 4h30 continua de unde rămăsese, iar după 24 de ore apărea o încălcare falsă de repaus zilnic.

O tură nouă pornește **întotdeauna din repaus**, nu din starea turei precedente.

**Întreruperile** se tratează la fel. Serviciul scrie un semn de viață la fiecare tact. Dacă la repornire a tăcut mai mult de **5 minute**, tura se închide automat la ultimul semn de viață și se deschide una nouă; intervalul apare pe ecranul principal ca „fără date”, de completat. Perioada în curs nu se mai prelungește peste gol — rezolvarea defectului D1. Logica: `Gaps`.

Completarea adaugă în jurnal evenimente `STATUS_CHANGED` cu sursa `MANUAL`; nimic nu se modifică (DA-7).

### Sursa vitezei

Viteza se preia din `Location.speed`, măsurată de receptor prin **deplasare Doppler**, nu calculată din diferența pozițiilor. Precizie tipică 0,05–0,1 m/s. Dacă dispozitivul nu o raportează, se calculează din distanță și timp între două poziții succesive.

---

## 2. Detectarea stării

De la versiunea 0.3, condusul se decide **minut cu minut**, ca la tahograf — clasa `MinuteTracker`. Automatul anterior, `SegmentTracker`, cu ferestre de confirmare (60 s pornire, 5 min oprire), rămâne în cod doar pentru comparații.

Detectarea raportează două stări, `DRIVING` și `REST`. `WORK` și `AVAILABILITY` se consemnează manual — senzorii nu le pot deosebi.

| Parametru | Valoare | Rol |
|---|---|---|
| Prag de viteză | **3 km/h** | o poziție peste prag arată mișcare |
| Deplasare minimă | **40 m** | împreună cu o poziție peste prag, minutul e „în mișcare” |
| Deplasare puternică | **80 m** | singură, chiar fără viteză raportată, minutul e „în mișcare” |
| Precizie maximă luată în calcul | **25 m** | pozițiile mai imprecise nu participă |
| Fereastra vecinilor | **3 min** | cât de departe se caută poziția dinaintea și de după minut |
| Așteptare după minut | **15 s** | până se decide minutul |
| Prag giroscop „nemișcat” | **0,2 °/s** | un minut cu telefonul nemișcat nu poate fi condus |
| Secunde de giroscop necesare | **30** | sub atât, minutul se decide doar pe GPS |

**Regula.** Deplasarea unui minut se măsoară între ultima poziție dinaintea lui și prima de după el. Minutul e în mișcare dacă are o poziție peste prag *și* o deplasare de cel puțin 40 m, sau o deplasare de peste 80 m oricum. Un minut **fără nicio poziție**, între două minute în mișcare, e considerat în mișcare: semnalul s-a pierdut, vehiculul nu s-a oprit.

**Deplasarea elimină zgomotul.** Un telefon pe noptieră raportează din când în când viteze false, dar nu se mută zeci de metri. Pe reluarea datelor din septembrie, condusul fals de noapte a scăzut de la 25 de minute la zero.

**Verificarea cu giroscopul.** GPS-ul poate sări zeci de metri cu telefonul pe masă, cu viteză falsă și precizie raportată sub 25 m — pe 22.12.2026, la 00:51, acasă, a sărit 88 m și a produs două minute de condus fals. Un telefon într-un vehicul în mers nu stă însă niciodată nemișcat: giroscopul arată 1–4 °/s în camion, ~1 °/s la ralanti, peste 10 °/s pe motocicletă; pe masă ~0,05 °/s. Dacă un minut are cel puțin 30 de secunde de giroscop și cel mult o zecime din ele trec de 0,2 °/s, minutul **nu poate fi condus**, orice ar spune GPS-ul; nici un minut fără poziții nu se mai completează din vecini. Pe 21–27.12.2026, din 1.155 de minute de condus detectate, regula a eliminat exact cele 3 false și niciunul real. Cu giroscopul oprit din Setări, decizia rămâne doar pe GPS.

**Opririle scurte nu mai sunt condus.** Cu fereastra de 5 minute, orice oprire mai scurtă rămânea „condus”; tahograful o trece imediat pe altă activitate. Acum primul minut oprit închide condusul.

**Întârziere.** Un minut se decide la 15 s după ce s-a încheiat, la următorul tact (30 s). Starea afișată rămâne în urmă cu un minut–două.

**Validare.** `tools/replay` reia detectarea pe pozițiile înregistrate și o compară cu cartela tahografului. Pe 07.09–02.10.2026 (21 de zile, poziții la 10–30 s): erori totale (condus fals + ratat) 974 de minute față de 1.045 cu automatul vechi; condus fals de noapte 0 față de 25. Câștigul e mic pe aceste date, pentru că majoritatea minutelor ratate n-aveau deloc poziții în primele minute ale perioadelor — problemă rezolvată de modul GPS Maxim. Validarea reală va fi pe datele noi, la 1 Hz.

---

## 3. Limitele din Regulamentul (CE) nr. 561/2006

Toate sunt definite în `RegulationLimits`. Nicio valoare din regulament nu apare scrisă direct în restul codului.

| Regulă | Valoare | Articol |
|---|---|---|
| Conducere continuă | 4 h 30 min | art. 7 |
| Pauză obligatorie | 45 min | art. 7 |
| Pauză fracționată | 15 min, apoi 30 min — **în această ordine** | art. 7 |
| Conducere zilnică | 9 h | art. 6(1) |
| Conducere zilnică extinsă | 10 h, de cel mult **2 ori pe săptămână** | art. 6(1) |
| Conducere săptămânală | 56 h | art. 6(2) |
| Conducere bisăptămânală | 90 h | art. 6(3) |
| Repaus zilnic normal | 11 h | art. 8 |
| Repaus zilnic redus | 9 h, de cel mult **3 ori** între repausuri săptămânale | art. 8 |
| Repaus săptămânal normal | 45 h | art. 8 |
| Repaus săptămânal redus | 24 h | art. 8 |

**Definiții care afectează calculul:**

- **Săptămâna** este calendaristică, de luni 00:00 până duminică 24:00, măsurată în **UTC**. Nu este o fereastră glisantă de șapte zile. În România, resetarea contorului cade luni la ora 3 dimineața vara și 2 iarna.
- **Ziua de conducere** se măsoară între sfârșitul unui repaus zilnic și începutul următorului, nu de la miezul nopții. Un repaus care încheie ziua trebuie să dureze cel puțin **9 ore**.

---

## 4. Praguri de avertizare

Nu provin din regulament; sunt alegeri de proiectare.

| Avertizare | Praguri |
|---|---|
| Înainte de limita de conducere continuă | **30 min** și **15 min** |
| Înainte de limita zilnică | **60 min** și **30 min** |
| Pauză îndeplinită | la atingerea celor 45 de minute de repaus |
| Depășire de limită | o singură dată, la constatare |
| Interval minim între notificări de același tip | **30 min** |

Evaluarea se face **în serviciu**, la fiecare poziție primită și la fiecare tact, ca avertizările să ajungă la șofer și cu aplicația închisă.

**O încălcare se datează cu momentul în care limita a fost depășită**, nu cu momentul evaluării. Altfel identitatea ei s-ar schimba la fiecare recalculare, iar mecanismul care o urmărește ar trata-o de fiecare dată ca pe una nouă. Lista avertizărilor deja afișate se păstrează în preferințe, deci supraviețuiește repornirii serviciului.

**Canale de notificare:**

| Canal | Importanță | Conținut |
|---|---|---|
| `tracking` | scăzută, silențioasă | notificarea permanentă a serviciului |
| `warnings` | ridicată, cu vibrație | avertizările privind limitele |

---

## 5. Stocarea locală

Bază de date **SQLite**, accesată prin **Room**. Fișier: `tahoapp.db`, versiunea schemei **6**.

| Versiune | Schimbare | Migrare |
|---|---|---|
| 4 | `events`, `location_points` | — |
| 5 | `location_points` + `gpsMode`, `batteryPct` | `MIGRATION_4_5`, `ALTER TABLE … ADD COLUMN` |
| 6 | tabelele `sensor_seconds` și `places` | `MIGRATION_5_6`, `CREATE TABLE` |

Migrările păstrează toate datele; actualizarea din GitHub Releases se instalează peste versiunea veche (aceeași cheie de semnare, `android/keystore/`).

### `events` — jurnalul, sursa de adevăr

| Coloană | Tip | Conținut |
|---|---|---|
| `id` | INTEGER | Index intern, autoincrementat |
| `uuid` | TEXT, unic | Identificator global, generat pe telefon |
| `type` | TEXT | `SHIFT_STARTED`, `SHIFT_ENDED`, `STATUS_CHANGED`, `HISTORY_DECLARED`, `CORRECTION` |
| `occurredAtUtc` | INTEGER | Momentul faptului, milisecunde UTC |
| `recordedAtUtc` | INTEGER | Momentul scrierii |
| `payloadJson` | TEXT | Date specifice tipului |
| `deviceId` | TEXT | Dispozitivul emitent |
| `correctsUuid` | TEXT | Doar pentru corecții |
| `synced` | INTEGER | Confirmat de server |

**Singurele operații permise sunt inserarea și marcarea sincronizării.** Nu există `UPDATE` pe conținut, nu există `DELETE`. Inserarea ignoră conflictele pe `uuid`, deci este idempotentă.

### `location_points` — pozițiile brute

Până la versiunea 0.2.23, aproximativ **6.700 de rânduri pe zi**, în jur de 2 MB. În modul Maxim, **86.400 de rânduri pe zi**, aproximativ 8 MB. De la versiunea 5 a bazei de date, fiecare rând are și modul GPS și nivelul bateriei; migrarea 4→5 adaugă cele două coloane fără să atingă rândurile existente. Este singurul tabel din care se poate șterge: pozițiile sunt date de diagnostic, nu evidență de timp de muncă.

Politica de retenție prevăzută: **30 de zile**. Deocamdată nu se șterge nimic automat.

### `sensor_seconds` — agregatele de senzori

Un rând pe secundă, cât rulează monitorizarea cu senzorii porniți: numărul de eșantioane, RMS-ul și varianța accelerației pe fiecare axă, magnitudinea (medie, minim, maxim), numărul de eșantioane de giroscop și RMS-ul vitezei unghiulare pe fiecare axă. ~86.400 de rânduri pe zi. Detalii în [docs/11](11-Colectarea-datelor-de-senzori.md).

### `places` — locurile salvate

Nume, tip (`PARCARE`, `DEPOZIT`, `ALTUL`), latitudine, longitudine, precizia la salvare, momentul salvării. Se pot redenumi și șterge — nu sunt evidență de timp de muncă.

### În afara bazei de date

- `sprint.csv` (folderul intern al aplicației) — istoricul curselor din ecranul Sprint, același format ca exportul (§11);
- înregistrările brute de senzori se scriu direct ca fișier (§6).

### Preferințe locale

Nu conțin date de evidență. Doar: dacă întrebarea despre orele anterioare a fost pusă, ultimul număr de înmatriculare, ultimul kilometraj, modul de utilizare; modul GPS ales și intervalul modului Custom; starea de după oprire; vehiculele (nume, matricule); pragul bateriei și starea regulii bateriei; semnul de viață al serviciului; comutatoarele accelerometrului și giroscopului; intervalul fișierelor GPX.

---

## 6. Fișierele exportate

Un singur buton, **Exportă CSV**, produce toate fișierele. Nu există export automat.

Format **CSV internațional**: separator **virgulă**, zecimale cu **punct**, codificare **UTF-8 cu marcaj BOM**. Se deschide corect în Excel cu setări englezești, în Google Sheets și în orice program de analiză. Până la versiunea 0.3 fișierele foloseau convenția românească (punct și virgulă, virgulă zecimală); importul acceptă în continuare ambele formate.

**Momentele de timp** se scriu ca oră locală cu fusul explicit, `2026-09-22T12:00:06+01:00`. Ora locală fără fus a produs confuzii la compararea cu tahograful, care lucrează în UTC. Excepție: jurnalul păstrează milisecunde UTC, fiind citit de aplicație, nu de oameni.

Salvate în folderul public **Descărcări/TahoApp** (prin MediaStore, fără permisiune pe Android 10+) și în folderul aplicației. Un export repetat **înlocuiește** fișierul cu același nume, nu creează `nume (1).csv`.

| Fișier | Un fișier pe | Conținut |
|---|---|---|
| `TahoApp-jurnal-sapt-AAAA-LL-ZZ.csv` | săptămână calendaristică (UTC) | jurnalul brut — copia de siguranță, reimportabilă |
| `TahoApp-activitati-sapt-AAAA-LL-ZZ.csv` | săptămână calendaristică (UTC) | perioadele de activitate |
| `TahoApp-pozitii-zi-AAAA-LL-ZZ.csv` | zi locală | pozițiile brute |
| `TahoApp-senzori-zi-AAAA-LL-ZZ.csv` | zi locală | agregatele de senzori, câte un rând pe secundă |
| `TahoApp-locuri.kml` | — | locurile salvate; se importă în Google My Maps sau Google Earth |
| `TahoApp-traseu-zi-AAAA-LL-ZZ.gpx` | zi locală | traseul, pentru hărți (gpx.studio, Google Earth, Komoot) — din Setări → *Hartă (GPX)* |
| `TahoApp-brut-<eticheta>-AAAA-LL-ZZ_HH-mm-ss.csv` | înregistrare | citirile brute de senzori, la frecvența maximă — pornite manual din Setări, nu din butonul de export |

**Importul jurnalului** (F1.4): butonul „Importă jurnal din fișier” acceptă unul sau mai multe fișiere de jurnal, în oricare dintre formate. Fiecare eveniment are un identificator unic, deci reimportul nu dublează nimic. Fișierele de activități și de poziții nu se pot importa.

Data din numele săptămânal este ziua de **luni**, nu numărul ISO al săptămânii. O perioadă de activitate apare în săptămâna în care a început. Pozițiile sunt pe zile pentru că, la o poziție pe secundă, o săptămână ar avea ~600.000 de rânduri. Zilele de poziții mai vechi decât ieri, deja exportate, nu se rescriu — conținutul lor nu se mai schimbă.

### Activități

| Coloană | Conținut | Exemplu |
|---|---|---|
| `nr` | Număr de ordine în fișier | `12` |
| `stare` | `Condus`, `Repaus`, `Alta munca`, `Disponibil` | `Condus` |
| `inceput` | Moment, oră locală cu fus | `2026-09-22T12:00:06+01:00` |
| `sfarsit` | Idem, sau `in curs` | `2026-09-22T16:47:39+01:00` |
| `durata` | `HH:MM:SS` | `04:47:33` |
| `durata_minute` | Întreg | `287` |
| `distanta_km` | Două zecimale | `17.41` |
| `viteza_max_kmh` | O zecimală | `96.0` |
| `puncte` | Poziții care au contribuit | `137` |

Distanța și viteza maximă se obțin interogând pozițiile care cad în intervalul perioadei. Distanța este suma coloanei `pas_m` și include zgomotul GPS — vezi mai jos.

### Poziții

| Coloană | Conținut | Exemplu |
|---|---|---|
| `id` | Număr de ordine în baza de date | `71058` |
| `timp` | Moment, oră locală cu fus | `2026-09-10T18:33:15+01:00` |
| `latitudine` | Șase zecimale | `28.390943` |
| `longitudine` | Șase zecimale | `-16.505388` |
| `viteza_kmh` | O zecimală | `0.3` |
| `pas_m` | Distanța față de poziția salvată anterior | `0.3` |
| `precizie_m` | Raza de eroare raportată | `10.1` |
| `altitudine_m` | Metri | `515.0` |
| `directie` | Grade, `-1` dacă lipsește | `-1` |
| `mod_gps` | Modul aplicat efectiv: `MAXIM`, `MODERAT`, `NIGHT`, `CUSTOM`; gol înainte de versiunea 0.3 | `MAXIM` |
| `baterie_pct` | Nivelul bateriei; `-1` dacă nu se cunoaște | `87` |

`pas_m` este **brut, nefiltrat**: în staționare, poziția oscilează câțiva metri la fiecare citire, iar acești pași se adună. Un repaus lung poate avea astfel câțiva kilometri de „distanță”. Valoarea este de încredere numai în timpul deplasării.

### Senzori

Agregate pe secundă, după docs/11 §2.1: `timp`, `acc_esantioane`, RMS și varianța accelerației pe fiecare axă (`ax_rms` … `az_var`), magnitudinea vectorului de accelerație (`acc_mag_medie`, `acc_mag_min`, `acc_mag_max`), `giro_esantioane`, RMS-ul vitezei unghiulare (`gx_rms`, `gy_rms`, `gz_rms`). Unități SI: m/s² și rad/s. Un senzor oprit lasă câmpurile **goale**, nu zero. Accelerometrul și giroscopul se pornesc separat, din Setări; colectarea merge cât rulează monitorizarea, și în staționare.

### Trasee GPX

Setări → *Hartă (GPX)* scrie câte un fișier GPX 1.1 pe zi, din toate pozițiile păstrate. Intervalul dintre puncte se alege **în secunde** (implicit 5; între 1 și 3600) și se ține minte. Se păstrează prima poziție precisă din fiecare interval; pozițiile cu precizie peste 25 m nu intră; o pauză mai lungă de 3 minute (sau de trei ori intervalul, dacă e mai mare) începe un segment nou, ca harta să nu tragă linii drepte peste golurile de semnal. Timpii sunt în UTC, ca în orice GPX. Toate zilele se rescriu la fiecare apăsare, pentru că intervalul se poate schimba. O zi la 5 s are ~1 MB.

### Înregistrări brute de senzori

Agregatele pe secundă nu pot arăta frecvențe: turația motorului (25–400 Hz, după motor și turație), treptele de viteză, roțile. Pentru acestea, Setări → *Înregistrare brută* pornește o înregistrare scurtă — durata se scrie în secunde (1–1800, deci până la o jumătate de oră) sau se alege din 30 s, 1, 5, 15, 30 de minute — a accelerometrului și giroscopului **cât de repede poate telefonul** (`SENSOR_DELAY_FASTEST`; de obicei 200–500 Hz). Peste 200 Hz, Android 12+ cere permisiunea `HIGH_SAMPLING_RATE_SENSORS`, declarată în manifest și acordată la instalare. Colectarea obișnuită pe secundă continuă în paralel.

Înainte de pornire se alege o **etichetă** — propuse: `600`, `125`, `Ralanti camion`, `Autostrada`, sau orice text. Eticheta și ora locală a pornirii intră în numele fișierului (fără diacritice și spații): `TahoApp-brut-Ralanti-camion-2026-12-27_10-15-03.csv`. Înregistrarea merge și cu ecranul stins (wake lock parțial) și se poate opri înainte de termen; ce s-a înregistrat se salvează în Descărcări/TahoApp.

Coloane: `timp` (UTC, cu milisecunde), `t_s` (secunde de la prima citire, rezoluție 0,1 ms — pentru spectru), `senzor` (`acc`, m/s², cu gravitația; `giro`, rad/s), `x,y,z` (axele telefonului). Cele două senzoare au ritmuri proprii; rândurile lor se intercalează în ordinea sosirii. Un minut la ~400 Hz pe ambele senzori are ~3–4 MB; o jumătate de oră, ~100 MB. După copierea în Descărcări, copia din folderul aplicației se șterge, ca să nu ocupe spațiul de două ori.

### Jurnal

| Coloană | Conținut |
|---|---|
| `uuid` | Identificatorul evenimentului — face reimportul idempotent |
| `tip` | Tipul evenimentului, ex. `STATUS_CHANGED` |
| `petrecut_la` | Momentul faptului, milisecunde UTC |
| `inregistrat_la` | Momentul înregistrării, milisecunde UTC |
| `dispozitiv` | Identificatorul telefonului |
| `corecteaza` | `uuid`-ul evenimentului corectat, dacă e cazul |
| `continut` | Conținutul JSON, între ghilimele |

---

## 7. Comportament măsurat

Comparația cu tahograful — pe septembrie și pe decembrie — este în [docs/12](12-Validarea-pe-date-reale.md). Mai jos, mărimile tehnice.

### Decembrie 2026, modul Maxim (21–24.12)

| Mărime | Valoare |
|---|---|
| Poziții înregistrate | 156.216 (~40.000 pe zi) |
| Interval între poziții | 1,0 s mediană; 2 s la percentila 90 |
| Precizie mediană, staționar / în deplasare | 4,8 m / 2,5 m |
| Condus prins, unde GPS-ul a mers | 93% (834 din 900 de minute) |
| Goluri de GPS peste 2 min în timpul lucrului | 3 episoade lungi, 0,6–5 h |
| Consum de baterie, fără încărcător | ~5–6% pe oră |

### Septembrie 2026, versiunea 0.2 (01–10.09)

Valori obținute dintr-o perioadă de zece zile de funcționare continuă.

| Mărime | Valoare |
|---|---|
| Poziții înregistrate | 71.059 |
| Evenimente în jurnal | 207 |
| Perioade rezultate | 201 |
| Interval real între poziții | 12,8 s în medie |
| Precizie mediană, staționar | 6,7 m |
| Precizie mediană, în deplasare | 11,3 m |
| Întreruperi de înregistrare peste 3 min | 14, totalizând 5 h |

### Rata erorilor în staționare

| Mărime | Valoare |
|---|---|
| Poziții în raza de 150 m de locul de staționare | 63% din total |
| Dintre acestea, cu viteză raportată peste 5 km/h | **3,51%** |
| Viteza maximă absurdă raportată în staționare | **668,6 km/h** |
| Vârfuri formate dintr-un singur punct izolat | **67%** |
| Serii de cel puțin 60 s de mișcare susținută, în staționare | 10, în zece zile |

Concluzia care rezultă: **filtrarea după precizie este ineficientă** — pentru a elimina jumătate din vârfurile false s-ar pierde a zecea parte din pozițiile reale de conducere. **Filtrarea după persistență este eficientă** — două treimi din vârfuri sunt puncte izolate, care dispar cerând mișcare susținută.

---

## 8. Cerințe de sistem

| Element | Valoare |
|---|---|
| Versiune minimă Android | 8.0, API 26 |
| Versiune țintă | Android 14, API 34 |
| Limbaj | Kotlin 2.0.20 |
| Interfață | Jetpack Compose |
| Bază de date | Room 2.6.1 peste SQLite |
| Poziționare | Google Play Services Location 21.3.0 |

**Permisiuni solicitate:** localizare precisă și aproximativă, localizare în fundal, serviciu în prim-plan de tip localizare, notificări, blocare de trezire, senzori la frecvență mare (`HIGH_SAMPLING_RATE_SENSORS`, pentru înregistrările brute; se acordă la instalare). Scrierea în stocarea externă este cerută doar pe Android 9 și mai vechi.

**Permisiunea de acces la internet nu este solicitată.** Aplicația nu conține nicio bibliotecă de rețea și niciun apel către o adresă externă. Funcționarea fără conexiune nu este o proprietate testată, ci una garantată prin construcție.

---

## 9. Mecanisme de robustețe

| Mecanism | Valoare | Rol |
|---|---|---|
| Supravegherea serviciului | la **15 min**, prin WorkManager | Repornește serviciul dacă sistemul l-a oprit. Nu repornește dacă utilizatorul l-a oprit el însuși |
| Reluarea stării la pornire | din ultimul eveniment din jurnal | Automatul de detectare se aliniază la jurnal, altfel cele două rămân în dezacord |
| Prag de implauzibilitate | **24 h** de conducere deschisă | Semnalează o anomalie de înregistrare, nu o încălcare |

## 10. Corecții aplicate în versiunea 0.2

Toate au aceeași cauză de fond: **o stare care trebuia să fie stabilă era recalculată din momentul curent.**

| Corecție | Simptomul pe care îl elimină |
|---|---|
| Anularea ferestrei de oprire cere mișcare susținută | 3 h 37 min de „condus" fără deplasare, în 17 perioade |
| Tact independent de eșantioane | 5 h fără evaluare, în 14 întreruperi de semnal |
| Starea automatului reluată din jurnal | Zi de conducere rămasă deschisă 4 zile și jumătate |
| Încălcarea datată cu momentul depășirii | Zeci de notificări pe zi pentru una și aceeași depășire |
| Memoria notificărilor persistă | Reemitere completă după fiecare repornire |
| Interval minim între notificări | Plasă de siguranță |
| Filtru de precizie pentru decizie | Vârfuri false provenite din poziții imprecise |
| Supravegherea serviciului | Întreruperile impuse de sistem |

Verificate prin **104 teste unitare**, dintre care 15 adăugate special pentru aceste corecții. În decembrie 2026, suita are **212 teste** în 24 de clase — detectarea minut cu minut, verificarea cu giroscopul, golurile, modurile GPS, formatele de fișiere, cronometrul Sprint.

---

## 11. Ecranele Sprint și Senzori

Două meniuri separate de tahograf, în bara de jos.

### Sprint — 0–60, 0–100, distanțe, frânare 100–0

Cronometru de performanță, ca în aplicațiile dedicate. Se alege vehiculul (`600`, `125`, `Camion`, `Altul`) și tipul: **accelerație** sau **frânare**; „Pregătit” armează cronometrul.

- **Accelerație.** Vehiculul trebuie să fie pe loc (sub 3 km/h). Cursa pornește singură la plecare și măsoară timpii până la 30, 50, **60**, 80, **100 km/h** și până la **100, 201, 402 m** (cu viteza la fiecare). Se încheie la 100 km/h + 402 m, când viteza scade cu 10 km/h sub maxim (s-a luat piciorul de pe accelerație) sau după 2 minute.
- **Frânare 100–0.** După ce viteza trece de 100 km/h, cronometrul pornește când coboară sub 100 și se oprește la oprire; se măsoară timpul și distanța. O încetinire fără oprire, o reaccelerare de peste 5 km/h sau o frânare de peste 20 s nu se socotesc.
- **Startul** vine din accelerometru (`LaunchDetector`): vectorul accelerației, mediat pe 0,1 s, se abate cu peste 0,6 m/s² de la cel de pe loc timp de 0,2 s. Fără accelerometru, startul se extrapolează din primele două viteze GPS (accelerație constantă).
- **Trecerile prin praguri** se interpolează între citirile GPS (viteza Doppler), deci nu depind de faptul că o citire cade exact pe prag. Distanța se integrează din viteză. Pe ecran se cere GPS cât de des poate telefonul (cerere la 100 ms); majoritatea dau 1 Hz, unele 5–10 Hz — frecvența obținută se afișează și se salvează cu fiecare cursă.
- **Filtre:** pozițiile cu precizie peste 20 m se ignoră; o schimbare de viteză peste 15 m/s² (~1,5 g) e un salt GPS și anulează măsurătoarea.
- **Istoric:** fiecare cursă se salvează (fișier intern `sprint.csv`, nu în baza de date); cel mai bun timp pe vehicul și măsurătoare e marcat cu ★. „Export CSV” scrie `TahoApp-sprint.csv` în Descărcări/TahoApp.

### Senzori — citirile în timp real

GPS (viteză, precizie, altitudine, direcție, poziții pe secundă, **sateliți folosiți / văzuți** și **puterea semnalului** celor mai buni 4, în dB-Hz), accelerometru și giroscop (valori pe axe, mărime, grafic pe ultimele 20 s), bateria (nivel, **temperatură**, încărcare), starea detectată și starea monitorizării. Sateliții și semnalul ajută la golurile de GPS din cabină: semnal slab la toți sateliții înseamnă acoperire sau bruiaj; niciun satelit, GPS oprit de telefon.

---

## 12. Funcții bazate pe loc și pe vehicul

Locurile salvate au acum patru tipuri: **Acasă**, **Parcare camion**, **Depozit**, **Altul**. Raza în care o poziție e „la loc”: **150 m** (200 m în meniul Ziua). Regulile folosesc numai poziții cu precizie sub 50 m.

| Regulă | Ce face | Parametri |
|---|---|---|
| **Acasă e pauză** | un minut cu o poziție în raza locului Acasă nu poate fi condus; la sosire (după 1 min în rază) starea trece o singură dată pe repaus — o alegere manuală ulterioară e respectată; tura rămâne deschisă | `MinuteTracker.onAtHome`, `CONTEXT_DWELL_MS` = 60 s |
| **Motocicleta nu e tahograf** | un minut în mișcare în care a zecea percentilă a rotației pe secundă trece de **0,06 rad/s** (~3,4 °/s) e motocicletă: nu se pune condus; prima cursă după 10 min fără motocicletă aduce notificarea „Pe motocicletă” cu câte un buton pentru fiecare motocicletă din Setări | `MOTO_P10_RAD_S`, `MOTO_BREAK_MS`; validat pe 21–27.12: 0 din 1.056 de minute de camion confundate, 281 din 307 minute de motocicletă recunoscute |
| **La camion** | la intrarea în parcarea camionului (după 1 min în rază), venind cu motocicleta (ultimul minut de moto cu cel mult 20 min înainte), notificarea „Ai ajuns la camion” deschide matricula și kilometrajul; cu tura oprită, pornește tura | cel mult o dată la 6 ore |
| **GPS blocat** | nicio poziție sub 25 m de **10 min**, deși o poziție aproximativă (WiFi, rețea) recentă e la peste **2 km** de ultima poziție precisă → avertizare „GPS-ul pare blocat — repornește telefonul”, o dată pe episod | `GpsStallDetector`; reluat pe 21–24.12: ar fi anunțat 21.12 16:57, 23.12 12:49, 24.12 12:40, niciodată acasă |
| **După oprire** | când nu se mai detectează mers, starea trece pe ce s-a ales în Setări → „După oprire”: **timp la dispoziție** (implicit), pauză sau altă muncă; acasă rămâne repaus. Disponibilitatea de cel puțin 15 min contează ca pauză la regula de 4h30, ca la tahograf | `MinuteTracker.stopStatus`, `AppPreferences.afterDrivingStatus` |
| **0–100 permanent** | cu comutatorul din ecranul Sprint pornit, serviciul rulează continuu un cronometru de accelerație și unul de frânare pe pozițiile lui; se salvează accelerările care trec de 30 km/h și frânările 100–0 complete, cu vehiculul recunoscut; acasă nu se măsoară; cât e pornit, GPS-ul e mereu pe Maxim (1 s) | `SprintAuto` |

Alegerile de vehicul (motocicleta apăsată în notificare, camionul cu matricula și km) se salvează în tabelul `vehicle_marks` (schema **7**, migrarea 6→7 adaugă tabelul) — nu în jurnalul tahografului.

### Meniul Istoric (fostul „Ziua”)

Ziua aleasă (zilele săptămânii, cu săgeți pentru săptămâna anterioară) se reconstruiește la cerere din poziții, rotația pe secundă, locurile salvate, alegerile de vehicul și jurnal (`DayTimeline`):

- fiecare minut e *în mișcare* (centrul pozițiilor se mută ≥ 60 m/min, sau ≥ 30 m/min cu viteză peste 10 km/h), *pe loc* sau *fără semnal*; giroscopul nemișcat bate GPS-ul;
- opririle sub 3 min rămân în cursă, „mișcările” sub 2 min sau sub 200 m sunt zgomot, golurile de semnal peste 10 min apar ca atare;
- **vehiculul cursei** (`decideVehicle`), cu un scor 0–100: confirmarea șoferului (100) → butonul din notificarea „Pe motocicletă” (100) → deducere numai moto/camion după giroscop (scorul = partea minutelor de motocicletă, respectiv de camion). Mașina nu se deduce niciodată: varfurile de viteză din GPS (100–120 km/h și la camion) dădeau „mașini” false; vine doar din confirmare. În listă apare simbolul vehiculului și matricula (sau numele), fără „Camion 1”/„Mașina 1”
- confirmarea se face atingând cursa în Istoric sau din Setări → „Confirmă vehiculele curselor”; se salvează în `vehicle_marks` cu `kind = CONFIRM`, la mijlocul cursei (cursele se recalculează, deci se leagă de un moment, nu de un id) — fără schimbare de schemă;
- **La lucru** (`workSpan`): de la sfârșitul ultimei curse care nu e cu camionul dinaintea primei curse cu camionul (sosirea la camion) până la începutul primei curse care nu e cu camionul după ultima cu camionul (plecarea spre casă);
- oprirea de la marginea zilei se arată cu capetele ei reale (de aseară până la plecarea de dimineață), nu tăiată la miezul nopții;
- munca, disponibilitatea și pauza **nu se afișează** — fără tahograf nu se pot deosebi; codul a rămas comentat pentru conectarea la tahograf;
- o oprire se atinge pentru coordonate (copiere, Google Maps) și salvare ca loc, cu nume;
- butonul **Simplu** arată doar orele de lucru pe fiecare zi a săptămânii și totalul.

Pe datele din 21–24.12, ziua iese ca: *Acasă → Moto → Almacén Central → Camion → … → Almacén Central → Moto → Acasă*, cu opririle de la încărcare și descărcare ca locuri nesalvate (se pot salva din meniul Locuri).
