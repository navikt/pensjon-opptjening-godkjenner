# pensjon-opptjening-godkjenner

Godkjenner dokumenterer hva teamet gjør gjennom Administrasjon, hvem som utfører handlingen, og hvilken person eller ressurs den gjelder. For endringer som krever fireøynekontroll, lagrer Godkjenner forslaget før det sendes til mottakerappen. Da kan en annen utvikler kontrollere både endringen og begrunnelsen.

Godkjenner har to separate løp:

| Løp | Hva skjer når brukeren sender forespørselen? | Eksempel |
|---|---|---|
| Innsyn | Godkjenner registrerer forsøket, henter data og logger utfallet uten å vente på godkjenning. | Personsøk, inntektshenting, PGI-oppslag og POL-innsyn |
| Bestilling | Godkjenner lagrer forslaget. I normalflyten må en annen bruker godkjenne det før mottakerappen får skrivekallet. | Registrere eller ugyldiggjøre en fødselsårsendring i POPP |

Det er operasjonen som avgjør hvilket løp som brukes. Både et personsøk og en bestilling kan komme inn som `POST`.

## Fireøynekontroll av fødselsårsendringer

### Fra forslag til endring i POPP

1. **Bestilleren** foreslår et nytt fødselsår eller velger en tidligere fødselsårsendring som skal ugyldiggjøres. Bestilleren skriver en begrunnelse og velger **Send til godkjenning** i Administrasjon.
2. **Godkjenner** lagrer bestillingen med status `NY` og returnerer bestillingsnummeret (HTTP 202). POPP er ikke endret. Nye bestillinger utløper ikke automatisk.
3. **En annen bruker** åpner **Godkjenninger** i Administrasjon og kontrollerer personen, den foreslåtte endringen og begrunnelsen. Fødselsåret som ble vist ved bestilling, er et øyeblikksbilde. Godkjenner sjekker ikke på nytt om året er endret i mellomtiden.
4. Brukeren velger **Godkjenn og utfør**. Godkjenner registrerer godkjenningen og starter kallet til POPP. Bestilleren trenger ikke være innlogget.
5. **POPP** validerer og utfører endringen. Ved registrering må POPP returnere en numerisk endrings-ID. Ved ugyldiggjøring markerer POPP den eksisterende endringen som ugyldig i stedet for å slette den.

Godkjenning og utførelse har hver sin status. `GODKJENT` viser at en annen bruker har godkjent forslaget. Først utførelsesstatusen viser hvordan kallet til POPP gikk.

### Hvem står som ansvarlig i POPP?

Ved **Godkjenn og utfør** bruker Godkjenner et token på vegne av den innloggede godkjenneren (On-Behalf-Of, OBO). For fødselsårsendringer sender Godkjenner også bestillerens `NAVident` i `Nav-Delegert-Ident`. POPP bruker bestillerens identitet i `ENDRET_AV` når det delegerte kallet er autorisert. Bestillingsloggen i Godkjenner viser hvem som godkjente og utførte kallet.

POPP krever både autoriteten `PERSON_OPPDATER` og det delegerte scopet `foedselsaar.delegert`. Godkjenner sender bestillingsnummeret i `Nav-Godkjenning-Id` og et fingeravtrykk av bestillingsgrunnlaget i `Nav-Godkjenning-Digest`. Godkjenner kontrollerer grunnlaget mot godkjenningen. POPP kontrollerer formatet på disse verdiene, men slår ikke selv opp godkjenningen.

**Begrunnelsen** forklarer hvorfor endringen er nødvendig og lagres i Godkjenner. Ved registrering får POPP en **referanse** til saken, for eksempel `GODKJENNER-12345` i `REFERANSE`, ikke begrunnelsesteksten.

### Avvise eller trekke en bestilling

- En annen bruker kan velge **Avvis** og oppgi en begrunnelse.
- Bestilleren kan velge **Trekk bestilling** mens saken venter på godkjenning. Bestilleren kan ikke godkjenne eller avvise sin egen bestilling.

Begge handlingene gir status `AVIST`. Bestillingsloggen skiller mellom avvisning og tilbaketrekking og viser hvem som utførte handlingen. Når bestilleren bekrefter avvisningen, setter Godkjenner `utdatert_at` og skjuler saken fra arbeidslisten. Bestillingen og historikken blir liggende i databasen.

## Felles regler for bestillinger

En bestilling er én sak med felles opplysninger om hvem som bestilte, hvilket miljø saken gjelder, begrunnelse, godkjenning og utførelse. Innholdet avhenger av handlingen: Et generelt skrivekall beskriver kallet som skal sendes. En fødselsårssak beskriver enten hvilket fødselsår som skal registreres, eller hvilken eksisterende fødselsårsendring som skal ugyldiggjøres.

Godkjenner bruker typede handlinger internt og lagrer bestillingsgrunnlaget som JSON. Et SHA-256-fingeravtrykk av miljøet og det lagrede grunnlaget brukes til å oppdage endringer. Fingeravtrykket gir ikke i seg selv tilgang til mottakerappen.

Administrasjon får et sammendrag og formatert JSON-tekst til visning, ikke det lagrede utførelsesgrunnlaget. Fødselsårssaker viser person-ID og relevante opplysninger om endringen. Generelle skrivekall viser mottaker, metode og sti, uten query eller request-body. Grunnlaget og bestillingsloggen beholdes for senere historikk; arbeidslisten er ikke en historikkvisning.

