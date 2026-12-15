@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.innsyn.web

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import no.nav.pensjonopptjening.godkjenning.innsyn.antallInnsynslogger
import no.nav.pensjonopptjening.godkjenning.innsyn.enesteInnsynsressurstype
import no.nav.pensjonopptjening.godkjenning.innsyn.enesteInnsynssubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.enesteInnsynssubjekttype
import no.nav.pensjonopptjening.godkjenning.innsyn.tømInnsynslogg
import no.nav.pensjonopptjening.godkjenning.shared.security.testtoken
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import no.nav.security.mock.oauth2.MockOAuth2Server
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations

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
    fun `PERSON_SOK med FNR lagrer INTENSJON og kan avsluttes som FULLFORT`() {
        val response = post(
            """{"funksjon":"PERSON_SOK","subjekt":{"type":"FNR","verdi":"12345678901"}}""",
        )

        assertEquals(201, response.statusCode(), response.body())
        assertTrue(response.body().contains("\"status\":\"INTENSJON\""))
        assertEquals("FNR", jdbc.enesteInnsynssubjekttype())
        assertEquals("12345678901", jdbc.enesteInnsynssubjekt())

        val id = Regex("\"id\":\"(\\d+)\"").find(response.body())!!.groupValues[1]
        val fullført = patchPath("/api/godkjenning/innsyn/$id", """{"status":"FULLFORT"}""")
        assertEquals(200, fullført.statusCode(), fullført.body())
        assertTrue(fullført.body().contains("\"status\":\"FULLFORT\""))
    }

    @Test
    fun `registrering med POPP person-ID lagrer INTENSJON og kan avsluttes én gang som FULLFORT`() {
        val response = post(
            """{"funksjon":"hent person med personId","subjekt":{"type":"PERSON_ID","verdi":"26492518"}}""",
        )

        assertEquals(201, response.statusCode(), response.body())
        assertTrue(response.body().contains("\"status\":\"INTENSJON\""))
        assertEquals("PERSON_ID", jdbc.enesteInnsynssubjekttype())
        assertEquals("26492518", jdbc.enesteInnsynssubjekt())
        assertEquals(null, jdbc.enesteInnsynsressurstype())

        val id = Regex("\"id\":\"(\\d+)\"").find(response.body())!!.groupValues[1]
        val fullført = patchPath("/api/godkjenning/innsyn/$id", """{"status":"FULLFORT"}""")
        assertEquals(200, fullført.statusCode(), fullført.body())
        assertTrue(fullført.body().contains("\"status\":\"FULLFORT\""))

        val gjentatt = patchPath("/api/godkjenning/innsyn/$id", """{"status":"FULLFORT"}""")
        assertEquals(409, gjentatt.statusCode(), gjentatt.body())

        val detalj = getPath("/api/godkjenning/innsyn/$id")
        assertEquals(200, detalj.statusCode(), detalj.body())
        assertTrue(detalj.body().contains("\"type\":\"PERSON_ID\""))
        assertTrue(detalj.body().contains("\"verdi\":\"26492518\""))
        assertTrue(detalj.body().contains("\"status\":\"FULLFORT\""))
    }

    @Test
    fun `intensjon kan avsluttes som FEILET med feilårsak og annen bruker avvises med 403`() {
        val response = post("""{"funksjon":"hent pgi","subjekt":{"type":"PERSON_ID","verdi":"42"}}""", actor = "eier")
        assertEquals(201, response.statusCode(), response.body())
        val id = Regex("\"id\":\"(\\d+)\"").find(response.body())!!.groupValues[1]

        val annenBruker = patchPath("/api/godkjenning/innsyn/$id", """{"status":"FULLFORT"}""", actor = "annen")
        assertEquals(403, annenBruker.statusCode(), annenBruker.body())

        val utenÅrsak = patchPath("/api/godkjenning/innsyn/$id", """{"status":"FEILET"}""", actor = "eier")
        assertEquals(400, utenÅrsak.statusCode(), utenÅrsak.body())

        val feilet = patchPath("/api/godkjenning/innsyn/$id", """{"status":"FEILET","feilarsak":"NEDSTROMS_HTTP_FEIL"}""", actor = "eier")
        assertEquals(200, feilet.statusCode(), feilet.body())
        assertTrue(feilet.body().contains("\"status\":\"FEILET\""))
        assertTrue(feilet.body().contains("\"feilarsak\":\"NEDSTROMS_HTTP_FEIL\""))
    }

    @Test
    fun `registrering uten subjekt lagres for generell driftsliste`() {
        val response = post("""{"funksjon":"pgi list feilede"}""")

        assertEquals(201, response.statusCode(), response.body())
        assertEquals(null, jdbc.enesteInnsynssubjekttype())
        assertEquals(null, jdbc.enesteInnsynssubjekt())
    }

    @Test
    fun `registrering med ressurs lagrer ressurstype og verdi`() {
        val response = post(
            """{"funksjon":"hent pgi-jobb","subjekt":{"type":"RESSURS","ressurstype":"PGI","verdi":"jobb-42"}}""",
        )

        assertEquals(201, response.statusCode(), response.body())
        assertEquals("RESSURS", jdbc.enesteInnsynssubjekttype())
        assertEquals("jobb-42", jdbc.enesteInnsynssubjekt())
        assertEquals("PGI", jdbc.enesteInnsynsressurstype())
    }

    @Test
    fun `ikke-numerisk POPP person-ID gir 400 uten innsynslogg`() = assertBadRequest(
        """{"funksjon":"test","subjekt":{"type":"PERSON_ID","verdi":"ikke-tall"}}""",
    )

    @Test
    fun `subjekt uten verdi gir 400 uten innsynslogg`() = assertBadRequest(
        """{"funksjon":"test","subjekt":{"type":"PERSON_ID"}}""",
    )

    @Test
    fun `PERSON_ID med uventet ressurstype gir 400 uten innsynslogg`() = assertBadRequest(
        """{"funksjon":"test","subjekt":{"type":"PERSON_ID","verdi":"26492518","ressurstype":"PGI"}}""",
    )

    @Test
    fun `RESSURS uten ressurstype gir 400 uten innsynslogg`() = assertBadRequest(
        """{"funksjon":"test","subjekt":{"type":"RESSURS","verdi":"42"}}""",
    )

    @Test
    fun `blank verdi på FNR-subjekt gir 400 uten innsynslogg`() = assertBadRequest(
        """{"funksjon":"test","subjekt":{"type":"FNR","verdi":" "}}""",
    )

    @Test
    fun `fødselsnummer på tre siffer gir 400 uten innsynslogg`() = assertBadRequest(
        """{"funksjon":"test","subjekt":{"type":"FNR","verdi":"123"}}""",
    )

    @Test
    fun `ressursverdi på 101 tegn gir 400 uten innsynslogg`() = assertBadRequest(
        """{"funksjon":"test","subjekt":{"type":"RESSURS","ressurstype":"PGI","verdi":"${"x".repeat(101)}"}}""",
    )

    @Test
    fun `ukjent subjekttype gir 400 uten innsynslogg`() = assertBadRequest(
        """{"funksjon":"test","subjekt":{"type":"UKJENT","verdi":"42"}}""",
    )

    @Test
    fun `token uten NAVident gir 401 ved registrering uten innsynslogg`() {
        val response = post(
            """{"funksjon":"test","subjekt":{"type":"FNR","verdi":"12345678901"}}""",
            actor = null,
        )
        assertEquals(401, response.statusCode())
        assertEquals(0, jdbc.antallInnsynslogger())
    }

    @Test
    fun `brukeridentitet rett over grensen gir 401 uten intern feilmelding`() {
        val response = post(
            """{"funksjon":"test","subjekt":{"type":"FNR","verdi":"12345678901"}}""",
            actor = "a${"2".repeat(20)}",
        )
        assertEquals(401, response.statusCode())
        assertEquals(0, jdbc.antallInnsynslogger())
        assertTrue(response.body().contains("\"message\":\"Mangler betrodd brukeridentitet\""))
    }

    @Test
    fun `henting og avslutning av innsyn for ukjent id gir 404`() {
        assertEquals(404, getPath("/api/godkjenning/innsyn/999999").statusCode())
        assertEquals(404, patchPath("/api/godkjenning/innsyn/999999", """{"status":"FULLFORT"}""").statusCode())
    }

    private fun assertBadRequest(body: String) {
        val response = post(body)
        assertEquals(400, response.statusCode(), response.body())
        assertEquals(0, jdbc.antallInnsynslogger())
    }

    private fun post(body: String, actor: String? = "audit-user"): HttpResponse<String> =
        postPath("/api/godkjenning/innsyn", body, actor)

    private fun getPath(path: String, actor: String? = "audit-user"): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .GET()
            .header("Authorization", "Bearer ${oauth.testtoken(actor)}")
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun postPath(path: String, body: String, actor: String? = "audit-user"): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
        builder.header("Authorization", "Bearer ${oauth.testtoken(actor)}")
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun patchPath(path: String, body: String, actor: String? = "audit-user"): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .method("PATCH", HttpRequest.BodyPublishers.ofString(body))
        builder.header("Authorization", "Bearer ${oauth.testtoken(actor)}")
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }
}
