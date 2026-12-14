@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.bestilling.web

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest

import no.nav.pensjonopptjening.godkjenning.innsyn.endreInnsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.enesteInnsynsloggId
import no.nav.pensjonopptjening.godkjenning.innsyn.enesteInnsynssubjekttype
import no.nav.pensjonopptjening.godkjenning.innsyn.nullstillBestillingOgInnsyn
import no.nav.pensjonopptjening.godkjenning.bestilling.lagretTestbestilling
import no.nav.pensjonopptjening.godkjenning.shared.security.testtoken
import no.nav.pensjonopptjening.godkjenning.innsyn.antallInnsynslogger
import no.nav.security.mock.oauth2.MockOAuth2Server
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import no.nav.pensjonopptjening.godkjenning.bestilling.testkall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Mottaker

import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Beslutning
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Overstyring
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling.Bestillingsstatus
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.lagreTestbestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BeslutningRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.RevisjonsloggRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.web.server.LocalServerPort
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.assertThrows
import org.springframework.dao.DataAccessException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Integrasjonstest
class BestillingControllerTest {

    @LocalServerPort
    private var port: Int = 0

    @Autowired
    private lateinit var bestillingRepository: BestillingRepository

    @Autowired
    private lateinit var beslutningRepository: BeslutningRepository

    @Autowired
    private lateinit var revisjonsloggRepository: RevisjonsloggRepository

    @Autowired
    private lateinit var jdbc: org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations

    @Autowired
    private lateinit var oauth: MockOAuth2Server

    private val client = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .build()

    private val baseUrl: String
        get() = "http://localhost:$port"

    @BeforeEach
    @AfterEach
    fun cleanUp() {
        jdbc.nullstillBestillingOgInnsyn()
    }

    @Test
    fun `personinnsyn lagrer innlogget aktør i en innsynslogg som ikke kan endres`() {
        val response = post(
            "/api/godkjenning/innsyn",
            """{"operasjon":"PERSONINNSYN","funksjon":"hent person","subjekt":{"type":"PERSON","verdi":"12345678901"},"begrunnelse":"tjenstlig behov"}""",
            aktør = "audit-user",
        )

        assertEquals(201, response.statusCode())
        assertTrue(response.body().contains("\"actor\":\"audit-user\""))
        assertEquals(1, jdbc.antallInnsynslogger())
        val id = jdbc.enesteInnsynsloggId()
        assertThrows<DataAccessException> {
            jdbc.endreInnsynsfunksjon(id, "endret")
        }
    }

    @Test
    fun `request body for ikke personbundet datauttrekk lagrer omfanget eksplisitt`() {
        val response = post(
            "/api/godkjenning/innsyn",
            """{"operasjon":"DATAUTTREKK","funksjon":"pgi list feilede","subjekt":{"type":"IKKE_PERSONBUNDET"}}""",
            aktør = "audit-user",
        )

        assert(response.statusCode() == 201)
        assert(response.body().contains("\"type\":\"IKKE_PERSONBUNDET\""))
        val subjectType = jdbc.enesteInnsynssubjekttype()
        assert(subjectType == "IKKE_PERSONBUNDET")
    }

    @Test
    fun `request body med behandling som subjekt lagrer administrativ lesing av behandlingen`() {
        val response = post(
            "/api/godkjenning/innsyn",
            """{"operasjon":"ADMINISTRATIV_LESING","funksjon":"hent behandling","subjekt":{"type":"BEHANDLING","verdi":"42"}}""",
            aktør = "audit-user",
        )

        assert(response.statusCode() == 201)
        assert(response.body().contains("\"type\":\"BEHANDLING\""))
        assert(response.body().contains("\"verdi\":\"42\""))
        val subjectType = jdbc.enesteInnsynssubjekttype()
        assert(subjectType == "BEHANDLING")
    }

    @Test
    fun `request body uten subjekt lagrer administrativ lesing uten bestemt ressurs`() {
        val response = post(
            "/api/godkjenning/innsyn",
            """{"operasjon":"ADMINISTRATIV_LESING","funksjon":"hent oppgavestatus"}""",
            aktør = "audit-user",
        )

        assert(response.statusCode() == 201)
        assert(response.body().contains("\"subjekt\":null"))
        val subjectType = jdbc.enesteInnsynssubjekttype()
        assert(subjectType == null)
    }

