# pensjon-opptjening-godkjenner

Tjeneste for varig intern logging og fire-øyne-godkjenning i pensjonopptjening.

Godkjenner er teamets felles sporbarhets- og kontrollpunkt for handlinger i Administrasjon. Appen dokumenterer hvem som gjorde hva, i hvilket miljø og på hvilken person eller ressurs. For skrivekall mot POPP og Omsorg legger den fire-øyne-godkjenning og kontrollert utførelse oppå loggingen.

## Intensjoner

Godkjenner er bygget for et lite internt utviklingsteam med følgende overordnede mål:

- **Én varig, intern revisjonslogg:** Vi vil eie vår egen uforanderlige historikk i PostgreSQL over hva teamet har sett på og endret gjennom Administrasjon, slik at vi i etterkant kan avklare både om innbyggerdata ble endret og hvilket tjenstlig behov som lå bak et uttrekk, uten å være avhengig av best-effort eksterne loggkanaler.
- **Kontroll etter risiko, ikke etter vane:** Lesing skal ikke bremses av godkjenningskø, men dokumenteres. Skriving som endrer data i POPP eller Omsorg skal kontrolleres av en annen utvikler før utførelse, men ha en sporbar nødventil (hasteoverstyring med ettergodkjenning) slik at ingen trenger å omgå løsningen når en produksjonssak haster.
- **Synlighet også når noe feiler:** Vi vil se både hva som ble forsøkt og hvordan det gikk. Derfor registreres alle innsyn som `INTENSJON` før data hentes, og skrivekall som mister HTTP-svar blir stående i `KJORER` for manuell avstemming i stedet for å gjettes eller prøves på nytt automatisk.
- **Tydelig ansvarsdeling mellom appene:** Godkjenner håndterer sporing, miljøisolasjon, godkjenning og trofast videresending av skrivekall. Administrasjon eier brukerflate og presentasjon (for eksempel Excel-generering for POL-innsyn). Mottakerappene (POPP og Omsorg) eier faglig validering av innhold og videre asynkron behandlingsstatus.
- **Enkel drift uten å ofre miljøisolasjon:** Q0, Q1, Q2 og Q5 deler én instans og én database for lav driftskostnad, mens prod kjører helt separat. Miljøet utledes fra tokenet og låses på hver rad, slik at testmiljøene aldri kan se eller påvirke hverandres saker.
- **Trinnvis innføring:** Vi tar i bruk Godkjenner én konkret flyt om gangen og justerer ut fra faktiske behov i teamet, i stedet for å bygge for alle tenkelige tilfeller på forhånd.

## Hva vi gjør og hvorfor vi organiserer det i to løp

Kjernen i Godkjenner er **varig, uforanderlig logging** i PostgreSQL. Vi har delt funksjonaliteten i **to uavhengige løp**, styrt av ett enkelt spørsmål: *endrer handlingen data slik at en annen utvikler må kontrollere den, eller er det en lesing som bare skal dokumenteres?*

```text
Varig logging av teamets handlinger
├── 1. Innsynslogg (uten godkjenningskø)
│       Én handlingsrad per brukerhandling og subjekt (gruppert på Nav-Handling-Id).
│       Hvert kall under handlingen registreres i kall-listen som INTENSJON før data hentes,
│       og avsluttes som FULLFORT eller FEILET når kallet er ferdig.
│
└── 2. Godkjenningspliktige skrivekall (fire-øyne)
    ├── 2a. Ordinær fire-øyne-flyt
    │       Skrivekallet lagres som bestilling → annen utvikler godkjenner eller avviser
    │       → bestilleren utfører kallet mot mottakerappen.
    ├── 2b. Hasteoverstyring med ettergodkjenning
    │       Bestilleren utfører straks med begrunnelse når saken ikke kan vente,
    │       og en annen utvikler ettergodkjenner eller avviser i etterkant.
    └── 2c. Manuell avstemming
            Reserveprosedyre når et sendt skrivekall blir stående i KJORER
            uten HTTP-svar, slik at utfallet avklares uten dobbeltutførelse.
```

### Hvorfor disse valgene er gjort

