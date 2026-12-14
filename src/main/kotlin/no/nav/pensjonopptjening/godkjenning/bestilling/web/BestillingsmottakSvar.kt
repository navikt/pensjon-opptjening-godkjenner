package no.nav.pensjonopptjening.godkjenning.bestilling.web

sealed interface BestillingsmottakSvar {
    data class BestillingOpprettet(val bestillingId: Long, val status: String, val message: String) : BestillingsmottakSvar
    data class UgyldigForespørsel(val error: String) : BestillingsmottakSvar
}
