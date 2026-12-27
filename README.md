# TahoApp

**Tahograf digital pentru șoferi** — aplicație Android care monitorizează automat timpul de conducere, calculează conformitatea cu Regulamentul (CE) nr. 561/2006 și avertizează șoferul înainte de atingerea limitelor.

Proiect de practică, anul 2 — Automatică și Calculatoare, învățământ la distanță, Universitatea Politehnica Timișoara.
Autor: Boruga Iulian Constantin · Vara 2026

---

## Instalare

APK-ul se compilează automat la fiecare modificare a codului și se descarcă direct pe telefon, fără cont GitHub:

**[github.com/iulianboruga-dotcom/TahoApp/releases/latest](https://github.com/iulianboruga-dotcom/TahoApp/releases/latest/download/TahoApp.apk)**

Cerințe: Android 8.0 (API 26) sau mai nou.

---

## Ce face

**Tahograful**
- detectează condusul **minut cu minut**, ca tahograful, din GPS; giroscopul elimină condusul fals cu telefonul nemișcat;
- **pornire și oprire ca la cartela de tahograf**: la pornire cere ce s-a făcut între timp (repaus, muncă, disponibilitate); întreruperile serviciului închid tura și lasă golul de completat;
- calculează timpul de condus continuu, zilnic, săptămânal și bisăptămânal, repausurile zilnice și săptămânale, inclusiv compensarea repausului săptămânal redus;
- avertizează înaintea limitelor, nu după depășirea lor;
- funcționează complet fără internet.

**Date și diagnostic**
- moduri GPS: Maxim (1 Hz), Moderat, Night, Custom, cu trecere automată pe Night la baterie sub prag;
- export la apăsare de buton, în Descărcări/TahoApp: jurnal și activități pe săptămână, poziții și agregate de senzori pe zi (CSV internațional), trasee **GPX** pe zi; importul jurnalului;
- accelerometru și giroscop: agregate pe secundă și **înregistrări brute** la frecvența maximă, de până la 30 de minute, cu etichetă;
- **locuri salvate** (parcare, depozit), deschise în Google Maps, exportate KML.

**Ecrane separate**
- **Sprint** — 0–60, 0–100 km/h, 100/201/402 m, frânare 100–0, cu istoric;
- **Senzori** — citirile în timp real: viteză, sateliți și puterea semnalului, accelerometru, giroscop, temperatura bateriei.

Componentele de server și interfața web sunt proiectate și documentate; implementarea lor urmează.
Lista completă a ce urmează se află în [TODO.md](TODO.md).

---

## Structura repository-ului

```
docs/             documentația — regulament, cerințe, arhitectură, parametri, validare
android/          aplicația mobilă (Kotlin, Jetpack Compose, Room)
tools/replay/     reluarea detectării pe date reale, comparată cu tahograful
position_files/   date de teren exportate din aplicație și adevărul de pe tahograf
backend/          API REST (ASP.NET Core pe Azure)   — de implementat
web/              interfața dispecerului (React)     — de implementat
```

---

## Documentație

| Document | Conținut |
|---|---|
| [01 — Regulamentul 561/2006](docs/01-Regulamentul-561-2006.md) | Analiza articolelor 4–8 și maparea lor pe algoritm |
| [02 — Analiza aplicațiilor existente](docs/02-Analiza-aplicatiilor-existente.md) | Comparație cu soluțiile de pe piață; analiza senzorilor |
| [03 — Specificația cerințelor](docs/03-Specificatia-cerintelor.md) | 47 de cerințe funcționale, 9 nefuncționale, 18 scenarii de test |
| [04 — Arhitectura sistemului](docs/04-Arhitectura-sistemului.md) | Componente, decizii arhitecturale, riscuri |
| [05 — Arhitectura aplicației Android](docs/05-Arhitectura-aplicatiei-Android.md) | Straturi, abstracții, model de execuție |
| [06 — Modelul de date](docs/06-Modelul-de-date.md) | Jurnal de evenimente, schema locală și centrală |
| [07 — Specificația API](docs/07-Specificatia-API.md) | Endpoint-uri, autentificare, sincronizare idempotentă |
| [08 — Verificarea trasabilității](docs/08-Verificarea-trasabilitatii.md) | Fiecare cerință raportată la arhitectură |
| [09 — Motorul de reguli](docs/09-Motorul-de-reguli.md) | Implementarea și verificarea `RuleEngine561` |
| [10 — Parametrii sistemului](docs/10-Parametrii-sistemului.md) | Praguri, intervale, detectarea, schema bazei de date, formatele fișierelor, Sprint și Senzori |
| [11 — Colectarea datelor de senzori](docs/11-Colectarea-datelor-de-senzori.md) | Accelerometru și giroscop: planul explorării și ce au arătat datele |
| [12 — Validarea pe date reale](docs/12-Validarea-pe-date-reale.md) | Comparația cu tahograful VDO: septembrie și decembrie 2026, golurile de GPS |

---

## Decizii de proiectare care contează

**Calculul se face pe telefon, nu pe server.** Un șofer fără acoperire nu poate rămâne fără avertizarea de pauză.

**Timpul se stochează exclusiv în UTC**, ca la tahograful real. Consecință: contorul săptămânal se resetează luni la ora 3 dimineața, ora României — nu la miezul nopții.

**Datele formează un jurnal în care se poate doar adăuga.** Aplicația nu poate modifica și nu poate șterge nimic; corecțiile se fac de către dispecer, din interfața web, și rămân alături de datele originale. Un aparat de evidență a timpului de muncă pe care cel evaluat îl poate rescrie nu are nicio valoare.

**Perioadele nu se stochează, se calculează.** Ele sunt o proiecție a jurnalului de evenimente, refăcută la fiecare citire. Nu există stare duplicată care să se desincronizeze.

---

## Testare

Stratul `domain/` nu importă nicio clasă Android, deci se testează fără emulator:

```
cd android && ./gradlew test
```

**212 teste unitare** în 24 de clase: articolele 6, 7 și 8 din regulament — inclusiv cazurile care produc erori tăcute (pauza fracționată în ordinea greșită, săptămâna calendaristică față de fereastra glisantă, ziua de conducere peste miezul nopții) —, detectarea minut cu minut și veto-ul giroscopului, golurile dintre ture, modurile GPS, formatele de fișiere și cronometrul Sprint.

Testele rulează automat la fiecare modificare, prin fluxul de compilare de pe GitHub.

---

## Validarea pe date reale

Aplicația e comparată minut cu minut cu tahograful VDO al camionului, din bonurile de 24 h și din graficele săptămânale ([docs/12](docs/12-Validarea-pe-date-reale.md)).

| | Septembrie (v0.2, poziții la 10–30 s) | Decembrie (detectare minut cu minut, 1 Hz) |
|---|---|---|
| Condus prins | 87–95%, după campanie | **93%** unde GPS-ul a mers (94% în ziua fără goluri) |
| Condus fals | până la 25 min/zi | ~5 min/zi; condusul fals cu telefonul nemișcat eliminat de giroscop |
| Cauza principală a erorilor | lipsa pozițiilor la începutul curselor | golurile de GPS din cabină — în diagnostic |

Prima campanie, din septembrie, a scos la iveală trei defecte de fond: o perioadă de condus care nu se închidea pentru că zgomotul GPS din staționare anula fereastra de oprire; încălcări care își schimbau momentul la fiecare recalculare; notificări repetate la nesfârșit. A doua a arătat că minutele ratate erau la începutul curselor — de aici modurile GPS fixe și detectarea minut cu minut. Instrumentul `tools/replay` reproduce exact detectarea telefonului, deci orice prag nou se poate încerca pe datele deja înregistrate, fără să aștepți o săptămână de teren.

---

## Precizare

TahoApp este un instrument educațional și de asistență. Nu este un aparat de înregistrare omologat în sensul Regulamentului (UE) nr. 165/2014 și nu înlocuiește tahograful digital obligatoriu la bordul vehiculelor care intră sub incidența regulamentului.
