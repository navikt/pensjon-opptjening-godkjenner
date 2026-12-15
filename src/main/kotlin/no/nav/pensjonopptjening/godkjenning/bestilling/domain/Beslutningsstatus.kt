package no.nav.pensjonopptjening.godkjenning.bestilling.domain

enum class Beslutningsstatus(val wireValue: String) {
    VENTER("VENTER"),
    VENTER_PÅ_ETTERGODKJENNING("VENTER_PÅ_ETTERGODKJENNING"),
    GODKJENT("GODKJENT"),
    AVVIST("AVIST"),
    UTLØPT("UTLOPT"),
    ETTERGODKJENT("ETTERGODKJENT"),
    ETTERGODKJENNING_AVVIST("ETTERGODKJENNING_AVVIST"),
}
