package no.nav.pensjonopptjening.godkjenning.bestilling.web

import java.time.Clock
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Mottaker
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse

class BestillingPresenter(private val clock: Clock) {
    fun tilVisning(bestilling: LagretBestilling): BestillingVisning {
        val overstyring = (bestilling.forløp as? Bestillingsforløp.Hasteoverstyrt)?.overstyring
        return BestillingVisning(
            bestillingId = bestilling.id.toString(),
            app = bestilling.kall.validert.mottaker.name,
            approval = BestillingVisning.Beslutningsinfo(
                status = bestilling.status.name,
                approvalStatus = bestilling.beslutningsstatus.wireValue,
            ),
            creation = BestillingVisning.Opprettelsesinfo(
                opprettetAv = bestilling.opprettelse.bestiller.value,
                opprettetAt = bestilling.opprettelse.tidspunkt,
                utløperAt = bestilling.utløperAt,
            ),
            parameterSammendrag = sammendragAvSkrivekall(bestilling),
            execution = tilUtførelsesinfo(bestilling.utførelse),
            override = BestillingVisning.Overstyringsinfo(
                executionPath = if (overstyring != null) "OVERRIDE_EXECUTED" else "PRE_APPROVAL",
                overrideAv = overstyring?.overstyrtAv?.value,
                overrideAt = overstyring?.tidspunkt,
                overrideEligible = bestilling.vurderOverstyring() == LagretBestilling.Overstyringsvurdering.Klar,
                overrideBegrunnelse = overstyring?.begrunnelse?.value,
            ),
            tillatteHandlinger = bestilling.tillatteHandlinger(clock.instant()).map { it.name },
        )
    }

    private fun tilUtførelsesinfo(utførelse: Utførelse): BestillingVisning.Utførelsesinfo {
        val påbegynt = utførelse as? Utførelse.Påbegynt
        val avsluttet = utførelse as? Utførelse.Avsluttet
        return BestillingVisning.Utførelsesinfo(
            utførelsesStatus = utførelse.status.name,
            utførtAv = påbegynt?.utfører?.value,
            utførelsesStartetAt = påbegynt?.startetAt,
            utførelsesAvsluttetAt = avsluttet?.avsluttetAt,
            utførelsesFeil = (utførelse as? Utførelse.Feilet)?.feil,
            utførelsesHttpStatus = avsluttet?.httpStatus,
        )
    }

    private fun sammendragAvSkrivekall(bestilling: LagretBestilling): String {
        val kall = bestilling.kall.validert
        val prefiks = if (kall.mottaker == Mottaker.POPP) "" else "${kall.mottaker.name}: "
        return "$prefiks${kall.method.name()} ${kall.path.value}"
    }
}