| Valg | Hvorfor vi har organisert det slik | Hvilken nytte det gir |
|---|---|---|
| **Innsyn og skrivekall som to uavhengige løp** | Lesing endrer ikke data og skal ikke stoppes i en kø. Skriving endrer innbygger- eller behandlingsdata og trenger uavhengig kontroll. | Hver handling får riktig kontrollnivå uten unødig friksjon. Innsynsloggen holder seg enkel (`INTENSJON` til `FULLFORT` eller `FEILET`) uten kølogikk, mens bestillinger får utløpsfrist, integritetskontroll og vern mot dobbeltutførelse uten å komplisere leseflyter. |
| **Gruppert handlingsrad med felles livsløp per kall** | En sidevisning i Administrasjon kan gjøre flere parallelle kall, og både forsøket og utfallet har verdi i etterkant. | Kall som deler `Nav-Handling-Id`, miljø, avsenderklient, aktør og subjekt samles i én rad i `innsynslogg` med en `kall`-liste (JSONB). Hvert enkelt kall starter som `INTENSJON` før data hentes og avsluttes som `FULLFORT` eller `FEILET`. Ny handling (eller reload) får ny `handling_id` og ny rad. |
| **Fleksible subjekttyper i innsynsloggen** | Oppslag gjelder ulike ting: en konkret innbygger, en enkeltbehandling, en annen teknisk ressurs, eller en generell driftsliste. | `subjekt` peker på *det som ble slått opp*, og `subjekt_type` skiller mellom person (`PERSON_ID` når POPP-ID finnes, `FNR` bare når flyten allerede bruker FNR), behandling (`BEHANDLING`), annen ressurs (lagret direkte med ressurstypen, f.eks. `PGI_HENDELSE`, `PGI_OPPFOLGING`, `PGI` eller `FIL`) og driftslister uten subjekt (`null`) for å unngå kunstige personoppslag. |
| **Egne spor for hasteoverstyring og avstemming** | Vanlige endringer skal godkjennes på forhånd. Kritiske produksjonssaker kan ikke alltid vente. Transportfeil midt i et skrivekall gir ukjent utfall. | Teamet slipper å omgå Godkjenner i hastesaker (hasteoverstyring bevarer begrunnelse og krav om ettergodkjenning), og unngår dobbeltutførelse ved ukjent transportfeil (manuell avstemming i stedet for blindt gjenforsøk). |
| **Felles Q-instans med streng miljøisolasjon** | Teamet trenger lav driftskostnad i testmiljøene, men saker fra ett Q-miljø må aldri kunne påvirke et annet. | Q0, Q1, Q2 og Q5 deler én instans og én database, mens prod kjører helt separat. Miljøet utledes fra tokenets miljøscope, lagres uforanderlig på hver rad og brukes på alle oppslag, beslutninger og utgående kall. |

### Hvordan dette styrer bruken av Godkjenner

1. **Administrasjon skal lese eller utføre en operasjon via Godkjenner (person, PGI, inntekt, fødselsår):**
   - Send kallet til Godkjenner med valgfri `Nav-Handling-Id`-header for å samle parallelle kall fra samme sidevisning i én rad.
   - Godkjenner registrerer `INTENSJON`, utfører kallet mot POPP med brukerens OBO-token, avslutter kallet som `FULLFORT` eller `FEILET` og returnerer svaret.
   - For flyter som ennå ikke går via egne Godkjenner-endepunkter kan Administrasjon registrere `INTENSJON` og avslutte kallet direkte via innsynslogg-API-et.
2. **Administrasjon skal gjøre et POL-innsyn:**
   - Send `personId`, obligatorisk 11-sifret `fnr` og `begrunnelse` til Godkjenner.
   - Godkjenner kjører det samme innsynslivsløpet internt (`INTENSJON` → henter POPP og AFP API og kontrollerer `personId`/`fnr` → `FULLFORT` eller `FEILET`), og returnerer dataene. Administrasjon bygger deretter Excel-filen lokalt uten etterfølgende kvittering til Godkjenner.
