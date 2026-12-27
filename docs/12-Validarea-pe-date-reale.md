# 12. Validarea pe date reale — comparația cu tahograful

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Autor:** Boruga Iulian Constantin
**Actualizat:** 28.12.2026

Documentul adună rezultatele comparației dintre ce a înregistrat aplicația și ce a înregistrat tahograful VDO al camionului (IVECO, 3959MRH), pe trei perioade: 01–30.09, 05.09–02.10 și 21–24.12.2026. Parametrii la care se referă sunt în [docs/10](10-Parametrii-sistemului.md), detectarea în §2 a acelui document, iar datele de senzori în [docs/11](11-Colectarea-datelor-de-senzori.md).

---

## 1. Sursele adevărului

| Sursă | Fișier | Precizie | Acoperire |
|---|---|---|---|
| Bonuri de 24 h | `position_files/tahograf/tahograf_bonuri_24h.csv` | la minut | 24, 25, 28, 29, 30.09, 01, 02.10, 21, 22, 23, 24.12 |
| Graficul săptămânal de pe bon | `position_files/tahograf/tahograf_grafic_saptamanal.csv` | ±1–2 min | 05.09–02.10 |

Bonurile au fost transcrise din fotografii, rând cu rând. Graficul săptămânal a fost citit de pe benzile fotografiate separat; săptămâna 12–18.09 s-a dovedit decalată cu 5 minute (o gradație citită greșit) și a fost corectată după ce reluarea (§4) a arătat decalajul.

**Ora.** Tahograful lucrează în UTC. Exporturile vechi ale aplicației (până la 0.2.2x) erau în ora locală fără fus — UTC+1 în septembrie în Tenerife; cele noi au fusul explicit. Iarna, ora Tenerife este chiar UTC.

**Antetul bonului.** Data din antetul unui bon de 24 h este ultima scoatere a cartelei, nu ziua tipărită: bonul cu antetul „18.12.2026 18:28” conține ziua de 21.12. Ziua se identifică sigur după kilometraj.

**Ce nu se compară.** Doar minutele dintre introducerea și scoaterea cartelei. Drumul spre și de la lucru (cu motocicleta) nu apare pe tahograf.

---

## 2. Prima versiune: zgomotul GPS din staționare (01–30.09)

Două campanii, cu vehiculul real, înainte și după corecțiile din versiunea 0.2 ([docs/10 §10](10-Parametrii-sistemului.md)).

| | 01–10.09 (înainte de corecții) | 14–30.09 (după) |
|---|---|---|
| Poziții înregistrate | 71.059 | 66.635 |
| Perioade „Condus” fără deplasare (<0,5 km) | 17 din 98 — **3h37** | 12 din 185 — **0h17** |
| Poziții pe zi | 7.105 | 3.173 |

Comparat cu graficul tahografului:

| Campanie | Condus prins | Condus fals | Condus ratat |
|---|---|---|---|
| 1 (înainte de 10.09) | ~95% | ~25 min/zi | puțin |
| 2 (după 10.09) | ~87% | puțin | ~32 min/zi |

Corecțiile din 10.09 (commit `7d7944e`) au mutat eroarea dintr-o parte în alta. Reluate în simulator, separat:

| Modificare | Condus fals | Condus ratat |
|---|---|---|
| 60 s de mișcare susținută ca să se anuleze oprirea | 369 → 114 min | 302 → 404 min |
| Precizie maximă 25 m pentru decizie | condusul fals de noapte (telefonul la încărcat pe masă) dispare complet | — |
| Interval de 30 s în repaus, tactul | efect neglijabil | efect neglijabil |

Minutele ratate erau concentrate la **începutul perioadelor de condus**: la 10–30 s între poziții, 14% din primele două minute nu aveau nicio poziție. De aici modurile GPS fixe (Maxim = 1 Hz) și detectarea minut cu minut din versiunea 0.3.

