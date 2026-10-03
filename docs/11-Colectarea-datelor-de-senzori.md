# 11. Colectarea datelor de senzori și detectarea de context

Document de lucru. Descrie etapa de explorare care precede orice decizie de algoritm bazat pe accelerometru și giroscop.

Versiunea 0.1 · 30 septembrie 2026

---

## 1. De ce o etapă de explorare separată

Nu știm cum arată semnătura inerțială a unui vehicul, pentru că nu am măsurat-o. Presupunerile plauzibile sunt numeroase și se contrazic între ele:

- un camion cu motor diesel de 8 litri la ralanti vibrează puternic și la frecvență joasă;
- un autoturism modern, la viteză constantă pe autostradă, aproape nu vibrează deloc;
- o motocicletă se înclină în curbe — o rotație pe axa longitudinală pe care niciun vehicul cu patru roți nu o produce;
- același telefon, în suport rigid sau aruncat în suportul de pahare, produce semnale complet diferite din aceeași sursă.

Niciuna dintre aceste afirmații nu e verificată. A scrie un clasificator înainte de a avea datele înseamnă a codifica presupuneri în locul măsurătorilor — exact eroarea care a produs perioadele fantomă din prima campanie, unde pragul de viteză fusese ales teoretic, iar zgomotul real s-a dovedit de zece ori mai mare decât se presupusese.

**Concluzie:** în această etapă se colectează, nu se decide. Datele de senzori **nu influențează** nicio tranziție de stare.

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
