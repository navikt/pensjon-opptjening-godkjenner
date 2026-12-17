@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.innsyn.web

import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.anyUrl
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
import kotlin.test.assertNotNull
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
import tools.jackson.databind.ObjectMapper

@Integrasjonstest
class InntektHttpTest {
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
        jdbc.tømInnsynsloggUtenKaskade()
        kilder.resetAll()
    }

    @AfterEach
    fun rydd() {
        jdbc.tømInnsynsloggUtenKaskade()
        kilder.resetAll()
    }

    @Test
    fun `inntektsgrunnlag for ett år returneres og innsynet registreres som FULLFORT`() {
        kilder.stubFor(post(urlEqualTo("/inntekt/hentgrunnlag")).willReturn(okJson("""{"inntekter":[]}""")))

        val respons = send("""{"fnr":"$FNR","ar":2024}""")

        assertEquals(200, respons.statusCode())
        assertEquals("no-store", respons.headers().firstValue("Cache-Control").orElse(null))
        assertEquals(objectMapper.readTree("""{"inntekter":[]}"""), objectMapper.readTree(respons.body()))

        val rad = hentEnesteInnsynslogg()
        assertEquals("INNTEKT_HENT", rad["funksjon"])
        assertEquals("FNR", rad["subjekt_type"])
        assertEquals(FNR, rad["subjekt"])
        assertEquals("FULLFORT", rad["status"])
        assertNotNull(rad["avsluttet_at"])

        kilder.verify(
            postRequestedFor(urlEqualTo("/inntekt/hentgrunnlag"))
                .withHeader("Authorization", matching("Bearer .+"))
                .withRequestBody(equalToJson("""{"fnr":"$FNR","fomAr":2024,"tomAr":2024}""")),
        )
    }

    @Test
    fun `inntektsår på begge grensene sendes uendret til POPP`() {
        kilder.stubFor(post(urlEqualTo("/inntekt/hentgrunnlag")).willReturn(okJson("""{"inntekter":[]}""")))

        listOf(1901, 2099).forEach { år ->
            assertEquals(200, send("""{"fnr":"$FNR","ar":$år}""").statusCode())
            kilder.verify(
                1,
                postRequestedFor(urlEqualTo("/inntekt/hentgrunnlag"))
                    .withRequestBody(equalToJson("""{"fnr":"$FNR","fomAr":$år,"tomAr":$år}""")),
            )
        }
        assertEquals(2, jdbc.antallInnsynslogger())
    }

    @Test
    fun `inntektshenting logger FEILET og videreformidler status når POPP svarer med HTTP-feil`() {
        kilder.stubFor(
            post(urlEqualTo("/inntekt/hentgrunnlag")).willReturn(
                aResponse().withStatus(500).withHeader("Content-Type", "application/json").withBody("""{"message":"feil"}"""),
            ),
        )

        assertEquals(500, send("""{"fnr":"$FNR","ar":2024}""").statusCode())

        val rad = hentEnesteInnsynslogg()
        assertEquals("FEILET", rad["status"])
        assertEquals("NEDSTROMS_HTTP_FEIL", rad["feilarsak"])
    }

    @Test
    fun `POPP-svar uten inntektsliste avvises og innsynet registreres som FEILET`() {
        kilder.stubFor(post(urlEqualTo("/inntekt/hentgrunnlag")).willReturn(okJson("{}")))

        val respons = send("""{"fnr":"$FNR","ar":2024}""")

        assertEquals(502, respons.statusCode())
        val rad = hentEnesteInnsynslogg()
        assertEquals("FEILET", rad["status"])
        assertEquals("UGYLDIG_SVAR", rad["feilarsak"])
    }

    @Test
    fun `ugyldig fødselsnummer eller år avvises uten innsynslogg og uten POPP-kall`() {
        listOf(
            """{"fnr":"123","ar":2024}""",
            """{"fnr":" $FNR ","ar":2024}""",
            """{"fnr":12345678901,"ar":2024}""",
            """{"fnr":null,"ar":2024}""",
            """{"ar":2024}""",
            """{"fnr":"$FNR","ar":1900}""",
            """{"fnr":"$FNR","ar":2100}""",
            """{"fnr":"$FNR","ar":"2024"}""",
            """{"fnr":"$FNR","ar":2024.5}""",
            """{"fnr":"$FNR","ar":null}""",
            """{"fnr":"$FNR"}""",
        ).forEach { body ->
            val respons = send(body)
            assertEquals(400, respons.statusCode())
            assertEquals(false, respons.body().contains(FNR))
        }
        assertEquals(0, jdbc.antallInnsynslogger())
        kilder.verify(0, anyRequestedFor(anyUrl()))
    }

    private fun hentEnesteInnsynslogg(): Map<String, Any?> = jdbc.hentEnesteInnsynskall()

    private fun send(body: String): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port/api/inntekt/hent"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${token()}")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun token(): String = oauth.issueToken(
        issuerId = "azuread",
        clientId = klient.toString(),
        tokenCallback = DefaultOAuth2TokenCallback(
            issuerId = "azuread",
            audience = listOf(PolInnsynHttpTest.GODKJENNER_KLIENT_ID),
            claims = mapOf("scp" to "miljo.q2 defaultaccess", "NAVident" to "T123456"),
        ),
    ).serialize()

    companion object {
        private const val FNR = "12345678901"
        private val kilder get() = TestMiljø.wireMock
    }
}
