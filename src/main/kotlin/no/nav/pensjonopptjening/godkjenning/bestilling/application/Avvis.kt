package no.nav.pensjonopptjening.godkjenning.bestilling.application

import java.time.Clock
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestillingslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.transaction.support.TransactionOperations

class Avvis(
    private val bestillingRepository: BestillingRepository,
    private val bestillingsloggRepository: BestillingsloggRepository,
    private val transactionOperations: TransactionOperations,
    private val clock: Clock,
) {
    private val log = AppLogger(Avvis::class)

    fun trekk(kaller: Kaller, id: Long): GodkjenningsResultat<Instant> = transactionOperations.execute {
        val bestillinger = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø)
        val sak = bestillinger.findById(id) ?: return@execute GodkjenningsResultat.IkkeFunnet("Fant ikke bestilling")
        val aktør = kaller.actor
        if (!sak.erBestiltAv(aktør)) return@execute GodkjenningsResultat.UgyldigTilstand("Bare bestilleren kan gjøre dette")
        if (!sak.tilstandenTillaterTilbaketrekking()) return@execute feilBestillingstilstand()

        val tidspunkt = clock.instant()
        val trukket = bestillinger.endreStatusHvisUendret(sak, LagretBestilling.Bestillingsstatus.AVIST, aktør, tidspunkt)
        if (!trukket) return@execute feilBestillingstilstand()

        bestillingsloggRepository.opprett(NyBestillingslogg(id, aktør, Bestillingshendelse.TRUKKET, sak.bestillingsdigest, tidspunkt))
        GodkjenningsResultat.Ok(tidspunkt)
    }

    fun bekreftAvvisning(kaller: Kaller, id: Long): GodkjenningsResultat<Instant> = transactionOperations.execute {
        val bestillinger = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø)
        val sak = bestillinger.findById(id) ?: return@execute GodkjenningsResultat.IkkeFunnet("Fant ikke bestilling")
        val aktør = kaller.actor
        if (!sak.erBestiltAv(aktør)) return@execute GodkjenningsResultat.UgyldigTilstand("Bare bestilleren kan gjøre dette")

        val tidspunkt = clock.instant()
        val avvisningenErBekreftet = bestillinger.bekreftAvvisning(id, aktør, tidspunkt)
        if (!avvisningenErBekreftet) return@execute feilBestillingstilstand()

        bestillingsloggRepository.opprett(NyBestillingslogg(id, aktør, Bestillingshendelse.UTDATERT, sak.bestillingsdigest, tidspunkt))
        GodkjenningsResultat.Ok(tidspunkt)
    }

    private fun feilBestillingstilstand() =
        GodkjenningsResultat.UgyldigTilstand("Bestillingen er ikke lenger i riktig tilstand")

    fun utfør(kaller: Kaller, id: Long, begrunnelse: String): GodkjenningsResultat<Instant> {
        val avvisningsbegrunnelse = Begrunnelse.fra(begrunnelse)
        return transactionOperations.execute { utførITransaksjon(kaller, id, avvisningsbegrunnelse) }
    }

    private fun utførITransaksjon(kaller: Kaller, id: Long, avvisningsbegrunnelse: Begrunnelse): GodkjenningsResultat<Instant> {
        val actor = kaller.actor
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

            is LagretBestilling.Beslutningsvurdering.IkkeKlar ->
                return GodkjenningsResultat.UgyldigTilstand("Bestilling $id kan ikke avvises i tilstand ${beslutningsvurdering.tilstand}")
        }

        if (bestilling.erBestiltAv(actor)) {
            return GodkjenningsResultat.MakerErChecker("Kan ikke avvise egen bestilling")
        }

        val ettergodkjenning = beslutningsvurdering == LagretBestilling.Beslutningsvurdering.KlarForEttergodkjenning
        val nyStatus = if (ettergodkjenning) LagretBestilling.Bestillingsstatus.ETTERGODKJENNING_AVVIST else LagretBestilling.Bestillingsstatus.AVIST
        if (!bestillinger.endreStatusHvisUendret(bestilling, nyStatus, actor, tidspunkt)) {
            return GodkjenningsResultat.UgyldigTilstand("Bestillingen er endret. Hent den på nytt.")
        }

        bestillingsloggRepository.opprett(
            NyBestillingslogg(
                bestillingId = id,
                aktør = actor,
                hendelse = if (ettergodkjenning) Bestillingshendelse.ETTERGODKJENNING_AVVIST else Bestillingshendelse.AVVIST,
                bestillingsdigest = bestilling.bestillingsdigest,
                opprettetAt = tidspunkt,
                detaljer = avvisningsbegrunnelse.value,
            ),
        )

        log.info("Bestilling $id avvist av ${actor.value}")
        return GodkjenningsResultat.Ok(tidspunkt)
    }
}
