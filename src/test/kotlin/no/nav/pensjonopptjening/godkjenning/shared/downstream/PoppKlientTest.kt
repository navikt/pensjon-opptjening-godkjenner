package no.nav.pensjonopptjening.godkjenning.shared.downstream

import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertIs
import no.nav.pensjonopptjening.godkjenning.bestilling.application.StandardBestillingsutfører
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Utfør
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.lagretTestbestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingsloggRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.testkall
import no.nav.pensjonopptjening.godkjenning.bestilling.testkaller
import no.nav.pensjonopptjening.godkjenning.bestilling.application.GodkjenningsResultat
import no.nav.pensjonopptjening.godkjenning.shared.config.RestClientConfig
import no.nav.pensjonopptjening.godkjenning.shared.http.QueryString
import no.nav.pensjonopptjening.godkjenning.shared.http.RelativePath
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import no.nav.pensjonopptjening.godkjenning.shared.domain.Sha256Digest
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.transaction.support.TransactionOperations
import tools.jackson.databind.json.JsonMapper

class PoppKlientTest {

    private val mål = Mål("http://popp/popp/api", "dev-gcp.pensjonopptjening.popp-q2")
    private val referanse = Bestillingsreferanse(42L, Sha256Digest("a".repeat(64)))
    private val tokenkilde = mock<Tokenkilde>()
    private val restClientBuilder = RestClientConfig().restClient().mutate()
    private val server = MockRestServiceServer.bindTo(restClientBuilder).build()
    private val restClient = restClientBuilder.build()
    private val objectMapper = JsonMapper.builder().build()
    private lateinit var klient: PoppKlient

    @BeforeEach
    fun setUp() {
        whenever(tokenkilde.brukertoken(mål)) doReturn "popp-token"
        klient = PoppKlient(tokenkilde, restClient, objectMapper)
    }

    @Test
    fun `skrivekall til POPP beholder metode sti query body innholdstype og godkjenningsreferanse`() {
        val body = "{\"fnr\":\"12345678901\"}".toByteArray(StandardCharsets.UTF_8)
        server.expect(requestTo("http://popp/popp/api/pgi-synkronisering/person/sjekk?spor=true&side=1"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer popp-token"))
            .andExpect(header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE))
            .andExpect(header("Nav-Godkjenning-Id", referanse.bestillingId.toString()))
            .andExpect(header("Nav-Godkjenning-Digest", referanse.digest.value))
            .andExpect(content().bytes(body))
            .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body("accepted"))
        val response = klient.utførSkrivekall(
            mål = mål,
            method = HttpMethod.POST,
            path = RelativePath.fra("/pgi-synkronisering/person/sjekk"),
            query = QueryString.fra("spor=true&side=1"),
            body = RequestBody.Bytes(body),
            contentType = MediaType.APPLICATION_JSON,
            bestillingsreferanse = referanse,
            bestiller = no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident.fra("A123456"),
        )

        server.verify()
        assertEquals(HttpStatus.ACCEPTED, response)
    }

