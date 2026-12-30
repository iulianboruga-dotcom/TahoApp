# De făcut

Listă de lucru pentru TahoApp. Ordinea din fiecare secțiune e cea a priorității.
Actualizat: 28 decembrie 2026.

Convenție: `[ ]` de făcut · `[~]` în lucru · `[x]` gata · `[?]` de lămurit înainte de a începe

---

## În lucru — detectarea

### [~] G1 — Golurile de GPS din cabină

**Simptom.** Pe 21, 23 și 24.12, GPS-ul a dispărut brusc în timpul condusului, pentru 40 de minute până la 5 ore; 265 din cele 331 de minute de condus ratate în acea săptămână. Nu ține de loc (aceleași drumuri au mers pe 22.12) și nici de serviciu (senzorii au scris în fiecare secundă). Detalii: [docs/12 §4.2](docs/12-Validarea-pe-date-reale.md).

**Pasul următor.** Ecranul Senzori, deschis când se pierde semnalul: mulți sateliți cu semnal slab = acoperire sau zgomot (de încercat o zi cu alt încărcător sau fără); niciun satelit = GPS oprit de telefon.

**Apoi, de decis.** Numărul de sateliți și puterea semnalului salvate cu fiecare poziție, ca să se vadă și în exporturi.

### [ ] G2 — Completarea golurilor din senzori

Rotația în jurul verticalei plus vibrația, netezite pe 5 minute, au recuperat în golul din 23.12 213 din 299 de minute de condus, cu 11 false ([docs/11 §6.4](docs/11-Colectarea-datelor-de-senzori.md)). Numai ca completare a golurilor: pe zilele cu GPS bun aceeași regulă ar da ~136 de minute false. De făcut după G1.

### [ ] G3 — Media cu semn în agregatele de senzori

Trei coloane în plus (media accelerației pe fiecare axă). Accelerația înainte/înapoi devine exactă — acum se reconstruiește cu semnul pierdut pe o axă.

### [x] G4 — Motocicleta exclusă din condusul pentru tahograf (docs/10 §12)

Giroscopul separă sigur motocicleta de camion (10–15 °/s față de 1–4). Drumul spre lucru cu motocicleta nu e condus în sensul regulamentului; acum se numără, dacă tura e pornită.

### [ ] G5 — Înregistrări brute etichetate

Camion la ralanti, autostradă, 125, 600 — pentru spectru, turația motorului, treptele de viteză. Funcția există (Setări → Înregistrare brută); trebuie strânse datele.

---

## Funcționalități

### [~] S1 — Funcții „smart” bazate pe locurile salvate

**Făcut (docs/10 §12):** acasă = pauză, motocicleta recunoscută și întrebată, întrebarea la camion, meniul Ziua. **Rămas:**

Parcarea camionului, depozitele: predicția dacă șoferul e încă la lucru, pornirea și oprirea turei sugerate la parcare; activitatea la opriri **sugerată, nu decisă** (depozit + ușă trântită + motor oprit → „Muncă?”; ralanti la rampă → „Disponibilitate?”), confirmată de șofer. **De discutat înainte de orice implementare.**

### [ ] F1 — Contoarele de stare, ca la VDO Counter

- câte perioade de **condus extins la 10h** mai sunt disponibile săptămâna asta (maximum 2)
- câte **repausuri zilnice reduse** mai sunt disponibile (maximum 3)
- **compensarea repausului săptămânal redus** — cât mai e de recuperat și până când

Datele există în `DrivingLimitsAnalyzer` și `RestAnalyzer`; lipsește afișarea.

### [ ] F2 — Legenda simbolurilor și pictogramele lângă butoane

Cele patru activități, simbolurile de card și persoană, OUT, feribot, avertismentele (`!` = eveniment, `×` = defecțiune). Sursa: Apendicele 3 din Anexa IC la Regulamentul (UE) 2016/799 — pictogramele sunt prescrise prin lege, deci se redesenează ca vectori proprii. **Nu se copiază** desenele din manualul VDO și nu se imită fontul matricial al Continental.

### [ ] F3 — Disclaimer în aplicație

Ca la VDO: contorul nu scutește șoferul de obligația de a-și evalua singur timpii. Vizibil în aplicație, nu doar în README.

### [ ] F4 — Copie de siguranță în cloud

Jurnalul și exporturile, păstrate în afara telefonului.

### [ ] F5 — Retenția pozițiilor și a agregatelor

Politica prevăzută e de 30 de zile; deocamdată nu se șterge nimic automat, intenționat. De decis când volumul devine o problemă (~8 MB poziții + ~10 MB senzori pe zi în modul Maxim).

---

## Validare

### [~] V1 — Comparația cu tahograful, la 1 Hz

Făcută pe 21–24.12 ([docs/12](docs/12-Validarea-pe-date-reale.md)): 93% din condus prins unde GPS-ul a mers. De repetat după rezolvarea G1, cu bonuri noi.

### [ ] V2 — Consumul de baterie pe fiecare mod GPS

Fiecare poziție are modul și nivelul bateriei. De măsurat o zi întreagă pe Moderat și pe Night, fără încărcător. Modul Maxim: ~5–6% pe oră.

### [ ] V3 — Cronometrul Sprint, pe curse reale

Frecvența GPS reală a telefonului și comparația cu un timp cunoscut.

---

## Componentele neîncepute

### [ ] B1 — Backend (ASP.NET Core pe Azure)

Proiectat în `docs/04` și `docs/07`. Endpoint-uri, autentificare, sincronizare idempotentă.

### [ ] B2 — Interfața dispecerului (React)

Proiectată în `docs/04`. Aici se fac corecțiile de date, pe care telefonul nu are voie să le facă.

---

## Gata

- [x] **D1** — întreruperea lungă rămânea contabilizată ca activitate → tura se închide automat la ultimul semn de viață, golul rămâne de completat (`Gaps`, `restoreFromJournal`)
- [x] Pornirea și oprirea ca la cartela de tahograf, cu completarea golului
- [x] **A1** — înregistrarea continuă a vitezei → modurile GPS, Maxim = 1 Hz
- [x] **A2** — accelerometru și giroscop → agregate pe secundă, înregistrări brute, veto din giroscop
- [x] **C1** — CF1 și CF2 reformulate după comportamentul validat (`docs/03`, `docs/08 §5`)
- [x] **A3** — Activity Recognition scos din plan (28.12.2026): veto-ul îl face giroscopul, iar pauza față de muncă o alege șoferul (`docs/08 §5.2`)
- [x] Detectarea minut cu minut (`MinuteTracker`), validată prin `tools/replay`
- [x] Condusul fals de noapte cu telefonul nemișcat → veto din giroscop
- [x] Exporturile reorganizate (CSV internațional, pe zi și săptămână), importul jurnalului, GPX, KML
- [x] Locurile salvate; ecranele Sprint și Senzori
- [x] **C2** — `docs/10` adus la zi cu codul
- [x] Compilarea pe GitHub reparată (pasul `setup-android` eliminat)
