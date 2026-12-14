package no.nav.pensjonopptjening.godkjenning.shared.domain

@JvmInline
value class Begrunnelse private constructor(val value: String) {
    companion object {
        fun fra(raw: String): Begrunnelse = Begrunnelse(raw.trim().also {
            require(it.length in 1..1000) { "Begrunnelse må være mellom 1 og 1000 tegn" }
        })
    }
}
