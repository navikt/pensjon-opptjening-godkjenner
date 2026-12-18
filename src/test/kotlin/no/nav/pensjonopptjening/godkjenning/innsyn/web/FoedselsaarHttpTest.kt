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

    private fun bestill(metode: String = "POST", sti: String = "/api/person/42/foedselsaar", body: String = GYLDIG_ENDRING): Long {
        val svar = send(metode, sti, body)
        assertEquals(202, svar.statusCode())
        kilder.verify(0, anyRequestedFor(anyUrl()))
        val id = tools.jackson.databind.json.JsonMapper.builder().build().readTree(svar.body())["bestillingId"].asLong()
        val rad = jdbc.queryForMap("SELECT * FROM bestilling WHERE id=?", id)
        assertEquals("NY", rad["bestillingsstatus"])
        assertEquals(null, rad["utloper_at"])
        assertEquals("POPP-123", rad["begrunnelse"])
        assertEquals("PERSON_ID", rad["subjekt_type"])
        assertEquals("42", rad["subjekt"])
        return id
    }

    private fun godkjenn(id: Long) = send("PATCH", "/api/godkjenning/$id/godkjenn-og-utfor", aktør = "B123456")

    @Test
    fun `registrering krever annen godkjenner og sender bestiller og referanse til POPP én gang`() {
        kilder.stubFor(post(urlEqualTo("/person/42/foedselsaar")).willReturn(okJson("17")))
        val id = bestill()
        assertEquals(409, send("PATCH", "/api/godkjenning/$id/godkjenn-og-utfor").statusCode())
        kilder.verify(0, anyRequestedFor(anyUrl()))
        val godkjent = godkjenn(id)
        assertEquals(200, godkjent.statusCode())
        val svar = tools.jackson.databind.json.JsonMapper.builder().build().readTree(godkjent.body())
        assertEquals("FULLFORT", svar["utførelsesstatus"].asString())
        assertEquals(409, godkjenn(id).statusCode())
        assertEquals("FULLFORT", status(id))
        val utfører = jdbc.queryForObject(
            """SELECT l.aktor FROM bestillingslogg l JOIN bestilling b ON b.id = l.bestilling_id
               WHERE b.miljo = 'Q2' AND b.id = ? AND l.hendelse = 'UTFORELSE_FULLFORT'""",
            String::class.java,
            id,
        )
        assertEquals("B123456", utfører)
        kilder.verify(1, postRequestedFor(urlEqualTo("/person/42/foedselsaar"))
            .withHeader("Authorization", matching("Bearer .+"))
            .withHeader("Nav-Delegert-Ident", matching("T123456"))
            .withRequestBody(equalToJson(GYLDIG_ENDRING.replace("begrunnelse", "referanse").replace("POPP-123", "GODKJENNER-$id"))))
    }

    private fun status(id: Long) = jdbc.queryForObject("SELECT utforelsesstatus FROM bestilling WHERE id=?", String::class.java, id)

    @Test
    fun `POPP avviser registrering og utførelsen blir feilet`() {
        kilder.stubFor(post(urlEqualTo("/person/42/foedselsaar")).willReturn(aResponse().withStatus(404)))
        val id = bestill()
        assertEquals(200, godkjenn(id).statusCode())
        assertEquals("FEILET", status(id))
    }

    @Test
    fun `manglende endrings-ID etter innsending krever avstemming`() {
        kilder.stubFor(post(urlEqualTo("/person/42/foedselsaar")).willReturn(okJson("{}")))
        val id = bestill()
        assertEquals(500, godkjenn(id).statusCode())
        assertEquals("KJORER", status(id))
    }

    @Test
    fun `ugyldiggjøring sendes først etter godkjenning`() {
        kilder.stubFor(delete(urlEqualTo("/person/42/foedselsaar/17")).willReturn(aResponse().withStatus(200)))
        val id = bestill("DELETE", "/api/person/42/foedselsaar/17", """{"begrunnelse":"POPP-123"}""")
        assertEquals(200, godkjenn(id).statusCode())
        assertEquals("FULLFORT", status(id))
        kilder.verify(deleteRequestedFor(urlEqualTo("/person/42/foedselsaar/17")).withHeader("Nav-Delegert-Ident", matching("T123456")))
    }

    @Test
    fun `avvisning vises bare for bestilleren til den bekreftes og historikken beholdes`() {
        val id = bestill(body = GYLDIG_ENDRING.replace("{", """{"tidligereFoedselsaar":1989,"""))
        fun sak(aktør: String): tools.jackson.databind.JsonNode? {
            val svar = send("GET", "/api/godkjenning/arbeidsliste", aktør = aktør)
            assertEquals(200, svar.statusCode())
            return tools.jackson.databind.json.JsonMapper.builder().build().readTree(svar.body())["bestillinger"]
                .firstOrNull { it["bestillingId"].isString && it["bestillingId"].asString() == id.toString() }
        }
        assertEquals(false, sak("B123456")?.get("bestiltAvInnloggetBruker")?.asBoolean())
        val egenBestilling = requireNotNull(sak("T123456"))
        val innhold = tools.jackson.databind.json.JsonMapper.builder().build().readTree(egenBestilling["innhold"].asString())
        assertEquals(1989, innhold["tidligereFødselsår"].intValue())
        assertEquals(true, innhold["foreslåttFødselsår"].isIntegralNumber)
        assertEquals(true, egenBestilling["sammendrag"].asString().startsWith("Registrer fødselsår"))
        assertEquals(false, egenBestilling.has("app"))
        val sti = "/api/godkjenning/$id"
        assertEquals(200, send("PATCH", "$sti/avvis", """{"begrunnelse":"Feil år"}""", "B123456").statusCode())
        assertEquals(null, sak("B123456"))
        assertEquals("Feil år", sak("T123456")?.get("avvisningsbegrunnelse")?.asString())
        assertEquals(200, send("PATCH", "$sti/bekreft-avvisning").statusCode())
        assertEquals(null, sak("T123456"))
        assertEquals(200, send("GET", sti).statusCode())
        kilder.verify(0, anyRequestedFor(anyUrl()))
    }

    @Test
    fun `bare bestilleren kan trekke og bekrefte en avvist bestilling`() {
        val id = bestill()
        val sti = "/api/godkjenning/$id"
        assertEquals(409, send("PATCH", "$sti/trekk", aktør = "B123456").statusCode())
        assertEquals(200, send("PATCH", "$sti/trekk").statusCode())
        assertEquals(409, godkjenn(id).statusCode())
        assertEquals(409, send("PATCH", "$sti/bekreft-avvisning", aktør = "B123456").statusCode())
        assertEquals(200, send("PATCH", "$sti/bekreft-avvisning").statusCode())
        assertEquals(409, send("PATCH", "$sti/bekreft-avvisning").statusCode())
        kilder.verify(0, anyRequestedFor(anyUrl()))
    }

    @Test
    fun `ugyldig person-ID, endrings-ID eller manglende begrunnelse avvises uten innsynslogg og uten POPP-kall`() {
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

    private fun send(metode: String, sti: String, body: String? = null, aktør: String = "T123456"): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$sti"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${token(aktør)}")
            .method(metode, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun token(aktør: String): String = oauth.issueToken(
        issuerId = "azuread",
        clientId = UUID.fromString("00000000-0000-0000-0000-000000000001").toString(),
        tokenCallback = DefaultOAuth2TokenCallback(
            issuerId = "azuread",
            audience = listOf(PolInnsynHttpTest.GODKJENNER_KLIENT_ID),
            claims = mapOf("scp" to "miljo.q2 defaultaccess", "NAVident" to aktør),
        ),
    ).serialize()

    companion object {
        private const val GYLDIG_ENDRING =
            """{"foedselsaar":1990,"master":"POPP","opprettetRegistrert":"2026-01-01T12:00:00","opprettetSystemKilde":"POPP","opprettetKilde":"Saksbehandler","begrunnelse":"POPP-123"}"""
        private val kilder get() = TestMiljø.wireMock
    }
}
