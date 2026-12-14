package no.nav.pensjonopptjening.godkjenning.shared.downstream

import org.springframework.http.HttpHeaders

data class Bestillingsreferanse(
    val bestillingId: Long,
    val digest: String,
) {
    init {
        require(SHA256_HEX.matches(digest)) { "Ugyldig request-digest" }
    }

    private companion object {
        val SHA256_HEX = Regex("[0-9a-f]{64}")
    }
}

internal fun HttpHeaders.settBestillingsreferanse(referanse: Bestillingsreferanse) {
    set("Nav-Godkjenning-Id", referanse.bestillingId.toString())
    set("Nav-Godkjenning-Digest", referanse.digest)
}
