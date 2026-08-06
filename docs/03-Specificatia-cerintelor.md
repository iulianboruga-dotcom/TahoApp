# Specificația cerințelor software

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Autor:** Boruga Iulian Constantin
**Etapa:** Săptămâna 1, ziua 3 — analiza cerințelor
**Data:** 03.07.2026

---

## 1. Introducere

### 1.1. Scopul documentului

Documentul stabilește cerințele funcționale și nefuncționale ale sistemului TahoApp, pe baza analizei Regulamentului (CE) 561/2006 (ziua 1) și a soluțiilor existente pe piață (ziua 2). Cerințele sunt formulate astfel încât fiecare să poată fi verificată printr-un test.

### 1.2. Descrierea generală a sistemului

TahoApp monitorizează automat timpul de conducere al unui șofer, folosind senzorii telefonului mobil, calculează conformitatea cu limitele impuse de Regulamentul (CE) 561/2006 și avertizează șoferul înainte de atingerea acestora. Datele sunt sincronizate cu un server găzduit pe Microsoft Azure și pot fi consultate printr-o interfață web de către un dispecer.

### 1.3. Actorii sistemului

| Actor | Descriere | Interacțiune |
|---|---|---|
| **Șofer** | Utilizatorul principal; conduce vehiculul | Aplicația mobilă Android |
| **Dispecer** | Coordonează mai mulți șoferi | Interfața web |
| **Sistemul de operare Android** | Furnizează datele de la senzori | GPS, Activity Recognition |

---

## 2. Cerințe funcționale

### 2.1. Modulul de detectare a activității

| Cod | Cerință | Prioritate |
|---|---|---|
| **CF1** | Sistemul detectează automat începerea conducerii, pe baza combinării datelor GPS (viteză peste 5 km/h menținută 60 s) cu starea `IN_VEHICLE` din Activity Recognition API | Obligatorie |
| **CF2** | Sistemul detectează automat oprirea conducerii, când viteza scade sub 5 km/h pentru minimum 5 minute consecutive | Obligatorie |
| **CF3** | Utilizatorul poate porni și opri manual înregistrarea în orice moment, indiferent de starea detectată automat | Obligatorie |
| **CF4** | Utilizatorul poate selecta manual starea curentă dintre `DRIVING`, `WORK`, `AVAILABILITY` și `REST` | Obligatorie |
| **CF5** | Sistemul continuă înregistrarea când aplicația este în fundal sau ecranul este stins | Obligatorie |

### 2.2. Modulul de calcul al conformității

| Cod | Cerință | Prioritate |
|---|---|---|
| **CF6** | Sistemul calculează timpul de condus continuu, acumulat de la ultima pauză validă (45 min, sau 15 min urmate de 30 min) | Obligatorie |
| **CF7** | Sistemul calculează timpul de condus zilnic, acumulat de la ultimul repaus zilnic — nu de la miezul nopții | Obligatorie |
| **CF8** | Sistemul calculează timpul de condus săptămânal, pe săptămâna calendaristică (luni 00:00 – duminică 24:00) | Obligatorie |
| **CF9** | Sistemul calculează timpul de condus pe două săptămâni calendaristice consecutive | Obligatorie |
| **CF10** | Sistemul permite extinderea zilei de condus la 10 ore de cel mult două ori pe săptămâna calendaristică și contorizează extinderile folosite | Obligatorie |
| **CF11** | Sistemul contorizează repausurile zilnice reduse (sub 11 h, minimum 9 h), maximum 3 între două repausuri săptămânale | Opțională |
| **CF12** | Sistemul înregistrează o încălcare atunci când o limită este depășită, cu tipul, momentul și valoarea depășirii | Obligatorie |

### 2.3. Modulul de notificare

| Cod | Cerință | Prioritate |
|---|---|---|
| **CF13** | Sistemul notifică șoferul cu 30 și cu 15 minute înainte de atingerea limitei de condus continuu de 4h30 | Obligatorie |
| **CF14** | Sistemul notifică șoferul cu 60 și cu 30 de minute înainte de atingerea limitei zilnice de condus | Obligatorie |
| **CF15** | Sistemul notifică șoferul când pauza obligatorie de 45 de minute a fost îndeplinită | Obligatorie |
| **CF16** | Sistemul emite o alertă distinctă la depășirea oricărei limite | Obligatorie |
| **CF17** | Notificările se emit local, pe dispozitiv, fără a necesita conexiune la internet | Obligatorie |

### 2.4. Interfața aplicației mobile

| Cod | Cerință | Prioritate |
|---|---|---|
| **CF18** | Ecranul principal afișează simultan: timpul de condus continuu, zilnic, săptămânal și bisăptămânal, împreună cu timpul rămas pentru fiecare | Obligatorie |
| **CF19** | Ecranul principal afișează timpul rămas până la pauza obligatorie, sub formă de numărătoare inversă | Obligatorie |
| **CF20** | Utilizatorul poate consulta istoricul activităților pe zile, cu detalierea sesiunilor | Obligatorie |
| **CF21** | Utilizatorul poate vizualiza lista încălcărilor înregistrate | Opțională |

