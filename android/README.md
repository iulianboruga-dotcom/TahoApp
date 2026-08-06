# TahoApp — prototip Android

Prototip funcțional care colectează datele de la Location API, împarte automat timpul în perioade de **condus** și **repaus** și exportă istoricul în format CSV.

## Ce face

- serviciu de tip foreground care primește poziții de la `FusedLocationProviderClient` la fiecare 10 secunde;
- salvează fiecare poziție brută (coordonate, viteză, precizie, altitudine, direcție);
- construiește automat perioade de condus/repaus, cu durată, distanță și viteză maximă;
- afișează perioada curentă cu cronometru și istoricul complet sub formă de listă;
- generează două fișiere CSV — perioadele și pozițiile brute — care pot fi salvate sau trimise;
- fișierele generate anterior rămân disponibile pentru descărcare repetată.

## Instalare

APK-ul se compilează automat pe GitHub la fiecare modificare a codului. Se descarcă direct de pe telefon, fără cont GitHub:

**https://github.com/iulianboruga-dotcom/TahoApp/releases/latest/download/TahoApp.apk**

Aceeași versiune se află și în rădăcina repository-ului, ca `TahoApp.apk`.

La instalare, Android va cere permisiunea de a instala aplicații din surse necunoscute — este normal pentru un APK nedistribuit prin Play Store.

## Dezvoltare locală (opțional)

1. Android Studio → **Open** → selectează folderul `android/`.
2. La primul sync, Android Studio descarcă Gradle și dependențele.
3. Rulează pe un telefon fizic. **Emulatorul nu produce date reale de viteză** — dacă totuși îl folosești, poți simula o rută din *Extended controls → Location → Routes*.

Cerințe: Android Studio Koala sau mai nou, JDK 17, dispozitiv cu Android 8.0 (API 26) sau mai nou.

## Permisiuni

La prima pornire aplicația cere localizarea, apoi separat localizarea în fundal (așa cere Android începând cu versiunea 10) și, pe Android 13+, permisiunea de notificare.

Pentru înregistrare corectă pe traseu lung: **Setări → Aplicații → TahoApp → Baterie → Nerestricționat**. Fără aceasta, unele telefoane (Samsung, Xiaomi, Huawei) opresc serviciul după câteva minute cu ecranul stins.

## Logica de detectare

| Tranziție | Condiție | Motiv |
|---|---|---|
| Repaus → Condus | viteză > 5 km/h menținută 60 s | pragul de 5 km/h filtrează zgomotul GPS din staționare (1–3 km/h); cele 60 s elimină manevrele de parcare |
| Condus → Repaus | viteză < 5 km/h menținută 5 min | evită fragmentarea perioadei la semafoare și în trafic congestionat |

Momentul înregistrat al tranziției este cel în care **a început** condiția, nu cel în care s-a confirmat — altfel fiecare perioadă ar pierde timpul de confirmare.

Pozițiile cu precizie mai slabă de 50 m sunt ignorate (tuneluri, parcări subterane).

## Structura

```
app/src/main/java/ro/upt/tahoapp/
├── data/            Room: entități, DAO-uri, baza de date
├── tracking/
│   ├── SegmentTracker.kt    automatul de stări (Kotlin pur, testat unitar)
│   └── TrackingService.kt   serviciul foreground și integrarea cu Location API
├── export/          generarea fișierelor CSV
└── ui/              ecranul principal (Jetpack Compose) și ViewModel
```

`SegmentTracker` nu depinde de Android, deci se testează fără emulator:

```
./gradlew test
```

Testele acoperă cele patru situații care contează: viteza reziduală în staționare, pornirea confirmată, oprirea scurtă la semafor și oprirea lungă.

## Formatul CSV

**perioade-AAAALLZZ-HHMMSS.csv** — separator `;`, compatibil cu Excel în setare românească:

```
id;tip;inceput;sfarsit;durata;durata_minute;distanta_km;viteza_max_kmh;puncte
1;Repaus;06.08.2026 08:12:03;06.08.2026 16:20:41;08:08;488;0.00;0.0;2931
2;Condus;06.08.2026 16:20:41;06.08.2026 16:25:52;00:05;5;3.412;61.4;31
```

**pozitii-AAAALLZZ-HHMMSS.csv** — toate pozițiile brute, pentru analiză ulterioară.

## Limitări cunoscute

- Nu distinge șoferul de pasager. Butonul de pornire/oprire manuală rămâne singura corecție.
- Nu implementează încă regulile din Regulamentul (CE) 561/2006 — prototipul doar măsoară; motorul de reguli urmează.
- Consumul de baterie nu este încă optimizat: GPS-ul rulează la interval fix, indiferent de stare.
