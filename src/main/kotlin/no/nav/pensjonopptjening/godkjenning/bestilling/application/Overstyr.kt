package no.nav.pensjonopptjening.godkjenning.bestilling.application

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import java.time.Clock
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Hasteoverstyrt
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestillingslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Overstyring
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.transaction.support.TransactionOperations

class Overstyr(
    private val repository: BestillingRepository,
    private val bestillingsloggRepository: BestillingsloggRepository,
    private val utfører: Bestillingsutfører,
    transactionOperations: TransactionOperations,
    clock: Clock,
) {
    private val utførelsesløp = Utførelsesløp(bestillingsloggRepository, transactionOperations, clock)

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
        if (BestillingDigest.beregn(bestilling.opphav.miljø, bestilling.kall) != bestilling.bestillingsdigest) return ikkeKlar()
        if (bestilling.vurderOverstyring() != LagretBestilling.Overstyringsvurdering.Klar || !bestilling.erBestiltAv(aktør)) {
            return ikkeKlar()
        }
        if (bestilling.utløperAt?.isAfter(tidspunkt) == false) {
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
        val overstyring = Overstyring(aktør, tidspunkt, begrunnelse)
        if (!bestillinger.markerOverstyring(bestilling.id, overstyring)) {
            return ikkeKlar()
        }
        bestillingsloggRepository.opprett(
            NyBestillingslogg(
                bestillingId = bestilling.id,
                aktør = aktør,
                hendelse = Bestillingshendelse.OVERRIDET,
                bestillingsdigest = bestilling.bestillingsdigest,
                opprettetAt = tidspunkt,
                detaljer = begrunnelse.value,
            ),
        )
        return GodkjenningsResultat.Ok(
            Utførelsesløp.Klargjort(bestilling.medForløp(Hasteoverstyrt(overstyring))),
        )
    }

    private fun klargjørNyttHasteforsøk(
        bestillinger: BestillingRepository.Miljøavgrenset,
        bestilling: LagretBestilling,
        aktør: Navident,
        tidspunkt: Instant,
    ): GodkjenningsResultat<Utførelsesløp.Klargjort> {
        if (!bestillinger.krevOverstyringsutførelse(bestilling.id, aktør, tidspunkt)) {
            return ikkeKlar()
        }
        return GodkjenningsResultat.Ok(Utførelsesløp.Klargjort(bestilling, "overstyrt utførelse forsøkt på nytt"))
    }

    private fun ikkeKlar() = GodkjenningsResultat.UgyldigTilstand("Bestilling kan ikke overstyres eller har allerede et utførelseskrav")
}
