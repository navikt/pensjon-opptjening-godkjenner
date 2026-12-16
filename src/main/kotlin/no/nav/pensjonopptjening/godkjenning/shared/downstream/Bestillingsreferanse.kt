package no.nav.pensjonopptjening.godkjenning.shared.downstream

import no.nav.pensjonopptjening.godkjenning.shared.domain.Sha256Digest
import org.springframework.http.HttpHeaders

data class Bestillingsreferanse(
    val bestillingId: Long,
    val digest: Sha256Digest,
)

internal fun HttpHeaders.settBestillingsreferanse(referanse: Bestillingsreferanse) {
    set("Nav-Godkjenning-Id", referanse.bestillingId.toString())
    set("Nav-Godkjenning-Digest", referanse.digest.value)
}
