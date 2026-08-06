# Specificația API

**Proiect:** TahoApp — aplicație de tip tahograf digital
**Autor:** Boruga Iulian Constantin
**Etapa:** Săptămâna 2, ziua 4 — proiectarea interfeței de programare
**Data:** 09.07.2026

---

## 1. Convenții generale

| Aspect | Regulă |
|---|---|
| Protocol | HTTPS obligatoriu; cererile pe HTTP se redirecționează |
| Format | JSON, codificare UTF-8 |
| Adresa de bază | `https://tahoapp-api.azurewebsites.net/api` |
| Marcaje de timp | ISO 8601 în UTC, cu sufixul `Z` — `2026-07-09T14:33:46Z` |
| Denumirea câmpurilor | `camelCase` |
| Autentificare | Antet `Authorization: Bearer <token>` |
| Versionare | Prefix de cale, `/api/v1/...` |

**Erorile** folosesc formatul standardizat *Problem Details* (RFC 9457):

```json
{
  "type": "https://tahoapp.ro/errors/forbidden-role",
  "title": "Operație nepermisă pentru rolul curent",
  "status": 403,
  "detail": "Conturile de tip driver nu pot modifica înregistrări.",
  "instance": "/api/v1/events/8f14e45f-ea8d-4b2c-9c1a-6b1d3e4f5a60"
}
```

---

## 2. Autentificare și roluri

### 2.1. Endpoint-uri

```http
POST /api/v1/auth/register
POST /api/v1/auth/login
POST /api/v1/auth/refresh
```

**`POST /auth/login`**

```json
{ "email": "sofer@firma.ro", "password": "..." }
```

Răspuns `200`:

```json
{
  "accessToken": "eyJhbGciOi...",
  "refreshToken": "9f2c...",
  "expiresIn": 3600,
  "driver": { "id": 12, "fullName": "Ion Popescu", "role": "driver" }
}
```

Răspuns `401` la credențiale greșite — fără a preciza dacă e greșit emailul sau parola.

### 2.2. Rolurile

| Rol | Drepturi |
|---|---|
| `driver` | Inserează evenimente proprii; citește propriile date |
| `dispatcher` | Citește datele șoferilor din propria firmă; emite corecții |

Rolul este inclus în token și verificat **la fiecare cerere**, pe server. Conform CF34, orice tentativă de modificare venită de la un token cu rol `driver` primește `403`, indiferent de conținutul cererii.

Tokenul de acces are durată de o oră; reînnoirea se face cu `refreshToken`, cu rotație — fiecare reînnoire invalidează tokenul anterior.

---

## 3. Sincronizarea evenimentelor

Endpoint-ul central al sistemului. Aplicația mobilă îl folosește pentru tot ce transmite.

### `POST /api/v1/events`

Trimite un lot de evenimente. Operațiunea este **idempotentă**: retrimiterea aceluiași lot nu produce înregistrări duplicate.

**Cerere:**

```json
{
  "deviceId": "a3f2-7c91",
  "events": [
    {
      "uuid": "8f14e45f-ea8d-4b2c-9c1a-6b1d3e4f5a60",
      "type": "STATUS_CHANGED",
      "occurredUtc": "2026-07-09T11:20:54Z",
      "recordedUtc": "2026-07-09T11:20:54Z",
      "payload": {
        "status": "DRIVING",
        "source": "GPS",
        "manual": false
      }
    },
    {
      "uuid": "b7c31d02-4e18-4a55-9f2b-11c8e9d7a340",
      "type": "STATUS_CHANGED",
      "occurredUtc": "2026-07-09T11:33:46Z",
      "recordedUtc": "2026-07-09T11:33:47Z",
      "payload": {
        "status": "REST",
        "source": "GPS",
        "manual": false,
        "distanceMeters": 6790.4,
        "maxSpeedKmh": 62.4
      }
    }
  ]
}
```

**Răspuns `200`:**

```json
{
  "accepted": [
    "8f14e45f-ea8d-4b2c-9c1a-6b1d3e4f5a60",
    "b7c31d02-4e18-4a55-9f2b-11c8e9d7a340"
  ],
  "duplicates": [],
  "rejected": []
}
```

**Semantica răspunsului** este partea care contează:

| Câmp | Înțeles | Ce face clientul |
|---|---|---|
| `accepted` | Inserate acum | Marchează `synced = 1` |
| `duplicates` | Existau deja, identice | Marchează `synced = 1` — **succes, nu eroare** |
| `rejected` | Refuzate, cu motiv | Marchează separat; nu retrimite la nesfârșit |

Tratarea duplicatelor ca succes este esențială. Scenariul obișnuit: serverul inserează lotul, răspunsul se pierde în rețea, clientul retrimite. Dacă a doua încercare ar returna eroare, evenimentele ar rămâne veșnic nesincronizate.

**Un lot parțial valid nu se respinge integral.** Evenimentele corecte se inserează, cele problematice apar în `rejected` cu motivul. Altfel, un singur eveniment defect ar bloca definitiv sincronizarea întregului dispozitiv.

**Limite:** maximum 500 de evenimente per lot; corpul cererii comprimat cu gzip.

### Ce nu există

Nu există `PUT /events/{uuid}` și nu există `DELETE /events/{uuid}`. Absența lor nu e o omisiune — este decizia DA-7 exprimată în API. Cererile către aceste căi returnează `405 Method Not Allowed`.

---

## 4. Consultarea datelor

### `GET /api/v1/me/summary`

Situația proprie a șoferului. Folosit de aplicație pentru verificare încrucișată cu calculul local.

Parametri: `period` = `day` | `week` | `twoWeeks`

