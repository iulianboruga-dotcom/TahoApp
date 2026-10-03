# De făcut

Listă de lucru pentru TahoApp. Ordinea din fiecare secțiune e cea a priorității.
Actualizat: 30 septembrie 2026.

Convenție: `[ ]` de făcut · `[~]` în lucru · `[x]` gata · `[?]` de lămurit înainte de a începe

---

## Defecte cunoscute

### [ ] D1 — Întreruperea lungă a înregistrării rămâne contabilizată ca activitate

**Simptom.** Pe 22.09, între 12:12 și 16:47, serviciul a fost omorât de sistem în mijlocul unei perioade de condus. La repornire, starea s-a restaurat din jurnal ca „Condus" și perioada a continuat de unde rămăsese. Rezultatul: o perioadă de 287 de minute cu numai 17,4 km parcurși, care a generat o încălcare falsă de condus continuu peste 4h30.

**Cât de des.** O dată în 17 zile de înregistrare. Celelalte 9 întreruperi de peste 10 minute (2,7 ore în total) au căzut toate în repaus, unde nu produc efect.

**Cauza.** `restoreFromJournal()` restaurează starea, dar nu se uită la *cât de veche* e ultima poziție. `onTick` nu putea închide fereastra pentru că procesul nu rula.

**Soluția propusă.** La pornirea serviciului: dacă ultima poziție înregistrată e mai veche decât fereastra de oprire (5 min), perioada de condus se închide la momentul acelei ultime poziții, nu se continuă. Timpul dintre ea și repornire devine o perioadă de tip necunoscut, marcată explicit — exact cum tahograful real cere șoferului să completeze manual golul dintre scoaterea și reintroducerea cardului.

**De adăugat și.** Un tip de eveniment pentru întreruperea înregistrării, ca golul să fie vizibil în jurnal, nu ascuns.

---

## Funcționalități — ecranele inspirate din tahograful real

Toate datele de mai jos există deja în `DrivingLimitsAnalyzer` și `RestAnalyzer`; lipsește doar afișarea. Referința e ecranul *VDO Counter status display* de pe tahograful VDO din IVECO (fotografiile din `position_files/`), documentat în manualul oficial DTCO 1381.

### [ ] F1 — Contoarele de stare, ca la VDO Counter

- câte perioade de **condus extins la 10h** mai sunt disponibile săptămâna asta (maximum 2)
- câte **repausuri zilnice reduse** mai sunt disponibile (maximum 3)
- **compensarea repausului săptămânal redus** — cât mai e de recuperat și până când

### [ ] F2 — Fereastră cu legenda simbolurilor

Cele patru activități, simbolurile de card și persoană, OUT, feribot, și gramatica avertismentelor (`!` = eveniment, `×` = defecțiune).

Sursa: Apendicele 3 din Anexa IC la Regulamentul de punere în aplicare (UE) 2016/799. Pictogramele sunt prescrise prin lege, deci se pot redesena ca vectori proprii. **Nu se copiază** desenele din manualul VDO și nu se imită fontul matricial al Continental.

### [ ] F3 — Simboluri lângă butoane și lângă alarme

Aceleași pictograme, plasate în interfață, ca un șofer obișnuit cu tahograful să recunoască instant ce înseamnă fiecare buton.

### [ ] F4 — Disclaimer

Manualul VDO precizează explicit că propriul contor „nu îl scutește pe utilizator de obligația de a-și evalua singur timpii de conducere și repaus". Aceeași precizare trebuie să apară și în TahoApp, vizibil, nu doar în README.

---

## Amânat deliberat

### [?] A1 — Înregistrarea continuă a vitezei

**De ce e amânat.** Costul de baterie. Tahograful real înregistrează viteza secundă cu secundă pentru ultimele 24 de ore, ceea ce înseamnă GPS la frecvență maximă permanent — exact opusul intervalului adaptiv care tocmai a înjumătățit consumul.

**De lămurit înainte de a începe.** Ce anume înseamnă „viteza" aici:

- înregistrarea de mare frecvență a profilului de viteză, ca la tahograf (`>>` pe bonuri)?
- detectarea și consemnarea depășirilor de viteză ca evenimente, fără eșantionare continuă?
- doar afișarea vitezei curente pe ecran?

A doua variantă costă aproape nimic: pragul se poate verifica pe pozițiile deja colectate, fără să schimbăm intervalul. A treia e gratuită. Prima e cea scumpă.

**Dacă se face prima variantă.** De măsurat consumul înainte și după, pe o zi întreagă, și de pus un comutator în setări — pornit implicit pe oprit.

### [ ] A2 — Detectarea prin accelerometru și giroscop

Discutată, nedecisă. Ar putea distinge mai bine mișcarea reală de zgomotul GPS în staționare, dar filtrul de persistență rezolvă deja 100% din vârfurile izolate măsurate. Merită doar dacă apare un caz pe care persistența nu-l prinde.

### [ ] A3 — Activity Recognition API (cerința CF1)

Documentată în specificație, niciodată implementată. De decis: se implementează, sau se marchează explicit ca abandonată în `docs/03` și `docs/08`, cu motivul. **Deocamdată specificația promite ceva ce codul nu face** — asta trebuie rezolvat într-un fel sau altul înainte de orice prezentare.

---

## Componentele neîncepute

### [ ] B1 — Backend (ASP.NET Core pe Azure)

Proiectat în `docs/04` și `docs/07`. Endpoint-uri, autentificare, sincronizare idempotentă.

### [ ] B2 — Interfața dispecerului (React)

Proiectată în `docs/04`. Aici se fac corecțiile de date, pe care telefonul nu are voie să le facă.

---

## Validare

### [ ] V1 — Comparație cu bonurile tahografului VDO

Protocolul: pentru fiecare zi, se compară contorul aplicației cu bonul de 24h scos din tahograf — condus zilnic, condus continuu la momentul opririi, pauze cumulate, condus pe două săptămâni.

**Zile curate pentru comparație: 28, 29 și 30 septembrie.** Se evită 22.09, care conține defectul D1.

**Atenție la fusul orar.** Tahograful înregistrează în UTC; aplicația stochează tot în UTC, dar afișează ora locală. În Tenerife (UTC−1 vara) diferența e de o oră — orice nepotrivire de fix o oră e de fus, nu de calcul.

### [ ] V2 — Reconstrucția perioadelor din 11–13 septembrie

Pozițiile brute din acele trei zile există, dar jurnalul de evenimente nu — s-a pierdut la reinstalarea APK-ului cu corecții. Perioadele s-ar putea reconstrui rulând `SegmentTracker` peste pozițiile din CSV. Util și ca test: dacă rezultatul pe 14–30.09 reproduce exact perioadele reale, automatul e verificat pe 17 zile de date, nu doar pe teste sintetice.

---

## Documentație

### [ ] C1 — `docs/03` și `docs/08` — starea cerinței CF1

Legat de A3. Trasabilitatea trebuie să spună adevărul.

### [ ] C2 — `docs/10` — parametrii adăugați după corecții

De verificat că praguri, intervale și formatele CSV din document corespund codului actual.
