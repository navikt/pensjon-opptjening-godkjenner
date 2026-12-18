package no.nav.pensjonopptjening.godkjenning.bestilling.application

import java.time.Clock
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Avstemmingsutfall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestillingslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.transaction.support.TransactionOperations

class Avstemming(
    private val bestillingRepository: BestillingRepository,
    private val bestillingsloggRepository: BestillingsloggRepository,
    private val transactionOperations: TransactionOperations,
    private val clock: Clock,
) {
    fun avstem(
        kaller: Kaller,
        id: Long,
        utfall: Avstemmingsutfall,
        begrunnelse: String,
    ): GodkjenningsResultat<LagretBestilling> {
        val gyldigBegrunnelse = Begrunnelse.fra(begrunnelse)
        val tidspunkt = clock.instant()
        val startetFørEllerVed = tidspunkt.minus(LagretBestilling.AVSTEMMINGSMARGIN)

        return transactionOperations.execute {
            val bestillinger = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø)
            val bestilling = bestillinger.findById(id) ?: return@execute GodkjenningsResultat.IkkeFunnet("Fant ikke bestilling")
            if (!bestilling.kanAvstemmes(tidspunkt)) {
                return@execute GodkjenningsResultat.UgyldigTilstand("Bestilling er ikke klar for avstemming")
            }
            if (!bestillinger.avstem(id, kaller.actor, utfall, tidspunkt, startetFørEllerVed)) {
                return@execute GodkjenningsResultat.UgyldigTilstand("Bestilling ble allerede avstemt")
            }
            val hendelse = when (utfall) {
                Avstemmingsutfall.BEKREFTET_UTFORT -> Bestillingshendelse.AVSTEMT_UTFORT
                Avstemmingsutfall.BEKREFTET_IKKE_UTFORT -> Bestillingshendelse.AVSTEMT_IKKE_UTFORT
            }
            bestillingsloggRepository.opprett(
                NyBestillingslogg(
                    bestillingId = id,
                    aktør = kaller.actor,
                    hendelse = hendelse,
                    bestillingsdigest = bestilling.bestillingsdigest,
                    opprettetAt = tidspunkt,
                    detaljer = gyldigBegrunnelse.value,
                ),
            )
            GodkjenningsResultat.Ok(bestillinger.findById(id) ?: error("Avstemt bestilling kunne ikke leses tilbake"))
        }
    }
}
