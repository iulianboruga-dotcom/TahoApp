# 11. Colectarea datelor de senzori și detectarea de context

Document de lucru. Descrie etapa de explorare care precede orice decizie de algoritm bazat pe accelerometru și giroscop.

Versiunea 0.1 · 30 septembrie 2026 — planul explorării (§1–§5)
Versiunea 0.2 · 28 decembrie 2026 — ce s-a implementat și ce au arătat datele (§6)

---

## 1. De ce o etapă de explorare separată

Nu știm cum arată semnătura inerțială a unui vehicul, pentru că nu am măsurat-o. Presupunerile plauzibile sunt numeroase și se contrazic între ele:

- un camion cu motor diesel de 8 litri la ralanti vibrează puternic și la frecvență joasă;
- un autoturism modern, la viteză constantă pe autostradă, aproape nu vibrează deloc;
- o motocicletă se înclină în curbe — o rotație pe axa longitudinală pe care niciun vehicul cu patru roți nu o produce;
- același telefon, în suport rigid sau aruncat în suportul de pahare, produce semnale complet diferite din aceeași sursă.

Niciuna dintre aceste afirmații nu e verificată. A scrie un clasificator înainte de a avea datele înseamnă a codifica presupuneri în locul măsurătorilor — exact eroarea care a produs perioadele fantomă din prima campanie, unde pragul de viteză fusese ales teoretic, iar zgomotul real s-a dovedit de zece ori mai mare decât se presupusese.

**Concluzie:** în această etapă se colectează, nu se decide. Datele de senzori **nu influențează** nicio tranziție de stare.

> *Decembrie 2026:* explorarea s-a încheiat, iar giroscopul influențează acum o singură decizie, ca veto — vezi §6.5.

---

## 2. Ce se colectează și în ce formă

Problema e volumul. Accelerometru și giroscop la 50 Hz, șase canale, patru octeți pe valoare, înseamnă 1,2 kB/s — circa 43 MB pentru o zi de lucru de zece ore. Pe telefon e acceptabil; ca fișier CSV de export devine inutilizabil.

Soluția e pe două niveluri.

### 2.1. Agregate permanente — 1 Hz

Pentru fiecare secundă se calculează și se stochează:

| Mărime | Motiv |
|---|---|
| RMS și varianța accelerației, pe fiecare axă | amplitudinea vibrației — distinge motor pornit de motor oprit |
| Minim și maxim pe fereastră | șocurile izolate (gropi, praguri) |
| Magnitudinea medie a vectorului de accelerație | independentă de orientarea telefonului |
| RMS-ul vitezei unghiulare, pe fiecare axă | rotațiile — virajele, și înclinarea la motocicletă |
| Numărul de eșantioane efectiv primite | Android nu garantează frecvența cerută; fără asta nu știm dacă o fereastră e validă |

Circa 15 valori pe secundă în loc de 300.

Reducerea e deliberat conservatoare: păstrează amplitudinea și dispersia, care sunt cele mai probabile purtătoare de semnal, dar **pierde conținutul de frecvență**. Dacă semnătura unui motor diesel se dovedește a fi un vârf spectral la o frecvență anume, agregatele nu-l vor arăta. De asta există al doilea nivel.

### 2.2. Episoade brute etichetate — 50 Hz, 60 de secunde

Pornite manual, dintr-un buton, cu etichetare obligatorie înainte:

- **tip vehicul:** camion / autoturism / motocicletă / altul
- **poziția telefonului:** suport rigid / suport pahare / buzunar / torpedou / pe scaun
- **starea:** oprit cu motorul stins / ralanti / oraș / drum național / autostradă

Un episod are circa 70 kB. Se pot aduna zeci fără să conteze.

**Etichetele sunt partea esențială.** Date brute neetichetate dintr-un camion și dintr-o motocicletă, amestecate, nu răspund la nicio întrebare. Cu etichete, aceleași date devin un set de comparație: aceeași stare, vehicule diferite; același vehicul, poziții diferite ale telefonului.

---

### 2.3. Volumul real și granularitatea fișierelor

Cincisprezece valori pe secundă, scrise ca text CSV, înseamnă circa 140 de octeți pe rând:

| Interval | Dimensiune |
|---|---|
| O oră | ~500 kB |
| O zi | ~12 MB |
| O săptămână | ~85 MB |

De aici rezultă granularitatea. Un fișier săptămânal de senzori ar avea 85 MB și nu s-ar putea deschide în nicio foaie de calcul. Unul orar, de jumătate de megaoctet, se încarcă instant oriunde.

