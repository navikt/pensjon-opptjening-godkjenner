# pensjon-opptjening-godkjenner

Spring Boot-app for fire-øyne-godkjenning og internkontroll i pensjonopptjening.

Godkjenner tar imot skrivekall som krever fire-øyne-godkjenning fra Administrasjon mot POPP og Omsorg, lagrer dem som bestillinger til en annen utvikler godkjenner, og utfører det lagrede kallet når bestilleren starter utførelsen. For POL-innsyn registrerer Godkjenner en varig tilgangsintensjon før den henter samlet data fra POPP og AFP API. Vanlige lesekall går direkte fra Administrasjon til mottakerappene, ikke gjennom Godkjenner.

## Status

- Godkjenner er ikke deployet. Integrasjonen er ikke verifisert i Q eller prod.
- Flytene under beskriver implementert kode i arbeidskopien og målbildet før første utrulling.

## Modulstruktur

Appen følger vertikal modulstruktur med énveis avhengigheter inn mot `shared`:

```text
no.nav.pensjonopptjening.godkjenning/
├── bestilling/   # Kjernen: skrivekall, bestilling, kø, beslutning, utførelse, overstyring, avstemming
├── innsyn/       # Internkontroll: innsynslogg og POL-innsyn med varig tilgangsintensjon
└── shared/       # Plattform: miljø, sikkerhet/kallerkontekst, utgående klienter, identiteter, HTTP-verdityper, logging, tid
```

- `bestilling/` og `innsyn/` er uavhengige av hverandre og eier sin egen Spring-konfigurasjon (`Bestillingskonfigurasjon`, `Innsynskonfigurasjon`).
- `shared/` har ingen avhengigheter tilbake til `bestilling/` eller `innsyn/`.
- All bean-oppkobling er eksplisitt med `@Bean` uten stereotypeskanning (`@Component`, `@Service`, `@Repository`).

## Hva hver part må vite

| Part | Hva parten trenger å vite |
|---|---|
| **Administrasjon (innringer)** | Vanlige lesekall går direkte til mottakerappen. Skrivekall som krever fire-øyne sendes til `/popp/**` eller `/omsorg/{target}/**` med gyldig bruker-JWT og nøyaktig ett aktivt miljøscope (`miljo.q0`, `miljo.q1`, `miljo.q2`, `miljo.q5` eller `miljo.prod`). POL-innsyn kaller `POST /api/godkjenning/innsyn/pol-innsyn` med obligatorisk `personId`, `fnr` og `begrunnelse`, og bygger selv Excel av svaret. |
| **POPP og Omsorg (mottakere)** | Mottakerappene eier faglig validering av sti og request-body. Ved godkjent utførelse mottar POPP bestillerens eget OBO-token (forventet grunnlag for `ENDRET_AV` fra `NAVident`) samt headerne `Nav-Godkjenning-Id` og `Nav-Godkjenning-Digest`. Omsorg mottar maskintoken, `Nav-Delegert-Ident` med bestillerens `NAVident` og godkjenningsheaderne. |
| **Utviklere i teamet (bestiller og godkjenner)** | Alle skrivemetoder (`POST`, `PUT`, `PATCH`, `DELETE`) krever godkjenning. Bestilleren kan ikke godkjenne eller avvise egen bestilling. Bare bestilleren kan utføre en godkjent bestilling eller starte hasteoverstyring. Godkjenning alene endrer ikke data i POPP/Omsorg. Ingen varsling sendes automatisk; teamet sjekker ventelisten selv. |
| **Drift og internkontroll** | Én felles instans og database deles av Q0, Q1, Q2 og Q5, mens prod har egen instans og database. Miljøisolasjon håndheves server-side ved hvert oppslag og i bestillingens digest. `beslutning`, `revisjonslogg` og `innsynslogg` har append-only-triggere i PostgreSQL mot `UPDATE` og `DELETE`. |

## Miljøisolasjon