### 2.5. Sincronizarea și componenta server

| Cod | Cerință | Prioritate |
|---|---|---|
| **CF22** | Aplicația transmite sesiunile înregistrate către server, grupat, la revenirea conexiunii la internet | Obligatorie |
| **CF23** | Serverul recalculează agregatele zilnice și săptămânale pentru fiecare șofer | Obligatorie |
| **CF24** | Accesul la aplicație și la interfața web se face pe bază de autentificare cu utilizator și parolă | Obligatorie |
| **CF25** | Dispecerul vizualizează lista șoferilor, cu starea curentă și timpul condus în ziua respectivă | Obligatorie |
| **CF26** | Dispecerul poate consulta istoricul și încălcările unui șofer selectat | Obligatorie |
| **CF27** | Dispecerul poate exporta datele unei perioade în format CSV | Opțională |

### 2.6. Inițializarea istoricului la prima utilizare

Limitele săptămânală (CF8) și bisăptămânală (CF9) se calculează pe perioade care încep înaintea momentului instalării aplicației. Un șofer care instalează aplicația miercuri nu are înregistrate lunea și marțea, iar despre săptămâna precedentă aplicația nu știe nimic. În consecință, primele două săptămâni de utilizare ar produce contoare subevaluate — exact în situația în care avertizarea este cea mai necesară.

Un tahograf digital nu are această problemă, deoarece cardul de șofer păstrează istoricul ultimelor 28 de zile.

| Cod | Cerință | Prioritate |
|---|---|---|
| **CF28** | La prima pornire, aplicația întreabă utilizatorul dacă dorește să introducă orele conduse anterior instalării. Întrebarea admite un răspuns negativ, caz în care aplicația pornește cu contoarele la zero | Obligatorie |
| **CF29** | Dacă utilizatorul acceptă, aplicația solicită numărul de ore conduse în săptămâna calendaristică curentă și în cea precedentă | Obligatorie |
| **CF30** | Valorile introduse manual sunt incluse în calculul limitelor săptămânală și bisăptămânală, dar sunt marcate distinct față de timpul măsurat automat | Obligatorie |
| **CF31** | Atât timp cât istoricul este incomplet — istoric neintrodus și mai puțin de două săptămâni calendaristice de la instalare — aplicația afișează un avertisment că limitele săptămânală și bisăptămânală sunt orientative | Obligatorie |
| **CF32** | Utilizatorul poate introduce sau corecta ulterior orele anterioare, din ecranul de setări | Opțională |

---

## 3. Cerințe nefuncționale

| Cod | Categorie | Cerință | Criteriu de verificare |
|---|---|---|---|
| **CN1** | Autonomie | Consumul suplimentar de baterie în timpul monitorizării nu depășește 8% pe oră | Măsurare pe parcursul a 3 ore de conducere continuă |
| **CN2** | Disponibilitate | Toate calculele de conformitate se execută local; aplicația este complet funcțională fără conexiune la internet | Testare cu modul avion activat |
| **CN3** | Persistență | Datele nu se pierd la închiderea forțată a aplicației sau la repornirea dispozitivului | Închidere forțată în timpul unei sesiuni, urmată de verificarea istoricului |
| **CN4** | Performanță | Recalcularea completă a stării de conformitate durează sub 100 ms | Test de performanță pe un set de 1000 de activități |
| **CN5** | Sincronizare | Datele ajung pe server în maximum 60 de secunde de la revenirea conexiunii | Testare cu întrerupere și restabilire a rețelei |
| **CN6** | Precizie | Momentul detectat al începerii conducerii nu diferă cu mai mult de 90 de secunde față de momentul real | Comparație cu marcaje de timp înregistrate manual |
| **CN7** | Securitate | Parolele sunt stocate exclusiv sub formă de amprentă criptografică; comunicarea cu serverul se realizează prin HTTPS | Inspecția bazei de date și a traficului |
| **CN8** | Compatibilitate | Aplicația funcționează pe Android 10 (API 29) și versiuni ulterioare | Testare pe emulator, API 29 și API 34 |
| **CN9** | Corectitudine | Motorul de reguli este acoperit de teste unitare în proporție de minimum 80% | Raport de acoperire a codului |

---

## 4. Scenarii de test

Scenariile sunt formulate în notația *dat fiind / când / atunci*, pentru a putea fi transpuse direct în teste automate.

### ST1 — Înregistrarea unei sesiuni de conducere

> **Dat fiind** că aplicația este pornită și șoferul se află în starea `REST`,
> **când** vehiculul se deplasează cu peste 5 km/h timp de 10 minute,
> **atunci** o sesiune de tip `DRIVING` cu durata de aproximativ 10 minute apare în istoric.

