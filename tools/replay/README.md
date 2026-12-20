# Reluarea detectarii pe date reale

Ruleaza `SegmentTracker` (detectarea din versiunile pana la 0.2.2x) si `MinuteTracker`
(detectarea minut cu minut) pe pozitiile exportate de aplicatie si le compara cu
activitatile de pe cartela tahografului, extrase in `position_files/tahograf/`.

Masuratorile: minute de condus **prinse**, **false** (aplicatia zice condus, tahograful nu)
si **ratate**, numai intre introducerea si scoaterea cartelei; plus condusul fals de noapte
(20:00–03:30 UTC), cand telefonul sta acasa.

## Rulare (Linux, cu `kotlinc` instalat)

```bash
S=android/app/src/main/java/ro/upt/tahoapp
kotlinc $(find $S/domain -name '*.kt' ! -name EventRepository.kt) tools/replay/Replay.kt -include-runtime -d /tmp/replay.jar
java -jar /tmp/replay.jar position_files/tahograf/tahograf_grafic_saptamanal.csv position_files/TahoApp-pozitii-*.csv
```

Primul argument este adevarul (CSV cu `data,inceput_utc,sfarsit_utc,activitate,...`).
`tahograf_bonuri_24h.csv` e mai precis (la minut, 7 zile); `tahograf_grafic_saptamanal.csv`
acopera toate zilele, cu o eroare de ±1–2 minute.

Fisierele de pozitii in formatul vechi (`;`, ora locala fara fus) se citesc presupunand UTC+1,
corect pentru septembrie–octombrie 2026 in Tenerife.

## Rezultate pe 07.09–02.10.2026

Pozitii la 10–30 s (inainte de modurile GPS). Adevarul: graficul saptamanal.

| Detectare | Condus prins | Fals | Ratat | Fals noaptea |
|---|---|---|---|---|
| SegmentTracker (pana la 0.2.2x) | 3.967 | 291 | 754 | 25 |
| MinuteTracker, parametrii alesi | 4.097 | 350 | 624 | 0 |

Parametrii `MinuteTracker` se pot incerca fara recompilare: `java -Dth=3 -Ddisp=40 -Dstrong=80 -Dacc=25 -jar ...`.
`-Dshift=N` muta adevarul cu N minute — asa s-a gasit ca graficul saptamanii 12–18.09 era decalat cu
5 minute (o gradatie a axei citita gresit); corectia e aplicata in `tahograf_grafic_saptamanal.csv`.
