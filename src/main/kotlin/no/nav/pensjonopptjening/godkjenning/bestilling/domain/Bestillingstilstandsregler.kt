package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import java.time.Duration
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Hasteoverstyrt
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær

object Bestillingstilstandsregler {
    /**
     * Sikkerhetsmargin over HTTP-klientens tidsavbrudd (5 s connect + 30 s read),
     * slik at en aktiv kjøring ikke kan avstemmes mens kallet fortsatt pågår.
     */
    val AVSTEMMINGSMARGIN: Duration = Duration.ofMinutes(2)

    fun utledTilstand(bestilling: LagretBestilling): LagretBestilling.Tilstand = with(bestilling) {
        when (val aktueltForløp = forløp) {
            is Ordinær -> when (aktueltForløp.beslutning) {
                Ordinær.Beslutning.Venter -> if (utførelse == Utførelse.IkkeStartet) {
                    LagretBestilling.Tilstand.VenterPåGodkjenning
                } else {
                    LagretBestilling.Tilstand.Ugyldig(status, utførelse.status, harOverstyring = false)
                }
                Ordinær.Beslutning.Godkjent -> when (utførelse) {
                    Utførelse.IkkeStartet -> LagretBestilling.Tilstand.KlarForUtførelse
                    is Utførelse.Kjører -> LagretBestilling.Tilstand.UtførelsePågår
                    is Utførelse.Fullført -> LagretBestilling.Tilstand.Fullført
                    is Utførelse.Feilet -> LagretBestilling.Tilstand.Feilet
                }
                Ordinær.Beslutning.Avvist -> LagretBestilling.Tilstand.Avvist
                Ordinær.Beslutning.Utløpt -> LagretBestilling.Tilstand.Utløpt
            }
            is Hasteoverstyrt -> when (aktueltForløp.ettergodkjenning) {
                Hasteoverstyrt.Ettergodkjenning.Venter -> when (utførelse) {
                    Utførelse.IkkeStartet -> LagretBestilling.Tilstand.KlarForUtførelse
                    is Utførelse.Kjører -> LagretBestilling.Tilstand.UtførelsePågår
                    is Utførelse.Avsluttet -> LagretBestilling.Tilstand.VenterPåEttergodkjenning
                }
                Hasteoverstyrt.Ettergodkjenning.Godkjent -> LagretBestilling.Tilstand.Ettergodkjent
                Hasteoverstyrt.Ettergodkjenning.Avvist -> LagretBestilling.Tilstand.EttergodkjenningAvvist
            }
        }
    }

    fun beslutningsstatus(bestilling: LagretBestilling): Beslutningsstatus = when (val forløp = bestilling.forløp) {
        is Ordinær -> when (forløp.beslutning) {
            Ordinær.Beslutning.Venter -> Beslutningsstatus.Venter
            Ordinær.Beslutning.Godkjent -> Beslutningsstatus.Godkjent
            Ordinær.Beslutning.Avvist -> Beslutningsstatus.Avvist
            Ordinær.Beslutning.Utløpt -> Beslutningsstatus.Utløpt
        }
        is Hasteoverstyrt -> when (forløp.ettergodkjenning) {
            Hasteoverstyrt.Ettergodkjenning.Venter -> Beslutningsstatus.VenterPåEttergodkjenning
            Hasteoverstyrt.Ettergodkjenning.Godkjent -> Beslutningsstatus.Ettergodkjent
            Hasteoverstyrt.Ettergodkjenning.Avvist -> Beslutningsstatus.EttergodkjenningAvvist
        }
    }

    fun vurderBeslutning(bestilling: LagretBestilling, tidspunkt: Instant): LagretBestilling.Beslutningsvurdering = with(bestilling) {
        when (val aktuell = tilstand) {
            LagretBestilling.Tilstand.VenterPåGodkjenning -> if (!utløperAt.isAfter(tidspunkt)) {
                LagretBestilling.Beslutningsvurdering.Utløpt
            } else {
                LagretBestilling.Beslutningsvurdering.KlarForGodkjenning
            }

            LagretBestilling.Tilstand.VenterPåEttergodkjenning -> LagretBestilling.Beslutningsvurdering.KlarForEttergodkjenning
            LagretBestilling.Tilstand.UtførelsePågår -> if (forløp is Hasteoverstyrt) LagretBestilling.Beslutningsvurdering.UtførelsePågår
            else LagretBestilling.Beslutningsvurdering.IkkeKlar(aktuell)

            else -> LagretBestilling.Beslutningsvurdering.IkkeKlar(aktuell)
        }
    }

    fun vurderOverstyring(bestilling: LagretBestilling): LagretBestilling.Overstyringsvurdering =
        when (val aktuell = bestilling.tilstand) {
            LagretBestilling.Tilstand.VenterPåGodkjenning -> LagretBestilling.Overstyringsvurdering.Klar
            LagretBestilling.Tilstand.KlarForUtførelse -> if (bestilling.forløp is Hasteoverstyrt) LagretBestilling.Overstyringsvurdering.Klar
            else LagretBestilling.Overstyringsvurdering.IkkeKlar(aktuell)

            else -> LagretBestilling.Overstyringsvurdering.IkkeKlar(aktuell)
        }

    fun kanAvstemmes(bestilling: LagretBestilling, tidspunkt: Instant): Boolean =
        bestilling.utførelse is Utførelse.Kjører && !bestilling.utførelse.startetAt.isAfter(tidspunkt.minus(AVSTEMMINGSMARGIN))

    fun tillatteHandlinger(bestilling: LagretBestilling, tidspunkt: Instant): Set<LagretBestilling.TillattHandling> {
        val handlinger = when (bestilling.tilstand) {
            LagretBestilling.Tilstand.VenterPåGodkjenning,
            LagretBestilling.Tilstand.VenterPåEttergodkjenning -> setOf(LagretBestilling.TillattHandling.GODKJENN, LagretBestilling.TillattHandling.AVVIS)

            LagretBestilling.Tilstand.KlarForUtførelse -> if (bestilling.forløp is Ordinær) setOf(LagretBestilling.TillattHandling.UTFOR) else emptySet()
            LagretBestilling.Tilstand.UtførelsePågår -> if (kanAvstemmes(bestilling, tidspunkt)) setOf(LagretBestilling.TillattHandling.AVSTEM) else emptySet()
            else -> emptySet()
        }
        return if (vurderOverstyring(bestilling) == LagretBestilling.Overstyringsvurdering.Klar) {
            handlinger + LagretBestilling.TillattHandling.OVERSTYR
        } else {
            handlinger
        }
    }
}
