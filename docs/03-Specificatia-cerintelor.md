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
| **CF1** | Sistemul detectează automat începerea conducerii din datele GPS, minut cu minut, ca tahograful: un minut e condus dacă are viteză peste 3 km/h și o deplasare de cel puțin 40 m, sau o deplasare de peste 80 m; un minut în care giroscopul arată telefonul nemișcat nu poate fi condus. *(Revizuită 12.2026: formularea inițială — 5 km/h timp de 60 s, combinat cu `IN_VEHICLE` din Activity Recognition API — a fost înlocuită după comparația cu tahograful; Activity Recognition a fost scos din plan pe 28.12.2026. Motivele: docs/08 §5.2, docs/10 §2, docs/11 §6, docs/12.)* | Obligatorie |
| **CF2** | Sistemul detectează automat oprirea conducerii: primul minut fără mișcare închide perioada, ca la tahograf. *(Revizuită 12.2026: formularea inițială cerea 5 minute sub 5 km/h; opririle scurte erau astfel numărate drept condus.)* | Obligatorie |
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
| **CF20** | Utilizatorul poate consulta istoricul activităților pe zile, cu detalierea perioadelor și cu indicarea vizuală a sursei fiecăreia: detectată automat sau introdusă manual | Obligatorie |
| **CF21** | Utilizatorul poate vizualiza lista încălcărilor înregistrate | Opțională |

### 2.5. Sincronizarea și componenta server

| Cod | Cerință | Prioritate |
|---|---|---|
| **CF22** | Aplicația transmite evenimentele înregistrate către server, grupat, la revenirea conexiunii la internet | Obligatorie |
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
| **CF32** | Utilizatorul poate introduce ulterior orele anterioare, dacă a refuzat la prima pornire | Opțională |

### 2.7. Integritatea datelor și drepturile de acces

Un aparat de evidență a timpului de muncă își pierde orice valoare dacă persoana evaluată își poate modifica propriile înregistrări. Cerințele următoare stabilesc separarea drepturilor.

| Cod | Cerință | Prioritate |
|---|---|---|
| **CF33** | Aplicația mobilă poate doar **adăuga** înregistrări. Nu dispune de nicio funcție de modificare sau ștergere a datelor înregistrate | Obligatorie |
| **CF34** | Serverul respinge, cu cod `403`, orice cerere de modificare sau ștergere provenită de la un cont cu rol de șofer, indiferent de conținutul cererii | Obligatorie |
| **CF35** | Dispecerul poate corecta o înregistrare din interfața web. Corecția se înregistrează ca element nou, care indică înregistrarea corectată, autorul și motivul; înregistrarea originală rămâne neschimbată și vizibilă | Obligatorie |
| **CF36** | Istoricul complet, incluzând atât valorile originale cât și corecțiile, poate fi consultat din interfața web | Obligatorie |
| **CF37** | Sistemul detectează și semnalează neconcordanțele de marcaj temporal care indică o modificare a ceasului dispozitivului. Înregistrările afectate se marchează, nu se elimină | Opțională |

### 2.8. Tura de lucru: șofer, vehicul și kilometraj

Un tahograf digital este montat în vehicul: vehiculul este fix, iar șoferii se schimbă prin introducerea cardului. O aplicație instalată pe telefon funcționează invers: telefonul aparține șoferului, iar vehiculul se schimbă.

Ambele situații sunt reale și nu se exclud. Sistemul le tratează unitar prin noțiunea de **tură de lucru**, care asociază un șofer, un vehicul și kilometrajul de la începutul turei. Diferența dintre cele două moduri de utilizare se reduce la un singur reglaj: care dintre cele două entități este reținută implicit și care este solicitată la fiecare tură.

La pornirea monitorizării, cardul de tahograf real cere confirmarea kilometrajului. Aceeași informație are aici o funcție suplimentară: comparată cu distanța măsurată prin GPS, permite detectarea perioadelor în care aplicația nu a înregistrat — telefon descărcat, serviciu oprit de sistem, șofer care a uitat să pornească aplicația.

