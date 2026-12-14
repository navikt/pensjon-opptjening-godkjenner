@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.innsyn.web

import no.nav.pensjonopptjening.godkjenning.innsyn.enesteInnsynsressurstype
import no.nav.pensjonopptjening.godkjenning.innsyn.enesteInnsynssubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.enesteInnsynssubjekttype
import no.nav.pensjonopptjening.godkjenning.innsyn.tømInnsynslogg
import org.junit.jupiter.api.AfterEach
import no.nav.pensjonopptjening.godkjenning.shared.security.testtoken
import no.nav.pensjonopptjening.godkjenning.innsyn.antallInnsynslogger
import no.nav.security.mock.oauth2.MockOAuth2Server
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals

@Integrasjonstest
class InnsynsloggControllerTest {
    @LocalServerPort
    private var port: Int = 0

    @Autowired
    private lateinit var jdbc: NamedParameterJdbcOperations

    @Autowired
    private lateinit var oauth: MockOAuth2Server

    @AfterEach
    fun cleanUp() {
        jdbc.tømInnsynslogg()
    }

    @Test
    fun `request body for personinnsyn med behandling som subjekt gir 400 uten innsynslogg`() = assertBadRequest(
        """{"operasjon":"PERSONINNSYN","funksjon":"test","subjekt":{"type":"BEHANDLING","verdi":"42"}}""",
    )

    @Test
    fun `request body for personinnsyn uten subjekt gir 400 uten innsynslogg`() = assertBadRequest(
        """{"operasjon":"PERSONINNSYN","funksjon":"test"}""",
    )

    @Test
    fun `request body for personinnsyn med POPP person-ID lagrer ID-en som teknisk subjekt`() {
        val response = post(
            """{"operasjon":"PERSONINNSYN","funksjon":"hent person med personId","subjekt":{"type":"TEKNISK","verdi":"26492518","ressurstype":"PERSON_ID"}}""",
        )

        assertEquals(201, response.statusCode())
        assertEquals("TEKNISK", jdbc.enesteInnsynssubjekttype())
        assertEquals("26492518", jdbc.enesteInnsynssubjekt())
        assertEquals("PERSON_ID", jdbc.enesteInnsynsressurstype())
    }

    @Test
    fun `request body for personinnsyn med PGI som teknisk ressurstype gir 400 uten innsynslogg`() = assertBadRequest(
        """{"operasjon":"PERSONINNSYN","funksjon":"test","subjekt":{"type":"TEKNISK","verdi":"26492518","ressurstype":"PGI"}}""",
    )

    @Test
    fun `request body for personinnsyn med ikke-numerisk POPP person-ID gir 400 uten innsynslogg`() = assertBadRequest(
        """{"operasjon":"PERSONINNSYN","funksjon":"test","subjekt":{"type":"TEKNISK","verdi":"ikke-tall","ressurstype":"PERSON_ID"}}""",
    )

    @Test
    fun `request body for personinnsyn med ressurstype PERSON_ID men uten verdi gir 400 uten innsynslogg`() = assertBadRequest(
        """{"operasjon":"PERSONINNSYN","funksjon":"test","subjekt":{"type":"TEKNISK","ressurstype":"PERSON_ID"}}""",
    )

    @Test
    fun `request body med verdi på ikke personbundet subjekt gir 400 uten innsynslogg`() = assertBadRequest(
        """{"operasjon":"DATAUTTREKK","funksjon":"test","subjekt":{"type":"IKKE_PERSONBUNDET","verdi":"uventet"}}""",
    )

    @Test
    fun `request body med teknisk subjekt uten ressurstype gir 400 uten innsynslogg`() = assertBadRequest(
        """{"operasjon":"DATAUTTREKK","funksjon":"test","subjekt":{"type":"TEKNISK","verdi":"42"}}""",
    )

    @Test
    fun `request body med blank verdi på personsubjekt gir 400 uten innsynslogg`() = assertBadRequest(
        """{"operasjon":"PERSONINNSYN","funksjon":"test","subjekt":{"type":"PERSON","verdi":" "}}""",
    )

    @Test
    fun `request body med fødselsnummer på tre siffer gir 400 uten innsynslogg`() = assertBadRequest(
        """{"operasjon":"PERSONINNSYN","funksjon":"test","subjekt":{"type":"PERSON","verdi":"123"}}""",
    )

    @Test
    fun `request body med teknisk subjektverdi på 101 tegn gir 400 uten innsynslogg`() = assertBadRequest(
        """{"operasjon":"DATAUTTREKK","funksjon":"test","subjekt":{"type":"TEKNISK","ressurstype":"PGI","verdi":"${"x".repeat(101)}"}}""",
    )

    @Test
    fun `request body med ukjent operasjon gir 400 uten innsynslogg`() {
        val response = post("""{"operasjon":"UKJENT","funksjon":"test"}""")
        assertEquals(400, response.statusCode())
        assertEquals(0, jdbc.antallInnsynslogger())
    }

    @Test
    fun `token uten NAVident gir 401 ved registrering av personinnsyn uten innsynslogg`() {
        val response = post(
            """{"operasjon":"PERSONINNSYN","funksjon":"test","subjekt":{"type":"PERSON","verdi":"12345678901"}}""",
            actor = null,
        )
        assertEquals(401, response.statusCode())
        assertEquals(0, jdbc.antallInnsynslogger())
    }

    @Test
    fun `personinnsyn rett over grensen for brukeridentitet gir 401 uten intern feilmelding`() {
        val response = post(
            """{"operasjon":"PERSONINNSYN","funksjon":"test","subjekt":{"type":"PERSON","verdi":"12345678901"}}""",
            actor = "a${"2".repeat(20)}",
        )
        assertEquals(401, response.statusCode())
        assertEquals(0, jdbc.antallInnsynslogger())
        kotlin.test.assertTrue(response.body().contains("\"message\":\"Mangler betrodd brukeridentitet\""))
    }

    private fun assertBadRequest(body: String) {
        val response = post(body)
        assertEquals(400, response.statusCode(), response.body())
        assertEquals(0, jdbc.antallInnsynslogger())
    }

    private fun post(body: String, actor: String? = "audit-user"): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port/api/godkjenning/innsyn"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
        builder.header("Authorization", "Bearer ${oauth.testtoken(actor)}")
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

}
