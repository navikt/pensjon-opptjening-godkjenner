package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import java.time.Instant

sealed interface Beslutning {
    val bestillingId: Long
    val besluttetAv: Navident
    val besluttetAt: Instant
    val beslutning: Beslutningstype
    val bestillingsdigest: BestillingDigest
    val begrunnelse: Begrunnelse?

    data class Ny(
        override val bestillingId: Long,
        override val besluttetAv: Navident,
        override val besluttetAt: Instant,
        override val beslutning: Beslutningstype,
        override val bestillingsdigest: BestillingDigest,
        override val begrunnelse: Begrunnelse? = null,
    ) : Beslutning {
        init {
            krevBegrunnelse(beslutning, begrunnelse)
        }
    }

    data class Lagret(
        val id: Long,
        override val bestillingId: Long,
        override val besluttetAv: Navident,
        override val besluttetAt: Instant,
        override val beslutning: Beslutningstype,
        override val bestillingsdigest: BestillingDigest,
        override val begrunnelse: Begrunnelse?,
    ) : Beslutning {
        init {
            krevBegrunnelse(beslutning, begrunnelse)
        }
    }

    private companion object {
        fun krevBegrunnelse(beslutning: Beslutningstype, begrunnelse: Begrunnelse?) {
            when (beslutning) {
                Beslutningstype.AVIST,
                Beslutningstype.OVERRIDET,
                Beslutningstype.ETTERGODKJENNING_AVVIST ->
                    requireNotNull(begrunnelse) { "$beslutning krever begrunnelse" }
                Beslutningstype.GODKJENT,
                Beslutningstype.UTLOPT,
                Beslutningstype.ETTERGODKJENT -> Unit
            }
        }
    }

    enum class Beslutningstype {
        GODKJENT,
        AVIST,
        UTLOPT,
        OVERRIDET,
        ETTERGODKJENT,
        ETTERGODKJENNING_AVVIST,
    }
}
