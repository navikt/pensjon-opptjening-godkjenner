package no.nav.pensjonopptjening.godkjenning.shared.domain

@JvmInline
value class Begrunnelse private constructor(val value: String) {
    companion object {
        const val MAKS_LENGDE = 1000

        fun fraEllerNull(raw: String?): Begrunnelse? =
            raw?.trim()?.takeIf { it.length in 1..MAKS_LENGDE }?.let(::Begrunnelse)

        fun fra(raw: String): Begrunnelse = requireNotNull(fraEllerNull(raw)) {
            "Begrunnelse må være mellom 1 og $MAKS_LENGDE tegn"
        }
    }
}
