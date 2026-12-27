# Structura proiectului și verificarea trasabilității

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Autor:** Boruga Iulian Constantin
**Etapa:** Săptămâna 2, ziua 5 — organizare și verificare
**Data:** 10.07.2026

---

## 1. Structura repository-ului

```
TahoApp/
├── docs/                       documentația de proiectare
│   ├── 00-Plan-initial.md      prima schiță, păstrată ca document istoric
│   ├── 01-Regulamentul-561-2006.md
│   ├── 02-Analiza-aplicatiilor-existente.md
│   ├── 03-Specificatia-cerintelor.md
│   ├── 04-Arhitectura-sistemului.md
│   ├── 05-Arhitectura-aplicatiei-Android.md
│   ├── 06-Modelul-de-date.md
│   ├── 07-Specificatia-API.md
│   ├── 08-Verificarea-trasabilitatii.md
│   └── 09-Motorul-de-reguli.md
│
├── android/                    aplicația mobilă (Kotlin)
├── backend/                    API-ul REST (ASP.NET Core)      — săptămâna 6
├── web/                        interfața dispecerului (React)  — săptămâna 8
│
├── .github/workflows/          compilare automată
├── .gitignore
├── Jurnal-activitati-practica.xlsx
└── README.md
```

În rădăcină rămân doar fișierele care descriu proiectul ca întreg. Orice document de proiectare stă în `docs/`, orice cod în directorul componentei.

Cele trei componente stau în același repository. Pentru un proiect de această dimensiune, avantajul este că o modificare de contract — un câmp adăugat în API — apare într-un singur commit, împreună cu ambele capete ale schimbării.

**Convenția de commit:** `zona: ce s-a schimbat`, de exemplu `android: adauga recalcularea statisticilor din puncte`. Zonele sunt `android`, `backend`, `web`, `docs`, `ci`.

---

## 2. Verificarea trasabilității

Fiecare cerință din specificație trebuie să aibă un loc precis în arhitectură. O cerință fără corespondent înseamnă că arhitectura este incompletă; o componentă fără cerință înseamnă funcționalitate inventată.

### 2.1. Cerințe acoperite

| Cerințe | Componenta responsabilă | Document |
|---|---|---|
| CF1, CF2 | `PhoneSensorSource` + `SegmentTracker` | 05 §4.1–4.2 |
| CF3, CF4 | `ui/dashboard` → eveniment `STATUS_CHANGED` manual | 06 §3.1 |
| CF5 | `TrackingService`, serviciu foreground | 05 §7 |
| CF6–CF11 | `RuleEngine561` | 05 §4.3 |
| CF12 | `RuleEngine561` local **și** recalcul pe server | 06 §4 |
| CF13–CF17 | `NotificationScheduler` | 05 §5 |
| CF18–CF21 | `ui/dashboard`, `ui/history` | 05 §3 |
| CF22 | `SyncWorker` → `POST /events` | 07 §3 |
| CF23 | Recalcul server, `DailySummary` | 06 §4 |
| CF24 | `/auth/*`, token JWT cu rol | 07 §2 |
| CF25 | `GET /drivers` | 07 §4 |
| CF26 | `GET /drivers/{id}/activities`, `/violations` | 07 §4 |
| CF27 | `GET /drivers/{id}/export` | 07 §4 |
| CF28–CF32 | `ui/onboarding` → eveniment `HISTORY_DECLARED` | 06 §3.1 |
| CF33 | Absența operațiilor de modificare; declanșator SQLite | 06 §3.1 |
| CF34 | Verificarea rolului pe server, răspuns `403` | 07 §2.2 |
| CF35 | `POST /corrections` | 07 §5 |
| CF36 | `GET /drivers/{id}/events` | 07 §4 |
| CF37 | Comparația `occurredUtc` / `recordedUtc` / ordinea `id` | 06 §3.1 |
| CF38–CF41 | Evenimentele `SHIFT_STARTED` / `SHIFT_ENDED`, `ui/onboarding` | 06 §3.1 |
| CF42 | Tabelul `vehicles`, sincronizat de la server | 06 §3.3 |
| CF43, CF44 | Comparația kilometraj / distanță GPS | 03 §2.8 |
| CF45 | Autentificarea condiționează doar sincronizarea | 03 §2.9 |
| CF46 | Avertisment la lipsa permisiunii de notificare | 03 §2.9 |
| CF47 | Semnalarea perioadelor suprapuse între dispozitive | 03 §2.9 |
| CN1 | Interval GPS adaptiv, GPS oprit în `REST` | 04 §6 |
| CN2 | DA-1, calcul local | 04 §4 |
| CN3 | Perioadă deschisă reluată la pornire | 05 §7 |
| CN4 | Motor de reguli pur, în memorie | 05 §4.3 |
| CN5 | `WorkManager` cu declanșator de rețea | 05 §6 |
| CN6 | Praguri de confirmare în `SegmentTracker` | 05 §4.2 |
| CN7 | HTTPS, JWT, hash de parolă | 07 §7 |
| CN8 | `minSdk 26` | — |
| CN9 | `domain` fără dependențe Android | 05 §8 |