Fiecare tip de date primește granularitatea care i se potrivește, din motive diferite:

| Date | Un fișier per | Motiv |
|---|---|---|
| Jurnal de evenimente, activități | săptămână | unitatea de raționament a regulamentului; `CalendarWeek` există deja în cod |
| Agregate de senzori | oră | volumul, și nevoia de bucăți mici de analizat separat |
| Episoade brute | episod | fiecare este un experiment de sine stătător, cu etichetele lui |

Numele sunt deterministe în toate cele trei cazuri — `TahoApp-senzori-2026-09-30-14.csv` pentru ora 14 a zilei respective. Același interval produce mereu același nume, deci un export repetat suprascrie fișierul în loc să adauge încă unul cu conținut suprapus.

Episoadele brute își poartă etichetele în nume, ca să poată fi comparate direct, fără filtrare: `TahoApp-brut-2026-09-30-142305-camion-suport-autostrada.csv`.

### 2.4. Colectarea continuă

Agregatele se colectează tot timpul cât rulează serviciul, inclusiv în staționare îndelungată. Costul este cei ~12 MB pe zi de mai sus, indiferent dacă vehiculul se mișcă sau nu.

Alternativa — colectare doar în mișcare — ar reduce volumul, dar ar face imposibile exact întrebările 1 și 5 din secțiunea următoare, care se pot răspunde numai cu date din staționare. Reducerea volumului prin eliminarea tocmai a datelor care poartă răspunsul ar fi o economie făcută în paguba scopului.

---

## 3. Ce întrebări trebuie să poată răspunde datele

Formulate înainte de colectare, ca să nu ajustăm întrebarea la ce am găsit:

1. Se distinge **motor pornit de motor oprit**, cu vehiculul staționar? Dacă da, asta singură rezolvă problema fantomelor din parcare, fără Activity Recognition.
2. Semnătura diferă suficient între **camion și autoturism** încât să fie nevoie de praguri separate?
3. Produce **motocicleta** o semnătură de rotație distinctă la viraj?
4. Cât de mult schimbă **poziția telefonului** rezultatul? Dacă schimbă mai mult decât tipul vehiculului, clasificarea pe tip de vehicul nu are sens.
5. Se poate distinge **staționarea în trafic** de **oprirea cu motorul stins**? Regulamentul le tratează diferit; GPS-ul nu le poate deosebi.

Întrebarea 5 e cea mai valoroasă. E singurul lucru din listă pe care GPS-ul nu îl poate face în principiu, nu doar în practică.

---

## 4. Activity Recognition — veto, nu poartă

Separat de explorare, se introduce acum starea de la Activity Recognition API, dar într-un rol restrâns.

### 4.1. Formularea abandonată

Documentul 02, versiunea inițială, prevedea:

```
PORNIRE:  IN_VEHICLE cu confidence > 75  ȘI  viteză > 5 km/h timp de 60 s
```

Problema: `IN_VEHICLE` are o latență de ordinul unui minut, nespecificată de Google și variabilă în funcție de dispozitiv și de poziția telefonului. Într-o condiție `ȘI`, latența se adaugă la timpul de confirmare, iar o defecțiune a serviciului Google ar împiedica înregistrarea condusului real. Sursa auxiliară ar putea astfel bloca funcția principală.

### 4.2. Formularea adoptată

```
Un eșantion peste pragul de viteză nu deschide o perioadă de condus
cât timp ultima stare cunoscută este STILL și este recentă.
```

Trei proprietăți care contează:

**Absența informației nu blochează nimic.** Dacă Activity Recognition nu răspunde, dacă permisiunea e refuzată, sau dacă ultima stare e prea veche, comportamentul e identic cu cel actual. Sursa auxiliară poate doar să suprime zgomot, niciodată să împiedice înregistrarea.

**Latența nu costă.** `STILL` la telefonul staționar e stabil ore întregi — nu e o tranziție așteptată, e o stare deja stabilită. Iar la plecarea reală, cele 60 de secunde de confirmare existente rulează în paralel cu latența API-ului, nu după ea.

**Momentele rămân ale condiției.** `ActivityTransitionEvent` raportează momentul *detecției*, nu al producerii. Scrierea lui directă în jurnal ar reintroduce exact eroarea de întârziere eliminată peste tot în arhitectură. Starea se păstrează ca un câmp de context care modulează decizia; nu devine niciodată sursă de momente.

### 4.3. Limitarea care rămâne

