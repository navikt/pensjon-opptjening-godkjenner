package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import java.time.Instant

sealed interface Revisjonslogg {
    val bestillingId: Long
    val aktør: Navident
    val bestillingsdigest: BestillingDigest
    val detaljer: String?

    data class Ny(
        override val bestillingId: Long,
        override val aktør: Navident,
        val action: Revisjonshendelse,
        override val bestillingsdigest: BestillingDigest,
        val opprettetAt: Instant,
        override val detaljer: String? = null,
    ) : Revisjonslogg

    data class Lagret(
        val id: Long,
        override val bestillingId: Long,
        override val aktør: Navident,
        val action: Revisjonshendelse,
        override val detaljer: String?,
        override val bestillingsdigest: BestillingDigest,
        val opprettetAt: Instant,
    ) : Revisjonslogg
}

enum class Revisjonshendelse {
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
    AVSTEMT_IKKE_UTFORT,
}

enum class Avstemmingsutfall {
    BEKREFTET_UTFORT,
    BEKREFTET_IKKE_UTFORT,
}
