package no.nav.pensjonopptjening.godkjenning.bestilling.application

import java.time.Clock
import java.time.Duration
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BeslutningRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.RevisjonsloggRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.UpdateResult
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.toUpdateResult
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.transaction.PlatformTransactionManager

class Utfør(
    private val bestillingRepository: BestillingRepository,
    private val beslutningRepository: BeslutningRepository,
    private val revisjonsloggRepository: RevisjonsloggRepository,
    private val utfører: Bestillingsutfører,
    transactionManager: PlatformTransactionManager,
    clock: Clock,
) {
    private val utførelsesløp = Utførelsesløp(revisjonsloggRepository, transactionManager, clock)
    private val godkjenningensGyldighet = Duration.ofDays(30)

    fun utfør(kaller: Kaller, id: Long): GodkjenningsResultat<LagretBestilling> {
        val aktør = kaller.actor
        val bestillinger = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø)
        return utførelsesløp.kjør(bestillinger, aktør, { startetAt ->
            krevUtførelse(bestillinger, id, aktør, startetAt)
        }, utfører::utfør)
    }

    private fun krevUtførelse(
        bestillinger: BestillingRepository.Miljøavgrenset,
        id: Long,
        aktør: Navident,
        startetAt: Instant,
    ): GodkjenningsResultat<Utførelsesløp.Klargjort> {
        val bestilling = bestillinger.findById(id)
            ?: return GodkjenningsResultat.IkkeFunnet("Fant ikke bestilling med ID $id")
        if (bestilling.status != LagretBestilling.Bestillingsstatus.GODKJENT || bestilling.tilstand != LagretBestilling.Tilstand.KlarForUtførelse) return ikkeKlar()
        if (!bestilling.erBestiltAv(aktør)) {
            return GodkjenningsResultat.UgyldigTilstand("Bare bestilleren kan utføre en godkjent bestilling")
        }

        val godkjenningsfrist = startetAt.minus(godkjenningensGyldighet)
        val godkjentAt = beslutningRepository.sisteGodkjentTidspunkt(id, bestilling.bestillingsdigest)
        if (godkjentAt?.isAfter(godkjenningsfrist) != true) return markerUtløpt(bestillinger, bestilling, aktør, startetAt)

        if (bestillinger.claimUtførelse(id, aktør.value, startetAt, godkjenningsfrist).toUpdateResult() != UpdateResult.Changed) return ikkeKlar()
        return GodkjenningsResultat.Ok(Utførelsesløp.Klargjort(bestilling))
    }

    private fun ikkeKlar() = GodkjenningsResultat.UgyldigTilstand("Bestilling er ikke klar for utførelse")

    private fun markerUtløpt(bestillinger: BestillingRepository.Miljøavgrenset, bestilling: LagretBestilling, aktør: Navident, tidspunkt: Instant): GodkjenningsResultat.Feil {
        if (bestillinger.markerUtløpt(bestilling.id, aktør.value, tidspunkt).toUpdateResult() != UpdateResult.Changed) return ikkeKlar()
        revisjonsloggRepository.opprettLogg(
            Revisjonslogg.Ny(
                bestillingId = bestilling.id, aktør = aktør, action = Revisjonshendelse.EXPIRED,
                bestillingsdigest = bestilling.bestillingsdigest, opprettetAt = tidspunkt,
            ),
        )
        return GodkjenningsResultat.Utløpt("Godkjenningen er utløpt; bestillingen må bestilles og godkjennes på nytt")
    }
}
