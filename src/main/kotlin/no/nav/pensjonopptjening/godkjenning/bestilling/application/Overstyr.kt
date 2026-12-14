package no.nav.pensjonopptjening.godkjenning.bestilling.application

import java.time.Clock
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Beslutning
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Hasteoverstyrt
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Overstyring
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BeslutningRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.RevisjonsloggRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.UpdateResult
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.toUpdateResult
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.transaction.PlatformTransactionManager

class Overstyr(
    private val repository: BestillingRepository,
    private val beslutningRepository: BeslutningRepository,
    private val revisjonsloggRepository: RevisjonsloggRepository,
    private val utfører: Bestillingsutfører,
    transactionManager: PlatformTransactionManager,
    clock: Clock,
) {
    private val utførelsesløp = Utførelsesløp(revisjonsloggRepository, transactionManager, clock)

    fun utfør(kaller: Kaller, id: Long, begrunnelse: String): GodkjenningsResultat<LagretBestilling> {
        val aktør = kaller.actor
        val gyldigBegrunnelse = Begrunnelse.fra(begrunnelse)
        val bestillingerIMiljøet = repository.avgrensTilMiljø(kaller.opphav.miljø)

        return utførelsesløp.kjør(bestillingerIMiljøet, aktør, { tidspunkt ->
            krevOverstyring(bestillingerIMiljøet, id, aktør, gyldigBegrunnelse, tidspunkt)
        }, utfører::utfør)
    }

    private fun krevOverstyring(
        bestillinger: BestillingRepository.Miljøavgrenset,
        id: Long,
        aktør: Navident,
        begrunnelse: Begrunnelse,
        tidspunkt: Instant,
    ): GodkjenningsResultat<Utførelsesløp.Klargjort> {
        val bestilling = bestillinger.findById(id) ?: return GodkjenningsResultat.IkkeFunnet("Fant ikke bestilling")
        if (bestilling.vurderOverstyring() != LagretBestilling.Overstyringsvurdering.Klar || !bestilling.erBestiltAv(aktør)) {
            return ikkeKlar()
        }
        if (!bestilling.utløperAt.isAfter(tidspunkt)) {
            return GodkjenningsResultat.Utløpt("Bestilling er utløpt")
        }

        return when (bestilling.forløp) {
            is Ordinær -> klargjørFørsteHasteutførelse(bestillinger, bestilling, aktør, begrunnelse, tidspunkt)
            is Hasteoverstyrt -> klargjørNyttHasteforsøk(bestillinger, bestilling, aktør, tidspunkt)
        }
    }

    private fun klargjørFørsteHasteutførelse(
        bestillinger: BestillingRepository.Miljøavgrenset,
        bestilling: LagretBestilling,
        aktør: Navident,
        begrunnelse: Begrunnelse,
        tidspunkt: Instant,
    ): GodkjenningsResultat<Utførelsesløp.Klargjort> {
        if (bestillinger.markerOverride(bestilling.id, aktør.value, begrunnelse.value, tidspunkt).toUpdateResult() != UpdateResult.Changed) {
            return ikkeKlar()
        }
        registrerOverstyringsbeslutning(bestilling, aktør, begrunnelse, tidspunkt)
        return GodkjenningsResultat.Ok(
            Utførelsesløp.Klargjort(bestilling.medForløp(Hasteoverstyrt(Overstyring(aktør.value, tidspunkt, begrunnelse.value)))),
        )
    }

    private fun klargjørNyttHasteforsøk(
        bestillinger: BestillingRepository.Miljøavgrenset,
        bestilling: LagretBestilling,
        aktør: Navident,
        tidspunkt: Instant,
    ): GodkjenningsResultat<Utførelsesløp.Klargjort> {
        if (bestillinger.claimOverrideExecution(bestilling.id, aktør.value, tidspunkt).toUpdateResult() != UpdateResult.Changed) {
            return ikkeKlar()
        }
        return GodkjenningsResultat.Ok(Utførelsesløp.Klargjort(bestilling, "overstyrt utførelse forsøkt på nytt"))
    }

    private fun registrerOverstyringsbeslutning(
        bestilling: LagretBestilling,
        aktør: Navident,
        begrunnelse: Begrunnelse,
        tidspunkt: Instant,
    ) {
        beslutningRepository.opprettBeslutning(
            Beslutning.Ny(
                bestillingId = bestilling.id, besluttetAv = aktør, besluttetAt = tidspunkt,
                beslutning = Beslutning.Beslutningstype.OVERRIDET, bestillingsdigest = bestilling.bestillingsdigest,
                begrunnelse = begrunnelse,
            ),
        )
        revisjonsloggRepository.opprettLogg(
            Revisjonslogg.Ny(
                bestillingId = bestilling.id, aktør = aktør, action = Revisjonshendelse.OVERRIDET,
                detaljer = begrunnelse.value, bestillingsdigest = bestilling.bestillingsdigest,
                opprettetAt = tidspunkt,
            ),
        )
    }

    private fun ikkeKlar() = GodkjenningsResultat.UgyldigTilstand("Bestilling kan ikke overstyres eller har allerede et utførelseskrav")
}