Målbildet er én Godkjenner-instans og én PostgreSQL-database for Q0, Q1, Q2 og Q5 (`dev-gcp`), og en separat instans og database for prod (`prod-gcp`). Q-miljøene deler drift, men kan ikke se, godkjenne eller utføre hverandres bestillinger. POPP-mål velges per Q-miljø, mens AFP og Omsorg er felles per deploy.

Oppstartsoppsettet (`Miljøoppsett`, `Plattformkonfigurasjon`) validerer profil, aktive miljøer og tjenestemål før appen åpner for trafikk. Forretningslogikken leser ikke Spring-profiler eller miljøvariabler. Databaselaget mottar eksplisitt miljø via `BestillingRepository.avgrensTilMiljø(miljø)`, og utføreren velger mål ut fra bestillingens lagrede miljø.

## Begreper

| Begrep | Betydning | Kode |
|---|---|---|
| Skrivekall | Et HTTP-kall med `POST`, `PUT`, `PATCH` eller `DELETE` mot POPP eller Omsorg. Alle slike kall krever godkjenning uavhengig av sti. `GET` og `HEAD` avvises i bestillingsflyten. | `Skrivekall`, `LagretSkrivekall` i `bestilling/domain/Skrivekall.kt` |
| Bestilling | Et lagret skrivekall med databasegenerert `BIGINT`-ID, bundet til opphav (miljø + avsenderklient), bestiller, utløpstid og `BestillingDigest`. Starter med status `NY` og utførelse `IKKE_STARTET`. | `NyBestilling`, `LagretBestilling` i `bestilling/domain/LagretBestilling.kt` |
| Bestiller | Utvikleren som oppretter bestillingen (`opprettet_av` fra JWT). Bestilleren utfører selv kallet etter at en annen har godkjent. | `Opprettelse` i `bestilling/domain/Opprettelse.kt` |
| Godkjenner | En annen utvikler som godkjenner eller avviser bestillingen fra ventelisten. Bestilleren kan ikke godkjenne eller avvise egen bestilling. Godkjenningen sender ingenting til mottakerappen. | `Beslutning` i `bestilling/domain/Beslutning.kt`, `Godkjenn` og `Avvis` i `bestilling/application/` |
| Utfører | Bestilleren som kjører det godkjente kallet via `PATCH /{id}/utfor`. | `Utførelse` i `bestilling/domain/Utførelse.kt`, `Utfør` og `Utførelsesløp` i `bestilling/application/` |
| Hasteoverstyring | Bestilleren starter en ventende bestilling (`NY`) straks med begrunnelse via `PATCH /{id}/overstyr`. En annen bruker må ettergodkjenne eller avvise utførelsen i etterkant. | `Overstyring` i `bestilling/domain/Overstyring.kt`, `Overstyr` i `bestilling/application/Overstyr.kt` |
| Avstemming | Manuell bekreftelse av utfallet for en utførelse som har blitt stående i `KJORER` i minst 2 minutter (`Bestillingstilstandsregler.AVSTEMMINGSMARGIN`). | `Avstemmingsutfall` og `Avstemming` i `bestilling/application/Avstemming.kt` |
| Tilgangsintensjon (POL) | Varig `DATAUTTREKK`-registrering i `innsynslogg` før Godkjenner henter persondata fra POPP og AFP API. Legges ikke i godkjenningskøen. | `Tilgangsintensjon` og `PolInnsynUttrekk` i `innsyn/application/` |

## Endepunkter