    @Test
    fun `bestillingsoversikten returnerer tom liste når ingen bestillinger finnes`() {
        val response = get("/api/godkjenning")
        assertEquals(200, response.statusCode())
        assertTrue(response.body().contains("\"type\":\"PENDING\""))
        assertTrue(response.body().contains("\"bestillinger\":[]"))
    }

    @Test
    fun `bestillingsoversikten returnerer bare første rad når sidestørrelsen er én`() {
        val bestillinger = listOf(lagBestilling(Bestillingsstatus.NY), lagBestilling(Bestillingsstatus.NY)).sortedBy { it.id.toString() }
        val (valgt, annen) = bestillinger

        val response = get("/api/godkjenning", mapOf("storrelse" to "1"))
        assertEquals(200, response.statusCode())
        assertTrue(response.body().contains("\"bestillingId\":\"${valgt.id}\""))
        assertFalse(response.body().contains("\"bestillingId\":\"${annen.id}\""))
    }

    @Test
    fun `bestillingsoversikten gir 400 når side ikke er et tall`() {
        val response = get("/api/godkjenning", mapOf("side" to "ikke-et-tall"))
        assert(response.statusCode() == 400)
    }

    @Test
    fun `oppslag på en eksisterende bestillings-ID returnerer den bestillingen`() {
        val bestilling = lagBestilling(Bestillingsstatus.NY)
        val response = get("/api/godkjenning/${bestilling.id}")
        assertEquals(200, response.statusCode())
        assertTrue(response.body().contains("\"bestillingId\":\"${bestilling.id}\""))
    }

    @Test
    fun `Q2 kan verken se eller behandle en bestilling fra Q1`() {
        val bestilling = lagBestilling(Bestillingsstatus.NY, miljø = Miljø.Q1)
        val sti = "/api/godkjenning/${bestilling.id}"
        val grunn = """{"begrunnelse":"test"}"""

        assertEquals(404, get(sti).statusCode())
        listOf("/api/godkjenning", "/api/godkjenning/pending").forEach { køsti ->
            val respons = get(køsti)
            assertEquals(200, respons.statusCode())
            assertTrue(!respons.body().contains(bestilling.id.toString()))
        }
        mapOf(
            "godkjenn" to "{}",
            "avvis" to grunn,
            "utfor" to "{}",
            "overstyr" to grunn,
            "avstem" to """{"utfall":"BEKREFTET_IKKE_UTFORT","begrunnelse":"test"}""",
        ).forEach { (handling, body) ->
            assertEquals(404, patch("$sti/$handling", body).statusCode(), handling)
        }
        assertEquals(bestilling, bestillingRepository.avgrensTilMiljø(Miljø.Q1).findById(bestilling.id))
    }

    @Test
    fun `oppslag på en ukjent bestillings-ID gir 404`() {
        val response = get("/api/godkjenning/999999")
        assert(response.statusCode() == 404)
    }

    @Test
    fun `godkjenning fra en annen bruker lagrer godkjent bestilling uten å starte utførelse`() {
        val bestilling = lagBestilling(Bestillingsstatus.NY)
        val response = patchWithoutBody("/api/godkjenning/${bestilling.id}/godkjenn")
        assert(response.statusCode() == 200)
        assert(response.body().contains("\"type\":\"GODKJENT\""))
        assert(response.body().contains("\"status\":\"GODKJENT\""))
        val oppdatert = bestillingRepository.avgrensTilMiljø(Miljø.Q2).findById(bestilling.id)
        assert(oppdatert?.status == Bestillingsstatus.GODKJENT)
        assert(oppdatert?.utførelse?.status == LagretBestilling.Utførelsesstatus.IKKE_STARTET)
    }

    @Test
    fun `bestillerens utførelsesforsøk etter fristen markerer bestillingen utløpt og gir 409`() {
        val bestilling = lagBestilling(
            Bestillingsstatus.GODKJENT, opprettetAv = "maker",
            utførelsesStatus = LagretBestilling.Utførelsesstatus.IKKE_STARTET,
            godkjentAt = Instant.now().minus(Duration.ofDays(31)),
        )

        val response = patch(
            "/api/godkjenning/${bestilling.id}/utfor",
            "{}",
            aktør = bestilling.opprettelse.bestiller.value,
        )

        assertEquals(409, response.statusCode())
        assertTrue(response.body().contains("Godkjenningen er utløpt"))
        val oppdatert = bestillingRepository.avgrensTilMiljø(Miljø.Q2).findById(bestilling.id)
        assertEquals(Bestillingsstatus.UTLOPT, oppdatert?.status)
        assertEquals(LagretBestilling.Utførelsesstatus.IKKE_STARTET, oppdatert?.utførelse?.status)
    }