| Cod | Cerință | Prioritate |
|---|---|---|
| **CF38** | O tură de lucru asociază un șofer, un vehicul și kilometrajul înregistrat la începutul ei. Tura se consemnează ca eveniment și nu poate fi modificată ulterior din aplicație | Obligatorie |
| **CF39** | La pornirea monitorizării, aplicația solicită selectarea vehiculului dintr-o listă, identificat prin numărul de înmatriculare | Obligatorie |
| **CF40** | Aplicația solicită introducerea kilometrajului la începutul turei și la încheierea ei | Obligatorie |
| **CF41** | Modul de utilizare este configurabil: **dispozitiv personal** — șoferul este reținut, vehiculul se solicită la fiecare tură; **dispozitiv montat în vehicul** — vehiculul este reținut, șoferul se solicită la fiecare tură | Obligatorie |
| **CF42** | Lista vehiculelor este administrată de dispecer din interfața web și se sincronizează pe dispozitive. Un vehicul are cel puțin număr de înmatriculare și tip (autoturism sau camion) | Obligatorie |
| **CF43** | Sistemul compară distanța rezultată din kilometraj cu distanța măsurată prin GPS. O diferență peste un prag configurabil se semnalează ca posibilă perioadă neînregistrată | Opțională |
| **CF44** | Dacă șoferul introduce un kilometraj mai mic decât cel de la tura precedentă pe același vehicul, aplicația avertizează și cere confirmare, dar nu blochează introducerea | Opțională |

### 2.9. Degradarea controlată

Cerințele următoare stabilesc comportamentul atunci când o resursă externă lipsește. Ele au apărut la verificarea trasabilității (documentul 08, §2.2), unde s-a constatat că unele cerințe formulate izolat se contrazic atunci când sunt puse împreună.

| Cod | Cerință | Prioritate |
|---|---|---|
| **CF45** | Autentificarea condiționează **sincronizarea**, nu **înregistrarea**. Aplicația continuă să înregistreze și să calculeze limitele oricât timp, chiar dacă tokenul a expirat sau nu există conexiune; datele se acumulează local și se transmit la reautentificare | Obligatorie |
| **CF46** | Dacă permisiunea de notificare lipsește, aplicația afișează un avertisment permanent în ecranul principal și prezintă alertele în interfață, ca soluție de rezervă | Obligatorie |
| **CF47** | Perioadele suprapuse provenite de la dispozitive diferite ale aceluiași șofer se semnalează dispecerului, dar nu se resping și nu se șterg | Opțională |

> **Motivul cerinței CF45.** Cerința CF24 impune autentificare, iar CN2 impune funcționare fără internet. Un șofer aflat de trei zile în afara acoperirii ar rămâne fără avertizarea de pauză exact când are mai multă nevoie de ea, dacă expirarea tokenului ar bloca înregistrarea. Fără această precizare, implementarea ar alege aproape sigur varianta greșită.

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

### ST13 — Aplicația nu poate modifica înregistrări

> **Dat fiind** un cont cu rol de șofer,
> **când** se transmite serverului o cerere de modificare sau de ștergere a unei înregistrări, ocolind interfața aplicației,
> **atunci** serverul răspunde cu `403` și nu modifică nimic.

### ST14 — Corecția păstrează originalul

> **Dat fiind** o înregistrare eronată, corectată de dispecer din interfața web,
> **când** se consultă istoricul complet,
> **atunci** sunt vizibile atât valoarea originală, cât și corecția, împreună cu autorul și motivul ei.

### ST15 — Modul „dispozitiv personal"

> **Dat fiind** că aplicația este configurată ca dispozitiv personal, iar șoferul a folosit ieri camionul TM 01 ABC,
> **când** pornește o tură nouă,
> **atunci** identitatea șoferului este preluată automat, iar aplicația cere selectarea vehiculului și kilometrajul.

### ST16 — Modul „dispozitiv montat în vehicul"

> **Dat fiind** că aplicația este configurată ca dispozitiv montat în vehicul,
> **când** pornește o tură nouă,
> **atunci** vehiculul este preluat automat, iar aplicația cere identificarea șoferului și kilometrajul.

