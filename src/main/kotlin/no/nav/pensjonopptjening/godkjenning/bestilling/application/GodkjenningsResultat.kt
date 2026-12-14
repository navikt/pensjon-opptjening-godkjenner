package no.nav.pensjonopptjening.godkjenning.bestilling.application

sealed interface GodkjenningsResultat<out T> {
    data class Ok<T>(val data: T) : GodkjenningsResultat<T>
    sealed interface Feil : GodkjenningsResultat<Nothing> {
        val melding: String
    }
    data class IkkeFunnet(override val melding: String) : Feil
    data class UgyldigTilstand(override val melding: String) : Feil
    data class MakerErChecker(override val melding: String) : Feil
    data class Utløpt(override val melding: String) : Feil
}