    @Test
    fun `godkjenneren får 409 ved forsøk på utførelse og bestillingen forblir uendret`() {
        val bestilling = lagBestilling(
            Bestillingsstatus.GODKJENT, opprettetAv = "maker",
            utførelsesStatus = LagretBestilling.Utførelsesstatus.IKKE_STARTET,
        )
        val response = patch(
            "/api/godkjenning/${bestilling.id}/utfor",
            "{}",
            aktør = "checker",
        )
        assertEquals(409, response.statusCode())
        assertTrue(response.body().contains("Bare bestilleren kan utføre en godkjent bestilling"))
        assertEquals(bestilling, bestillingRepository.avgrensTilMiljø(Miljø.Q2).findById(bestilling.id))
    }

    @Test
    fun `godkjenning av ukjent bestillings-ID gir 404`() {
        val response = patch(
            "/api/godkjenning/999999/godkjenn",
            """{"godkjentAv": "saksbehandler"}"""
        )
        assert(response.statusCode() == 404)
    }

    @Test
    fun `bestillerens forsøk på å godkjenne egen bestilling gir 409`() {
        val bestilling = lagBestilling(Bestillingsstatus.NY, opprettetAv = "saksbehandler")
        val response = patch(
            "/api/godkjenning/${bestilling.id}/godkjenn",
            "{}",
            aktør = "saksbehandler",
        )
        assert(response.statusCode() == 409)
    }

    @Test
    fun `ny godkjenning av en allerede godkjent bestilling gir 409`() {
        val bestilling = lagBestilling(Bestillingsstatus.GODKJENT)
        val response = patch(
            "/api/godkjenning/${bestilling.id}/godkjenn",
            """{"godkjentAv": "saksbehandler2"}"""
        )
        assert(response.statusCode() == 409)
    }

    @Test
    fun `avvisning med begrunnelse lagrer bestillingen som avvist`() {
        val bestilling = lagBestilling(Bestillingsstatus.NY)
        val response = patch(
            "/api/godkjenning/${bestilling.id}/avvis",
            """{"avvistAv": "saksbehandler", "begrunnelse": "Manglar dokumentasjon"}"""
        )
        assert(response.statusCode() == 200)
        val oppdatert = bestillingRepository.avgrensTilMiljø(Miljø.Q2).findById(bestilling.id)
        assert(oppdatert?.status == Bestillingsstatus.AVIST)
        val beslutning = beslutningRepository.findByBestillingId(bestilling.id).single()
        val logg = revisjonsloggRepository.findByBestillingId(bestilling.id).single()
        assertEquals("Manglar dokumentasjon", beslutning.begrunnelse?.value)
        assertEquals(bestilling.bestillingsdigest, beslutning.bestillingsdigest)
        assertEquals(bestilling.bestillingsdigest, logg.bestillingsdigest)
        assertEquals(Navident.fra("saksbehandler2"), beslutning.besluttetAv)
        assertEquals(Navident.fra("saksbehandler2"), logg.aktør)
    }

    @Test
    fun `avvisning av ukjent bestillings-ID gir 404`() {
        val response = patch(
            "/api/godkjenning/999999/avvis",
            """{"avvistAv": "saksbehandler", "begrunnelse": "Test"}"""
        )
        assert(response.statusCode() == 404)
    }

    @Test
    fun `ventelista viser nye kjørende og avstemte hastebestillinger med nyeste først`() {
        val ny = lagBestilling(Bestillingsstatus.NY)
        val kjørende = lagBestilling(Bestillingsstatus.GODKJENT, utførelsesStatus = LagretBestilling.Utførelsesstatus.KJORER)
        val klarForNyHasteutførelse = lagBestilling(Bestillingsstatus.NY, overstyring = Overstyring("testbruker", Instant.now(), "Haster"))

        val response = get("/api/godkjenning/pending")

        assertEquals(200, response.statusCode())
        val posisjoner = listOf(klarForNyHasteutførelse, kjørende, ny).map {
            response.body().indexOf("\"bestillingId\":\"${it.id}\"")
        }
        assertTrue(posisjoner.all { it >= 0 })
        assertEquals(posisjoner.sorted(), posisjoner)
    }