```json
{
  "period": "week",
  "fromUtc": "2026-07-06T00:00:00Z",
  "toUtc": "2026-07-12T23:59:59Z",
  "drivingMinutes": 2140,
  "workMinutes": 310,
  "restMinutes": 5680,
  "limitMinutes": 3360,
  "remainingMinutes": 1220,
  "violations": []
}
```

> Perioadele sunt delimitate în **UTC**, conform DA-6. Săptămâna începe luni la 00:00 UTC, nu la miezul nopții locale.

### `GET /api/v1/drivers`

Lista șoferilor firmei, cu starea curentă. Necesită rolul `dispatcher`.

```json
{
  "drivers": [
    {
      "id": 12,
      "fullName": "Ion Popescu",
      "currentStatus": "DRIVING",
      "sinceUtc": "2026-07-09T11:20:54Z",
      "drivingTodayMinutes": 274,
      "continuousDrivingMinutes": 118,
      "remainingContinuousMinutes": 152,
      "hasActiveViolation": false,
      "lastSeenUtc": "2026-07-09T13:44:02Z"
    }
  ]
}
```

Câmpul `lastSeenUtc` este important în practică: distinge un șofer aflat în repaus de unul al cărui telefon nu a mai comunicat de o zi. Fără el, dispecerul nu poate face diferența dintre „nu conduce" și „nu știu nimic despre el".

### `GET /api/v1/drivers/{id}/activities`

Perioadele reconstruite dintr-un interval. Parametri `from`, `to`.

```json
{
  "activities": [
    {
      "status": "DRIVING",
      "startUtc": "2026-07-09T11:20:54Z",
      "endUtc": "2026-07-09T11:33:46Z",
      "durationMinutes": 13,
      "distanceMeters": 6790.4,
      "corrected": false
    }
  ]
}
```

### `GET /api/v1/drivers/{id}/events`

Jurnalul brut, incluzând corecțiile și evenimentele corectate. Aceasta este vizualizarea care satisface CF36 — istoricul complet, nu doar rezultatul.

### `GET /api/v1/drivers/{id}/violations`

### `GET /api/v1/drivers/{id}/export`

Export CSV pentru un interval. Antet `Content-Type: text/csv`.

---

## 5. Corecțiile

### `POST /api/v1/corrections`

Doar rolul `dispatcher`.

```json
{
  "correctsUuid": "8f14e45f-ea8d-4b2c-9c1a-6b1d3e4f5a60",
  "newPayload": { "status": "WORK" },
  "reason": "Șoferul a descărcat marfă; sistemul a detectat eronat repaus."
}
```

Răspuns `201` cu identificatorul evenimentului de corecție creat.

Operațiunea **nu modifică nimic**. Creează un eveniment nou, de tip `CORRECTION`, care indică originalul. La reconstrucția perioadelor, evenimentul corectat este ignorat în favoarea corecției, dar rămâne în jurnal.

**Câmpul `reason` este obligatoriu.** O corecție fără motiv consemnat este, din perspectiva unui audit, la fel de suspectă ca o ștergere.

---

## 6. Coduri de stare

| Cod | Când |
|---|---|
| `200` | Succes |
| `201` | Resursă creată |
| `400` | Corp invalid, marcaje de timp neinterpretabile |
| `401` | Token absent, expirat sau invalid |
| `403` | Rol insuficient — inclusiv orice tentativă de modificare din rolul `driver` |
| `404` | Șofer inexistent sau din altă firmă |
| `405` | Metodă interzisă prin proiectare — `PUT` și `DELETE` pe evenimente |
| `409` | Conflict semantic, de exemplu corecție asupra unui eveniment inexistent |
| `413` | Lot peste 500 de evenimente |
| `429` | Limită de frecvență depășită |
| `500` | Eroare internă |

---

## 7. Securitate

**Autorizarea se verifică pe resursă, nu doar pe rol.** Un dispecer al firmei A care cere datele unui șofer din firma B primește `404`, nu `403` — răspunsul nu trebuie să confirme existența resursei.

**Limitarea frecvenței:** 60 de cereri pe minut pentru autentificare, 300 pentru sincronizare.

**Parolele** se stochează folosind algoritmul implicit din ASP.NET Core Identity, niciodată în clar sau cu hash simplu.

**Jurnalizarea** consemnează fiecare corecție și fiecare respingere `403`, cu autor și moment. Într-un sistem de evidență a timpului de muncă, tentativele eșuate de modificare sunt exact informația care interesează la audit.

**Documentarea** se generează automat prin Swagger / OpenAPI, disponibilă la `/swagger`.

---

## 8. Rezumatul endpoint-urilor

| Metodă | Cale | Rol | Cerințe |
|---|---|---|---|
| `POST` | `/auth/register` | — | CF24 |
| `POST` | `/auth/login` | — | CF24 |
| `POST` | `/auth/refresh` | oricare | CF24 |
| `POST` | `/events` | `driver` | CF22, CF33 |
| `GET` | `/me/summary` | `driver` | CF23 |
| `GET` | `/drivers` | `dispatcher` | CF25 |
| `GET` | `/drivers/{id}/activities` | `dispatcher` | CF26 |
| `GET` | `/drivers/{id}/events` | `dispatcher` | CF36 |
| `GET` | `/drivers/{id}/violations` | `dispatcher` | CF26 |
| `GET` | `/drivers/{id}/export` | `dispatcher` | CF27 |
| `POST` | `/corrections` | `dispatcher` | CF35 |

---

## 9. Ce urmează

**Ziua 5** — structura repository-ului, convențiile de lucru și verificarea trasabilității: fiecare cerință din specificație trebuie să aibă un loc în arhitectură.
