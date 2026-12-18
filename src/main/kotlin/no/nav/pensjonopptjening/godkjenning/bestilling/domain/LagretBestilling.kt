package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import java.time.Duration
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Hasteoverstyrt
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav

data class NyBestilling(
    val opphav: Opphav,
    val grunnlag: Bestillingsgrunnlag,
    val opprettelse: Opprettelse,
)

@ConsistentCopyVisibility
data class LagretBestilling private constructor(
    val id: Long,
    val opphav: Opphav,
    val utløperAt: Instant?,
    val kall: LagretSkrivekall,
    val bestillingsdigest: BestillingDigest,
    val opprettelse: Opprettelse,
    val utførelse: Utførelse,
    val forløp: Bestillingsforløp,
) {
    init {
        when (forløp) {
            is Ordinær -> when (forløp.beslutning) {
                Ordinær.Beslutning.Avvist, Ordinær.Beslutning.Utløpt ->
                    require(utførelse == Utførelse.IkkeStartet) { "${forløp.status} kan ikke ha utførelsesdata" }

                Ordinær.Beslutning.Venter, Ordinær.Beslutning.Godkjent -> Unit
            }

            is Hasteoverstyrt -> when (forløp.ettergodkjenning) {
                Hasteoverstyrt.Ettergodkjenning.Venter -> Unit
                Hasteoverstyrt.Ettergodkjenning.Godkjent, Hasteoverstyrt.Ettergodkjenning.Avvist ->
                    require(utførelse is Utførelse.Avsluttet) { "${forløp.status} krever at utførelsen er avsluttet" }
            }
        }
    }

    val status: Bestillingsstatus get() = forløp.status

    val beslutningsstatus: Beslutningsstatus
        get() = when (val aktueltForløp = forløp) {
            is Ordinær -> when (aktueltForløp.beslutning) {
                Ordinær.Beslutning.Venter -> Beslutningsstatus.VENTER
                Ordinær.Beslutning.Godkjent -> Beslutningsstatus.GODKJENT
                Ordinær.Beslutning.Avvist -> Beslutningsstatus.AVVIST
                Ordinær.Beslutning.Utløpt -> Beslutningsstatus.UTLØPT
            }

            is Hasteoverstyrt -> when (aktueltForløp.ettergodkjenning) {
                Hasteoverstyrt.Ettergodkjenning.Venter -> Beslutningsstatus.VENTER_PÅ_ETTERGODKJENNING
                Hasteoverstyrt.Ettergodkjenning.Godkjent -> Beslutningsstatus.ETTERGODKJENT
                Hasteoverstyrt.Ettergodkjenning.Avvist -> Beslutningsstatus.ETTERGODKJENNING_AVVIST
            }
        }

    val tilstand: Tilstand
        get() = when (val aktueltForløp = forløp) {
            is Ordinær -> when (aktueltForløp.beslutning) {
                Ordinær.Beslutning.Venter -> if (utførelse == Utførelse.IkkeStartet) {
                    Tilstand.VenterPåGodkjenning
                } else {
                    Tilstand.Ugyldig(status, utførelse.status, harOverstyring = false)
                }

                Ordinær.Beslutning.Godkjent -> when (utførelse) {
                    Utførelse.IkkeStartet -> Tilstand.KlarForUtførelse
                    is Utførelse.Kjører -> Tilstand.UtførelsePågår
                    is Utførelse.Fullført -> Tilstand.Fullført
                    is Utførelse.Feilet -> Tilstand.Feilet
                }

                Ordinær.Beslutning.Avvist -> Tilstand.Avvist
                Ordinær.Beslutning.Utløpt -> Tilstand.Utløpt
            }

            is Hasteoverstyrt -> when (aktueltForløp.ettergodkjenning) {
                Hasteoverstyrt.Ettergodkjenning.Venter -> when (utførelse) {
                    Utførelse.IkkeStartet -> Tilstand.KlarForUtførelse
                    is Utførelse.Kjører -> Tilstand.UtførelsePågår
                    is Utførelse.Avsluttet -> Tilstand.VenterPåEttergodkjenning
                }

                Hasteoverstyrt.Ettergodkjenning.Godkjent -> Tilstand.Ettergodkjent
                Hasteoverstyrt.Ettergodkjenning.Avvist -> Tilstand.EttergodkjenningAvvist
            }
        }

    fun vurderBeslutning(tidspunkt: Instant): Beslutningsvurdering = when (val aktuell = tilstand) {
        Tilstand.VenterPåGodkjenning -> if (utløperAt != null && !utløperAt.isAfter(tidspunkt)) {
            Beslutningsvurdering.Utløpt
        } else {
            Beslutningsvurdering.KlarForGodkjenning
        }

        Tilstand.VenterPåEttergodkjenning -> Beslutningsvurdering.KlarForEttergodkjenning
        Tilstand.UtførelsePågår -> if (forløp is Hasteoverstyrt) Beslutningsvurdering.UtførelsePågår
        else Beslutningsvurdering.IkkeKlar(aktuell)

        else -> Beslutningsvurdering.IkkeKlar(aktuell)
    }

    fun vurderOverstyring(): Overstyringsvurdering = when (val aktuell = tilstand) {
        Tilstand.VenterPåGodkjenning -> Overstyringsvurdering.Klar
        Tilstand.KlarForUtførelse -> if (forløp is Hasteoverstyrt) Overstyringsvurdering.Klar
        else Overstyringsvurdering.IkkeKlar(aktuell)

        else -> Overstyringsvurdering.IkkeKlar(aktuell)
    }

    fun kanAvstemmes(tidspunkt: Instant): Boolean =
        utførelse is Utførelse.Kjører && !utførelse.startetAt.isAfter(tidspunkt.minus(AVSTEMMINGSMARGIN))

    fun tillatteHandlinger(tidspunkt: Instant): Set<TillattHandling> {
        val handlinger = when (tilstand) {
            Tilstand.VenterPåGodkjenning,
            Tilstand.VenterPåEttergodkjenning -> setOf(TillattHandling.GODKJENN, TillattHandling.AVVIS)

            Tilstand.KlarForUtførelse -> if (forløp is Ordinær) setOf(TillattHandling.UTFOR) else emptySet()
            Tilstand.UtførelsePågår -> if (kanAvstemmes(tidspunkt)) setOf(TillattHandling.AVSTEM) else emptySet()
            else -> emptySet()
        }
        return if (vurderOverstyring() == Overstyringsvurdering.Klar) {
            handlinger + TillattHandling.OVERSTYR
        } else {
            handlinger
        }
    }

    fun tilstandenTillaterTilbaketrekking(): Boolean = tilstand == Tilstand.VenterPåGodkjenning

    fun erBestiltAv(aktør: Navident): Boolean = opprettelse.bestiller.value.equals(aktør.value, ignoreCase = true)

    fun medForløp(forløp: Bestillingsforløp): LagretBestilling = copy(forløp = forløp)

    fun medUtførelse(utførelse: Utførelse): LagretBestilling = copy(utførelse = utførelse)

    companion object {
        /**
         * Sikkerhetsmargin over HTTP-klientens tidsavbrudd (5 s connect + 30 s read),
         * slik at en aktiv kjøring ikke kan avstemmes mens kallet fortsatt pågår.
         */
        val AVSTEMMINGSMARGIN: Duration = Duration.ofMinutes(2)

        internal fun fraLagret(
            id: Long,
            opphav: Opphav,
            utløperAt: Instant?,
            kall: LagretSkrivekall,
            bestillingsdigest: BestillingDigest,
            opprettelse: Opprettelse,
            utførelse: Utførelse,
            forløp: Bestillingsforløp,
        ): LagretBestilling = LagretBestilling(id, opphav, utløperAt, kall, bestillingsdigest, opprettelse, utførelse, forløp)
    }

    sealed interface Overstyringsvurdering {
        data object Klar : Overstyringsvurdering
        data class IkkeKlar(val tilstand: Tilstand) : Overstyringsvurdering
    }

    enum class TillattHandling {
        GODKJENN, AVVIS, UTFOR, AVSTEM, OVERSTYR
    }

    sealed interface Beslutningsvurdering {
        data object KlarForGodkjenning : Beslutningsvurdering
        data object KlarForEttergodkjenning : Beslutningsvurdering
        data object UtførelsePågår : Beslutningsvurdering
        data object Utløpt : Beslutningsvurdering
        data class IkkeKlar(val tilstand: Tilstand) : Beslutningsvurdering
    }

    sealed interface Tilstand {
        data object VenterPåGodkjenning : Tilstand
        data object KlarForUtførelse : Tilstand
        data object UtførelsePågår : Tilstand
        data object Fullført : Tilstand
        data object Feilet : Tilstand
        data object Avvist : Tilstand
        data object Utløpt : Tilstand
        data object VenterPåEttergodkjenning : Tilstand
        data object Ettergodkjent : Tilstand
        data object EttergodkjenningAvvist : Tilstand
        data class Ugyldig(val bestillingsstatus: Bestillingsstatus, val utførelsesstatus: Utførelsesstatus, val harOverstyring: Boolean) : Tilstand
    }

    enum class Utførelsesstatus {
        IKKE_STARTET, KJORER, FULLFORT, FEILET
    }

    enum class Bestillingsstatus {
        NY, GODKJENT, AVIST, UTLOPT, ETTERGODKJENT, ETTERGODKJENNING_AVVIST
    }
}
