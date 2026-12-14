package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import java.time.Instant
import kotlin.ConsistentCopyVisibility

@ConsistentCopyVisibility
data class Opprettelse private constructor(
    val bestiller: Navident,
    val tidspunkt: Instant,
) {
    companion object {
        operator fun invoke(av: String, tidspunkt: Instant): Opprettelse = Opprettelse(Navident.fra(av), tidspunkt)
    }
}