    @Test
    fun `arbeidskøen er tom når bestillingene er fullført eller avvist`() {
        lagBestilling(Bestillingsstatus.GODKJENT)
        lagBestilling(Bestillingsstatus.AVIST)
        val response = get("/api/godkjenning/pending")
        assertEquals(200, response.statusCode())
        assertTrue(response.body().contains("\"bestillinger\":[]"))
    }

    @Test
    fun `stopp av flere omsorgssaker lagres som ikke påbegynt kall til Omsorg Bestem`() {
        val response = post(
            "/omsorg/bestem/bestem/stopp-flere",
            "uuidliste=00000000-0000-0000-0000-000000000001&begrunnelse=test",
            aktør = "maker-ident",
        )

        assert(response.statusCode() == 202)
        val bestilling = bestillingRepository.avgrensTilMiljø(Miljø.Q2).hentAlleBestillinger(side = 0, storrelse = 100).single()
        assertEquals(Mottaker.OMSORG_BESTEM, bestilling.kall.validert.mottaker)
        assertEquals(BestillingDigest.beregn(Miljø.Q2, bestilling.kall), bestilling.bestillingsdigest)
        assert(bestilling.kall.json.contains("OMSORG_BESTEM"))
        assert(bestilling.utførelse.status == LagretBestilling.Utførelsesstatus.IKKE_STARTET)
    }

    @Test
    fun `endring av POPP sin behandlingspool lagres som bestilling som venter på godkjenning`() {
        val response = put(
            "/popp/behandling/config/pool",
            """{"poolSize":4}""",
            aktør = "maker-ident",
        )

        assert(response.statusCode() == 202)
        val bestillinger = bestillingRepository.avgrensTilMiljø(Miljø.Q2).hentAlleBestillinger(side = 0, storrelse = 100)
        assert(bestillinger.size == 1)
        assertEquals(Mottaker.POPP, bestillinger.single().kall.validert.mottaker)
        val bestilling = bestillinger.single()
        assertEquals(BestillingDigest.beregn(Miljø.Q2, bestilling.kall), bestilling.bestillingsdigest)
        assert(bestilling.status == Bestillingsstatus.NY)
        assert(bestilling.opprettelse.bestiller.value == "maker-ident")
        assert(bestillinger.single().kall.json.contains("bodyBase64"))
    }

    @Test
    fun `prosessering av POPP-behandling nå lagrer PUT og stien med behandlings-ID`() {
        val response = put(
            "/popp/behandling/42/prosesser-behandling-na",
            "{}",
            aktør = "maker-ident",
        )

        assert(response.statusCode() == 202)
        val bestilling = bestillingRepository.avgrensTilMiljø(Miljø.Q2).hentAlleBestillinger(side = 0, storrelse = 100).single()
        assertEquals(Mottaker.POPP, bestilling.kall.validert.mottaker)
        assert(bestilling.opprettelse.bestiller.value == "maker-ident")
        val parametere = bestilling.kall.json.replace(" ", "")
        assert(parametere.contains("\"method\":\"PUT\""))
        assert(parametere.contains("\"path\":\"/behandling/42/prosesser-behandling-na\""))
    }

    @Test
    fun `endring av POPP sin behandlingspool uten bruker gir 401 uten bestilling`() {
        val response = put("/popp/behandling/config/pool", """{"poolSize":4}""")

        assert(response.statusCode() == 401)
        assert(bestillingRepository.avgrensTilMiljø(Miljø.Q2).hentAlleBestillinger(side = 0, storrelse = 100).isEmpty())
    }

    @Test
    fun `lesekall mot POPP-mottaket gir 400 uten bestilling`() {
        val response = send(HttpRequest.newBuilder(URI.create("$baseUrl/popp/behandling")).GET(), "maker-ident")

        assertEquals(400, response.statusCode())
        assertTrue(bestillingRepository.avgrensTilMiljø(Miljø.Q2).hentAlleBestillinger(side = 0, storrelse = 100).isEmpty())
    }

