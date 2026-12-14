package no.nav.pensjonopptjening.godkjenning.innsyn.web

import no.nav.pensjonopptjening.godkjenning.innsyn.antallInnsynslogger
import no.nav.pensjonopptjening.godkjenning.innsyn.antallBestillinger
import no.nav.pensjonopptjening.godkjenning.innsyn.hentEnestePolIntensjon
import no.nav.pensjonopptjening.godkjenning.innsyn.hentEnesteIntensjonId
import no.nav.pensjonopptjening.godkjenning.innsyn.tømInnsynsloggUtenKaskade
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import no.nav.pensjonopptjening.godkjenning.shared.test.TestMiljø
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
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
import no.nav.security.mock.oauth2.MockOAuth2Server
import no.nav.security.mock.oauth2.token.DefaultOAuth2TokenCallback
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.jdbc.core.JdbcTemplate
import tools.jackson.databind.ObjectMapper
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

@Integrasjonstest
class PolInnsynHttpTest {
    @LocalServerPort
    private var port: Int = 0

    @Autowired
    private lateinit var oauth: MockOAuth2Server

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    private val klient = UUID.fromString("00000000-0000-0000-0000-000000000001")

    private val http = HttpClient.newHttpClient()

    @BeforeEach
    fun forbered() {
        jdbc.execute("TRUNCATE TABLE innsynslogg, revisjonslogg, beslutning, bestilling")
        kilder.resetAll()
    }

    @AfterEach
    fun rydd() {
        jdbc.tømInnsynsloggUtenKaskade()
        kilder.resetAll()
    }

    @Test
    fun `Q2-brukertoken registrerer intensjonen og returnerer data fra POPP og AFP API uten å opprette en bestilling`() {
        stubPopp(okJson(POPP_SVAR))
        stubAfp(okJson(AFP_SVAR))

        val respons = http.send(polRequest(token()), HttpResponse.BodyHandlers.ofString())

        assertEquals(200, respons.statusCode())
        assertEquals("no-store", respons.headers().firstValue("Cache-Control").orElse(null))
        val svar = objectMapper.readTree(respons.body())
        val intensjonId = jdbc.hentEnesteIntensjonId()
        assertEquals(intensjonId.toString(), svar.get("intensjonId").asString())
        assertEquals(objectMapper.readTree(POPP_SVAR), svar.get("popp"))
        assertEquals(objectMapper.readTree(AFP_SVAR), svar.get("afp"))

        val rad = jdbc.hentEnestePolIntensjon()
        val korrelasjonsId = UUID.fromString(rad["korrelasjons_id"] as String)
        assertNotEquals(intensjonId.toString(), korrelasjonsId.toString())
        assertEquals("T123456", rad["aktor"])
        assertEquals("Q2", rad["miljo"])
        assertEquals(klient, rad["avsender_klient_id"])
        assertEquals("42", rad["subjekt"])
        assertEquals("test av POL-innsyn", rad["begrunnelse"])
        assertEquals(0, jdbc.antallBestillinger())

        kilder.verify(getRequestedFor(urlEqualTo(POPP_STI)).withHeader("Authorization", matching("Bearer .+")))
        kilder.verify(
            postRequestedFor(urlEqualTo(AFP_STI))
                .withHeader("Authorization", matching("Bearer .+"))
                .withRequestBody(equalToJson("""{"fnr":"$FNR"}""")),
        )
    }

    @Test
    fun `feilsvar fra POPP gir 502 uten kall til AFP API og beholder intensjonen`() {
        stubPopp(aResponse().withStatus(404).withBody("""{"message":"Person ikke funnet"}"""))

        val respons = http.send(polRequest(token()), HttpResponse.BodyHandlers.ofString())

        assertEquals(502, respons.statusCode())
        assertEquals("Nedstrømskall feilet", objectMapper.readTree(respons.body()).get("message").asString())
        assertEquals(1, jdbc.antallInnsynslogger())
        kilder.verify(0, postRequestedFor(urlEqualTo(AFP_STI)))
    }

