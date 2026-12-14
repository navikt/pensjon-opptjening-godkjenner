package no.nav.pensjonopptjening.godkjenning.shared.config

import no.nav.pensjonopptjening.godkjenning.shared.downstream.Mål
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Målkatalog
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.security.Kallerkatalog
import java.net.URI

/**
 * Leser og validerer miljøkonfigurasjonen én gang ved oppstart:
 * - `dev-gcp` krever `godkjenning.miljo.aktive` (ett eller flere av `Q0,Q1,Q2,Q5`).
 * - `prod-gcp` har alltid bare `PROD`.
 * - Hvert aktivt miljø må ha POPP-mål (`godkjenning.maal.popp.<miljø>.url/scope`).
 * - AFP og Omsorg konfigureres én gang per deploy (`godkjenning.maal.<tjeneste>.url/scope`).
 */
data class Miljøoppsett(
    val aktiveMiljøer: Set<Miljø>,
    val kallerkatalog: Kallerkatalog,
    val målkatalog: Målkatalog,
) {
    companion object {
        private val SCOPE = Regex("[a-z0-9-]+\\.[a-z0-9-]+\\.[a-z0-9-]+")

        fun fra(egenskap: (String) -> String?, aktiveProfiler: Set<String>): Miljøoppsett {
            val erDev = "dev-gcp" in aktiveProfiler
            val erProd = "prod-gcp" in aktiveProfiler
            check(erDev xor erProd) { "Nøyaktig én av profilene dev-gcp og prod-gcp må være aktiv" }

            val aktive = if (erProd) {
                check(egenskap("godkjenning.miljo.aktive") == null) { "godkjenning.miljo.aktive skal ikke settes i prod" }
                setOf(Miljø.PROD)
            } else {
                val verdier = egenskap("godkjenning.miljo.aktive")
                    ?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)
                    .orEmpty()
                check(verdier.isNotEmpty()) { "godkjenning.miljo.aktive må angi minst ett Q-miljø" }
                verdier.map { verdi ->
                    val miljø = checkNotNull(Miljø.entries.firstOrNull { it.name == verdi }) { "Ukjent miljø: $verdi" }
                    check(miljø != Miljø.PROD) { "dev-gcp kan ikke betjene PROD" }
                    miljø
                }.toSet()
            }

            val tillatteKlynger = if (erProd) setOf("prod-gcp", "prod-fss") else setOf("dev-gcp", "dev-fss")
            val poppPerMiljø = aktive.associateWith { miljø ->
                lesMål(egenskap, "godkjenning.maal.popp.${miljø.nøkkel}", tillatteKlynger)
            }
            val målkatalog = Målkatalog(
                poppPerMiljø = poppPerMiljø,
                afp = lesMål(egenskap, "godkjenning.maal.afp", tillatteKlynger),
                omsorgBestem = lesMål(egenskap, "godkjenning.maal.omsorgbestem", tillatteKlynger),
                omsorgStartInnlesning = lesMål(egenskap, "godkjenning.maal.omsorgstart", tillatteKlynger),
                omsorgHjelpestønad = lesMål(egenskap, "godkjenning.maal.hjelpestonad", tillatteKlynger),
            )
            return Miljøoppsett(aktive, Kallerkatalog(aktive), målkatalog)
        }

        private fun lesMål(egenskap: (String) -> String?, prefiks: String, tillatteKlynger: Set<String>): Mål {
            val url = egenskap("$prefiks.url")?.trim()
            check(url != null && erGyldigUrl(url)) { "$prefiks.url mangler eller er ugyldig" }
            val scope = egenskap("$prefiks.scope")?.trim()
            check(scope != null && SCOPE.matches(scope) && scope.substringBefore('.') in tillatteKlynger) {
                "$prefiks.scope mangler eller er ugyldig"
            }
            return Mål(url.trimEnd('/'), scope)
        }

        private fun erGyldigUrl(verdi: String): Boolean = runCatching { URI(verdi) }.getOrNull()
            ?.let { uri ->
                uri.scheme in setOf("http", "https") && !uri.host.isNullOrEmpty() &&
                    uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null
            } ?: false
    }
}
