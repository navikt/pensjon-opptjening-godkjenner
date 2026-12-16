package no.nav.pensjonopptjening.godkjenning.shared.domain

@JvmInline
value class Sha256Digest(val value: String) {
    init {
        require(format.matches(value)) { "Ugyldig request-digest" }
    }

    private companion object {
        val format = Regex("[0-9a-f]{64}")
    }
}
