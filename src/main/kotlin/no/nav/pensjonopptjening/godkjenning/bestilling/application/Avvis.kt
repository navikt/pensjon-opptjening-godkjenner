package no.nav.pensjonopptjening.godkjenning.bestilling.application

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest

import java.time.Clock
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Beslutning
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BeslutningRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.RevisjonsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.transaction.annotation.Transactional

open class Avvis(
    private val bestillingRepository: BestillingRepository,
    private val beslutningRepository: BeslutningRepository,
    private val revisjonsloggRepository: RevisjonsloggRepository,
    private val clock: Clock,
) {
    private val log = AppLogger(Avvis::class)

    @Transactional
    open fun utfør(kaller: Kaller, id: Long, begrunnelse: String): GodkjenningsResultat<Instant> {
        val actor = kaller.actor
        val avvisningsbegrunnelse = Begrunnelse.fra(begrunnelse)
        val bestillinger = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø)
        val bestilling = bestillinger.findById(id)
            ?: return GodkjenningsResultat.IkkeFunnet("Fant ikke bestilling med ID $id")

        if (BestillingDigest.beregn(bestilling.opphav.miljø, bestilling.kall) != bestilling.bestillingsdigest) {
            return GodkjenningsResultat.UgyldigTilstand("Bestillingens skrivekall samsvarer ikke med lagret digest")
        }

        val tidspunkt = clock.instant()
        val beslutningsvurdering = bestilling.vurderBeslutning(tidspunkt)
        when (beslutningsvurdering) {
            LagretBestilling.Beslutningsvurdering.KlarForGodkjenning,
            LagretBestilling.Beslutningsvurdering.KlarForEttergodkjenning -> Unit

            LagretBestilling.Beslutningsvurdering.UtførelsePågår ->
                return GodkjenningsResultat.UgyldigTilstand("Bestilling $id venter på at overstyrt utførelse skal fullføres")

            LagretBestilling.Beslutningsvurdering.Utløpt -> {
                if (!bestillinger.endreStatusHvisUendret(bestilling, LagretBestilling.Bestillingsstatus.UTLOPT, actor.value, tidspunkt)) {
                    return GodkjenningsResultat.UgyldigTilstand("Bestillingen er endret. Hent den på nytt.")
                }
                beslutningRepository.opprettBeslutning(
                    Beslutning.Ny(
                        bestillingId = id, besluttetAv = actor, besluttetAt = tidspunkt,
                        beslutning = Beslutning.Beslutningstype.UTLOPT, bestillingsdigest = bestilling.bestillingsdigest,
                    ),
                )
                revisjonsloggRepository.opprettLogg(
                    Revisjonslogg.Ny(
                        bestillingId = id, aktør = actor, action = Revisjonshendelse.EXPIRED,
                        detaljer = "approval expired", bestillingsdigest = bestilling.bestillingsdigest,
                        opprettetAt = tidspunkt,
                    ),
                )
                return GodkjenningsResultat.Utløpt("Bestilling $id er utløpt")
            }

            is LagretBestilling.Beslutningsvurdering.IkkeKlar ->
                return GodkjenningsResultat.UgyldigTilstand("Bestilling $id kan ikke avvises i tilstand ${beslutningsvurdering.tilstand}")
        }

        if (bestilling.erBestiltAv(actor)) {
            return GodkjenningsResultat.MakerErChecker("Kan ikke avvise egen bestilling")
        }

        val ettergodkjenning = beslutningsvurdering == LagretBestilling.Beslutningsvurdering.KlarForEttergodkjenning
        val nyStatus = if (ettergodkjenning) LagretBestilling.Bestillingsstatus.ETTERGODKJENNING_AVVIST else LagretBestilling.Bestillingsstatus.AVIST
        if (!bestillinger.endreStatusHvisUendret(bestilling, nyStatus, actor.value, tidspunkt)) {
            return GodkjenningsResultat.UgyldigTilstand("Bestillingen er endret. Hent den på nytt.")
        }

        beslutningRepository.opprettBeslutning(
            Beslutning.Ny(
                bestillingId = id, besluttetAv = actor, besluttetAt = tidspunkt,
                beslutning = Beslutning.Beslutningstype.AVIST, begrunnelse = avvisningsbegrunnelse,
                bestillingsdigest = bestilling.bestillingsdigest,
            ),
        )
        revisjonsloggRepository.opprettLogg(
            Revisjonslogg.Ny(
                bestillingId = id, aktør = actor,
                action = if (ettergodkjenning) Revisjonshendelse.ETTERGODKJENNING_AVVIST else Revisjonshendelse.AVVIST,
                detaljer = avvisningsbegrunnelse.value, bestillingsdigest = bestilling.bestillingsdigest,
                opprettetAt = tidspunkt,
            ),
        )

        log.info("Bestilling $id avvist av ${actor.value}")
        return GodkjenningsResultat.Ok(tidspunkt)
    }
}
