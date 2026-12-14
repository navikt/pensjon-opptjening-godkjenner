package no.nav.pensjonopptjening.godkjenning.bestilling.application

import java.time.Clock
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.RevisjonsloggRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.UpdateResult
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.toUpdateResult
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate

class Utførelseskrav internal constructor(
    val bestilling: LagretBestilling,
    val aktør: Navident,
)

internal class Utførelsesløp(
    private val revisjonslogg: RevisjonsloggRepository,
    transactionManager: PlatformTransactionManager,
    private val clock: Clock,
) {
    private val tx = TransactionTemplate(transactionManager)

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
        val registrering = checkNotNull(tx.execute {
            when (val utfall = krevUtførelse(startet)) {
                is GodkjenningsResultat.Feil -> utfall
                is GodkjenningsResultat.Ok -> {
                    val (bestilling, startdetaljer) = utfall.data
                    val kjører = bestilling.medUtførelse(Utførelse.Kjører(startet, aktør.value))
                    logg(kjører, aktør, startet, Revisjonshendelse.UTFORELSE_STARTET, startdetaljer)
                    GodkjenningsResultat.Ok(Utførelseskrav(kjører, aktør))
                }
            }
        })
        val krav = when (registrering) {
            is GodkjenningsResultat.Feil -> return registrering
            is GodkjenningsResultat.Ok -> registrering.data
        }
        val resultat = utfør(krav)
        val avsluttet = clock.instant()
        val (status, hendelse, feil) = when (resultat) {
            is Utførelsesresultat.Fullført -> Triple(LagretBestilling.Utførelsesstatus.FULLFORT, Revisjonshendelse.UTFORELSE_FULLFORT, null)
            is Utførelsesresultat.Feilet -> Triple(LagretBestilling.Utførelsesstatus.FEILET, Revisjonshendelse.UTFORELSE_FEILET, resultat.årsak)
        }
        val bestilling = krav.bestilling
        val lagret = tx.execute {
            val endring = bestillinger.endreUtførelsesstatus(bestilling.id, status, avsluttet, resultat.statusCode, feil).toUpdateResult()
            if (endring == UpdateResult.Changed) logg(bestilling, aktør, avsluttet, hendelse, feil)
            endring
        }
        if (lagret != UpdateResult.Changed) {
            return GodkjenningsResultat.UgyldigTilstand("Utførelsesresultat kunne ikke lagres; bestilling krever avstemming")
        }
        return GodkjenningsResultat.Ok(
            bestilling.medUtførelse(Utførelse.from(status, startet, avsluttet, aktør.value, resultat.statusCode, feil)),
        )
    }

    private fun logg(bestilling: LagretBestilling, aktør: Navident, tidspunkt: Instant, hendelse: Revisjonshendelse, detaljer: String?) {
        revisjonslogg.opprettLogg(
            Revisjonslogg.Ny(
                bestillingId = bestilling.id, aktør = aktør, action = hendelse, detaljer = detaljer,
                bestillingsdigest = bestilling.bestillingsdigest, opprettetAt = tidspunkt,
            ),
        )
    }
}
