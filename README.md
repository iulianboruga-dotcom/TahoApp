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

- detectează automat perioadele de conducere și de repaus, din viteza măsurată prin GPS;
- calculează timpul de condus continuu, zilnic, săptămânal și bisăptămânal, conform regulamentului;
- urmărește repausurile zilnice și săptămânale, inclusiv compensarea repausului săptămânal redus;
- avertizează înaintea limitelor, nu după depășirea lor;
- funcționează complet fără conexiune la internet;
- exportă istoricul în format CSV, direct în folderul Descărcări.

Componentele de server și interfața web sunt proiectate și documentate; implementarea lor urmează.
Lista completă a ce urmează se află în [TODO.md](TODO.md).

---

## Structura repository-ului

```
docs/             documentația de proiectare — analiza regulamentului, cerințe, arhitectură
android/          aplicația mobilă (Kotlin, Jetpack Compose, Room)
position_files/   date de teren exportate din aplicație, folosite la validare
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
| [10 — Parametrii sistemului](docs/10-Parametrii-sistemului.md) | Praguri, intervale, schema bazei de date, formatele CSV |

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

**104 de teste unitare** în 12 clase acoperă articolele 6, 7 și 8 din regulament, inclusiv cazurile care produc erori tăcute: pauza fracționată în ordinea greșită, săptămâna calendaristică față de fereastra glisantă, ziua de conducere care traversează miezul nopții, identitatea stabilă a unei încălcări evaluate la momente diferite.

Testele rulează automat la fiecare modificare, prin fluxul de compilare de pe GitHub.

---

## Validarea pe date reale

Aplicația a fost verificată pe două campanii de înregistrare, cu un vehicul real.

| | 01–10.09 (înainte de corecții) | 14–30.09 (după) |
|---|---|---|
| Poziții înregistrate | 71.059 | 66.635 |
| Perioade „Condus" fără deplasare (<0,5 km) | 17 din 98 — **3h37** | 12 din 185 — **0h17** |
| Poziții pe zi | 7.105 | 3.173 |

Prima campanie a scos la iveală trei defecte de fond: o perioadă de condus care nu se închidea niciodată pentru că zgomotul GPS din staționare (3,5% dintre poziții raportează peste 5 km/h) anula fereastra de oprire; încălcări care își schimbau momentul la fiecare recalculare; și notificări repetate la nesfârșit după depășirea unei limite.

Corecțiile au redus timpul fals de condus cu 93%, iar intervalul adaptiv de eșantionare a înjumătățit consumul. Detaliile, în [docs/10](docs/10-Parametrii-sistemului.md).

---

## Precizare

TahoApp este un instrument educațional și de asistență. Nu este un aparat de înregistrare omologat în sensul Regulamentului (UE) nr. 165/2014 și nu înlocuiește tahograful digital obligatoriu la bordul vehiculelor care intră sub incidența regulamentului.
