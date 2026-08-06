# Analiza aplicațiilor existente și a datelor de la senzori

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Autor:** Boruga Iulian Constantin
**Etapa:** Săptămâna 1, ziua 2 — analiză comparativă
**Data:** 02.07.2026

---

## 1. Scopul analizei

Înainte de proiectarea propriu-zisă am analizat soluțiile existente pe piață, pentru a identifica:

- funcționalitățile considerate standard în această categorie de aplicații;
- modul în care este detectată activitatea de conducere;
- structura interfeței și modul de prezentare a timpului rămas;
- **golul funcțional** pe care îl poate acoperi proiectul de față.

---

## 2. Aplicații analizate

| Aplicație | Sursa datelor | Funcționalități principale | Observații |
|---|---|---|---|
| **Tachograph 2.0 – Mobile Helper** | Introducere manuală a activităților | 9 cronometre automate: timp de muncă zilnic (13/15 h), condus continuu (4h30), pauze, condus zilnic, repaus, condus săptămânal și bisăptămânal | Acoperă și AETR, și Directiva 2002/15/CE. Referință pentru setul complet de contoare |
| **TachoData** | Import fișiere `.ddd` din cardul de șofer | Verificare automată a conformității cu 561/2006, AETR și TCA (UE–UK); detectare intrări lipsă | Lucrează cu date reale de tahograf, nu cu senzori |
| **Tachogram** | Descărcare card de șofer | Analiză profesională, detectare automată a infracțiunilor, calcul timp rămas | Orientat spre analiză retrospectivă, nu monitorizare în timp real |
| **TachoGuard / TachoGuard Lite** | Introducere manuală | Monitorizează toate cele 4 activități; urmărește repausuri fracționate, zile extinse, repausuri reduse; **calculează automat compensațiile datorate** | Cea mai completă tratare a excepțiilor din regulament |
| **TachoPlus** | Detectare automată | Control condus/pauze/repaus zilnic, săptămânal, bisăptămânal; avertizări înainte de limite; **detectare automată a modurilor condus/muncă** | Cea mai apropiată de abordarea propusă în acest proiect |
| **HGV Time Pilot** | Introducere manuală | 561/2006 + UK Working Time Regulations 2005 + AETR | Specializat pe piața britanică |
| **iDrive Truck** | Planificare manuală | Planificare ture și repausuri fracționate, cu evidențierea încălcărilor | Orientat pe planificare anticipată, nu pe înregistrare |

---

## 3. Concluziile analizei

### 3.1. Ce am preluat

1. **Setul de contoare afișate simultan.** Toate aplicațiile serioase arată în paralel: condus continuu, condus zilnic, condus săptămânal și bisăptămânal. Un singur contor nu este suficient — șoferul are nevoie de imaginea completă.
2. **Cele patru stări ale tahografului real** (`DRIVING`, `WORK`, `AVAILABILITY`, `REST`), pentru familiaritate cu aparatul din vehicul.
3. **Avertizarea înainte de atingerea limitei**, nu la depășire. O notificare emisă după depășire nu mai are valoare practică.
4. **Tratarea explicită a excepțiilor** (repaus fracționat, zi extinsă la 10 h, repaus redus) — TachoGuard demonstrează că acestea sunt esențiale, nu opționale.

### 3.2. Ce face TahoApp diferit

| Aspect | Aplicațiile existente | TahoApp |
|---|---|---|
| Sursa datelor | Introducere manuală sau import `.ddd` din cardul de șofer | **Detectare automată din senzorii telefonului** (GPS + Activity Recognition), fără hardware suplimentar |
| Vehicule vizate | Exclusiv camioane și autocare | Camioane **și autoturisme** (regim informativ, ca instrument de igienă a condusului) |
| Componentă web | Absentă sau contra cost, orientată spre flote mari | **Inclusă**, dimensionată pentru dispecerat mic |
| Arhitectură | Preponderent locală sau cloud proprietar | **Offline-first**, cu sincronizare pe Microsoft Azure |

Golul identificat: aplicațiile existente presupun fie introducerea manuală a fiecărei activități — ceea ce depinde de disciplina șoferului — fie accesul la cardul de tahograf, care exclude autoturismele. TahoApp elimină ambele dependențe prin detectarea automată din senzorii telefonului.

### 3.3. Limitări asumate

