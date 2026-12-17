@file:Suppress("NonAsciiCharacters")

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
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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
class PersonOgPgiHttpTest {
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
    fun `personsøk logger intensjon kaller POPP med OBO-token avslutter FULLFORT og returnerer POPP-svaret med no-store`() {
        kilder.stubFor(post(urlEqualTo("/person/sok")).willReturn(okJson("""{"personId":42,"navn":"Test"}""")))

        val respons = send("POST", "/api/person/sok", """{"fnr":"$FNR"}""")

        assertEquals(200, respons.statusCode())
        assertEquals("no-store", respons.headers().firstValue("Cache-Control").orElse(null))
        assertEquals(42, objectMapper.readTree(respons.body()).get("personId").asInt())

        val rad = hentEnesteInnsynslogg()
        assertEquals("PERSON_SOK", rad["funksjon"])
        assertEquals("FNR", rad["subjekt_type"])
        assertEquals(FNR, rad["subjekt"])
        assertEquals("FULLFORT", rad["status"])
        assertNull(rad["feilarsak"])
        assertNotNull(rad["avsluttet_at"])

        kilder.verify(
            postRequestedFor(urlEqualTo("/person/sok"))
                .withHeader("Authorization", matching("Bearer .+"))
                .withRequestBody(equalToJson("""{"fnr":"$FNR"}""")),
        )
    }

    @Test
    fun `personsøk videreformidler POPPs statuskode og feilmelding ved HTTP-feil og logger FEILET`() {
        kilder.stubFor(
            post(urlEqualTo("/person/sok")).willReturn(
                aResponse().withStatus(404).withHeader("Content-Type", "application/json")
                    .withBody("""{"code":"PERSON_IKKE_FUNNET","message":"Personen ble ikke funnet"}"""),
            ),
        )

        val respons = send("POST", "/api/person/sok", """{"fnr":"$FNR"}""")

        assertEquals(404, respons.statusCode())
        assertEquals("Personen ble ikke funnet", objectMapper.readTree(respons.body()).get("message").asString())

        val rad = hentEnesteInnsynslogg()
        assertEquals("FEILET", rad["status"])
        assertEquals("NEDSTROMS_HTTP_FEIL", rad["feilarsak"])
    }

    @Test
    fun `personhenting logger PERSON_ID kaller POPP og avslutter FULLFORT`() {
        kilder.stubFor(get(urlEqualTo("/person/42")).willReturn(okJson("""{"personId":42,"identEndringer":[]}""")))

        val respons = send("GET", "/api/person/42")

        assertEquals(200, respons.statusCode())
        assertEquals("no-store", respons.headers().firstValue("Cache-Control").orElse(null))
        assertEquals(42, objectMapper.readTree(respons.body()).get("personId").asInt())

        val rad = hentEnesteInnsynslogg()
        assertEquals("PERSON_HENT", rad["funksjon"])
        assertEquals("PERSON_ID", rad["subjekt_type"])
        assertEquals("42", rad["subjekt"])
        assertEquals("FULLFORT", rad["status"])

        kilder.verify(
            getRequestedFor(urlEqualTo("/person/42"))
                .withHeader("Authorization", matching("Bearer .+")),
        )
    }

    @Test
    fun `ugyldig fnr eller personId avvises med 400 uten innsynslogg og uten POPP-kall`() {
        assertEquals(400, send("POST", "/api/person/sok", """{"fnr":"123"}""").statusCode())
        assertEquals(400, send("GET", "/api/person/abc").statusCode())
        assertEquals(0, jdbc.antallInnsynslogger())
        kilder.verify(0, anyRequestedFor(anyUrl()))
    }

    @Test
    fun `PGI-henting med lagre false og suksess false logger FULLFORT og returnerer POPP-svaret`() {
        kilder.stubFor(post(urlEqualTo("/pgi/hent/inntektsar")).willReturn(okJson("""{"suksess":false,"feil":"Fant ikke inntekt"}""")))

        val respons = send("POST", "/api/pgi/hent", """{"fnr":"$FNR","ar":2024,"lagre":false,"begrunnelse":"sak-1"}""")

        assertEquals(200, respons.statusCode())
        assertEquals(false, objectMapper.readTree(respons.body()).get("suksess").booleanValue())

        val rad = hentEnesteInnsynslogg()
        assertEquals("PGI_HENT_KUN_LES", rad["funksjon"])
        assertEquals("sak-1", rad["begrunnelse"])
        assertEquals("FULLFORT", rad["status"])
        assertNull(rad["feilarsak"])
    }