### 2.2. Lipsuri identificate

Verificarea a scos la iveală cinci situații neacoperite. Toate provin din cerințe formulate izolat, care nu se compun. Toate au fost rezolvate prin cerințe noi, adăugate în specificație.

**L1. Asocierea șofer–vehicul nu are flux definit.** — *rezolvată*
Modelul de date conținea tabelul `vehicles` și o legătură către activități, dar nicio cerință nu descria cum ajunge un șofer să fie asociat unui vehicul.
*Rezolvare adoptată:* noțiunea de **tură de lucru** (CF38–CF44), care asociază șofer, vehicul și kilometraj și se consemnează ca eveniment `SHIFT_STARTED`. Cele două moduri de utilizare — telefon personal al șoferului, respectiv dispozitiv montat în vehicul — sunt tratate de aceeași structură, diferind doar prin entitatea reținută implicit.
*Beneficiu neprevăzut:* kilometrajul, comparat cu distanța GPS, detectează perioadele în care aplicația nu a înregistrat (CF43) — o verificare independentă de senzori, pe care nicio altă parte a sistemului nu o oferă.

**L2. Autentificarea intră în conflict cu funcționarea offline.** — *rezolvată*
CF24 impune autentificare, CN2 impune funcționare fără internet. Dacă tokenul expiră după o oră, iar șoferul e de trei zile fără acoperire, aplicația ar deveni inutilizabilă — exact opusul cerinței.
*Rezolvare adoptată:* **CF45** — autentificarea condiționează sincronizarea, nu înregistrarea. Verificată prin scenariul ST18.

**L3. Refuzul permisiunii de notificare anulează avertizările.** — *rezolvată*
Pe Android 13+, utilizatorul poate refuza notificările. CF13–CF16 devin imposibil de îndeplinit, fără ca aplicația să semnaleze acest lucru.
*Rezolvare adoptată:* **CF46** — avertisment permanent în ecranul principal și alerte în interfață ca soluție de rezervă.

**L4. Sursa datelor nu apare în activitate.** — *rezolvată*
Modelul are câmpul `source`, dar nicio cerință nu impunea afișarea lui. Un utilizator trebuie să poată distinge o perioadă detectată automat de una introdusă manual — mai ales dacă apare într-un control.
*Rezolvare adoptată:* **CF20** a fost extinsă cu indicarea vizuală a sursei fiecărei perioade.

**L5. Al doilea dispozitiv nu e tratat.** — *rezolvată*
Modelul de date suportă mai multe dispozitive prin câmpul `deviceId`, dar nu exista cerință care să spună ce se întâmplă când același șofer folosește două telefoane simultan — situație plauzibilă la schimbarea aparatului.
*Rezolvare adoptată:* **CF47** — perioadele suprapuse de la dispozitive diferite se semnalează dispecerului, nu se resping automat.

### 2.3. Componente fără cerință

Verificarea în sens invers nu a găsit funcționalitate inventată. Singurul element apropiat este exportul CSV local din aplicație, care nu corespunde unei cerințe — CF27 se referă la exportul din interfața web. Se păstrează ca instrument de diagnosticare pe durata dezvoltării și se consemnează ca atare.

---

## 3. Bilanțul săptămânii 2

Documentația de proiectare este completă: arhitectura sistemului, arhitectura aplicației, modelul de date, specificația API și verificarea de față.