Activity Recognition nu distinge șoferul de pasager, la fel ca GPS-ul. Comutarea manuală rămâne singura corecție pentru acest caz și trebuie să rămână întotdeauna disponibilă.

---

## 5. Criteriul de oprire

Explorarea se încheie când există episoade etichetate din cel puțin două tipuri de vehicul și cel puțin două poziții ale telefonului, plus o săptămână de agregate continue. Abia atunci se decide dacă un algoritm inerțial se justifică.

Rezultatul acceptabil include și concluzia negativă. Dacă datele arată că semnătura inerțială nu adaugă nimic peste filtrul de persistență care funcționează deja, asta se consemnează și se oprește — o măsurătoare care infirmă o ipoteză nu este o etapă eșuată.

---

## 6. Stadiul la 28.12.2026

### 6.1. Ce s-a implementat, față de plan

| Plan (§2) | Implementat | De ce diferă |
|---|---|---|
| Agregate pe secundă | ca în plan, tabelul `sensor_seconds`, 15 coloane (`SensorWindow`, `SensorCollector`, ~50 Hz) | — |
| Un fișier de agregate pe **oră** | un fișier pe **zi** (`TahoApp-senzori-zi-…csv`, ~10 MB) | toate celelalte fișiere voluminoase sunt pe zi; un singur fișier de deschis pentru o zi de analiză |
| Episoade brute de 60 s la 50 Hz, cu etichete fixe | înregistrări de **1 s – 30 min**, la **frecvența maximă** a telefonului (de obicei 200–500 Hz), cu etichetă liberă (propuse: `600`, `125`, `Ralanti camion`, `Autostrada`) — `RawRecorder` | turația motorului e la 25–400 Hz: la 50 Hz s-ar fi „pliat” peste frecvențe false; o jumătate de oră prinde plecarea de acasă, motocicleta și camionul într-un singur fișier |
| Activity Recognition ca veto (§4.2) | **scos din plan** (28.12.2026); rolul de veto îl are giroscopul (§6.5) | giroscopul spune direct „telefonul e nemișcat”, fără latență, fără serviciu Google, cu date pe care le avem deja; pentru pauză față de muncă nu ajută nici unul, nici altul (docs/08 §5.2) |

Formatele: [docs/10 §6](10-Parametrii-sistemului.md).

### 6.2. Datele

- Agregate continue 21–24.12 și 27.12 (camion IVECO, motocicletă Honda Hornet 600, motocicletă de 125 cm³), cu adevărul de pe bonurile tahografului ([docs/12](12-Validarea-pe-date-reale.md)).
- Telefonul: în camion, fix, ușor înclinat (gravitația pe axa z); pe motocicletă, vertical, în ghiozdan (gravitația pe axa y).

Criteriul de oprire din §5 (două tipuri de vehicul, două poziții ale telefonului, o săptămână de agregate) este îndeplinit.

### 6.3. Răspunsurile la întrebările din §3

**1. Motor pornit / oprit, cu vehiculul pe loc — da, din giroscop.** Rotația, în °/s:

| Stare | Rotație |
|---|---|
| Telefon pe masă / motor oprit | ~0,05 |
| Camion la ralanti, pe loc | ~0,8–1, linie foarte netedă (vibrația motorului) |
| Camion în mers | 1–4, „zimțat”, cu vârfuri la viraje și manevre |
| Motocicletă în mers | 10–15, vârfuri peste 100 |

**2. Camion față de autoturism** — fără date cu autoturism.

**3. Motocicleta — da, se recunoaște sigur.** La aceeași viteză, giroscopul arată de 5–13 ori mai multă rotație decât în camion; un singur prag de 0,1 rad/s (~6 °/s) separă 99% din minutele cu motocicleta de 97% din cele cu camionul. Accelerometrul „zgâlțâie” de 2–4 ori mai mult. Cele două motociclete nu se deosebesc prin giroscop (mișcarea ghiozdanului domină), ci prin GPS: peste 70 km/h, 125 abia mai accelerează (0,6–0,85 m/s²), 600 trage la fel ca la 50 km/h (~4 m/s²); la viteză mică, monocilindrul de 125 vibrează de două ori mai mult.

**4. Poziția telefonului** — schimbă orientarea, deci axele pe care apare gravitația, dar nu ordinea de mărime a rotației. Nu s-a testat sistematic (ex. buzunar față de suport, în același vehicul).

**5. Staționare în trafic / motor oprit — da**, prin aceeași semnătură de ralanti de la întrebarea 1. Este exact ce GPS-ul nu poate face.