    @Test
    fun `PGI-henting med lagre true logger FULLFORT ved HTTP 200 uavhengig av suksess`() {
        kilder.stubFor(post(urlEqualTo("/pgi/hent/inntektsar")).willReturn(okJson("""{"suksess":false,"lagret":false}""")))

        val respons = send("POST", "/api/pgi/hent", """{"fnr":"$FNR","ar":2024,"lagre":true,"begrunnelse":"sak-2"}""")

        assertEquals(200, respons.statusCode())
        val rad = hentEnesteInnsynslogg()
        assertEquals("PGI_HENT_LAGRE", rad["funksjon"])
        assertEquals("FULLFORT", rad["status"])
        assertNull(rad["feilarsak"])
    }

    @Test
    fun `PGI-synkronisering sjekk og hentlogg kaller POPP og logger FULLFORT`() {
        kilder.stubFor(post(urlEqualTo("/pgi-synkronisering/person/sjekk")).willReturn(okJson("""{"resultatType":"OK"}""")))
        kilder.stubFor(post(urlEqualTo("/pgi-synkronisering/person/synkroniseringslogg")).willReturn(okJson("""{"logger":[]}""")))

        val sjekk = send("POST", "/api/pgi/synkronisering/sjekk", """{"fnr":"$FNR","ar":2024}""")
        assertEquals(200, sjekk.statusCode())
        assertEquals("PGI_SYNKRONISERING_SJEKK", hentEnesteInnsynslogg()["funksjon"])

        jdbc.tømInnsynsloggUtenKaskade()
        val logg = send("POST", "/api/pgi/synkronisering/hentlogg", """{"fnr":"$FNR","ar":2024}""")
        assertEquals(200, logg.statusCode())
        assertEquals("PGI_SYNKRONISERING_HENTLOGG_PERSON", hentEnesteInnsynslogg()["funksjon"])
    }

    @Test
    fun `PGI-oppfølging og feilstatus logger FULLFORT og videreformidler POPP-svaret når POPP svarer 200 med suksess false`() {
        kilder.stubFor(post(urlEqualTo("/pgi-synkronisering/oppfolging/leggtil")).willReturn(okJson("""{"suksess":false}""")))
        kilder.stubFor(post(urlEqualTo("/pgi/feilet/status")).willReturn(okJson("""{"suksess":false}""")))

        val oppfolging = send("POST", "/api/pgi/synkronisering/oppfolging/leggtil", """{"fnr":"$FNR","ar":2024,"begrunnelse":"sak-3"}""")
        assertEquals(200, oppfolging.statusCode())
        val oppfolgingRad = hentEnesteInnsynslogg()
        assertEquals("PGI_OPPFOLGING_LEGGTIL", oppfolgingRad["funksjon"])
        assertEquals("FULLFORT", oppfolgingRad["status"])
        assertNull(oppfolgingRad["feilarsak"])

        jdbc.tømInnsynsloggUtenKaskade()
        val status = send("POST", "/api/pgi/feilet/sett-status", """{"fnr":"$FNR","ar":2024,"status":"FALSK_ID","begrunnelse":"sak-4"}""")
        assertEquals(200, status.statusCode())
        val statusRad = hentEnesteInnsynslogg()
        assertEquals("PGI_FEILINFO_SETT_STATUS", statusRad["funksjon"])
        assertEquals("FULLFORT", statusRad["status"])
        assertNull(statusRad["feilarsak"])
    }

    @Test
    fun `PGI-liste og hendelse håndterer JSON-array og ressurssubjekt og avviser negativt sekvensnummer`() {
        kilder.stubFor(get(urlEqualTo("/pgi/feilet/list")).willReturn(okJson("""[{"id":1},{"id":2}]""")))
        kilder.stubFor(get(urlEqualTo("/pgi/sekvensnummer/hent-hendelse?sekvensnummer=99")).willReturn(okJson("""{"sekvensnummer":99}""")))

        val liste = send("GET", "/api/pgi/feilet")
        assertEquals(200, liste.statusCode())
        assertEquals(2, objectMapper.readTree(liste.body()).size())
        val listeRad = hentEnesteInnsynslogg()
        assertEquals("PGI_FEILET_LIST", listeRad["funksjon"])
        assertNull(listeRad["subjekt_type"])
        assertEquals("FULLFORT", listeRad["status"])

        jdbc.tømInnsynsloggUtenKaskade()
        val hendelse = send("GET", "/api/pgi/hendelse?sekvensnummer=99")
        assertEquals(200, hendelse.statusCode())
        val hendelseRad = hentEnesteInnsynslogg()
        assertEquals("PGI_HENDELSE_HENT", hendelseRad["funksjon"])
        assertEquals("PGI_HENDELSE", hendelseRad["subjekt_type"])
        assertEquals("99", hendelseRad["subjekt"])
        assertEquals("FULLFORT", hendelseRad["status"])

        jdbc.tømInnsynsloggUtenKaskade()
        val ugyldig = send("GET", "/api/pgi/hendelse?sekvensnummer=-1")
        assertEquals(400, ugyldig.statusCode())
        assertEquals(0, jdbc.antallInnsynslogger())
    }