3. **Administrasjon skal endre data i POPP eller Omsorg (`POST`, `PUT`, `PATCH`, `DELETE`):**
   - Send skrivekallet gjennom Godkjenner. Bestillingen lagres uten at mottakerappen kalles.
   - En annen utvikler godkjenner eller avviser bestillingen fra arbeidskøen.
   - Bestilleren utfører selv kallet etter godkjenning.
   - Ved kritisk hastesak kan bestilleren hasteoverstyre med begrunnelse, men saken må ettergodkjennes etterpå.
   - Hvis utførelsen henger i `KJORER` etter 2 minutter, sjekker en utvikler mottakerappen og avstemmer utfallet manuelt.

## Ansvarsdeling

| Part | Ansvar |
|---|---|
| **Administrasjon (innringer)** | Sender operasjoner (POL, person, PGI, inntekt, fødselsår) og godkjenningspliktige skrivekall til Godkjenner med gyldig bruker-JWT og nøyaktig ett aktivt miljøscope (`miljo.q0`, `miljo.q1`, `miljo.q2`, `miljo.q5` eller `miljo.prod`). Sender felles `Nav-Handling-Id` når flere parallelle kall hører til samme sidevisning eller oppdatering. Bygger Excel-filen lokalt etter POL-innsyn. |
| **POPP og Omsorg (mottakere)** | Eier faglig validering av sti og innhold i skrivekall. Ved godkjent utførelse mottar POPP bestillerens OBO-token (forventet grunnlag for `ENDRET_AV` fra `NAVident`) samt headerne `Nav-Godkjenning-Id` og `Nav-Godkjenning-Digest`. Omsorg mottar maskintoken, `Nav-Delegert-Ident` med bestillerens `NAVident` og godkjenningsheaderne. |
| **Utviklere i teamet** | Alle skrivemetoder (`POST`, `PUT`, `PATCH`, `DELETE`) i bestillingsmottaket krever godkjenning. Bestilleren kan ikke godkjenne eller avvise egen bestilling. Bare bestilleren kan utføre en godkjent bestilling eller starte hasteoverstyring. Godkjenning alene endrer ikke data i POPP eller Omsorg. Ingen varsling sendes automatisk: teamet sjekker ventelisten selv. |
| **Drift og internkontroll** | Én instans og database deles av Q0, Q1, Q2 og Q5 (`dev-gcp`), med POPP-mål per Q-miljø og felles AFP- og Omsorg-mål per deploy. Prod (`prod-gcp`) har egen instans og database. Miljøisolasjon håndheves på serversiden ved hvert oppslag, hver beslutning og i bestillingens digest. Databasetriggere hindrer `UPDATE` og `DELETE` på `bestillingslogg`, og hindrer `DELETE` samt gjentatt eller innholdsendrende `UPDATE` på `innsynslogg` (triggere blokkerer ikke `TRUNCATE`). |

## Begreper

| Begrep | Betydning |
|---|---|
| **Innsynslogg** | Varig handlingsrad i `innsynslogg` med `handling_id`, valgfritt subjekt, begrunnelse, aktør, miljø, avsenderklient og en `kall`-liste (JSONB) der hvert kall har funksjonsnavn og status (`INTENSJON`, `FULLFORT` eller `FEILET`). |
| **Subjekt (i innsynslogg)** | Peker på *det som ble slått opp* (ikke alltid en person). `subjekt_type` er `PERSON_ID` (POPPs person-ID), `FNR` (fødselsnummer), `BEHANDLING` (behandlings-ID) eller ressurstypen direkte for andre identifiserbare objekter (som `PGI_HENDELSE`, `PGI_OPPFOLGING`, `PGI` eller `FIL`). Generelle driftslister logges uten subjekt (`null`). |
| **POL-innsyn** | Samlet uttrekk der Godkjenner henter og identitetskontrollerer data fra POPP og AFP API med brukerens OBO-token, lagrer én rad i `innsynslogg` med POPP `PERSON_ID`, og returnerer samlet svar. |
| **Skrivekall** | Et HTTP-kall med `POST`, `PUT`, `PATCH` eller `DELETE` mot POPP eller Omsorg. `GET` og `HEAD` avvises i bestillingsflyten fordi lesinger ikke hører hjemme i godkjenningskøen. |
| **Bestilling** | Et lagret skrivekall i `bestilling` med opphav (miljø og avsenderklient), bestiller, utløpstid (30 dager), SHA-256-digest over miljø og opprinnelig kall, godkjenningsforløp og utførelsesstatus. |
| **Bestillingslogg** | Append-only hendelseslogg i `bestillingslogg` som dokumenterer godkjenning, avvisning, overstyring, utløp, utførelsesutfall og avstemming for en bestilling. |
| **Hasteoverstyring** | Bestilleren utfører en `NY`-bestilling umiddelbart med begrunnelse. En annen bruker må ettergodkjenne eller avvise etterpå. |
| **Avstemming** | Manuell bekreftelse av utfallet for en utførelse som har stått i `KJORER` i minst 2 minutter uten mottatt HTTP-svar. |

