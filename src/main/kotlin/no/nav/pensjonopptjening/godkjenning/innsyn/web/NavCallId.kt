package no.nav.pensjonopptjening.godkjenning.innsyn.web

import no.nav.pensjonopptjening.godkjenning.innsyn.domain.KorrelasjonsId

@JvmInline
internal value class NavCallId private constructor(private val verdi: String) {
    fun tilKorrelasjonsId(): KorrelasjonsId = KorrelasjonsId.fra(verdi)

    companion object {
        private val format = Regex("^[A-Za-z0-9._:-]{1,100}$")

        fun fraHeader(råVerdi: String?): NavCallId? =
            råVerdi?.takeIf(format::matches)?.let(::NavCallId)
    }
}