Detectarea din senzori este mai puțin precisă decât cardul de tahograf și nu are valoare probatorie. Aplicația rămâne un instrument de asistență, nu un înlocuitor legal al tahografului.

---

## 4. Analiza datelor de la senzori

Pentru a valida fezabilitatea detectării automate, am examinat caracteristicile datelor furnizate de telefon.

### 4.1. GPS (`FusedLocationProviderClient`)

| Caracteristică | Observație | Consecință în implementare |
|---|---|---|
| Frecvența actualizărilor | Configurabilă; la `PRIORITY_HIGH_ACCURACY` se pot obține actualizări la ~1 s | Interval de 10 s este suficient și reduce semnificativ consumul |
| Viteza în staționare | Nu este exact 0 — apar valori reziduale de 1–3 km/h din zgomotul semnalului | **Prag necesar:** vehiculul se consideră în mișcare la viteză > 5 km/h, nu > 0 |
| Precizia | Se degradează în tuneluri, parcări subterane, între clădiri înalte | Se ignoră punctele cu `accuracy` peste 50 m |
| Întreruperi de semnal | Pierderea semnalului nu înseamnă oprire | O pauză în date sub 2 minute nu întrerupe sesiunea de condus |

### 4.2. Activity Recognition API

Furnizează starea `IN_VEHICLE` cu un nivel de încredere (`confidence`, 0–100). Observații:

- tranzițiile nu sunt instantanee — starea se confirmă în general în 30–60 de secunde de la pornire;
- API-ul nu poate distinge **șoferul de pasager**, ceea ce constituie limitarea fundamentală a metodei;
- se recomandă folosirea `ActivityTransition` (evenimente de intrare/ieșire) în locul interogării periodice, pentru consum redus.

### 4.3. Algoritmul de detectare rezultat

Combinarea celor două surse compensează slăbiciunile fiecăreia:

```
PORNIRE sesiune de condus:
    activitate == IN_VEHICLE cu confidence > 75
    ȘI viteza GPS > 5 km/h menținută minimum 60 s

OPRIRE sesiune de condus:
    viteza < 5 km/h timp de minimum 5 minute
    SAU eveniment de ieșire din IN_VEHICLE

CORECȚIE MANUALĂ:
    buton Start/Stop permanent disponibil în interfață
    (obligatoriu — acoperă cazul pasagerului și erorile de detectare)
```

Pragul de 5 minute pentru oprire evită fragmentarea sesiunii la semafoare și în trafic congestionat. Cele 60 de secunde la pornire evită sesiunile false generate de manevrarea vehiculului în parcare.

### 4.4. Consumul de baterie

GPS-ul activ continuu este principalul consumator. Măsuri adoptate:

- interval adaptiv: 10 s în timpul condusului, GPS oprit complet în starea `REST`;
- `ActivityTransition` în locul interogării periodice — sistemul notifică aplicația doar la schimbarea stării;
- serviciu de tip foreground cu notificare persistentă, obligatoriu pe Android 14+ pentru a evita oprirea de către sistem.

---

## 5. Cerințe rezultate din analiză

Analiza a condus la următoarele cerințe, care vor fi formalizate în ziua 3:

1. Afișarea simultană a celor patru contoare (continuu, zilnic, săptămânal, bisăptămânal).
2. Suport pentru cele patru stări ale tahografului, cu comutare manuală.
3. Avertizare **înainte** de atingerea limitelor, cu două praguri.
4. Detectare automată a condusului, cu posibilitate permanentă de corecție manuală.
5. Tratarea excepțiilor: zi extinsă la 10 h, repaus fracționat, repaus redus.
6. Funcționare completă fără conexiune la internet.

---

## Surse

- [Tachograph 2.0 – Mobile Helper (Google Play)](https://play.google.com/store/apps/details?id=tech.uniapp.tachograph&hl=en_GB)
- [TachoData](https://tachodata.eu/en/tachodata)
- [Tachogram](https://tachogram.com/en/for-drivers)
- [TachoGuard Lite (Google Play)](https://play.google.com/store/apps/details?id=com.ztap.tachoguardlite&hl=en_GB)
- [TachoPlus (Google Play)](https://play.google.com/store/apps/details?id=com.dmytro.tachograph_app)
- [HGV Time Pilot](https://www.hgvtimepilot.com/)
- [iDrive Truck](https://idrivetruckapp.com/)
