package no.nav.pensjonopptjening.godkjenning.bestilling.domain

sealed interface Beslutningsstatus {
    val wireValue: String

    data object Venter : Beslutningsstatus { override val wireValue = "VENTER" }
    data object VenterPåEttergodkjenning : Beslutningsstatus { override val wireValue = "VENTER_PÅ_ETTERGODKJENNING" }
    data object Godkjent : Beslutningsstatus { override val wireValue = "GODKJENT" }
    data object Avvist : Beslutningsstatus { override val wireValue = "AVIST" }
    data object Utløpt : Beslutningsstatus { override val wireValue = "UTLOPT" }
    data object Ettergodkjent : Beslutningsstatus { override val wireValue = "ETTERGODKJENT" }
    data object EttergodkjenningAvvist : Beslutningsstatus { override val wireValue = "ETTERGODKJENNING_AVVIST" }
}
