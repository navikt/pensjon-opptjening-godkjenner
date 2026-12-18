package no.nav.pensjonopptjening.godkjenning.bestilling.web

import java.time.Clock
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshandling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Fødselsårsendring
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Skrivekall
import tools.jackson.databind.ObjectMapper

class BestillingPresenter(private val clock: Clock, objectMapper: ObjectMapper) {
    private val visningsformat = objectMapper.writerWithDefaultPrettyPrinter()

    fun tilVisning(bestilling: LagretBestilling, bestiltAvInnloggetBruker: Boolean): BestillingVisning =
        BestillingVisning(
            bestillingId = bestilling.id.toString(),
            bestillingsstatus = bestilling.status,
            bestiller = bestilling.opprettelse.bestiller,
            bestillingsbegrunnelse = bestilling.kall.begrunnelse,
            bestiltAvInnloggetBruker = bestiltAvInnloggetBruker,
            sammendrag = sammendrag(bestilling.kall.handling),
            innhold = visningsformat.writeValueAsString(visningsfelter(bestilling.kall.handling)),
            utførelsesstatus = bestilling.utførelse.status,
            hastebegrunnelse = (bestilling.forløp as? Bestillingsforløp.Hasteoverstyrt)?.overstyring?.begrunnelse,
            tillatteHandlinger = bestilling.tillatteHandlinger(clock.instant()).toList(),
        )

    private fun sammendrag(handling: Bestillingshandling): String = when (handling) {
        is Fødselsårsendring.Registrer -> "Registrer fødselsår for person ${handling.personId.value}"
        is Fødselsårsendring.Ugyldiggjør -> "Ugyldiggjør fødselsårsendring for person ${handling.personId.value}"
        is Skrivekall -> "${handling.mottaker.name}: ${handling.method.name} ${handling.path.value}"
    }

    private fun visningsfelter(handling: Bestillingshandling) = when (handling) {
        is Fødselsårsendring.Registrer -> mapOf(
            "personId" to handling.personId.value,
            "tidligereFødselsår" to handling.tidligereFødselsår?.verdi,
            "foreslåttFødselsår" to handling.nyttFødselsår.verdi,
        )
        is Fødselsårsendring.Ugyldiggjør -> mapOf(
            "personId" to handling.personId.value,
            "endringId" to handling.endringId.toString(),
            "tidligereFødselsår" to handling.tidligereFødselsår?.verdi,
        )
        is Skrivekall -> mapOf(
            "mottaker" to handling.mottaker.name,
            "metode" to handling.method.name,
            "sti" to handling.path.value,
        )
    }
}