## Detaljerte flyter

### 1. Innsynslogging og POL-innsyn

1. **Handlingsgruppert innsynslogg:** Hvert kall knyttes til en `handling_id` fra `Nav-Handling-Id`-headeren (eller faller tilbake til `Nav-Call-Id` eller en generert UUID). Kall som deler `handling_id`, miljø, avsenderklient, aktør og subjekt samles i én rad i `innsynslogg` med hvert kall i `kall`-listen. Hvert kall starter som `INTENSJON` før data hentes og avsluttes som `FULLFORT` eller `FEILET` (med lukket feilårsak). Det finnes ingen tidsbasert deduplisering på tvers av ulike `handling_id`-verdier. Logger kan leses tilbake per miljø for et tidsrom på inntil 366 dager, med valgfrie filtre på aktør, subjekt, subjekttype og status.
2. **POL-innsyn:**
   - Administrasjon ber om POL-innsyn med `personId`, obligatorisk 11-sifret `fnr` og `begrunnelse`.
   - Godkjenner følger samme livsløp internt: den lagrer først `status = INTENSJON` (`funksjon = "POL_INNSYN"`, `subjekt = PERSON_ID`) før noen kilde kalles (fail-closed hvis databasen ikke kan skrive).
   - Deretter henter den fra POPP og kontrollerer at svaret matcher både `personId` og oppgitt `fnr`, før den henter utleveringer fra AFP API. Begge kallene bruker OBO-token på vegne av den innloggede brukeren.
   - Ved identitetsavvik eller nedstrømsfeil oppdateres intensjonsraden til `status = FEILET` med en generell, PII-fri feilårsak (`IDENTITETSAVVIK`, `NEDSTROMS_HTTP_FEIL`, `NEDSTROMS_UTILGJENGELIG`, `UGYLDIG_SVAR` eller `UKJENT_FEIL`), og ingen persondata returneres.
   - Når begge kilder har svart gyldig, oppdateres raden til `status = FULLFORT` før responsen sendes ut (fail-closed: feiler oppdateringen, returneres ingen data og raden blir stående som `INTENSJON`).
   - Responsen sendes med `Cache-Control: no-store`, og Administrasjon bygger Excel-filen lokalt uten ekstra kall tilbake til Godkjenner.

### 2. Skrivekall med fire-øyne-godkjenning

1. **Bestiller** sender et skrivekall for POPP eller Omsorg (`bestem`, `start-innlesning` eller `hjelpestonad`). Godkjenner verifiserer JWT, `NAVident`, miljøscope (`miljo.*`) og avsenderklient (`azp`).
2. Bare `POST`, `PUT`, `PATCH` og `DELETE` tillates (`GET` og `HEAD` avvises). Kallet lagres i `bestilling` med status `NY`, utløpstid på 30 dager og SHA-256-digest over miljø og opprinnelig JSON. Mottakerappen kalles ikke.
3. Bestillingen dukker opp i arbeidskøen for kallermiljøet (de 100 nyeste sakene som venter på handling). Teamet sjekker ventelisten selv.
4. **Godkjenner** (en annen bruker enn bestilleren) godkjenner bestillingen. Status blir `GODKJENT`, og beslutningen logges i `bestillingslogg` med digest.
5. **Bestilleren** starter utførelsen innen 30 dager (720 timer) fra godkjenningen. Godkjenner kontrollerer bestilleridentitet og at gyldig godkjenningshendelse finnes i `bestillingslogg`.
6. Godkjenner registrerer `KJORER` og `UTFORELSE_STARTET` i én databasetransaksjon før det eksterne kallet sendes.
7. Kallet sendes utenfor transaksjonen til mottakermålet for bestillingens lagrede miljø:
   - **POPP:** bruker bestillerens OBO-token samt `Nav-Godkjenning-Id` og `Nav-Godkjenning-Digest`.
   - **Omsorg:** bruker maskintoken, `Nav-Delegert-Ident` med bestillerens `NAVident` samt `Nav-Godkjenning-Id` og `Nav-Godkjenning-Digest`.
