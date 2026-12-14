package no.nav.pensjonopptjening.godkjenning.shared.security

import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav

/** Utleder aktivt miljø fra Entra ID-scope (`miljo.<miljø>`) og leser `azp`-klient-ID for sporbarhet. */
class Kallerkatalog(private val aktiveMiljøer: Set<Miljø>) {
    init {
        require(aktiveMiljøer.isNotEmpty()) { "Kallerkatalogen må inneholde minst ett aktivt miljø" }
    }

    fun opphav(scopeClaim: String?, klientIdClaim: String?): Opphav? {
        val avsender = klientIdClaim?.let(KlientId::fraClaim) ?: return null
        val miljø = miljøFraScope(scopeClaim) ?: return null
        return if (miljø in aktiveMiljøer) Opphav(miljø, avsender) else null
    }

    private fun miljøFraScope(scopeClaim: String?): Miljø? {
        val scopes = scopeClaim?.trim()?.takeIf(String::isNotEmpty)?.split(WHITESPACE).orEmpty()
        val matchede = scopes.mapNotNull(MILJØ_PER_SCOPE::get).distinct()
        return matchede.singleOrNull()
    }

    companion object {
        private val WHITESPACE = Regex("\\s+")
        private val MILJØ_PER_SCOPE: Map<String, Miljø> = Miljø.entries.associateBy(Miljø::scope)
    }
}