### ST2 — Avertizarea înaintea pauzei obligatorii

> **Dat fiind** că șoferul a condus neîntrerupt 4 ore,
> **când** se atinge acest prag,
> **atunci** sistemul emite o notificare care anunță că mai sunt disponibile 30 de minute de conducere.

### ST3 — Pauza insuficientă nu resetează contorul

> **Dat fiind** că șoferul a condus 4 ore și a oprit vehiculul 20 de minute,
> **când** reia conducerea,
> **atunci** contorul de condus continuu pornește de la 4 ore, nu de la zero.

### ST4 — Pauza fracționată validă

> **Dat fiind** că șoferul a efectuat o pauză de 15 minute, a condus în continuare, apoi a efectuat o pauză de 30 de minute,
> **când** se evaluează conformitatea,
> **atunci** pauza obligatorie este considerată îndeplinită, iar contorul de condus continuu este resetat.

### ST5 — Pauza fracționată în ordine inversă este invalidă

> **Dat fiind** că șoferul a efectuat o pauză de 30 de minute, apoi una de 15 minute,
> **când** se evaluează conformitatea,
> **atunci** pauza obligatorie **nu** este considerată îndeplinită.

### ST6 — Limita săptămânală se calculează calendaristic

> **Dat fiind** că șoferul a condus 50 de ore în cursul unei săptămâni,
> **când** începe ziua de luni a săptămânii următoare,
> **atunci** contorul săptămânal se resetează la zero, indiferent de repausul efectuat.

### ST7 — Extinderea zilei la 10 ore

> **Dat fiind** că șoferul a folosit deja două zile de conducere de 10 ore în săptămâna curentă,
> **când** conduce a treia zi,
> **atunci** limita zilnică aplicată este de 9 ore.

### ST8 — Funcționarea fără conexiune

> **Dat fiind** că dispozitivul nu are conexiune la internet,
> **când** șoferul conduce o oră,
> **atunci** sesiunea este înregistrată local, contoarele se actualizează corect, iar la restabilirea conexiunii datele ajung pe server.

### ST9 — Persistența la închidere forțată

> **Dat fiind** că o sesiune de conducere este în desfășurare,
> **când** aplicația este închisă forțat și repornită,
> **atunci** sesiunea este regăsită, iar monitorizarea continuă.

### ST10 — Limita bisăptămânală este mai restrictivă decât cea săptămânală

> **Dat fiind** că șoferul a condus 40 de ore în săptămâna precedentă,
> **când** se calculează timpul disponibil în săptămâna curentă,
> **atunci** limita afișată este de 50 de ore (90 − 40), nu de 56 de ore.

### ST11 — Refuzul introducerii istoricului

> **Dat fiind** că aplicația este pornită pentru prima dată,
> **când** utilizatorul refuză introducerea orelor anterioare,
> **atunci** aplicația pornește cu contoarele la zero și afișează avertismentul privind caracterul orientativ al limitelor săptămânale.

### ST12 — Corecția manuală

> **Dat fiind** că sistemul a detectat automat starea `DRIVING`, dar utilizatorul este pasager,
> **când** utilizatorul oprește manual înregistrarea,
> **atunci** sesiunea se încheie și nu se mai acumulează timp de conducere.

---

## 5. Trasabilitatea cerințelor

| Cerință | Sursa | Verificată prin |
|---|---|---|
| CF1, CF2 | Analiza senzorilor (ziua 2, §4) | ST1, CN6 |
| CF6 | Regulamentul 561/2006, art. 7 | ST2, ST3, ST4, ST5 |
| CF7 | Regulamentul 561/2006, art. 4(k), art. 6(1) | ST7 |
| CF8, CF9 | Regulamentul 561/2006, art. 4(i), art. 6(2)–(3) | ST6 |
| CF10 | Regulamentul 561/2006, art. 6(1) | ST7 |
| CF13–CF16 | Analiza comparativă (ziua 2, §3.1) | ST2 |
| CN2, CN3 | Arhitectura offline-first | ST8, ST9 |
| CF3, CF4 | Limitarea Activity Recognition (ziua 2, §4.2) | ST12 |
| CF28–CF32 | Regulamentul 561/2006, art. 6(3) — limita se aplică unor perioade anterioare instalării | ST10, ST11 |

---

## 6. Delimitări

Următoarele funcționalități **nu** fac obiectul acestei versiuni:

- conectarea directă la tahograful digital al vehiculului, care necesită un kit de dezvoltare licențiat de producător și un card de societate;
- citirea datelor prin adaptor OBD-II Bluetooth (prevăzută ca extensie ulterioară; arhitectura o permite prin interfața `VehicleDataSource`);
- regimul de conducere în echipaj (doi șoferi);
- importul fișierelor `.ddd` provenite de la cardul de șofer;
- calculul compensațiilor datorate pentru repausurile săptămânale reduse.
