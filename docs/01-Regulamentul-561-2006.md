# Regulamentul (CE) nr. 561/2006 — analiză pentru implementare

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Autor:** Boruga Iulian Constantin
**Etapa:** Săptămâna 1, ziua 1 — documentare
**Data:** 01.07.2026

---

## 1. Scop și domeniu de aplicare

Regulamentul (CE) nr. 561/2006 al Parlamentului European și al Consiliului armonizează dispozițiile sociale în domeniul transporturilor rutiere — concret, stabilește cât are voie un șofer să conducă și cât trebuie să se odihnească.

Se aplică transportului rutier de:

- **mărfuri**, cu vehicule a căror masă maximă autorizată depășește **3,5 tone**;
- **persoane**, cu vehicule construite pentru mai mult de **9 persoane** (inclusiv șoferul).

Sunt exceptate, printre altele, vehiculele de intervenție, cele ale serviciilor de urgență, vehiculele cu viteză maximă sub 40 km/h și autovehiculele istorice.

> **Relevanță pentru proiect:** aplicația implementează regulile pentru categoria camioanelor. Pentru autoturisme (sub 3,5 t), regulamentul nu se aplică legal, dar aplicația poate folosi aceleași praguri cu rol **informativ**, ca instrument de igienă a condusului. Acest lucru trebuie precizat explicit în interfață.

---

## 2. Definiții esențiale (art. 4) — cele care afectează algoritmul

| Termen | Definiție în regulament | Consecință în cod |
|---|---|---|
| **Săptămână** | Perioada cuprinsă între **luni ora 00:00 și duminică ora 24:00** | NU „ultimele 7 zile". Agregările săptămânale se fac pe săptămâni calendaristice ISO. Cea mai frecventă greșeală de implementare. |
| **Perioadă de condus zilnic** | Timpul total de condus acumulat **între sfârșitul unei perioade de repaus zilnic și începutul următoarei** perioade de repaus (zilnic sau săptămânal) | „Ziua" nu se resetează la miezul nopții, ci la repausul zilnic. O cursă de noapte aparține unei singure zile de condus. |
| **Pauză** | Perioadă în care șoferul **nu conduce și nu efectuează altă muncă**, folosită exclusiv pentru recuperare | O oprire în care se descarcă marfa este `WORK`, nu pauză — nu resetează contorul de condus continuu. |
| **Repaus** | Perioadă neîntreruptă în care șoferul dispune liber de timpul său | Diferă de pauză prin durată și prin efectul asupra contoarelor. |
| **Conducere în echipaj** | Cel puțin doi șoferi la bord pe durata condusului | Regim diferit de repaus (vezi §5.3). Aplicația va suporta doar șoferul unic în faza 1. |
| **Timp de conducere** | Durata activității de conducere înregistrată automat | În aplicație: timpul petrecut în starea `DRIVING`, detectată din viteză/GPS. |

---

## 3. Stările șoferului

Tahograful digital înregistrează patru stări, pe care aplicația le reproduce identic:

| Stare | Simbol tahograf | Descriere | Detectare în aplicație |
|---|---|---|---|
| `DRIVING` | volan | Vehiculul se deplasează | Automat: viteză peste prag + activitate `IN_VEHICLE` |
| `WORK` | ciocane | Altă muncă: încărcare, descărcare, formalități | Manual, din aplicație |
| `AVAILABILITY` | pătrat tăiat | Disponibilitate: așteptare, timp ca al doilea șofer | Manual, din aplicație |
| `REST` | pat | Pauză sau repaus | Automat (vehicul oprit) sau manual |

**Regula-cheie:** `REST` și `AVAILABILITY` resetează contorul de condus continuu, ca la tahograful digital: contorul lui („cumulative break time”, anexa IC la Reg. 2016/799) adună ca pauză repausul și disponibilitatea de cel puțin 15 minute, iar perioadele lipite se unesc într-o singură pauză. `WORK` oprește acumularea timpului de condus, dar **nu** șterge cele 4h30 acumulate. Repausul zilnic și săptămânal rămâne numai `REST`.

*Notă:* art. 4 lit. d) definește pauza ca timp folosit exclusiv pentru odihnă, deci la litera textului disponibilitatea nu ar fi pauză. Aplicația urmează însă tahograful și practica de la controale (decizie din 30.12.2026).

---

## 4. Limitele de conducere (art. 6)

| # | Regulă | Limită | Excepție |
|---|---|---|---|
| R1 | Conducere zilnică | **9 ore** | Poate fi extinsă la **10 ore de cel mult două ori pe săptămână** |
| R2 | Conducere săptămânală | **56 ore** | Fără excepții |
| R3 | Conducere în două săptămâni consecutive | **90 ore** | Fără excepții |

**Observație importantă la R3:** limita se aplică oricăror două săptămâni calendaristice consecutive. Dacă într-o săptămână s-au condus 56 h, în următoarea rămân disponibile maximum 34 h.

### Cum se calculează în aplicație

```
R1: suma(DRIVING) între ultimul repaus zilnic și momentul curent
    limită = 9h, sau 10h dacă extensiile_folosite_săptămâna_curentă < 2

R2: suma(DRIVING) de luni 00:00 până acum

R3: suma(DRIVING) săptămâna curentă + suma(DRIVING) săptămâna precedentă
```

---

## 5. Pauze și repaus

### 5.1. Pauza în timpul conducerii (art. 7)

După o perioadă de conducere de **4 ore și jumătate**, șoferul trebuie să facă o pauză neîntreruptă de **cel puțin 45 de minute**, dacă nu începe o perioadă de repaus.

Pauza poate fi înlocuită cu:

1. o pauză de **cel puțin 15 minute**, urmată de
2. o pauză de **cel puțin 30 de minute**,

