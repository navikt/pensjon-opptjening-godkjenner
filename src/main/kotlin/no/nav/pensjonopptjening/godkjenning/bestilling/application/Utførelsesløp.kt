package no.nav.pensjonopptjening.godkjenning.bestilling.application

import java.time.Clock
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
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
        val registrering = transactionOperations.execute {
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
        val krav = when (registrering) {
            is GodkjenningsResultat.Feil -> return registrering
            is GodkjenningsResultat.Ok -> registrering.data
        }
        val resultat = utfør(krav)
        val avsluttet = clock.instant()
        val (status, hendelse, feil) = when (resultat) {
            is Utførelsesresultat.Fullført -> Triple(LagretBestilling.Utførelsesstatus.FULLFORT, Bestillingshendelse.UTFORELSE_FULLFORT, null)
            is Utførelsesresultat.Feilet -> Triple(LagretBestilling.Utførelsesstatus.FEILET, Bestillingshendelse.UTFORELSE_FEILET, resultat.årsak)
        }
        val bestilling = krav.bestilling
        val lagret = transactionOperations.execute {
            val endret = bestillinger.endreUtførelsesstatus(bestilling.id, status, avsluttet, resultat.statusCode, feil)
            if (endret) logg(bestilling, aktør, avsluttet, hendelse, feil)
            endret
        }
        if (!lagret) {
            return GodkjenningsResultat.UgyldigTilstand("Utførelsesresultat kunne ikke lagres; bestilling krever avstemming")
        }
        return GodkjenningsResultat.Ok(
            bestilling.medUtførelse(Utførelse.from(status, startet, avsluttet, aktør.value, resultat.statusCode, feil)),
        )
    }

    private fun logg(bestilling: LagretBestilling, aktør: Navident, tidspunkt: Instant, hendelse: Bestillingshendelse, detaljer: String?) {
        bestillingslogg.opprettLogg(
            bestillingId = bestilling.id,
            aktør = aktør,
            hendelse = hendelse,
            bestillingsdigest = bestilling.bestillingsdigest,
            opprettetAt = tidspunkt,
            detaljer = detaljer,
        )
    }
}
