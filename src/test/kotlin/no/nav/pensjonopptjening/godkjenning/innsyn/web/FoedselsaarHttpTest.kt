@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.innsyn.web

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.delete
import com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.matching
import com.github.tomakehurst.wiremock.client.WireMock.okJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import kotlin.test.assertEquals
import no.nav.pensjonopptjening.godkjenning.innsyn.antallInnsynslogger
import no.nav.pensjonopptjening.godkjenning.innsyn.hentEnesteInnsynskall
import no.nav.pensjonopptjening.godkjenning.innsyn.tømInnsynsloggUtenKaskade
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import no.nav.pensjonopptjening.godkjenning.shared.test.TestMiljø
import no.nav.security.mock.oauth2.MockOAuth2Server
import no.nav.security.mock.oauth2.token.DefaultOAuth2TokenCallback
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.JdbcTemplate

@Integrasjonstest
class FoedselsaarHttpTest {
    @LocalServerPort
    private var port: Int = 0

    @Autowired
    private lateinit var oauth: MockOAuth2Server

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun forbered() {
        jdbc.tømInnsynsloggUtenKaskade()
        kilder.resetAll()
    }

    @AfterEach
    fun rydd() {
        jdbc.tømInnsynsloggUtenKaskade()
        kilder.resetAll()
    }

    @Test
    fun `opprettet fødselsår-endring sendes til POPP og registreres FULLFORT med referansen som begrunnelse`() {
        kilder.stubFor(post(urlEqualTo("/person/42/foedselsaar")).willReturn(okJson("17")))

        val respons = send("POST", "/api/person/42/foedselsaar", GYLDIG_ENDRING)

        assertEquals(200, respons.statusCode())
        assertEquals("17", respons.body())
        val rad = hentEnesteInnsynslogg()
        assertEquals("PERSON_FODSELSAAR_OPPRETT", rad["funksjon"])
        assertEquals("PERSON_ID", rad["subjekt_type"])
        assertEquals("42", rad["subjekt"])
        assertEquals("POPP-123", rad["begrunnelse"])
        assertEquals("FULLFORT", rad["status"])
        kilder.verify(
            postRequestedFor(urlEqualTo("/person/42/foedselsaar"))
                .withHeader("Authorization", matching("Bearer .+"))
                .withRequestBody(equalToJson(GYLDIG_ENDRING)),
        )
    }

    @Test
    fun `opprettelse som POPP avviser registreres FEILET og videreformidler status`() {
        kilder.stubFor(post(urlEqualTo("/person/42/foedselsaar")).willReturn(aResponse().withStatus(404).withBody("Person med id 42 ble ikke funnet")))

        assertEquals(404, send("POST", "/api/person/42/foedselsaar", GYLDIG_ENDRING).statusCode())

        val rad = hentEnesteInnsynslogg()
        assertEquals("FEILET", rad["status"])
        assertEquals("NEDSTROMS_HTTP_FEIL", rad["feilarsak"])
    }

    @Test
    fun `opprettelse der POPP ikke returnerer endrings-ID registreres FEILET med ugyldig svar`() {
        kilder.stubFor(post(urlEqualTo("/person/42/foedselsaar")).willReturn(okJson("{}")))

        assertEquals(502, send("POST", "/api/person/42/foedselsaar", GYLDIG_ENDRING).statusCode())

        assertEquals("UGYLDIG_SVAR", hentEnesteInnsynslogg()["feilarsak"])
    }

    @Test
    fun `ugyldiggjøring sendes som DELETE til POPP og registreres FULLFORT for personen`() {
        kilder.stubFor(delete(urlEqualTo("/person/42/foedselsaar/17")).willReturn(aResponse().withStatus(200)))

        assertEquals(200, send("DELETE", "/api/person/42/foedselsaar/17").statusCode())

        val rad = hentEnesteInnsynslogg()
        assertEquals("PERSON_FODSELSAAR_UGYLDIGGJOR", rad["funksjon"])
        assertEquals("42", rad["subjekt"])
        assertEquals("FULLFORT", rad["status"])
        kilder.verify(deleteRequestedFor(urlEqualTo("/person/42/foedselsaar/17")).withHeader("Authorization", matching("Bearer .+")))
    }

    @Test
    fun `ugyldig person-ID, endrings-ID eller manglende referanse avvises uten innsynslogg og uten POPP-kall`() {
        listOf(
            send("POST", "/api/person/abc/foedselsaar", GYLDIG_ENDRING),
            send("POST", "/api/person/42/foedselsaar", GYLDIG_ENDRING.replace("\"POPP-123\"", "\" \"")),
            send("POST", "/api/person/42/foedselsaar", """{"master":"POPP"}"""),
            send("DELETE", "/api/person/42/foedselsaar/0"),
            send("DELETE", "/api/person/0/foedselsaar/17"),
        ).forEach { assertEquals(400, it.statusCode()) }

        assertEquals(0, jdbc.antallInnsynslogger())
        kilder.verify(0, anyRequestedFor(anyUrl()))
    }

    private fun hentEnesteInnsynslogg(): Map<String, Any?> = jdbc.hentEnesteInnsynskall()

    private fun send(metode: String, sti: String, body: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$sti"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${token()}")
            .method(metode, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun token(): String = oauth.issueToken(
        issuerId = "azuread",
        clientId = UUID.fromString("00000000-0000-0000-0000-000000000001").toString(),
        tokenCallback = DefaultOAuth2TokenCallback(
            issuerId = "azuread",
            audience = listOf(PolInnsynHttpTest.GODKJENNER_KLIENT_ID),
            claims = mapOf("scp" to "miljo.q2 defaultaccess", "NAVident" to "T123456"),
        ),
    ).serialize()

    companion object {
        private const val GYLDIG_ENDRING =
            """{"foedselsaar":1990,"master":"POPP","opprettetRegistrert":"2026-01-01T12:00:00","opprettetSystemKilde":"POPP","opprettetKilde":"Saksbehandler","referanse":"POPP-123"}"""
        private val kilder get() = TestMiljø.wireMock
    }
}