**Regula de 4h30.** Opririle la încărcare-descărcare sunt văzute ca pauze, deci condusul continuu e subestimat: pe 15.09 au fost 4h53 de condus fără pauză completă, aplicația a văzut 2h24. Comportament acceptat — fără tura de lucru, aplicația nu poate ști că oprirea nu e pauză.

---

## 3. Detectarea minut cu minut (reluare pe 05.09–02.10)

`tools/replay` rulează ambele detectoare pe pozițiile înregistrate și le compară cu tahograful ([README-ul instrumentului](../tools/replay/README.md)). Pozițiile sunt cele vechi, la 10–30 s; adevărul este graficul săptămânal (21 de zile).

| Detectare | Prins | Fals | Ratat | Fals noaptea |
|---|---|---|---|---|
| `SegmentTracker` (până la 0.2.2x) | 3.967 | 291 | 754 | 25 |
| `MinuteTracker` (prag 3 km/h, deplasare 40/80 m) | **4.097** | 350 | **624** | **0** |

Pe bonurile de 24 h (7 zile, la minut): `SegmentTracker` 1.454 / 10 / 199, `MinuteTracker` ~1.497 / 44 / 156.

Câștigul e mic pe aceste date, pentru că minutele ratate n-aveau deloc poziții. Validarea adevărată cerea date la 1 Hz — §4.

---

## 4. Versiunea 0.3 la 1 Hz (21–24.12)

Patru zile de lucru, mod GPS Maxim, telefonul la umbră în cabină, de obicei la încărcat. Adevărul: bonurile de 24 h, 1.165 de minute de condus.

### 4.1. Rezultatul brut

| Zi | Condus pe tahograf | Prins | Fals | Ratat | Ratat din cauza golurilor GPS |
|---|---|---|---|---|---|
| 21.12 | 363 | 245 | 6 | 118 | 91 |
| 22.12 | 344 | **324** | 2 | 20 | 0 |
| 23.12 | 260 | 117 | 5 | 143 | 134 |
| 24.12 | 198 | 148 | 7 | 50 | 40 |
| **Total** | **1.165** | **834 (72%)** | **20** | **331** | **265** |

**Unde GPS-ul a mers, detectarea e foarte bună:** 834 din 900 de minute (93%), cu 20 de minute false în patru zile. Pe 22.12, singura zi fără goluri: 94%, 2 minute false. Minutele ratate rămase sunt aproape toate primul sau ultimul minut al unei curse și cursele de 1–2 minute.

Reluarea aceleiași zile prin `tools/replay` reproduce exact cifrele telefonului (834 / 20 / 331), deci instrumentul e validat ca simulator al aplicației.

| Detectare, aceleași date | Prins | Fals | Ratat |
|---|---|---|---|
| `MinuteTracker` (aplicația) | 834 | 20 | 331 |
| `SegmentTracker` (vechi) | 916 | 24 | 249 |
| `MinuteTracker` cu precizie acceptată până la 50 m | 926 | 40 | 239 |

`SegmentTracker` prinde mai mult doar pentru că fereastra lui de oprire de 5 minute acoperă golurile de semnal; acolo unde GPS-ul merge, e mai slab. Acceptarea pozițiilor imprecise recuperează 92 de minute, dar dublează condusul fals — nu e o soluție.

### 4.2. Golurile de GPS

Trei episoade lungi, în care pozițiile au trecut brusc de la una pe secundă, cu precizie de 2–3 m, la câteva la zece minute, cu precizie de 35–45 m (doar WiFi și rețea mobilă):

| Zi | Interval (UTC) | Început | Condus pe tahograf în gol |
|---|---|---|---|
| 21.12 | 16:16–18:16 | parcat, la încărcare (28.332, −16.365) | ~75 min |
| 23.12 | 12:38–~17:45 | pe autostradă, la 84 km/h (28.398, −16.543) | ~135 min |
| 24.12 | 12:05–12:43 | pe autostradă, la 82 km/h (28.404, −16.326) | ~38 min |

