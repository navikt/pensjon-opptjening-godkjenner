package no.nav.pensjonopptjening.godkjenning.shared.config

import java.time.Duration

/**
 * Gir bestillingsflyten gyldig utløpsfrist fra oppstart, uten at brukstilfellene må tolke konfigurasjon selv.
 *
 * - `godkjenning.utlop-dager`: lengste tid en ny bestilling kan vente på godkjenning, 1–30 dager.
 *   Standard er 30.
 */
data class Tidsregler(val maksUtløp: Duration) {
    init {
        require(maksUtløp in Duration.ofDays(1)..Duration.ofDays(30)) { "$UTLOP_DAGER må være mellom 1 og 30" }
    }

    companion object {
        private const val UTLOP_DAGER = "godkjenning.utlop-dager"

        fun fra(egenskap: (String) -> String?): Tidsregler {
            val utløpDager = lesHeltall(egenskap, UTLOP_DAGER, standard = 30)
            return Tidsregler(Duration.ofDays(utløpDager))
        }

        private fun lesHeltall(egenskap: (String) -> String?, navn: String, standard: Long): Long =
            egenskap(navn)?.trim()?.let { requireNotNull(it.toLongOrNull()) { "$navn må være et heltall" } } ?: standard
    }
}
