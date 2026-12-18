package no.nav.pensjonopptjening.godkjenning.bestilling.application

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller

class Bestillingsoppslag(
    private val bestillingRepository: BestillingRepository,
) {
    fun arbeidsliste(kaller: Kaller) = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø)
        .hentArbeidsliste(kaller.actor)

    fun alle(miljø: Miljø, side: Int = 0, storrelse: Int = 20): List<LagretBestilling> {
        val page = PageRequest(side, storrelse)
        return bestillingRepository.avgrensTilMiljø(miljø).hentAlleBestillinger(page.side, page.storrelse)
    }

    fun en(miljø: Miljø, id: Long): LagretBestilling? =
        bestillingRepository.avgrensTilMiljø(miljø).findById(id)

    fun venter(miljø: Miljø): List<LagretBestilling> =
        bestillingRepository.avgrensTilMiljø(miljø).hentVenteliste(VENTELISTESTØRRELSE)

    companion object {
        private const val VENTELISTESTØRRELSE = 100
    }
}

data class PageRequest(val side: Int, val storrelse: Int) {
    init {
        require(side >= 0) { "Side kan ikke være negativ" }
        require(storrelse in 1..100) { "Størrelse må være mellom 1 og 100" }
    }
}