ambele repartizate în cadrul celor 4h30 de condus.

> **Ordinea este obligatorie.** O secvență de 30 + 15 minute **nu** este validă. Aceasta este a doua capcană frecventă de implementare — algoritmul trebuie să verifice ordinea, nu doar suma.

### 5.2. Repausul zilnic (art. 8)

| Tip | Durată | Condiții |
|---|---|---|
| **Normal** | **11 ore** neîntrerupte | Poate fi fracționat în **3 h + 9 h** (în această ordine), caz în care totalul devine 12 h |
| **Redus** | **cel puțin 9 h**, dar sub 11 h | Maximum **3 reduceri** între două perioade de repaus săptămânal |

Repausul zilnic trebuie început în **maximum 24 de ore** de la sfârșitul repausului precedent.

### 5.3. Conducere în echipaj

Când vehiculul este condus de doi șoferi, fiecare trebuie să beneficieze de un repaus zilnic de cel puțin **9 ore** în intervalul de **30 de ore** de la sfârșitul repausului anterior.

*Faza 1 a proiectului nu implementează acest regim.*

### 5.4. Repausul săptămânal (art. 8)

| Tip | Durată |
|---|---|
| **Normal** | **cel puțin 45 de ore** |
| **Redus** | **cel puțin 24 de ore** |

Reguli asociate:

- În oricare două săptămâni consecutive trebuie luate: **două repausuri normale**, sau **un repaus normal și unul redus**.
- Un repaus săptămânal trebuie să înceapă cel târziu după **șase perioade de 24 de ore** de la sfârșitul repausului săptămânal anterior.
- Orice **reducere** a repausului săptămânal trebuie **compensată** printr-o perioadă echivalentă de repaus, luată în bloc, atașată unei perioade de repaus de cel puțin 9 ore, **înainte de sfârșitul celei de-a treia săptămâni** următoare.

---

## 6. Tabel de sinteză — limitele implementate

| Cod | Descriere | Prag | Avertizare în aplicație |
|---|---|---|---|
| `CONTINUOUS_DRIVING` | Condus fără pauză | 4h30 | la 4h00 și 4h15 |
| `BREAK_REQUIRED` | Durata pauzei | 45 min (sau 15+30) | confirmare la finalizare |
| `DAILY_DRIVING` | Condus pe zi | 9h (10h de 2×/săpt.) | la 8h00 și 8h30 |
| `WEEKLY_DRIVING` | Condus pe săptămână | 56h | la 50h |
| `BIWEEKLY_DRIVING` | Condus pe 2 săptămâni | 90h | la 82h |
| `DAILY_REST` | Repaus zilnic | 11h (redus 9h, max 3×) | notificare la începerea repausului |
| `WEEKLY_REST` | Repaus săptămânal | 45h (redus 24h) | avertizare la a 5-a zi |

---

## 7. Structura de date rezultată

Analiza de mai sus conduce direct la modelul care va fi implementat în `RuleEngine561`:

```kotlin
enum class DriverStatus { DRIVING, WORK, AVAILABILITY, REST }

data class Activity(
    val status: DriverStatus,
    val start: Instant,
    val end: Instant
) {
    val duration: Duration get() = Duration.between(start, end)
}

data class ComplianceState(
    val continuousDriving: Duration,      // de la ultima pauză validă
    val dailyDriving: Duration,           // de la ultimul repaus zilnic
    val weeklyDriving: Duration,          // de luni 00:00
    val biweeklyDriving: Duration,        // săptămâna curentă + precedenta
    val dailyExtensionsUsed: Int,         // câte zile de 10h în săptămâna curentă
    val reducedDailyRestsUsed: Int,       // max 3 între repausuri săptămânale
    val remainingContinuous: Duration,    // 4h30 - continuousDriving
    val remainingDaily: Duration,
    val remainingWeekly: Duration,
    val violations: List<Violation>
)
```

---

## 8. Aspecte de reținut pentru faza de implementare

1. **Săptămâna este calendaristică** (luni 00:00 – duminică 24:00), nu o fereastră glisantă de 7 zile.
2. **Ziua de condus se resetează la repausul zilnic**, nu la miezul nopții.
3. **Pauza fracționată respectă ordinea 15 apoi 30 de minute.**
4. **Doar `REST` resetează contorul de condus continuu**; `WORK` și `AVAILABILITY` doar îl îngheață.
5. **Extensiile la 10 h se numără pe săptămâna calendaristică** și se resetează luni.
6. Toate calculele se fac în **UTC**, cu conversie la fusul local doar pentru afișare — altfel trecerea la ora de vară produce erori de o oră în agregări.

---

## 9. Precizare privind statutul aplicației

TahoApp este un instrument **educațional și de asistență**. Nu este un aparat de înregistrare omologat în sensul Regulamentului (UE) nr. 165/2014 privind tahografele și **nu înlocuiește tahograful digital** obligatoriu la bordul vehiculelor care intră sub incidența regulamentului. Datele generate nu au valoare probatorie în fața autorităților de control.

---

## 10. Bibliografie

1. Regulamentul (CE) nr. 561/2006 al Parlamentului European și al Consiliului din 15 martie 2006 privind armonizarea anumitor dispoziții ale legislației sociale în domeniul transporturilor rutiere — versiunea consolidată, EUR-Lex: https://eur-lex.europa.eu/legal-content/RO/TXT/?uri=CELEX:32006R0561
2. Regulamentul (UE) 2020/1054 (Pachetul de mobilitate) — modificări privind repausul săptămânal și întoarcerea acasă a conducătorului auto.
3. Regulamentul (UE) nr. 165/2014 privind tahografele în transportul rutier.
4. Ghidurile de aplicare (Guidance Notes) ale Comisiei Europene privind interpretarea Regulamentului 561/2006.