### ST17 — Detectarea perioadei neînregistrate

> **Dat fiind** că la încheierea turei precedente kilometrajul era 240.000, iar la începutul celei curente este 240.180,
> **când** GPS-ul a înregistrat între timp doar 20 km,
> **atunci** sistemul semnalează o diferență de 160 km ca posibilă perioadă neînregistrată.

### ST18 — Înregistrarea continuă fără autentificare validă

> **Dat fiind** că tokenul de acces a expirat și dispozitivul nu are conexiune de trei zile,
> **când** șoferul conduce,
> **atunci** perioadele se înregistrează normal, limitele se calculează, avertizările se emit, iar datele se transmit abia la restabilirea conexiunii și reautentificare.

---

## 5. Trasabilitatea cerințelor

Fiecare cerință este legată de sursa care o impune și de modul în care se verifică. Cerințele fără scenariu de test propriu sunt verificate prin teste unitare sau prin inspecție directă a implementării.

| Cerință | Sursa | Verificată prin |
|---|---|---|
| CF1, CF2 | Analiza senzorilor (ziua 2, §4) | ST1, CN6 |
| CF3, CF4 | Limitarea Activity Recognition (ziua 2, §4.2) | ST12 |
| CF5 | Restricțiile Android privind execuția în fundal | ST9 |
| CF6 | Regulamentul 561/2006, art. 7 | ST2, ST3, ST4, ST5 |
| CF7 | Regulamentul 561/2006, art. 4(k), art. 6(1) | ST7 |
| CF8, CF9 | Regulamentul 561/2006, art. 4(i), art. 6(2)–(3) | ST6 |
| CF10 | Regulamentul 561/2006, art. 6(1) | ST7 |
| CF11 | Regulamentul 561/2006, art. 8(4) | teste unitare `RestAnalyzer` |
| CF12 | Regulamentul 561/2006, art. 6–8 | teste unitare `RuleEngine561` |
| CF13–CF16 | Analiza comparativă (ziua 2, §3.1) | ST2 |
| CF17 | CN2 — funcționarea fără internet | ST8 |
| CF18, CF19 | Analiza comparativă (ziua 2, §3.1) — setul de contoare afișate | inspecție a interfeței |
| CF20, CF21 | Practica tahografului: istoricul trebuie consultabil | inspecție a interfeței |
| CF22 | Arhitectura, DA-2 — sincronizare în loturi | ST8 |
| CF23 | Arhitectura, DA-1 — serverul recalculează independent | comparație cu rezultatul local |
| CF24 | CN7 — securitate | inspecție, testare a API-ului |
| CF25, CF26 | Nevoia dispecerului de a coordona mai mulți șoferi | inspecție a interfeței web |
| CF27 | Cerere de export pentru evidența firmei | inspecție a fișierului generat |
| CF28–CF32 | Regulamentul 561/2006, art. 6(3) — limita se aplică unor perioade anterioare instalării | ST10, ST11 |
| CF33–CF37 | Principiul tahografului: înregistrările nu pot fi rescrise de cel evaluat | ST13, ST14 |
| CF38–CF44 | Practica tahografului real: confirmarea kilometrajului la schimbarea cardului | ST15, ST16, ST17 |
| CF45–CF47 | Verificarea trasabilității (documentul 08, §2.2) — cerințe care se contrazic la compunere | ST18 |

---

## 6. Delimitări

Următoarele funcționalități **nu** fac obiectul acestei versiuni:

- conectarea directă la tahograful digital al vehiculului, care necesită un kit de dezvoltare licențiat de producător și un card de societate;
- citirea datelor prin adaptor OBD-II Bluetooth (prevăzută ca extensie ulterioară; arhitectura o permite prin interfața `VehicleDataSource`);
- regimul de conducere în echipaj (doi șoferi);
- importul fișierelor `.ddd` provenite de la cardul de șofer;
- calculul compensațiilor datorate pentru repausurile săptămânale reduse.
