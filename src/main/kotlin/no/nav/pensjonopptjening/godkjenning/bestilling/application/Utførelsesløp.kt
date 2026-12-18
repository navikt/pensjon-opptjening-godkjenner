package no.nav.pensjonopptjening.godkjenning.bestilling.application

import java.time.Clock
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestillingslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import org.springframework.transaction.support.TransactionOperations

class Utførelseskrav internal constructor(
    val bestilling: LagretBestilling,
    val aktør: Navident,
)

internal class Utførelsesløp(
    private val bestillingslogg: BestillingsloggRepository,
    private val transactionOperations: TransactionOperations,
    private val clock: Clock,
) {
    data class Klargjort(
        val bestilling: LagretBestilling,
        val startdetaljer: String? = null,
    )

    fun kjør(
        bestillinger: BestillingRepository.Miljøavgrenset,
        aktør: Navident,
        krevUtførelse: (Instant) -> GodkjenningsResultat<Klargjort>,
        utfør: (Utførelseskrav) -> Utførelsesresultat,
    ): GodkjenningsResultat<LagretBestilling> {
        val startet = clock.instant()
        val krav = when (val klargjort = startUtførelse(aktør, startet, krevUtførelse)) {
            is GodkjenningsResultat.Feil -> return klargjort
            is GodkjenningsResultat.Ok -> klargjort.data
        }
        val resultat = utfør(krav)
        return avsluttUtførelse(bestillinger, krav, startet, resultat)
    }

    private fun startUtførelse(
        aktør: Navident,
        startet: Instant,
        krevUtførelse: (Instant) -> GodkjenningsResultat<Klargjort>,
    ): GodkjenningsResultat<Utførelseskrav> = transactionOperations.execute {
        when (val utfall = krevUtførelse(startet)) {
            is GodkjenningsResultat.Feil -> utfall
            is GodkjenningsResultat.Ok -> {
                val (bestilling, startdetaljer) = utfall.data
                val kjører = bestilling.medUtførelse(Utførelse.Kjører(startet, aktør.value))
                logg(kjører, aktør, startet, Bestillingshendelse.UTFORELSE_STARTET, startdetaljer)
                GodkjenningsResultat.Ok(Utførelseskrav(kjører, aktør))
            }
        }
    }

    private fun avsluttUtførelse(
        bestillinger: BestillingRepository.Miljøavgrenset,
        krav: Utførelseskrav,
        startet: Instant,
        resultat: Utførelsesresultat,
    ): GodkjenningsResultat<LagretBestilling> {
        val avsluttet = clock.instant()
        val avslutning = resultat.tilAvslutning(krav.aktør, startet, avsluttet)
        val bestilling = krav.bestilling
        val lagret = transactionOperations.execute {
            val endret = bestillinger.registrerUtførelsesresultat(bestilling.id, avslutning.utførelse)
            if (endret) logg(bestilling, krav.aktør, avsluttet, avslutning.hendelse, avslutning.detaljer)
            endret
        }
        if (!lagret) {
            return GodkjenningsResultat.UgyldigTilstand("Utførelsesresultat kunne ikke lagres; bestilling krever avstemming")
        }
        return GodkjenningsResultat.Ok(bestilling.medUtførelse(avslutning.utførelse))
    }

    private data class Avslutning(
        val utførelse: Utførelse.Avsluttet,
        val hendelse: Bestillingshendelse,
        val detaljer: String? = null,
    )

    private fun Utførelsesresultat.tilAvslutning(aktør: Navident, startet: Instant, avsluttet: Instant): Avslutning =
        when (this) {
            is Utførelsesresultat.Fullført -> Avslutning(
                utførelse = Utførelse.Fullført(startet, avsluttet, aktør.value, statusCode),
                hendelse = Bestillingshendelse.UTFORELSE_FULLFORT,
            )
            is Utførelsesresultat.Feilet -> {
                val feiltekst = årsak.take(Utførelse.Feilet.MAKS_FEILLENGDE)
                Avslutning(
                    utførelse = Utførelse.Feilet(startet, avsluttet, aktør.value, statusCode, feiltekst),
                    hendelse = Bestillingshendelse.UTFORELSE_FEILET,
                    detaljer = feiltekst,
                )
            }
        }

    private fun logg(bestilling: LagretBestilling, aktør: Navident, tidspunkt: Instant, hendelse: Bestillingshendelse, detaljer: String?) {
        bestillingslogg.opprett(
            NyBestillingslogg(
                bestillingId = bestilling.id,
                aktør = aktør,
                hendelse = hendelse,
                bestillingsdigest = bestilling.bestillingsdigest,
                opprettetAt = tidspunkt,
                detaljer = detaljer,
            ),
        )
    }
}
