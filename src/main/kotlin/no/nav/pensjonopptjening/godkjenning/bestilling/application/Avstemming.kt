package no.nav.pensjonopptjening.godkjenning.bestilling.application

import java.time.Clock
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Avstemmingsutfall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingstilstandsregler
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.RevisjonsloggRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.UpdateResult
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.toUpdateResult
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate

class Avstemming(
    private val bestillingRepository: BestillingRepository,
    private val revisjonsloggRepository: RevisjonsloggRepository,
    transactionManager: PlatformTransactionManager,
    private val clock: Clock,
) {
    private val tx = TransactionTemplate(transactionManager)

    fun avstem(
        kaller: Kaller,
        id: Long,
        utfall: Avstemmingsutfall,
        begrunnelse: String,
    ): GodkjenningsResultat<LagretBestilling> {
        val gyldigBegrunnelse = Begrunnelse.fra(begrunnelse)
        val tidspunkt = clock.instant()
        val startetFørEllerVed = tidspunkt.minus(Bestillingstilstandsregler.AVSTEMMINGSMARGIN)

        return tx.execute {
            val bestillinger = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø)
            val bestilling = bestillinger.findById(id) ?: return@execute GodkjenningsResultat.IkkeFunnet("Fant ikke bestilling")
            if (!bestilling.kanAvstemmes(tidspunkt)) {
                return@execute GodkjenningsResultat.UgyldigTilstand("Bestilling er ikke klar for avstemming")
            }
            if (bestillinger.avstem(id, kaller.actor.value, utfall, tidspunkt, startetFørEllerVed).toUpdateResult() != UpdateResult.Changed) {
                return@execute GodkjenningsResultat.UgyldigTilstand("Bestilling ble allerede avstemt")
            }
            val action = when (utfall) {
                Avstemmingsutfall.BEKREFTET_UTFORT -> Revisjonshendelse.AVSTEMT_UTFORT
                Avstemmingsutfall.BEKREFTET_IKKE_UTFORT -> Revisjonshendelse.AVSTEMT_IKKE_UTFORT
            }
            revisjonsloggRepository.opprettLogg(
                Revisjonslogg.Ny(
                    bestillingId = id, aktør = kaller.actor, action = action,
                    detaljer = gyldigBegrunnelse.value, bestillingsdigest = bestilling.bestillingsdigest,
                    opprettetAt = tidspunkt,
                ),
            )
            GodkjenningsResultat.Ok(bestillinger.findById(id) ?: error("Avstemt bestilling kunne ikke leses tilbake"))
        }
    }
}
