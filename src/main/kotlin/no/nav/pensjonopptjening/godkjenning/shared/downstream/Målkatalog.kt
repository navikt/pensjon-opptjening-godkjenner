package no.nav.pensjonopptjening.godkjenning.shared.downstream

import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø

/** Holder URL og Azure-scope samlet, så transporten bruker samme valgte mål for HTTP-kallet og tokenforespørselen. */
data class Mål(val baseUrl: String, val scope: String)

class Miljømål internal constructor(
    val popp: Mål,
    val afp: Mål,
    val omsorgBestem: Mål,
    val omsorgStartInnlesning: Mål,
    val omsorgHjelpestønad: Mål,
)

/** POPP har eget mål per aktivt miljø; AFP og Omsorg har ett felles mål per deploy. */
class Målkatalog(
    private val poppPerMiljø: Map<Miljø, Mål>,
    private val afp: Mål,
    private val omsorgBestem: Mål,
    private val omsorgStartInnlesning: Mål,
    private val omsorgHjelpestønad: Mål,
) {
    init {
        require(poppPerMiljø.isNotEmpty()) { "Målkatalogen må ha minst ett POPP-mål" }
    }

    fun forMiljø(miljø: Miljø): Miljømål {
        val popp = checkNotNull(poppPerMiljø[miljø]) { "Mangler konfigurert POPP-mål for ${miljø.name}" }
        return Miljømål(
            popp = popp,
            afp = afp,
            omsorgBestem = omsorgBestem,
            omsorgStartInnlesning = omsorgStartInnlesning,
            omsorgHjelpestønad = omsorgHjelpestønad,
        )
    }
}
