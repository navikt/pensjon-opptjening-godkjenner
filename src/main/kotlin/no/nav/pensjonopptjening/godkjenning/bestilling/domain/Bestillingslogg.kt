package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident

data class NyBestillingslogg(
    val bestillingId: Long,
    val aktør: Navident,
    val hendelse: Bestillingshendelse,
    val bestillingsdigest: BestillingDigest,
    val opprettetAt: Instant,
    val detaljer: String? = null,
) {
    init {
        hendelse.krevDetaljerHvisPåkrevd(detaljer)
    }
}

data class Bestillingslogg(
    val id: Long,
    val bestillingId: Long,
    val aktør: Navident,
    val hendelse: Bestillingshendelse,
    val detaljer: String?,
    val bestillingsdigest: BestillingDigest,
    val opprettetAt: Instant,
) {
    init {
        hendelse.krevDetaljerHvisPåkrevd(detaljer)
    }
}

enum class Bestillingshendelse {
    TRUKKET,
    UTDATERT,
    EXPIRED,
    GODKJENT,
    AVVIST,
    ETTERGODKJENT,
    ETTERGODKJENNING_AVVIST,
    OVERRIDET,
    UTFORELSE_STARTET,
    UTFORELSE_FULLFORT,
    UTFORELSE_FEILET,
    AVSTEMT_UTFORT,
    AVSTEMT_IKKE_UTFORT;

    fun krevDetaljerHvisPåkrevd(detaljer: String?) {
        when (this) {
            AVVIST, OVERRIDET, ETTERGODKJENNING_AVVIST ->
                require(!detaljer.isNullOrBlank()) { "$this krever begrunnelse" }
            else -> Unit
        }
    }
}

enum class Avstemmingsutfall {
    BEKREFTET_UTFORT,
    BEKREFTET_IKKE_UTFORT,
}