    @Test
    fun `POL-innsyn bruker brukertoken for POPP-målet uten godkjenningsheadere`() {
        val personId = PoppPersonIdValue.fra("42")
        server.expect(requestTo("${mål.baseUrl}/popp/person/42/pol-innsyn"))
            .andExpect(method(HttpMethod.GET))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer popp-token"))
            .andExpect(headerDoesNotExist("Nav-Godkjenning-Id"))
            .andExpect(headerDoesNotExist("Nav-Godkjenning-Digest"))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON))

        val respons = klient.hentPolInnsyn(mål, personId)

        assertEquals(JsonKildesvar.Ok(objectMapper.readTree("{}")), respons)
        server.verify()
        verify(tokenkilde, times(1)).brukertoken(mål)
        verify(tokenkilde, times(0)).maskintoken(any())
    }

    @Test
    fun `godkjent Q1-bestilling bruker Q1-målet og prøver ikke Q2 når POPP svarer med feil`() {
        val q1 = Mål("https://popp-q1.example/popp/api", "dev-fss.team.popp-q1")
        val sti = "/behandling/42/prosesser-behandling-na"
        val bestilling = lagretTestbestilling(
            opphav = Opphav(Miljø.Q1, KlientId(UUID.randomUUID())),
            id = 43L,
            forløp = Ordinær(Ordinær.Beslutning.Godkjent),
            opprettelse = Opprettelse("bestiller", Instant.parse("2025-12-31T23:00:00Z")),
            utløperAt = Instant.parse("2026-01-30T23:00:00Z"),
            kall = testkall("""{"target":"POPP","method":"PUT","path":"$sti"}"""),
        )
        val målkatalog = Målkatalog(
            poppPerMiljø = mapOf(Miljø.Q1 to q1, Miljø.Q2 to mål),
            afp = Mål("https://afp.example/api", "dev-gcp.team.afp"),
            omsorgBestem = Mål("https://omsorgbestem.example/api", "dev-gcp.team.omsorgbestem"),
            omsorgStartInnlesning = Mål("https://omsorgstart.example/api", "dev-gcp.team.omsorgstart"),
            omsorgHjelpestønad = Mål("https://hjelpestonad.example/api", "dev-gcp.team.hjelpestonad"),
        )
        val utfører = StandardBestillingsutfører(
            klient, målkatalog, mock(),
        )
        val bestillinger = mock<BestillingRepository>()
        val miljøbestillinger = mock<BestillingRepository.Miljøavgrenset>()
        whenever(bestillinger.avgrensTilMiljø(Miljø.Q1)) doReturn miljøbestillinger
        val bestillingslogg = mock<BestillingsloggRepository>()
        val clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)
        val utfør = Utfør(
            bestillinger, bestillingslogg, utfører, TransactionOperations.withoutTransaction(), clock,
        )
        whenever(miljøbestillinger.findById(bestilling.id)) doReturn bestilling
        whenever(bestillingslogg.sisteGodkjentTidspunkt(bestilling.id, bestilling.bestillingsdigest)) doReturn clock.instant()
        whenever(miljøbestillinger.krevUtførelse(eq(bestilling.id), eq(no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident.fra("bestiller")), any(), any())) doReturn true
        whenever(miljøbestillinger.registrerUtførelsesresultat(any(), any())) doReturn true
        whenever(tokenkilde.brukertoken(q1)) doReturn "q1-token"
        server.expect(requestTo(q1.baseUrl + sti))
            .andExpect(method(HttpMethod.PUT))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer q1-token"))
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))

        val resultat = utfør.utfør(testkaller("bestiller", Miljø.Q1), bestilling.id)

        val utført = assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(resultat).data
        val feil = assertIs<Utførelse.Feilet>(utført.utførelse)
        assertEquals("POPP svarte med HTTP 503", feil.feil)
        assertEquals(503, feil.httpStatus)
        server.verify()
        verify(tokenkilde, times(1)).brukertoken(q1)
        verify(tokenkilde, times(0)).brukertoken(mål)
    }

    @Test
    fun `sender ikke Nav-Delegert-Ident til POPP`() {
        server.expect(requestTo("${mål.baseUrl}/behandling"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer popp-token"))
            .andExpect(headerDoesNotExist("Nav-Delegert-Ident"))
            .andRespond(withStatus(HttpStatus.OK))

        klient.utførSkrivekall(
            mål = mål,
            method = HttpMethod.POST,
            path = RelativePath.fra("/behandling"),
            query = null,
            body = RequestBody.Empty,
            contentType = MediaType.APPLICATION_JSON,
            bestillingsreferanse = referanse,
            bestiller = no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident.fra("A123456"),
        )

        server.verify()
    }

    @Test
    fun `POPP-feilstatus returnerer HTTP-statuskode uten feilkropp`() {
        server.expect(requestTo("${mål.baseUrl}/behandling/42"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body("""{"error":"ugyldig"}"""))

        val response = klient.utførSkrivekall(
            mål = mål,
            method = HttpMethod.POST,
            path = RelativePath.fra("/behandling/42"),
            query = null,
            body = RequestBody.Empty,
            contentType = null,
            bestillingsreferanse = referanse,
            bestiller = no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident.fra("A123456"),
        )

        assertEquals(HttpStatus.BAD_REQUEST, response)
        server.verify()
    }
}
