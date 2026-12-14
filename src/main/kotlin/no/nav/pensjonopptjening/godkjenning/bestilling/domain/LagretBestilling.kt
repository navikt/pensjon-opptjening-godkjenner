package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav

data class NyBestilling(
    val opphav: Opphav,
    val utløperAt: Instant,
    val kall: LagretSkrivekall,
    val opprettelse: Opprettelse,
)

@ConsistentCopyVisibility
data class LagretBestilling private constructor(
    val id: Long,
    val opphav: Opphav,
    val utløperAt: Instant,
    val kall: LagretSkrivekall,
    val bestillingsdigest: BestillingDigest,
    val opprettelse: Opprettelse,
    val utførelse: Utførelse,
    val forløp: Bestillingsforløp,
) {
    init {
        when (forløp) {
            is Bestillingsforløp.Ordinær -> when (forløp.beslutning) {
                Bestillingsforløp.Ordinær.Beslutning.Avvist, Bestillingsforløp.Ordinær.Beslutning.Utløpt ->
                    require(utførelse == Utførelse.IkkeStartet) { "${forløp.status} kan ikke ha utførelsesdata" }

                Bestillingsforløp.Ordinær.Beslutning.Venter, Bestillingsforløp.Ordinær.Beslutning.Godkjent -> Unit
            }

            is Bestillingsforløp.Hasteoverstyrt -> when (forløp.ettergodkjenning) {
                Bestillingsforløp.Hasteoverstyrt.Ettergodkjenning.Venter -> Unit
                Bestillingsforløp.Hasteoverstyrt.Ettergodkjenning.Godkjent, Bestillingsforløp.Hasteoverstyrt.Ettergodkjenning.Avvist ->
                    require(utførelse is Utførelse.Avsluttet) { "${forløp.status} krever at utførelsen er avsluttet" }
            }
        }
    }

    val status: Bestillingsstatus get() = forløp.status
    val beslutningsstatus: Beslutningsstatus get() = Bestillingstilstandsregler.beslutningsstatus(this)
    val tilstand: Tilstand get() = Bestillingstilstandsregler.utledTilstand(this)

    fun vurderBeslutning(tidspunkt: Instant): Beslutningsvurdering = Bestillingstilstandsregler.vurderBeslutning(this, tidspunkt)

    fun vurderOverstyring(): Overstyringsvurdering = Bestillingstilstandsregler.vurderOverstyring(this)

    fun kanAvstemmes(tidspunkt: Instant): Boolean = Bestillingstilstandsregler.kanAvstemmes(this, tidspunkt)

    fun tillatteHandlinger(tidspunkt: Instant): Set<TillattHandling> = Bestillingstilstandsregler.tillatteHandlinger(this, tidspunkt)

    fun erBestiltAv(aktør: Navident): Boolean = opprettelse.bestiller.value.equals(aktør.value, ignoreCase = true)

    fun medForløp(forløp: Bestillingsforløp): LagretBestilling = copy(forløp = forløp)

    fun medUtførelse(utførelse: Utførelse): LagretBestilling = copy(utførelse = utførelse)

    companion object {
        internal fun fraLagret(
            id: Long,
            opphav: Opphav,
            utløperAt: Instant,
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
