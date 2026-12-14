package no.nav.pensjonopptjening.godkjenning.shared.config

import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Mål
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MiljøoppsettTest {
    private val testklient = UUID.fromString("00000000-0000-0000-0000-000000000012")

    private fun oppsett(erProd: Boolean, vararg miljøer: Miljø): Map<String, String> {
        val klynge = if (erProd) "prod-gcp" else "dev-gcp"
        val felles = listOf("afp", "omsorgbestem", "omsorgstart", "hjelpestonad").flatMap { tjeneste ->
            listOf(
                "godkjenning.maal.$tjeneste.url" to "https://$tjeneste.example/api/",
                "godkjenning.maal.$tjeneste.scope" to "$klynge.team.$tjeneste",
            )
        }
        val perMiljø = miljøer.flatMap { miljø ->
            listOf(
                "godkjenning.maal.popp.${miljø.nøkkel}.url" to "https://popp-${miljø.nøkkel}.example/api/",
                "godkjenning.maal.popp.${miljø.nøkkel}.scope" to "$klynge.team.popp-${miljø.nøkkel}",
            )
        }
        return (felles + perMiljø).toMap()
    }

    private fun feilmelding(verdier: Map<String, String>, vararg profiler: String): String =
        assertFailsWith<IllegalStateException> { Miljøoppsett.fra(verdier::get, profiler.toSet()) }.message.orEmpty()

    @Test
    fun `dev-gcp setter opp POPP per aktivt Q-miljø samt felles AFP og Omsorg`() {
        val verdier = oppsett(false, Miljø.Q1, Miljø.Q2) + ("godkjenning.miljo.aktive" to "Q1, Q2")
        val resultat = Miljøoppsett.fra(verdier::get, setOf("dev-gcp"))

        assertEquals(setOf(Miljø.Q1, Miljø.Q2), resultat.aktiveMiljøer)
        assertEquals(Mål("https://popp-q1.example/api", "dev-gcp.team.popp-q1"), resultat.målkatalog.forMiljø(Miljø.Q1).popp)
        assertEquals(Mål("https://afp.example/api", "dev-gcp.team.afp"), resultat.målkatalog.forMiljø(Miljø.Q1).afp)
        assertEquals(resultat.målkatalog.forMiljø(Miljø.Q1).afp, resultat.målkatalog.forMiljø(Miljø.Q2).afp)
        assertEquals(
            Opphav(Miljø.Q1, KlientId(testklient)),
            resultat.kallerkatalog.opphav("miljo.q1 defaultaccess", testklient.toString()),
        )
        assertFailsWith<IllegalStateException> { resultat.målkatalog.forMiljø(Miljø.Q0) }
    }

    @Test
    fun `prod-gcp setter opp PROD uten egen miljøliste`() {
        val resultat = Miljøoppsett.fra(oppsett(true, Miljø.PROD)::get, setOf("prod-gcp"))

        assertEquals(setOf(Miljø.PROD), resultat.aktiveMiljøer)
        assertEquals(
            Opphav(Miljø.PROD, KlientId(testklient)),
            resultat.kallerkatalog.opphav("miljo.prod defaultaccess", testklient.toString()),
        )
    }

    @Test
    fun `oppstart uten deployprofil eller med både dev-gcp og prod-gcp stopper`() {
        val verdier = oppsett(false, Miljø.Q2) + ("godkjenning.miljo.aktive" to "Q2")

        assertContains(feilmelding(verdier), "Nøyaktig én av profilene dev-gcp og prod-gcp må være aktiv")
        assertContains(feilmelding(verdier, "dev-gcp", "prod-gcp"), "Nøyaktig én av profilene dev-gcp og prod-gcp må være aktiv")
    }

    @Test
    fun `dev-gcp uten miljøliste med ukjent miljø eller med PROD stopper`() {
        assertContains(feilmelding(oppsett(false, Miljø.Q2), "dev-gcp"), "godkjenning.miljo.aktive må angi minst ett Q-miljø")
        assertContains(feilmelding(mapOf("godkjenning.miljo.aktive" to "Q3"), "dev-gcp"), "Ukjent miljø: Q3")
        assertContains(feilmelding(oppsett(true, Miljø.PROD) + ("godkjenning.miljo.aktive" to "PROD"), "dev-gcp"), "dev-gcp kan ikke betjene PROD")
    }

    @Test
    fun `prod-gcp med eksplisitt miljøliste stopper`() {
        assertContains(
            feilmelding(oppsett(true, Miljø.PROD) + ("godkjenning.miljo.aktive" to "PROD"), "prod-gcp"),
            "godkjenning.miljo.aktive skal ikke settes i prod",
        )
    }

    @Test
    fun `ugyldig URL eller feil klyngescope stopper oppstarten`() {
        val ugyldigUrl = oppsett(false, Miljø.Q2) + mapOf(
            "godkjenning.miljo.aktive" to "Q2",
            "godkjenning.maal.afp.url" to "ftp://afp.example",
        )
        assertContains(feilmelding(ugyldigUrl, "dev-gcp"), "godkjenning.maal.afp.url mangler eller er ugyldig")

        val feilScope = oppsett(false, Miljø.Q2) + mapOf(
            "godkjenning.miljo.aktive" to "Q2",
            "godkjenning.maal.popp.q2.scope" to "prod-fss.team.popp",
        )
        assertContains(feilmelding(feilScope, "dev-gcp"), "godkjenning.maal.popp.q2.scope mangler eller er ugyldig")
    }
}
