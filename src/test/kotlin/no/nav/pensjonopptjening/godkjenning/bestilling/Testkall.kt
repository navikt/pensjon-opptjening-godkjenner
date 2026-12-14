package no.nav.pensjonopptjening.godkjenning.bestilling

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest

import java.time.Instant
import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretSkrivekall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.SkrivekallJson
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import tools.jackson.databind.json.JsonMapper

fun testkall(json: String = """{"target":"POPP","method":"POST","path":"/behandling"}"""): LagretSkrivekall =
    SkrivekallJson(JsonMapper.builder().build()).les(json)

internal fun lagretTestbestilling(
    opphav: Opphav,
    utløperAt: Instant,
    kall: LagretSkrivekall,
    opprettelse: Opprettelse,
    id: Long = 1L,
    utførelse: Utførelse = Utførelse.IkkeStartet,
    forløp: Bestillingsforløp = Bestillingsforløp.Ordinær(),
): LagretBestilling = LagretBestilling.fraLagret(
    id = id,
    opphav = opphav,
    utløperAt = utløperAt,
    kall = kall,
    bestillingsdigest = BestillingDigest.beregn(opphav.miljø, kall),
    opprettelse = opprettelse,
    utførelse = utførelse,
    forløp = forløp,
)

fun testkaller(ident: String, miljø: Miljø = Miljø.Q2): Kaller =
    Kaller(Navident.fra(ident), Opphav(miljø, KlientId(UUID.randomUUID())))
