package no.nav.pensjonopptjening.godkjenning.bestilling.application

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestillingslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.transaction.support.TransactionOperations

class Utfør(
    private val bestillingRepository: BestillingRepository,
    private val bestillingsloggRepository: BestillingsloggRepository,
    private val utfører: Bestillingsutfører,
    transactionOperations: TransactionOperations,
    clock: Clock,
) {
    private val utførelsesløp = Utførelsesløp(bestillingsloggRepository, transactionOperations, clock)
    private val godkjenningensGyldighet = Duration.ofDays(30)

    private enum class Godkjenningsstatus { Gyldig, Utløpt, Mangler }

    fun utfør(kaller: Kaller, id: Long) = start(kaller, id, null)

    internal fun etterGodkjenning(kaller: Kaller, godkjent: LagretBestilling) = start(kaller, godkjent.id, godkjent)

    private fun start(kaller: Kaller, id: Long, godkjent: LagretBestilling?): GodkjenningsResultat<LagretBestilling> {
        val aktør = kaller.actor
        val bestillinger = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø)
        return utførelsesløp.kjør(bestillinger, aktør, { startetAt ->
            krevUtførelse(bestillinger, id, aktør, startetAt, godkjent)
        }, utfører::utfør)
    }

    private fun krevUtførelse(
        bestillinger: BestillingRepository.Miljøavgrenset,
        id: Long,
        aktør: Navident,
        startetAt: Instant,
        godkjent: LagretBestilling?,
    ): GodkjenningsResultat<Utførelsesløp.Klargjort> {
        val bestilling = bestillinger.findById(id)
            ?: return GodkjenningsResultat.IkkeFunnet("Fant ikke bestilling med ID $id")
        if (!erKlarForUtførelse(bestilling)) return ikkeKlar()
        krevAktørKanUtføre(bestilling, aktør, godkjent)?.let { return it }

        return when (godkjenningensStatus(bestilling, startetAt)) {
            Godkjenningsstatus.Gyldig -> låsForUtførelse(bestillinger, bestilling, aktør, startetAt)
            Godkjenningsstatus.Utløpt -> markerUtløpt(bestillinger, bestilling, aktør, startetAt)
            Godkjenningsstatus.Mangler -> ikkeKlar()
        }
    }

    private fun erKlarForUtførelse(bestilling: LagretBestilling): Boolean {
        val grunnlagetErUendret = BestillingDigest.beregn(bestilling.opphav.miljø, bestilling.kall) == bestilling.bestillingsdigest
        val erGodkjent = bestilling.status == LagretBestilling.Bestillingsstatus.GODKJENT
        val tillaterUtførelse = bestilling.tilstand == LagretBestilling.Tilstand.KlarForUtførelse
        return grunnlagetErUendret && erGodkjent && tillaterUtførelse
    }

    private fun krevAktørKanUtføre(
        bestilling: LagretBestilling,
        aktør: Navident,
        godkjent: LagretBestilling?,
    ): GodkjenningsResultat.Feil? {
        val aktørenErBestilleren = bestilling.erBestiltAv(aktør)
        if (godkjent == null) {
            return if (aktørenErBestilleren) null
            else GodkjenningsResultat.UgyldigTilstand("Bare bestilleren kan utføre en godkjent bestilling")
        }
        val godkjenningenGjelderDetteGrunnlaget = godkjent.bestillingsdigest == bestilling.bestillingsdigest
        val godkjennerenErEnAnnen = !aktørenErBestilleren
        return if (godkjenningenGjelderDetteGrunnlaget && godkjennerenErEnAnnen) null else ikkeKlar()
    }

    private fun godkjenningensStatus(bestilling: LagretBestilling, startetAt: Instant): Godkjenningsstatus {
        val godkjentAt = bestillingsloggRepository.sisteGodkjentTidspunkt(bestilling.id, bestilling.bestillingsdigest)
        return when {
            godkjentAt == null && bestilling.utløperAt == null -> Godkjenningsstatus.Mangler
            godkjentAt == null -> Godkjenningsstatus.Utløpt
            bestilling.utløperAt == null -> Godkjenningsstatus.Gyldig
            godkjentAt.isAfter(godkjenningsfrist(startetAt)) -> Godkjenningsstatus.Gyldig
            else -> Godkjenningsstatus.Utløpt
        }
    }

    private fun låsForUtførelse(
        bestillinger: BestillingRepository.Miljøavgrenset,
        bestilling: LagretBestilling,
        aktør: Navident,
        startetAt: Instant,
    ): GodkjenningsResultat<Utførelsesløp.Klargjort> {
        val låst = bestillinger.krevUtførelse(bestilling.id, aktør, startetAt, godkjenningsfrist(startetAt))
        return if (låst) GodkjenningsResultat.Ok(Utførelsesløp.Klargjort(bestilling)) else ikkeKlar()
    }

    private fun godkjenningsfrist(startetAt: Instant): Instant = startetAt.minus(godkjenningensGyldighet)

    private fun ikkeKlar() = GodkjenningsResultat.UgyldigTilstand("Bestilling er ikke klar for utførelse")

    private fun markerUtløpt(bestillinger: BestillingRepository.Miljøavgrenset, bestilling: LagretBestilling, aktør: Navident, tidspunkt: Instant): GodkjenningsResultat.Feil {
        if (!bestillinger.markerUtløpt(bestilling.id, aktør, tidspunkt)) return ikkeKlar()
        bestillingsloggRepository.opprett(
            NyBestillingslogg(
                bestillingId = bestilling.id,
                aktør = aktør,
                hendelse = Bestillingshendelse.EXPIRED,
                bestillingsdigest = bestilling.bestillingsdigest,
                opprettetAt = tidspunkt,
            ),
        )
        return GodkjenningsResultat.Utløpt("Godkjenningen er utløpt; bestillingen må bestilles og godkjennes på nytt")
    }
}