| Modul | Endepunkt | Hva det gjør |
|---|---|---|
| Bestilling | `/popp/**` | Tar imot skrivekall (`POST`/`PUT`/`PATCH`/`DELETE`) for POPP og lagrer som bestilling. Svarer `202`. Avviser `GET`/`HEAD` med `400`. |
| Bestilling | `/omsorg/{target}/**` | Tar imot skrivekall (`POST`/`PUT`/`PATCH`/`DELETE`) for `bestem`, `start-innlesning` eller `hjelpestonad` og lagrer som bestilling. Svarer `202`. Avviser `GET`/`HEAD` med `400`. |
| Bestilling | `GET /api/godkjenning` | Lister bestillinger sidevis i kallermiljøet (`Bestillingsoppslag.alle`). |
| Bestilling | `GET /api/godkjenning/{id}` | Henter én bestilling i kallermiljøet (`Bestillingsoppslag.en`). |
| Bestilling | `GET /api/godkjenning/pending` | De 100 nyeste bestillingene i arbeidskøen for kallermiljøet (`Bestillingsoppslag.venter`). |
| Bestilling | `PATCH /api/godkjenning/{id}/godkjenn` | Annen bruker godkjenner bestillingen (eller ettergodkjenner hasteoverstyring). |
| Bestilling | `PATCH /api/godkjenning/{id}/avvis` | Annen bruker avviser bestillingen med begrunnelse (1–1000 tegn). |
| Bestilling | `PATCH /api/godkjenning/{id}/utfor` | Bestilleren utfører godkjent bestilling mot lagret mottaker og miljø. |
| Bestilling | `PATCH /api/godkjenning/{id}/overstyr` | Bestilleren hasteutfører en `NY`-bestilling med begrunnelse før ettergodkjenning. |
| Bestilling | `PATCH /api/godkjenning/{id}/avstem` | Avstemmer en `KJORER`-bestilling som har passert sikkerhetsmarginen (2 minutter). |
| Innsyn | `POST /api/godkjenning/innsyn`, `GET /api/godkjenning/innsyn` | Registrerer og leser innsynslogg for personinnsyn, datauttrekk og administrativ lesing i kallermiljøet. |
| Innsyn (POL) | `POST /api/godkjenning/innsyn/pol-innsyn` | Lagrer tilgangsintensjon før oppslag, henter fra POPP og AFP API, og returnerer samlet svar med `Cache-Control: no-store`. |
| Drift | `/actuator/health`, `/actuator/prometheus` | Probes og Prometheus-metrikker. |

## Flyter

### 1. Skrivekall med fire-øyne-godkjenning

1. **Bestiller** sender et skrivekall via `/popp/**` eller `/omsorg/{target}/**`. `KallerArgumentResolver` verifiserer JWT, `NAVident`, miljøscope (`miljo.*`) og `azp` før forespørselen behandles.
2. `Skrivekall` tillater bare skrivemetoder (`POST`, `PUT`, `PATCH`, `DELETE`). `Bestill` lagrer kallet som `LagretBestilling` med status `NY`, utløpstid (standard 30 dager) og `BestillingDigest` over miljø og opprinnelig JSON. Mottakerappen kalles ikke. Endepunktet svarer `202`.
3. Bestillingen vises i `GET /api/godkjenning/pending`. Ingen varsling sendes automatisk; teamet sjekker ventelisten selv.
4. **Godkjenner** (en annen bruker enn bestilleren) kaller `PATCH /{id}/godkjenn`. Beslutning og revisjonshendelse (`GODKJENT`) lagres med digest. Status blir `GODKJENT`.
5. **Bestilleren** kaller `PATCH /{id}/utfor` innen 30 dager (720 timer) fra godkjenningen. Godkjenner kontrollerer bestilleridentitet og frist.
6. `Utførelsesløp` registrerer `KJORER` og `UTFORELSE_STARTET` i én transaksjon.
7. `StandardBestillingsutfører` slår opp `Mål` fra bestillingens lagrede miljø og sender kallet utenfor transaksjonen:
   - **POPP:** `PoppKlient.utførSkrivekall` sender bestillerens OBO-token samt `Nav-Godkjenning-Id` og `Nav-Godkjenning-Digest`.
   - **Omsorg:** `OmsorgKlient.utførSkrivekall` sender maskintoken, `Nav-Delegert-Ident` med bestillerens `NAVident` samt `Nav-Godkjenning-Id` og `Nav-Godkjenning-Digest`.