Două decizii au apărut pe parcurs și au schimbat structura față de planul inițial:

**DA-6 — timpul exclusiv în UTC**, cu consecința că granița săptămânii cade luni la ora 3 dimineața, ora României. Comportament corect, identic cu al tahografelor reale, dar care trebuie explicat utilizatorului.

**DA-7 — jurnal cu adăugare exclusivă**, cu modificarea permisă doar dispecerului, din interfața web. Aceasta a impus trecerea de la stocarea perioadelor la stocarea evenimentelor și a eliminat, în același timp, întregul mecanism de rezolvare a conflictelor de sincronizare care fusese proiectat cu o zi înainte.

A doua decizie merită reținută ca observație metodologică: **constrângerea mai strictă a produs arhitectura mai simplă.** Interdicția modificării a eliminat categoria de probleme legate de actualizări concurente, în loc să adauge una nouă.

---

## 4. Ce urmează

Săptămâna 3 începe implementarea, cu `RuleEngine561` — motorul de reguli și testele lui unitare. Este componenta cea mai importantă a proiectului și, nefiind dependentă de Android, poate fi scrisă și verificată integral fără emulator.

---

## 5. Actualizare — decembrie 2026

### 5.1. Structura repository-ului, acum

```
TahoApp/
├── docs/              00–12: proiectare (00–09), parametri (10), senzori (11), validare (12)
├── android/           aplicația; testele în android/app/src/test
├── tools/replay/      reluarea detectării pe pozițiile înregistrate, comparată cu tahograful
├── position_files/    exporturi de teren și adevărul de pe tahograf (position_files/tahograf/)
├── .github/workflows/ compilarea APK-ului
├── README.md, TODO.md
└── backend/, web/     neîncepute
```

### 5.2. CF1 și CF2 — revizuite

Lipsa semnalată în TODO (A3, C1): specificația promitea Activity Recognition, codul nu îl folosea. Rezolvare: **CF1 și CF2 au fost reformulate** după comportamentul real și validat — detectarea minut cu minut din GPS, cu veto din giroscop ([docs/03](03-Specificatia-cerintelor.md), [docs/12](12-Validarea-pe-date-reale.md)). **Activity Recognition a fost scos din plan (decizie din 28.12.2026).** Motivele:

- **ca confirmare** a pornirii („în vehicul”), întârzierea serviciului — de ordinul unui minut — ar fi tăiat începutul curselor, exact minutele care lipseau în comparația cu tahograful;
- **ca veto** („nemișcat” suprimă o săritură de GPS), rolul îl are giroscopul: fără întârziere, verificabil pe datele proprii și validat pe 21–27.12 — elimină exact cele 3 minute false dintr-o săptămână și niciunul real ([docs/11 §6.5](11-Colectarea-datelor-de-senzori.md));
- **pentru pauză față de muncă** nu ajută: telefonul rămâne de obicei în cabină, iar „pe jos” sau „nemișcat” nu spun dacă șoferul descarcă, așteaptă sau e în pauză. Ca la tahograful real, aceste activități le alege șoferul; senzorii și locurile salvate pot cel mult să **sugereze** (funcțiile bazate pe loc, încă în discuție);
- ar fi adăugat o dependență de un serviciu Google și o permisiune în plus (`ACTIVITY_RECOGNITION`), fără câștig față de giroscop.

Scenariul ST1 rămâne valabil.

### 5.3. Componente fără cerință

Adăugate în octombrie–decembrie ca instrumente de diagnostic și de validare, fără corespondent în specificație:

| Componentă | Rol |
|---|---|
| Modurile GPS (Maxim, Moderat, Night, Custom) | frecvența poziției, pentru validarea la 1 Hz; regula bateriei |
| Exporturile CSV pe zi și săptămână, importul jurnalului | analiză, copie de siguranță |
| Locurile salvate, exportul KML | pregătirea funcțiilor bazate pe loc (parcare, depozit) |
| Înregistrările brute de senzori, ecranul Senzori | explorarea din docs/11, diagnosticul golurilor de GPS |
| Exportul GPX | traseele pe hartă |
| Ecranul Sprint (0–100, frânare) | proiect separat, fără legătură cu evidența timpului de muncă |

Niciuna nu scrie în jurnalul de evenimente, deci nu afectează evidența (DA-7).