    private fun lagBestilling(
        status: Bestillingsstatus,
        opprettetAv: String = "testbruker",
        parametere: String = """{"target":"POPP","method":"POST","path":"/behandling"}""",
        utførelsesStatus: LagretBestilling.Utførelsesstatus? = null,
        godkjentAt: Instant? = null,
        miljø: Miljø = Miljø.Q2,
        overstyring: Overstyring? = null,
    ): LagretBestilling {
        val tidspunkt = Instant.now()
        val bestilling = lagretTestbestilling(
            opphav = Opphav(miljø, KlientId(java.util.UUID.randomUUID())),
            forløp = Bestillingsforløp.fraLagret(status, overstyring),
            opprettelse = Opprettelse(opprettetAv, tidspunkt),
            utløperAt = tidspunkt.plus(Duration.ofDays(30)),
            kall = testkall(parametere),
            utførelse = (utførelsesStatus ?: if (status == Bestillingsstatus.GODKJENT) {
                LagretBestilling.Utførelsesstatus.FULLFORT
            } else {
                LagretBestilling.Utførelsesstatus.IKKE_STARTET
            }).let { executionStatus ->
                Utførelse.from(
                    status = executionStatus,
                    startetAt = tidspunkt.takeUnless {
                        executionStatus == LagretBestilling.Utførelsesstatus.IKKE_STARTET
                    },
                    avsluttetAt = tidspunkt.takeIf {
                        executionStatus in setOf(
                            LagretBestilling.Utførelsesstatus.FULLFORT,
                            LagretBestilling.Utførelsesstatus.FEILET,
                        )
                    },
                    utførtAv = opprettetAv.takeUnless {
                        executionStatus == LagretBestilling.Utførelsesstatus.IKKE_STARTET
                    },
                    httpStatus = null,
                    feil = "testfeil".takeIf { executionStatus == LagretBestilling.Utførelsesstatus.FEILET },
                )
            },
        )
        val savedId = jdbc.lagreTestbestilling(bestilling)
        if (status == Bestillingsstatus.GODKJENT && bestilling.utførelse.status == LagretBestilling.Utførelsesstatus.IKKE_STARTET) {
            val godkjenningstidspunkt = godkjentAt ?: tidspunkt
            beslutningRepository.opprettBeslutning(
                Beslutning.Ny(
                    bestillingId = savedId,
                    besluttetAv = Navident.fra("checker"),
                    besluttetAt = godkjenningstidspunkt,
                    beslutning = Beslutning.Beslutningstype.GODKJENT,
                    bestillingsdigest = bestilling.bestillingsdigest,
                ),
            )
        }
        val found = bestillingRepository.avgrensTilMiljø(miljø).findById(savedId) ?: throw IllegalStateException("findById($savedId) returned null")
        return found
    }

    private fun get(path: String, params: Map<String, String> = emptyMap()): HttpResponse<String> {
        val uri = buildString {
            append("$baseUrl$path")
            if (params.isNotEmpty()) {
                append("?")
                append(params.map { "${it.key}=${java.net.URLEncoder.encode(it.value, java.nio.charset.StandardCharsets.UTF_8)}" }.joinToString("&"))
            }
        }
        return send(HttpRequest.newBuilder(URI.create(uri)).header("Accept", "application/json").GET(), aktør = null)
    }

    private fun post(path: String, body: String, aktør: String? = null): HttpResponse<String> =
        send(jsonRequest(path).POST(HttpRequest.BodyPublishers.ofString(body)), aktør)

    private fun put(path: String, body: String, aktør: String? = null): HttpResponse<String> =
        send(jsonRequest(path).PUT(HttpRequest.BodyPublishers.ofString(body)), aktør)

    private fun patch(path: String, body: String, aktør: String = "saksbehandler2"): HttpResponse<String> =
        send(jsonRequest(path).method("PATCH", HttpRequest.BodyPublishers.ofString(body)), aktør)

    private fun patchWithoutBody(path: String): HttpResponse<String> =
        send(HttpRequest.newBuilder(URI.create("$baseUrl$path")).method("PATCH", HttpRequest.BodyPublishers.noBody()), "saksbehandler2")

    private fun jsonRequest(path: String): HttpRequest.Builder =
        HttpRequest.newBuilder(URI.create("$baseUrl$path")).header("Content-Type", "application/json")

    private fun send(builder: HttpRequest.Builder, aktør: String?): HttpResponse<String> =
        client.send(
            builder.header("Authorization", "Bearer ${oauth.testtoken(aktør)}").build(),
            HttpResponse.BodyHandlers.ofString(),
        )
}