    @Test
    fun `POPP-svar for en annen person-ID gir 502 uten kall til AFP API`() {
        stubPopp(okJson("""{"fnr":"$FNR","personId":"43","data":{}}"""))

        val respons = http.send(polRequest(token()), HttpResponse.BodyHandlers.ofString())

        assertEquals(502, respons.statusCode())
        assertEquals("Nedstrømskall feilet", objectMapper.readTree(respons.body()).get("message").asString())
        kilder.verify(0, postRequestedFor(urlEqualTo(AFP_STI)))
    }

    @Test
    fun `oppgitt fødselsnummer som avviker fra POPP gir 400 uten kall til AFP API`() {
        stubPopp(okJson(POPP_SVAR))

        val body = """{"personId":42,"begrunnelse":"test av POL-innsyn","fnr":"10987654321"}"""
        val respons = http.send(request(token(), "POST", POL_INNSYN, body), HttpResponse.BodyHandlers.ofString())

        assertEquals(400, respons.statusCode())
        assertEquals("IDENTITETSMISMATCH", objectMapper.readTree(respons.body()).get("kode").asString())
        kilder.verify(0, postRequestedFor(urlEqualTo(AFP_STI)))
    }

    @Test
    fun `AFP-svar uten utleveringer som liste gir 502`() {
        stubPopp(okJson(POPP_SVAR))
        stubAfp(okJson("""{"fnr":"$FNR","utleveringer":{}}"""))

        val respons = http.send(polRequest(token()), HttpResponse.BodyHandlers.ofString())

        assertEquals(502, respons.statusCode())
        assertEquals("Nedstrømskall feilet", objectMapper.readTree(respons.body()).get("message").asString())
    }

    @Test
    fun `manglende JWT feil audience manglende eller inaktivt miljøscope eller ugyldig NAVident gir ingen tilgangsintensjon og ingen kildekall`() {
        assertEquals(401, post(null))
        assertEquals(401, post(token(audience = "annen-app")))
        assertEquals(403, post(token(scope = "defaultaccess")))
        assertEquals(403, post(token(scope = "miljo.q1 defaultaccess")))
        assertEquals(403, post(token(scope = "miljo.q2 miljo.prod defaultaccess")))
        assertEquals(401, post(token(actor = "T${"1".repeat(20)}")))
        assertEquals(0, jdbc.antallInnsynslogger())
        kilder.verify(0, anyRequestedFor(anyUrl()))
    }

    private fun stubPopp(svar: com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder) {
        kilder.stubFor(get(urlEqualTo(POPP_STI)).willReturn(svar))
    }

    private fun stubAfp(svar: com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder) {
        kilder.stubFor(post(urlEqualTo(AFP_STI)).willReturn(svar))
    }

    private fun token(
        audience: String = GODKJENNER_KLIENT_ID,
        scope: String = "miljo.q2 defaultaccess",
        avsender: UUID = klient,
        actor: String = "T123456",
    ) = oauth.issueToken(
        issuerId = "azuread",
        clientId = avsender.toString(),
        tokenCallback = DefaultOAuth2TokenCallback(
            issuerId = "azuread",
            audience = listOf(audience),
            claims = mapOf("scp" to scope, "NAVident" to actor),
        ),
    ).serialize()

    private fun polRequest(token: String?): HttpRequest =
        request(token, "POST", POL_INNSYN, """{"personId":42,"begrunnelse":"test av POL-innsyn","fnr":"$FNR"}""")

    private fun post(token: String?): Int = http.send(polRequest(token), HttpResponse.BodyHandlers.discarding()).statusCode()

    private fun request(token: String?, metode: String, path: String, body: String? = null): HttpRequest =
        HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .method(metode, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody())
            .build()

    companion object {
        const val GODKJENNER_KLIENT_ID = "00000000-0000-4000-8000-000000000001"
        private const val POL_INNSYN = "/api/godkjenning/innsyn/pol-innsyn"
        private const val POPP_STI = "/popp/person/42/pol-innsyn"
        private const val AFP_STI = "/api/pol-innsyn"
        private const val FNR = "12345678901"
        private const val POPP_SVAR = """{"fnr":"$FNR","personId":"42","data":{"inntekt":[{"ar":2024}]}}"""
        private const val AFP_SVAR = """{"fnr":"$FNR","utleveringer":[{"operasjon":"AFP_BEHOLDNING"}]}"""

        private val kilder get() = TestMiljø.wireMock
    }
}