8. Hvis mottakeren svarer, lagres utfallet i en ny transaksjon som `FULLFORT` (`UTFORELSE_FULLFORT`) eller `FEILET` (`UTFORELSE_FEILET`). Hvis en uventet transportfeil oppstår, blir bestillingen stående i `KJORER` for manuell avstemming.

**Avvisning:** En annen bruker kan kalle `PATCH /{id}/avvis` med begrunnelse. Status blir `AVIST` (eller `ETTERGODKJENNING_AVVIST` ved ettergodkjenning).

### 2. Hasteoverstyring

1. Bestilleren kaller `PATCH /{id}/overstyr` med begrunnelse på en eksisterende `NY`-bestilling.
2. Godkjenner lagrer overstyringsbeslutning (`OVERRIDET`) og `KJORER`, og sender kallet straks.
3. Etter utførelse blir bestillingen stående til ettergodkjenning. En annen bruker må godkjenne (`ETTERGODKJENT`) eller avvise (`ETTERGODKJENNING_AVVIST`).
4. Hvis hasteutførelsen ikke fikk et lagret utfall, må den avstemmes som bekreftet ikke utført før et nytt forsøk kan startes.

### 3. Avstemming av hengende kjøringer

1. Det finnes ingen bakgrunnsjobb eller egen lagret `MÅ_AVSTEMMES`-status. En bestilling i `KJORER` blir synlig i ventelisten og kan avstemmes manuelt når utførelsen har stått i minst 2 minutter (`Bestillingstilstandsregler.AVSTEMMINGSMARGIN`).
2. En bruker undersøker mottakerappen og avstemmer via `PATCH /{id}/avstem`:
   - `BEKREFTET_UTFORT`: utførelsen settes til `FULLFORT` og beholder opprinnelig utfører og starttid.
   - `BEKREFTET_IKKE_UTFORT`: utførelsen går tilbake til `IKKE_STARTET`, slik at bestilleren kan forsøke på nytt.
   - Hvis utfallet fortsatt er ukjent, skal saken bli stående uavklart uten automatisk gjenforsøk.

### 4. POL-innsyn

1. Administrasjon sender `personId`, obligatorisk 11-sifret `fnr` og `begrunnelse` til `POST /api/godkjenning/innsyn/pol-innsyn` med aktivt miljøscope (`miljo.*`).
2. Godkjenner lagrer `DATAUTTREKK`-tilgangsintensjonen i `innsynslogg` før eksterne kall, og får et `RegistrertIntensjon`-bevis bundet til opphavet.
3. `PolInnsynUttrekk` henter fra POPP (`GET /popp/person/{personId}/pol-innsyn`) og kontrollerer at svaret matcher både `personId` og oppgitt `fnr`. Deretter henter den utleveringer fra AFP API (`POST /api/pol-innsyn` med `{fnr}`). Godkjenner bruker OBO-token på vegne av den innloggede brukeren i begge kallene. POPP avgjør tilgangen ut fra brukerens Entra ID-grupper, mens AFP API krever scopet `pol-innsyn.les`.
4. Godkjenner returnerer ikke delvis svar hvis én kilde feiler. Vellykket svar returneres med `Cache-Control: no-store` og `intensjonId`. Administrasjon lager Excel-filen lokalt uten ekstra kvitteringskall til Godkjenner.

### Identifikatorer og tid

- Database-ID-er for `bestilling`, `beslutning`, `revisjonslogg` og `innsynslogg` er `BIGINT GENERATED ALWAYS AS IDENTITY` (`Long` i Kotlin).
- `Navident` identifiserer brukeren fra JWT (maks 20 tegn).
- `FnrValue` er et 11-sifret fødselsnummer; `PoppPersonIdValue` er POPPs numeriske person-ID. I `innsynslogg` betyr `PERSON` fødselsnummer, mens POPPs person-ID lagres som `TEKNISK` med ressurstype `PERSON_ID`.
- `KlientId` er UUID for avsenderappen (`azp`).
- Alle tidspunkter i domene, API og database er `Instant` / `timestamptz` (UTC), ment for lokal visning i `Europe/Oslo`.
