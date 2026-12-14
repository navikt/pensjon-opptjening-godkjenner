package no.nav.pensjonopptjening.godkjenning.bestilling.application

import java.time.Clock
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Beslutning
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Hasteoverstyrt
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BeslutningRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.RevisjonsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.transaction.annotation.Transactional

open class Godkjenn(
    private val bestillingRepository: BestillingRepository,
    private val beslutningRepository: BeslutningRepository,
    private val revisjonsloggRepository: RevisjonsloggRepository,
    private val clock: Clock,
) {
    private val log = AppLogger(Godkjenn::class)

    @Transactional
    open fun utfør(kaller: Kaller, id: Long): GodkjenningsResultat<Pair<LagretBestilling, Instant>> {
        val actor = kaller.actor
        val bestillinger = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø)
        val bestilling = bestillinger.findById(id) ?: return GodkjenningsResultat.IkkeFunnet("Fant ikke bestilling med ID $id")

        val tidspunkt = clock.instant()
        when (val vurdering = bestilling.vurderBeslutning(tidspunkt)) {
            LagretBestilling.Beslutningsvurdering.KlarForGodkjenning,
            LagretBestilling.Beslutningsvurdering.KlarForEttergodkjenning -> Unit

            LagretBestilling.Beslutningsvurdering.Utløpt -> {
                if (!bestillinger.endreStatusHvisUendret(bestilling, LagretBestilling.Bestillingsstatus.UTLOPT, actor.value, tidspunkt)) {
                    return GodkjenningsResultat.UgyldigTilstand("Bestillingen er endret. Hent den på nytt.")
                }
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
        if (!bestillinger.endreStatusHvisUendret(bestilling, godkjentBestilling.status, actor.value, tidspunkt)) {
            return GodkjenningsResultat.UgyldigTilstand("Bestillingen er endret. Hent den på nytt.")
        }
        beslutningRepository.opprettBeslutning(
            Beslutning.Ny(
                bestillingId = id,
                besluttetAv = actor,
                besluttetAt = tidspunkt,
                beslutning = if (ettergodkjenning) Beslutning.Beslutningstype.ETTERGODKJENT else Beslutning.Beslutningstype.GODKJENT,
                bestillingsdigest = bestilling.bestillingsdigest,
            ),
        )
        revisjonsloggRepository.opprettLogg(
            Revisjonslogg.Ny(
                bestillingId = id,
                aktør = actor,
                action = if (ettergodkjenning) Revisjonshendelse.ETTERGODKJENT else Revisjonshendelse.GODKJENT,
                bestillingsdigest = bestilling.bestillingsdigest,
                opprettetAt = tidspunkt,
            ),
        )
        log.info("Bestilling $id godkjent; venter på eksplisitt utførelse")
        return GodkjenningsResultat.Ok(godkjentBestilling to tidspunkt)
    }
}