8. Hvis mottakeren svarer, lagres utfallet i en ny transaksjon som `FULLFORT` (`UTFORELSE_FULLFORT`) eller `FEILET` (`UTFORELSE_FEILET`). Ved manglende HTTP-svar blir bestillingen stående i `KJORER` for manuell avstemming.

**Avvisning:** En annen bruker enn bestilleren kan avvise bestillingen med begrunnelse (1–1000 tegn). Status blir `AVIST` (eller `ETTERGODKJENNING_AVVIST` ved ettergodkjenning), og begrunnelsen lagres i `bestillingslogg`.

### 3. Hasteoverstyring og avstemming

- **Hasteoverstyring:** Bestilleren kan hasteutføre en `NY`-bestilling med begrunnelse. Godkjenner lagrer `OVERRIDET` i `bestillingslogg`, setter `KJORER` og sender kallet straks. Etter utførelse krever saken ettergodkjenning (`ETTERGODKJENT` eller `ETTERGODKJENNING_AVVIST`) fra en annen bruker.
- **Avstemming:** Det finnes ingen bakgrunnsjobb eller egen `MÅ_AVSTEMMES`-status. Manuell avstemming er et sikkerhetsnett mot dobbeltutførelse når utfallet av et sendt skrivekall er ukjent:
  - **Hvorfor en bestilling kan bli stående i `KJORER`:** Godkjenner lagrer `KJORER` før HTTP-kallet sendes og lagrer `FULLFORT` eller `FEILET` først når mottakeren svarer. Hvis det ikke kommer noe HTTP-svar tilbake, forblir bestillingen i `KJORER`. Det kan skje ved read timeout (30 sekunder) mens POPP eller Omsorg likevel fullfører og lagrer endringen, ved nettverksbrudd på returen, ved at Godkjenner-poden avsluttes midt i kallet, eller ved databasefeil i Godkjenner etter mottatt svar.
  - **Hvorfor Godkjenner ikke automatisk markerer `FEILET` eller prøver på nytt:** Et HTTP-feilsvar (`4xx`/`5xx`) betyr at mottakeren avviste kallet, og da markerer Godkjenner `FEILET`. Uten HTTP-svar er utfallet genuint ukjent: mottakeren kan allerede ha utført skrivekallet. Fordi skrivekall mot POPP og Omsorg ikke generelt er idempotente, ville automatisk gjenforsøk eller fri opplåsing risikere dobbeltutførelse.
  - **Slik avstemmes saken:** Når en bestilling har stått i `KJORER` i minst 2 minutter (sikkerhetsmargin så man ikke kolliderer med et pågående kall), sjekker en utvikler faktisk tilstand i mottakerappen og registrerer utfallet:
    - `BEKREFTET_UTFORT`: mottakeren utførte kallet. Utførelsen settes til `FULLFORT` med opprinnelig utfører og starttid.
    - `BEKREFTET_IKKE_UTFORT`: mottakeren utførte ikke kallet. Utførelsen settes tilbake til `IKKE_STARTET`, slik at bestilleren kan kjøre bestillingen på nytt uten ny godkjenningsrunde.
    - Hvis utfallet fortsatt er ukjent, blir saken stående uavklart uten automatisk gjenforsøk.

## Identifikatorer og tid

- Database-ID-er i `bestilling`, `bestillingslogg` og `innsynslogg` er `BIGINT GENERATED ALWAYS AS IDENTITY`.
- `NAVident` identifiserer brukeren fra JWT (maks 20 tegn).
- Fødselsnummer er 11 siffer (`FNR` i `innsynslogg`), og POPP person-ID er numerisk (`PERSON_ID` i `innsynslogg`).
- Avsenderklient lagres som UUID fra tokenets `azp`-claim.
- Alle tidspunkter i API og database lagres i UTC (`timestamptz`), ment for lokal visning i `Europe/Oslo`.
