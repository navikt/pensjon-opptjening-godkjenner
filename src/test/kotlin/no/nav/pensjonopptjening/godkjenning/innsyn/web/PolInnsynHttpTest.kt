package no.nav.pensjonopptjening.godkjenning.innsyn.web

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
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import no.nav.pensjonopptjening.godkjenning.innsyn.antallBestillinger
import no.nav.pensjonopptjening.godkjenning.innsyn.antallInnsynslogger
import no.nav.pensjonopptjening.godkjenning.innsyn.hentEnesteInnsynsloggId
import no.nav.pensjonopptjening.godkjenning.innsyn.hentEnestePolInnsyn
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
import tools.jackson.databind.ObjectMapper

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
        jdbc.execute("TRUNCATE TABLE innsynslogg, bestillingslogg, bestilling")
        kilder.resetAll()
    }

    @AfterEach
    fun rydd() {
        jdbc.tømInnsynsloggUtenKaskade()
        kilder.resetAll()
    }

    @Test
    fun `Q2-brukertoken logger intensjon henter POPP og AFP API markerer FULLFORT og oppretter ingen bestilling`() {
        stubPopp(okJson(POPP_SVAR))
        stubAfp(okJson(AFP_SVAR))
        val brukertoken = token()

        val respons = http.send(polRequest(brukertoken), HttpResponse.BodyHandlers.ofString())

        assertEquals(200, respons.statusCode())
        assertEquals("no-store", respons.headers().firstValue("Cache-Control").orElse(null))
        val svar = objectMapper.readTree(respons.body())
        val innsynsloggId = jdbc.hentEnesteInnsynsloggId()
        assertEquals(innsynsloggId.toString(), svar.get("innsynsloggId").asString())
        assertEquals(objectMapper.readTree(POPP_SVAR), svar.get("popp"))
        assertEquals(objectMapper.readTree(AFP_SVAR), svar.get("afp"))

        val rad = jdbc.hentEnestePolInnsyn()
        val handlingId = UUID.fromString(rad["handling_id"] as String)
        assertNotEquals(innsynsloggId.toString(), handlingId.toString())
        assertEquals("T123456", rad["aktor"])
        assertEquals("Q2", rad["miljo"])
        assertEquals(klient, rad["avsender_klient_id"])
        assertEquals("POL_INNSYN", rad["funksjon"])
        assertEquals("PERSON_ID", rad["subjekt_type"])
        assertEquals("42", rad["subjekt"])
        assertEquals("test av POL-innsyn", rad["begrunnelse"])
        assertEquals("FULLFORT", rad["status"])
        assertNull(rad["feilarsak"])
        assertNotNull(rad["avsluttet_at"])
        assertEquals(0, jdbc.antallBestillinger())

        kilder.verify(getRequestedFor(urlEqualTo(POPP_STI)).withHeader("Authorization", matching("Bearer .+")))
        kilder.verify(
            postRequestedFor(urlEqualTo(AFP_STI))
                .withHeader("Authorization", matching("Bearer .+"))
                .withRequestBody(equalToJson("""{"fnr":"$FNR"}""")),
        )

        val detalj = http.send(request(brukertoken, "GET", "/api/godkjenning/innsyn/$innsynsloggId"), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, detalj.statusCode(), detalj.body())
        val detaljJson = objectMapper.readTree(detalj.body()).get("innsynslogg")
        val førsteKall = detaljJson.get("kall")[0]
        assertEquals("POL_INNSYN", førsteKall.get("funksjon").asString())
        assertEquals("FULLFORT", førsteKall.get("status").asString())

        val nå = Instant.now()
        val rapport = http.send(
            request(
                brukertoken,
                "GET",
                "/api/godkjenning/innsyn?fra=${nå.minusSeconds(60)}&til=${nå.plusSeconds(60)}&subjekt=42&subjektType=PERSON_ID&status=FULLFORT",
            ),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, rapport.statusCode())
        val rader = objectMapper.readTree(rapport.body()).get("innsynslogger")
        assertEquals(1, rader.size())
        assertEquals(innsynsloggId.toString(), rader[0].get("id").asString())
    }

    @Test
    fun `henting av innsynslogg på tvers av miljø gir 404`() {
        val q1Id = requireNotNull(
            jdbc.queryForObject(
                """
                INSERT INTO innsynslogg(handling_id, miljo, avsender_klient_id, aktor, subjekt_type, subjekt, startet_at, oppdatert_at, kall)
                VALUES (
                    'q1-handling', 'Q1', '$klient'::uuid, 'T123456', 'PERSON_ID', '42', now(), now(),
                    jsonb_build_array(jsonb_build_object('kallId', 'k-1', 'funksjon', 'POL_INNSYN', 'status', 'FULLFORT', 'feilarsak', NULL, 'parametere', '{}'::jsonb, 'startetAt', to_jsonb(now()), 'avsluttetAt', to_jsonb(now())))
                )
                RETURNING id
                """.trimIndent(),
                Long::class.java,
            ),
        )

        val q2HentQ1 = http.send(request(token(), "GET", "/api/godkjenning/innsyn/$q1Id"), HttpResponse.BodyHandlers.ofString())
        assertEquals(404, q2HentQ1.statusCode())
    }

    @Test
    fun `feilsvar fra POPP gir 502 uten kall til AFP API og markerer innsynsloggen som FEILET`() {
        stubPopp(aResponse().withStatus(404).withBody("""{"message":"Person ikke funnet"}"""))

        val respons = http.send(polRequest(token()), HttpResponse.BodyHandlers.ofString())

        assertEquals(502, respons.statusCode())
        assertEquals("Nedstrømskall feilet", objectMapper.readTree(respons.body()).get("message").asString())
        assertEquals(1, jdbc.antallInnsynslogger())
        val rad = jdbc.hentEnestePolInnsyn()
        assertEquals("FEILET", rad["status"])
        assertEquals("NEDSTROMS_HTTP_FEIL", rad["feilarsak"])
        assertNotNull(rad["avsluttet_at"])
        kilder.verify(0, postRequestedFor(urlEqualTo(AFP_STI)))
    }

    @Test
    fun `POPP-svar for en annen person-ID gir 502 uten kall til AFP API og markerer innsynsloggen som FEILET`() {
        stubPopp(okJson("""{"fnr":"$FNR","personId":"43","data":{}}"""))

        val respons = http.send(polRequest(token()), HttpResponse.BodyHandlers.ofString())

        assertEquals(502, respons.statusCode())
        assertEquals("Nedstrømskall feilet", objectMapper.readTree(respons.body()).get("message").asString())
        assertEquals(1, jdbc.antallInnsynslogger())
        val rad = jdbc.hentEnestePolInnsyn()
        assertEquals("FEILET", rad["status"])
        assertEquals("UGYLDIG_SVAR", rad["feilarsak"])
        kilder.verify(0, postRequestedFor(urlEqualTo(AFP_STI)))
    }

    @Test
    fun `oppgitt fødselsnummer som avviker fra POPP gir 400 uten kall til AFP API og markerer innsynsloggen som FEILET`() {
        stubPopp(okJson(POPP_SVAR))

        val body = """{"personId":42,"begrunnelse":"test av POL-innsyn","fnr":"10987654321"}"""
        val respons = http.send(request(token(), "POST", POL_INNSYN, body), HttpResponse.BodyHandlers.ofString())

        assertEquals(400, respons.statusCode())
        assertEquals("IDENTITETSMISMATCH", objectMapper.readTree(respons.body()).get("kode").asString())
        assertEquals(1, jdbc.antallInnsynslogger())
        val rad = jdbc.hentEnestePolInnsyn()
        assertEquals("FEILET", rad["status"])
        assertEquals("IDENTITETSAVVIK", rad["feilarsak"])
        kilder.verify(0, postRequestedFor(urlEqualTo(AFP_STI)))
    }

    @Test
    fun `AFP-svar uten utleveringer som liste gir 502 og markerer innsynsloggen som FEILET`() {
        stubPopp(okJson(POPP_SVAR))
        stubAfp(okJson("""{"fnr":"$FNR","utleveringer":{}}"""))

        val respons = http.send(polRequest(token()), HttpResponse.BodyHandlers.ofString())

        assertEquals(502, respons.statusCode())
        assertEquals("Nedstrømskall feilet", objectMapper.readTree(respons.body()).get("message").asString())
        assertEquals(1, jdbc.antallInnsynslogger())
        val rad = jdbc.hentEnestePolInnsyn()
        assertEquals("FEILET", rad["status"])
        assertEquals("UGYLDIG_SVAR", rad["feilarsak"])
    }

    @Test
    fun `manglende JWT feil audience manglende eller inaktivt miljøscope eller ugyldig NAVident gir ingen innsynslogg og ingen kildekall`() {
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