Fødselsårsendringer har egne skjemaer og sender `begrunnelse` i forespørselen. Det generelle bestillingsmottaket for POPP og Omsorg tar imot `POST`, `PUT`, `PATCH` og `DELETE` med begrunnelsen i `Nav-Begrunnelse`. Også for generelle skrivebestillinger starter en annen bruker utførelsen med **Godkjenn og utfør**. Omsorg mottar et maskintoken og bestillerens identitet i `Nav-Delegert-Ident`.

### Hasteoverstyring

Hvis saken ikke kan vente, kan bestilleren oppgi en egen begrunnelse for hasteoverstyringen og starte utførelsen uten forhåndsgodkjenning. En annen bruker må deretter ettergodkjenne eller avvise. En avvisning i etterkant reverserer ikke endringen i mottakerappen.

### Når utfallet er ukjent

Godkjenner lagrer `KJORER` og loggfører starten i én databasetransaksjon før skrivekallet sendes. Selve HTTP-kallet skjer utenfor transaksjonen. Godkjenner lagrer utfallet og loggfører det i en ny transaksjon.

Hvis forbindelsen brytes, kan mottakeren ha lagret endringen selv om Godkjenner ikke fikk svar. Saken kan også bli stående i `KJORER` hvis POPP ikke returnerer en endrings-ID ved registrering, eller hvis Godkjenner ikke får lagret utfallet. Godkjenner prøver ikke automatisk på nytt.

Etter minst to minutter kan en utvikler kontrollere resultatet i mottakerappen og avstemme saken manuelt:

| Hva viser kontrollen? | Hva gjør du? |
|---|---|
| Mottakeren utførte kallet | Velg **Bekreftet utført**. Utførelsen får status `FULLFORT`. |
| Mottakeren utførte ikke kallet | Velg **Bekreftet ikke utført**. Utførelsen går tilbake til `IKKE_STARTET`, slik at et nytt forsøk er mulig. |
| Utfallet er fortsatt ukjent | La saken stå uavklart. Tiden som har gått, er ikke bevis på at kallet feilet. |

Mottakerappen har ansvaret for eventuell videre asynkron behandling. Godkjenner følger ikke opp hver enkelt aktivitet etter at mottakeren har bekreftet kallet.

## Innsyn uten godkjenningskø

Godkjenner registrerer `INTENSJON` før det henter data. Hvert kall får deretter status `FULLFORT` eller `FEILET`. En åpen intensjon viser at forsøket er registrert, men at utfallet ikke er registrert.

For PGI-kall kan et gyldig JSON-svar med HTTP 200 gi `FULLFORT` selv om POPP svarer med `suksess: false`. Statusen viser da at Godkjenner mottok svaret. Den bekrefter ikke at POPP lagret eller endret data.

### Flere kall fra samme handling

En sidevisning kan hente både PGI-status og flere feillister. Administrasjon kan sende samme `Nav-Handling-Id` for disse kallene. Godkjenner samler kall med samme handlings-ID, miljø, avsenderklient, aktør og subjekt i én rad i `innsynslogg`. Hvert kall har sin egen status i JSONB-listen `kall`. En ny handlings-ID gir en ny rad, selv om kallene gjentas rett etter hverandre.

Subjektet er det som ble slått opp. Et personsøk kan ha fødselsnummer (`FNR`) som subjekt, mens et oppslag med POPPs person-ID bruker `PERSON_ID`. Andre oppslag kan gjelde en behandling eller en PGI-hendelse. En generell driftsliste har ikke ett bestemt subjekt. Godkjenner registrerer derfor ikke et personoppslag for alle som står på listen.

### POL-innsyn

1. Administrasjon sender `personId`, fødselsnummer og begrunnelse. Godkjenner registrerer forsøket med POPPs person-ID som subjekt.
2. Godkjenner henter data fra POPP og kontrollerer både person-ID og fødselsnummer før det henter utleveringer fra AFP API. Begge kallene skjer på vegne av den innloggede brukeren.
3. Ved identitetsavvik eller feil fra en kilde registrerer Godkjenner `FEILET` med en generell feilårsak og returnerer ikke persondata.
4. Når begge svarene er kontrollert, registrerer Godkjenner `FULLFORT` før det returnerer dataene med `Cache-Control: no-store`. Hvis utfallet ikke kan lagres, får ikke Administrasjon dataene.

Administrasjon lager Excel-filen etterpå. `FULLFORT` bekrefter derfor uthentingen fra POPP og AFP API, ikke at filen ble laget eller lastet ned.

## Miljø og lagring

Q0, Q1, Q2 og Q5 deler én Godkjenner-instans og én PostgreSQL-database i `dev-gcp`. Hvert Q-miljø har eget POPP-mål. AFP API og Omsorg har felles mål på tvers av Q-miljøene. Produksjon har egen instans og database i `prod-gcp`.

Godkjenner utleder miljøet fra ett aktivt miljøscope i brukertokenet, for eksempel `miljo.q2`. `NAVident` identifiserer brukeren og `azp` identifiserer avsenderklienten. Godkjenner avgrenser arbeidslisten og beslutningene til brukerens autoriserte miljø. Ved utførelse velger Godkjenner mottaker ut fra bestillingens lagrede miljø.

PostgreSQL tildeler radene numeriske ID-er. `bestilling` inneholder grunnlaget og gjeldende status. `bestillingslogg` bevarer hendelsene for bestillingen. `innsynslogg` oppdateres når nye kall legges til eller får et utfall. Tidspunkter representeres som `Instant` i Kotlin og `timestamptz` i PostgreSQL.
