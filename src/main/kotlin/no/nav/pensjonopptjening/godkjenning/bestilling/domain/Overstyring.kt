package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident

@ConsistentCopyVisibility
data class Overstyring internal constructor(
    val overstyrtAv: Navident,
    val tidspunkt: Instant,
    val begrunnelse: Begrunnelse,
) {
    companion object {
        operator fun invoke(av: String, tidspunkt: Instant, begrunnelse: String): Overstyring =
            Overstyring(Navident.fra(av), tidspunkt, Begrunnelse.fra(begrunnelse))
    }
}