**Nu ține de loc.** Pe 22.12 camionul a trecut prin aceleași zone cu mii de poziții bune; cele trei căderi încep în locuri diferite, brusc, la viteză constantă; GPS-ul nu revine ore întregi, nici cu camionul parcat. Semnalul revine de fiecare dată când camionul se apropie de depozit (~28.393, −16.557). Serviciul a rulat tot timpul (senzorii au scris în fiecare secundă), iar cererea de poziții nu s-a schimbat (modul a rămas Maxim). Telefonul nu se încălzește — e la umbră.

**Ipoteze rămase**, de verificat cu ecranul Senzori (sateliți folosiți / văzuți, puterea semnalului — [docs/10 §11](10-Parametrii-sistemului.md)):

1. zgomot de la încărcătorul sau cablul USB din cabină, pe frecvența GPS — semnal slab la **toți** sateliții;
2. semnal GPS slab la umbră plus internet mobil slab: după pierderea semnalului, receptorul are nevoie de date de asistență (A-GPS) ca să-l regăsească repede;
3. GPS-ul oprit de telefon — **niciun** satelit văzut.

Cu GPS, Galileo, GLONASS și BeiDou, deasupra orizontului sunt oricând 20–40 de sateliți; geometria constelațiilor nu explică goluri de ore. Nu s-au găsit rapoarte de bruiaj pentru Canare.

### 4.3. Este tahograful decalat?

104 porniri și opriri de pe bonuri, comparate cu mișcarea din GPS la secundă: pornirea reală vine **în medie la 8 s după** minutul de pe tahograf, oprirea **la 14 s înainte**; 74 din 104 sunt în ±30 s. Tahograful rotunjește la minut — nu e decalat.

### 4.4. Condusul fals de noapte și verificarea cu giroscopul

Din 6 bucăți de condus noaptea (20:00–03:30) în 21–24.12, 4 sunt reale — drumurile spre casă cu motocicleta, giroscop 11–19 °/s. Fals: 2 minute pe 22.12, 00:51 și 00:55, acasă. Telefonul nemișcat (giroscop 0,05 °/s), GPS-ul a sărit 88 m în 40 s, cu viteză falsă de 8–13 km/h și precizie raportată de 17–27 m.

Regula adoptată în `MinuteTracker` ([docs/10 §2](10-Parametrii-sistemului.md)): un minut cu telefonul nemișcat după giroscop nu poate fi condus. Pe 21–27.12, din 1.155 de minute de condus detectate, ar fi eliminat exact 3 (cele două de mai sus și unul pe 22.12 la 19:29, tot acasă) și niciunul real.

---

## 5. Bateria în modul Maxim (1 Hz)

| Situație | Consum |
|---|---|
| În mers, fără încărcător (24.12, 06–12) | ~5–6% pe oră |
| Acasă, noaptea, nemișcat (22–23.12, 19:00–05:00) | ~5% pe oră |
| La încărcat în cabină | 100% toată ziua |

Modul Night acasă ar economisi cea mai mare parte din consumul de noapte; schimbarea se face manual (singura schimbare automată e la baterie sub prag).

---

## 6. Concluzii

1. **Detectarea minut cu minut, la 1 Hz, prinde ~93% din condus când GPS-ul merge**, cu ~5 minute false pe zi. Restul diferenței față de tahograf e rotunjirea la minut la capetele curselor.
2. **Golurile de GPS din cabină sunt acum cauza principală a erorilor** (265 din 331 de minute ratate). Diagnosticul vine din ecranul Senzori; o completare din senzori e posibilă ([docs/11 §6](11-Colectarea-datelor-de-senzori.md): în golul din 23.12, 213 din 299 de minute de condus recuperate, cu 11 false), dar nu e implementată.
3. **Giroscopul elimină condusul fals cu telefonul nemișcat**, fără să atingă condusul real.
4. **Tahograful nu e decalat**; diferențele de secunde vin din rotunjirea lui la minut.
