package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling.Bestillingsstatus

sealed interface Bestillingsforløp {
    val status: Bestillingsstatus

    data class Ordinær(val beslutning: Beslutning = Beslutning.Venter) : Bestillingsforløp {
        override val status: Bestillingsstatus get() = beslutning.status

        enum class Beslutning(val status: Bestillingsstatus) {
            Venter(Bestillingsstatus.NY), Godkjent(Bestillingsstatus.GODKJENT), Avvist(Bestillingsstatus.AVIST), Utløpt(Bestillingsstatus.UTLOPT),
        }
    }

    data class Hasteoverstyrt(
        val overstyring: Overstyring,
        val ettergodkjenning: Ettergodkjenning = Ettergodkjenning.Venter,
    ) : Bestillingsforløp {
        override val status: Bestillingsstatus get() = ettergodkjenning.status

        enum class Ettergodkjenning(val status: Bestillingsstatus) {
            Venter(Bestillingsstatus.NY), Godkjent(Bestillingsstatus.ETTERGODKJENT), Avvist(Bestillingsstatus.ETTERGODKJENNING_AVVIST),
        }
    }

    companion object {
        internal fun fraLagret(status: Bestillingsstatus, overstyring: Overstyring?): Bestillingsforløp = when (status) {
            Bestillingsstatus.NY -> if (overstyring == null) Ordinær() else Hasteoverstyrt(overstyring)
            Bestillingsstatus.GODKJENT, Bestillingsstatus.AVIST, Bestillingsstatus.UTLOPT -> {
                require(overstyring == null) { "$status kan ikke ha overstyring" }
                Ordinær(Ordinær.Beslutning.entries.single { it.status == status })
            }
            Bestillingsstatus.ETTERGODKJENT, Bestillingsstatus.ETTERGODKJENNING_AVVIST -> Hasteoverstyrt(
                requireNotNull(overstyring) { "$status krever overstyring" },
                Hasteoverstyrt.Ettergodkjenning.entries.single { it.status == status },
            )
        }
    }
}