    @Test
    fun `PGI-driftsendringer og handlingsutførelse kaller POPP med begrunnelse og logger utfall`() {
        kilder.stubFor(
            post(urlEqualTo("/pgi/sekvensnummer/sett"))
                .withRequestBody(equalToJson("""{"dato":"2026-01-15"}"""))
                .willReturn(okJson("""{"sekvensnummer":123}""")),
        )
        kilder.stubFor(
            post(urlEqualTo("/pgi-synkronisering/oppfolging/handling/utfor"))
                .withRequestBody(equalToJson("""{"oppfolgingId":7,"handling":"RETRY","informasjon":"ekstra"}"""))
                .willReturn(okJson("""{"suksess":false,"informasjon":"feil"}""")),
        )

        val sett = send("POST", "/api/pgi/sekvensnummer/sett", """{"dato":"2026-01-15","begrunnelse":"sak-10"}""")
        assertEquals(200, sett.statusCode())
        val settRad = hentEnesteInnsynslogg()
        assertEquals("PGI_SEKVENSNUMMER_SETT", settRad["funksjon"])
        assertEquals("sak-10", settRad["begrunnelse"])
        assertNull(settRad["subjekt_type"])
        assertEquals("FULLFORT", settRad["status"])

        jdbc.tømInnsynsloggUtenKaskade()
        val handling = send(
            "POST",
            "/api/pgi/synkronisering/oppfolging/handling/utfor",
            """{"oppfolgingId":7,"handling":"RETRY","begrunnelse":"sak-11","informasjon":"ekstra"}""",
        )
        assertEquals(200, handling.statusCode())
        val handlingRad = hentEnesteInnsynslogg()
        assertEquals("PGI_OPPFOLGING_UTFOR_HANDLING", handlingRad["funksjon"])
        assertEquals("PGI_OPPFOLGING", handlingRad["subjekt_type"])
        assertEquals("7", handlingRad["subjekt"])
        assertEquals("FULLFORT", handlingRad["status"])
        assertNull(handlingRad["feilarsak"])
    }

    @Test
    fun `flere endepunkter med samme Nav-Handling-Id samles i én handlingsrad og ny Nav-Handling-Id gir egen rad`() {
        kilder.stubFor(get(urlEqualTo("/pgi/status")).willReturn(okJson("""{"status":"OK"}""")))
        kilder.stubFor(get(urlEqualTo("/pgi/feilet/list")).willReturn(okJson("""[{"id":1}]""")))
        kilder.stubFor(get(urlEqualTo("/pgi/feilet/handling")).willReturn(okJson("""{"handlinger":[]}""")))

        val handling1 = "side-pgi-hent-1"
        assertEquals(200, send("GET", "/api/pgi/status", handlingId = handling1).statusCode())
        assertEquals(200, send("GET", "/api/pgi/feilet", handlingId = handling1).statusCode())
        assertEquals(200, send("GET", "/api/pgi/feilet/handling", handlingId = handling1).statusCode())

        assertEquals(1, jdbc.antallInnsynslogger())
        val rad = jdbc.hentEnesteInnsynskall()
        assertEquals(handling1, rad["handling_id"])
        assertEquals(3, rad["antall_kall"])

        val handling2 = "side-pgi-hent-2"
        assertEquals(200, send("GET", "/api/pgi/status", handlingId = handling2).statusCode())
        assertEquals(200, send("GET", "/api/pgi/feilet", handlingId = handling2).statusCode())
        assertEquals(200, send("GET", "/api/pgi/feilet/handling", handlingId = handling2).statusCode())

        assertEquals(2, jdbc.antallInnsynslogger())
    }

    private fun hentEnesteInnsynslogg(): Map<String, Any?> = jdbc.hentEnesteInnsynskall()

    private fun send(metode: String, path: String, body: String? = null, handlingId: String? = null): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${token()}")
        if (handlingId != null) {
            builder.header("Nav-Handling-Id", handlingId)
        }
        val request = builder
            .method(metode, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody())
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