### 6.4. Constatări în plus

- **Ușa trântită:** un șoc în accelerometru (magnitudinea sare cu 5–12 m/s²) fără rotație în giroscop. Pe 24.12 apar imediat după oprirea motorului (08:47) și înainte de pornirea lui (09:12, 09:14). Ar fi un semnal bun pentru „a urcat / a coborât”.
- **Vântul pe cabina parcată** nu se vede în agregate: 0,053 °/s în mediană, față de 0,050 acasă.
- **Accelerația înainte/înapoi se poate reconstrui** din agregate. Media cu semn se pierde, dar mărimea ei pe fiecare axă se calculează exact: √(RMS² − varianță). Cu gravitația luată din cele 535 de opriri și panta corectată din altitudinea GPS, potrivirea cu accelerația din GPS ajunge la corelație 0,69, eroare tipică 0,11 m/s²; accelerările și frânările mari (±2–4 m/s²) ies cu valoarea corectă. Limita e semnul pierdut pe axa cu gravitație mică — de aici recomandarea de a salva și media cu semn (3 coloane).
- **GPS-ul raportează viteza cu ~1 s întârziere** față de senzori.
- **Golurile de GPS se pot umple din senzori:** în golul din 23.12, rotația în jurul verticalei plus zgâlțâitul, netezite pe 5 minute, au recuperat 213 din 299 de minute de condus, cu 11 false. Pe zilele cu GPS bun aceeași regulă ar da însă ~136 de minute false (ralanti, telefonul manevrat) — deci numai ca completare a golurilor, nu ca detector principal. Neimplementat.

### 6.5. Decizia: giroscopul ca veto

`MinuteTracker` primește rotația pe secundă; un minut cu cel puțin 30 de secunde de giroscop, dintre care cel mult o zecime peste 0,2 °/s, **nu poate fi condus**, orice ar spune GPS-ul. Este formularea din §4.2 („absența informației nu blochează nimic; sursa auxiliară poate doar să suprime zgomot”), cu altă sursă: fără giroscop, decizia rămâne doar pe GPS. Pe 1.155 de minute de condus detectate în 21–27.12, regula elimină exact cele 3 false și niciunul real ([docs/12 §4.4](12-Validarea-pe-date-reale.md)).

### 6.6. Ce urmează

1. Media cu semn pe fiecare axă în agregate (3 coloane) — accelerația înainte/înapoi exactă.
2. Înregistrări brute etichetate (camion la ralanti, autostradă, 125, 600) — spectrul, turația, treptele de viteză.
3. Completarea golurilor de GPS din senzori, după ce se lămurește cauza golurilor.
4. Motocicleta recunoscută automat din giroscop și exclusă din condusul pentru tahograf.

### 6.7. Primele înregistrări brute (28–29.12.2026)

Zece înregistrări de 30 s – 17 min, la **500 Hz** pe ambii senzori (telefonul: Samsung S22+, cu permisiunea de frecvență mare). Spectrogramele sunt în `tahoapp_downloads/spectrograme/`.

| Înregistrare | Ce se vede |
|---|---|
| Camion la ralanti | linii nete la **27,5 Hz** și armonicele 55, 82, 110 Hz: aprinderile unui motor cu 6 cilindri la ~550 rpm (27,5 Hz = rpm/60 × 3) |
| Ralanti cu agregatul frigorific pornit | aceleași linii plus vârfuri la 133 și 216 Hz — compresorul |
| Camion gol / încărcat, cap tractor, autostradă | liniile motorului se văd mai slab, urcând și coborând cu turația (55–130 Hz); peste ele, zgomotul de rulare |
| Hornet 600, telefonul în buzunar | curbe de armonici care urcă și coboară repede, 80–200 Hz: turația motorului în 4 cilindri (2 aprinderi pe rotație), până la ~6.000 rpm; la final, telefonul pus în camion arată ralantiul la 27 Hz, apoi ralantiul ridicat la ~50 Hz |
| Muzică cu bass | vârfuri fără legătură cu motorul (13, 33, 66, 133 Hz) — o sursă de confuzie de reținut |

**Concluzie:** motorul pornit, cu vehiculul pe loc, se recunoaște sigur după linia de 25–30 Hz și armonicele ei, mai precis decât după rotația medie; turația se poate urmări din spectru. Detectarea în aplicație ar cere analiza spectrului pe telefon (o transformată Fourier pe secundă), nu salvarea datelor brute.

