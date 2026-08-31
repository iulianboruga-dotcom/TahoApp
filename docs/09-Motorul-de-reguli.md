# Motorul de reguli — implementare și verificare

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Autor:** Boruga Iulian Constantin
**Etapa:** Săptămâna 3 — implementarea `RuleEngine561`
**Perioada:** 13–17.07.2026

---

## 1. Ce s-a construit

Stratul `domain` implementează integral partea din Regulamentul (CE) nr. 561/2006 care privește timpul de conducere și de repaus. Nu conține niciun import Android, deci se compilează și se execută pe o mașină virtuală Java obișnuită.

```
domain/
├── model/
│   ├── DriverStatus.kt          cele patru stări ale tahografului
│   ├── Activity.kt              perioadă într-o stare, cu împărțire pe intervale
│   ├── ComplianceState.kt       rezultatul complet al evaluării
│   ├── Violation.kt             depășire constatată
│   └── CarriedOverHours.kt      ore declarate manual la prima pornire
└── rules/
    ├── RegulationLimits.kt          valorile numerice din regulament
    ├── CalendarWeek.kt              săptămâna calendaristică în UTC
    ├── ContinuousDrivingAnalyzer.kt art. 7 — condusul continuu și pauza
    ├── DrivingLimitsAnalyzer.kt     art. 6 — limitele zilnică, săptămânală, bisăptămânală
    ├── RestAnalyzer.kt              art. 8 — repausul și compensările
    ├── WeeklyRestCompensation.kt    datoria lăsată de un repaus săptămânal redus
    ├── ComplianceCalculator.kt      interfața expusă restului aplicației
    └── RuleEngine561.kt             asamblarea celor trei analize
```

---

## 2. Principii de proiectare

**Evaluarea este o funcție pură.** `RuleEngine561.evaluate()` nu citește ceasul sistemului, nu accesează baza de date și nu păstrează stare între apeluri. Momentul evaluării se transmite ca parametru. Consecința practică: un test poate simula o săptămână întreagă de transport în câteva milisecunde, iar cerința CN4 — recalculare sub 100 ms — este îndeplinită prin construcție, nu prin optimizare ulterioară.

**Nicio valoare din regulament nu apare scrisă direct în cod.** Toate pragurile sunt în `RegulationLimits`, fiecare cu trimitere la articolul care o impune.

**Fiecare articol are analizorul lui.** Cele trei analize sunt independente și testabile separat; `RuleEngine561` doar le reunește. Un defect în calculul repausului nu poate afecta contorul de condus continuu.

---

## 3. Ambiguități ale regulamentului și deciziile luate

Textul nu acoperă toate situațiile. Unde a fost nevoie de o alegere, ea este consemnată în cod, la locul unde s-a făcut.

**Ziua de conducere care traversează granița dintre două săptămâni.** Regulamentul permite extinderea zilei la 10 ore de cel mult două ori pe săptămână, dar nu spune cărei săptămâni aparține o zi de conducere care începe duminică seara și se încheie luni. S-a ales atribuirea după momentul de început, pentru că acela determină bugetul de extensii cunoscut șoferului când pleacă la drum.

**Desemnarea perioadei compensatorii.** Compensarea unui repaus săptămânal redus trebuie luată „în bloc" și atașată unei perioade de repaus de cel puțin 9 ore, dar regulamentul presupune că șoferul o *desemnează* ca atare. Această intenție nu se poate măsura. Aplicația calculează datoria și termenul, iar achitarea o deduce prin aproximație: existența, înaintea termenului, a unui repaus neîntrerupt de cel puțin durata necesară. Limitarea este documentată în cod.

---

## 4. Două erori de modelare descoperite prin teste

**Pauza de 20 de minute.** Scrisesem că o oprire de 20 de minute nu deschide o pauză fracționată. Este greșit: pragul primei părți este de 15 minute, deci 20 de minute o deschid. Contorul de condus continuu nu se resetează, dar starea se schimbă — o pauză ulterioară de 30 de minute ar completa-o. Testul a impus corecția.

**Cascada de datorii.** Prima variantă trata orice repaus de peste 24 de ore drept repaus săptămânal. Un bloc compensator de 30 de ore era astfel socotit el însuși repaus săptămânal redus și genera o nouă datorie de 15 ore, care ar fi cerut alt bloc compensator, la nesfârșit. Corecția: **un singur repaus săptămânal pe săptămână calendaristică**, cel mai lung dintre cele de peste 24 de ore.

Ambele erori ar fi produs cifre plauzibile la o verificare superficială. Sunt cazul tipic pentru care testarea automată e necesară într-un domeniu cu reguli numeroase și interdependente.

---

## 5. Rezultatele testării

Suita a fost compilată și executată integral pe mașina virtuală Java.

| Clasă de test | Teste | Ce verifică |
|---|---|---|
| `CalendarWeekTest` | 8 | Săptămâna calendaristică în UTC, granițele, intervalul bisăptămânal |
| `ActivityTest` | 5 | Durate, împărțirea perioadelor pe intervale, perioade în curs |
| `ContinuousDrivingAnalyzerTest` | 13 | Art. 7: acumulare, pauze valide și invalide, depășiri |
| `DrivingLimitsAnalyzerTest` | 16 | Art. 6: ziua de conducere, extensiile, limitele săptămânale |
| `RestAnalyzerTest` | 7 | Art. 8: clasificarea repausurilor, reducerile, intervalele |
| `WeeklyRestCompensationTest` | 10 | Datoria de repaus, termenul, achitarea |
| `RuleEngine561Test` | 8 | Asamblarea, limita care restrânge efectiv, cazuri limită |
| **Total** | **67** | **toate trec** |

Scenariile ST2–ST7 și ST10 din specificația cerințelor sunt acoperite integral. Testele rulează automat la fiecare modificare, prin fluxul de compilare de pe GitHub.

---

## 6. Ce nu este implementat

- **Conducerea în echipaj** (doi șoferi), care are un regim propriu de repaus: 9 ore în intervalul de 30 de ore.
- **Verificarea automată a desemnării compensării**, din motivul explicat la §3.
- **Derogările din Regulamentul (UE) 2020/1054** privind întoarcerea acasă a conducătorului auto și transportul cu feribotul.

Toate trei presupun informații pe care aplicația nu le poate obține din senzori și sunt consemnate ca limitări cunoscute.

---

## 7. Ce urmează

Săptămâna 4 leagă motorul de aplicație: înlocuirea perechii condus/repaus din prototip cu cele patru stări ale tahografului, calculul continuu al stării de conformitate și notificările înaintea limitelor.
