package no.nav.pensjonopptjening.godkjenning.bestilling.application

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import java.time.Clock
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Hasteoverstyrt
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestillingslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.transaction.support.TransactionOperations

class Godkjenn(
    private val bestillingRepository: BestillingRepository,
    private val bestillingsloggRepository: BestillingsloggRepository,
    private val transactionOperations: TransactionOperations,
    private val clock: Clock,
) {
    private val log = AppLogger(Godkjenn::class)

    fun utfør(kaller: Kaller, id: Long): GodkjenningsResultat<Pair<LagretBestilling, Instant>> =
        transactionOperations.execute { utførITransaksjon(kaller, id) }

    private fun utførITransaksjon(kaller: Kaller, id: Long): GodkjenningsResultat<Pair<LagretBestilling, Instant>> {
        val actor = kaller.actor
        val bestillinger = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø)
        val bestilling = bestillinger.findById(id) ?: return GodkjenningsResultat.IkkeFunnet("Fant ikke bestilling med ID $id")

        if (BestillingDigest.beregn(kaller.opphav.miljø, bestilling.kall) != bestilling.bestillingsdigest) {
            return GodkjenningsResultat.UgyldigTilstand("Endret bestillingsgrunnlag")
        }
        val tidspunkt = clock.instant()
        when (val vurdering = bestilling.vurderBeslutning(tidspunkt)) {
            LagretBestilling.Beslutningsvurdering.KlarForGodkjenning,
            LagretBestilling.Beslutningsvurdering.KlarForEttergodkjenning -> Unit

            LagretBestilling.Beslutningsvurdering.Utløpt -> {
                if (!bestillinger.endreStatusHvisUendret(bestilling, LagretBestilling.Bestillingsstatus.UTLOPT, actor, tidspunkt)) {
                    return GodkjenningsResultat.UgyldigTilstand("Bestillingen er endret. Hent den på nytt.")
                }
                bestillingsloggRepository.opprett(
                    NyBestillingslogg(
                        bestillingId = id,
                        aktør = actor,
                        hendelse = Bestillingshendelse.EXPIRED,
                        bestillingsdigest = bestilling.bestillingsdigest,
                        opprettetAt = tidspunkt,
                        detaljer = "approval expired",
                    ),
                )
                return GodkjenningsResultat.Utløpt("Bestilling $id er utløpt")
            }

            LagretBestilling.Beslutningsvurdering.UtførelsePågår ->
                return GodkjenningsResultat.UgyldigTilstand("Bestilling $id venter på at overstyrt utførelse skal fullføres")

            is LagretBestilling.Beslutningsvurdering.IkkeKlar ->
                return GodkjenningsResultat.UgyldigTilstand("Bestilling $id kan ikke godkjennes i tilstand ${vurdering.tilstand}")
        }
        if (bestilling.erBestiltAv(actor)) {
            return GodkjenningsResultat.MakerErChecker("Kan ikke godkjenne egen bestilling")
        }

        val nyttForløp = when (val forløp = bestilling.forløp) {
            is Ordinær -> forløp.copy(beslutning = Ordinær.Beslutning.Godkjent)
            is Hasteoverstyrt -> forløp.copy(ettergodkjenning = Hasteoverstyrt.Ettergodkjenning.Godkjent)
        }
        val godkjentBestilling = bestilling.medForløp(nyttForløp)
        val ettergodkjenning = nyttForløp is Hasteoverstyrt
        if (!bestillinger.endreStatusHvisUendret(bestilling, godkjentBestilling.status, actor, tidspunkt)) {
            return GodkjenningsResultat.UgyldigTilstand("Bestillingen er endret. Hent den på nytt.")
        }
        bestillingsloggRepository.opprett(
            NyBestillingslogg(
                bestillingId = id,
                aktør = actor,
                hendelse = if (ettergodkjenning) Bestillingshendelse.ETTERGODKJENT else Bestillingshendelse.GODKJENT,
                bestillingsdigest = bestilling.bestillingsdigest,
                opprettetAt = tidspunkt,
            ),
        )
        log.info("Bestilling $id godkjent")
        return GodkjenningsResultat.Ok(godkjentBestilling to tidspunkt)
    }
}
