@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest

import no.nav.pensjonopptjening.godkjenning.bestilling.testkaller
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import no.nav.pensjonopptjening.godkjenning.bestilling.testkall

import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Avvis
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Godkjenn
import no.nav.pensjonopptjening.godkjenning.bestilling.application.GodkjenningsResultat
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Avstemmingsutfall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Hasteoverstyrt
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

@Integrasjonstest
class OverrideConcurrencyIntegrationTest {
    @Autowired
    private lateinit var repository: BestillingRepository

    @Autowired
    private lateinit var jdbc: NamedParameterJdbcOperations

    @Autowired
    private lateinit var godkjenn: Godkjenn

    @Autowired
    private lateinit var avvis: Avvis

    @AfterEach
    fun cleanUp() {
        jdbc.jdbcOperations.execute("TRUNCATE TABLE revisjonslogg, beslutning, bestilling")
    }

    @Test
    fun `lagring av en POPP-bestilling bevarer JSON-teksten som inngår i godkjenningsgrunnlaget`() {
        val parametere = """{"target":"POPP","method":"PUT","path":"/behandling/42/prosesser-behandling-na"}"""
        val bestilling = NyBestilling(
            opphav = Opphav(Miljø.Q2, KlientId(java.util.UUID.randomUUID())),
            kall = testkall(parametere),
            opprettelse = Opprettelse("maker", Instant.now()),
            utløperAt = Instant.now().plusSeconds(3600),
        )
        val bestillinger = repository.avgrensTilMiljø(Miljø.Q2)
        val opprettet = bestillinger.opprett(bestilling)
        val lagret = assertNotNull(bestillinger.findById(opprettet.id))

        assertEquals(opprettet, lagret)
        assertEquals(parametere, lagret.kall.json)
        assertEquals(BestillingDigest.beregn(Miljø.Q2, bestilling.kall), lagret.bestillingsdigest)
        assertEquals(bestilling.kall.validert, lagret.kall.validert)
    }

    @Test
    fun `to samtidige forsøk på overstyring gir bare én utførelsesrett`() {
        val id = saveEligible()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val futures = (1..2).map { worker ->
                pool.submit<Int> {
                    assertTrue(start.await(5, TimeUnit.SECONDS))
                    repository.avgrensTilMiljø(Miljø.Q2).markerOverride(id, "maker-$worker", "nødkjøring", Instant.now())
                }
            }
            start.countDown()
            val claims = futures.map { it.get(10, TimeUnit.SECONDS) }

            assertEquals(listOf(0, 1), claims.sorted())
            val claimed = repository.avgrensTilMiljø(Miljø.Q2).findById(id)
            assertNotNull(claimed)
            assertEquals(LagretBestilling.Utførelsesstatus.KJORER, claimed.utførelse.status)
            assertIs<Hasteoverstyrt>(claimed.forløp)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `avstemming ikke utført gjør overstyrt bestilling kjørbar på nytt uten å overskrive årsak`() {
        val id = saveEligible()
        val now = Instant.now()
        val claimedAt = now.minus(Duration.ofMinutes(20))
        assertEquals(1, repository.avgrensTilMiljø(Miljø.Q2).markerOverride(id, "maker", "nød-kjøring", claimedAt))
        assertEquals(
            1,
            repository.avgrensTilMiljø(Miljø.Q2).avstem(
                id,
                "checker",
                Avstemmingsutfall.BEKREFTET_IKKE_UTFORT,
                now,
                now.minus(Duration.ofMinutes(2)),
            ),
        )

        val reset = repository.avgrensTilMiljø(Miljø.Q2).findById(id)
        assertNotNull(reset)
        assertEquals(LagretBestilling.Bestillingsstatus.NY, reset.status)
        assertEquals(LagretBestilling.Utførelsesstatus.IKKE_STARTET, reset.utførelse.status)
        assertEquals("nød-kjøring", assertIs<Hasteoverstyrt>(reset.forløp).overstyring.begrunnelse.value)
        assertEquals(1, repository.avgrensTilMiljø(Miljø.Q2).claimOverrideExecution(id, "maker", Instant.now()))
        val nyttForsøk = assertNotNull(repository.avgrensTilMiljø(Miljø.Q2).findById(id))
        assertEquals("nød-kjøring", assertIs<Hasteoverstyrt>(nyttForsøk.forløp).overstyring.begrunnelse.value)
    }

    @Test
    fun `nytt overstyringsforsøk med lagret KJORER får ikke utførelsesrett`() {
        val id = saveEligible()
        assertEquals(1, repository.avgrensTilMiljø(Miljø.Q2).markerOverride(id, "maker", "nødkjøring", Instant.now()))

        assertEquals(0, repository.avgrensTilMiljø(Miljø.Q2).markerOverride(id, "maker", "nytt forsøk", Instant.now()))
        val claimed = repository.avgrensTilMiljø(Miljø.Q2).findById(id)
        assertNotNull(claimed)
        assertEquals(LagretBestilling.Utførelsesstatus.KJORER, claimed.utførelse.status)
        assertEquals("nødkjøring", assertIs<Hasteoverstyrt>(claimed.forløp).overstyring.begrunnelse.value)
    }

    @Test
    fun `utførelsesresultat kan bare lagres når utførelsen har status KJORER`() {
        val id = saveEligible()
        assertEquals(0, repository.avgrensTilMiljø(Miljø.Q2).endreUtførelsesstatus(id, LagretBestilling.Utførelsesstatus.FULLFORT, Instant.now(), 200))
        assertEquals(1, repository.avgrensTilMiljø(Miljø.Q2).markerOverride(id, "maker", "nødkjøring", Instant.now()))
        assertEquals(1, repository.avgrensTilMiljø(Miljø.Q2).endreUtførelsesstatus(id, LagretBestilling.Utførelsesstatus.FULLFORT, Instant.now(), 200))
        assertEquals(0, repository.avgrensTilMiljø(Miljø.Q2).endreUtførelsesstatus(id, LagretBestilling.Utførelsesstatus.FEILET, Instant.now(), 500, "skal ikke overskrive"))
        assertEquals(LagretBestilling.Utførelsesstatus.FULLFORT, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.utførelse?.status)
    }

    @Test
    fun `utførelsesresultat fra Q1 endrer ikke en kjørende bestilling i Q2`() {
        val id = saveEligible()
        val q2 = repository.avgrensTilMiljø(Miljø.Q2)
        assertEquals(1, q2.markerOverride(id, "maker", "nødkjøring", Instant.now()))
        val før = assertNotNull(q2.findById(id))

        val oppdaterte = repository.avgrensTilMiljø(Miljø.Q1)
            .endreUtførelsesstatus(id, LagretBestilling.Utførelsesstatus.FULLFORT, Instant.now(), 200)

        assertEquals(0, oppdaterte)
        assertEquals(før, q2.findById(id))
    }

    @Test
    fun `godkjenning og avvisning kan ikke endre en bestilling mens hasteutførelsen kjører`() {
        val id = saveEligible()
        val bestillinger = repository.avgrensTilMiljø(Miljø.Q2)
        val førOverstyring = assertNotNull(bestillinger.findById(id))
        assertEquals(1, bestillinger.markerOverride(id, "maker", "nødkjøring", Instant.now()))

        assertFalse(bestillinger.endreStatusHvisUendret(førOverstyring, LagretBestilling.Bestillingsstatus.GODKJENT, "checker", Instant.now()))
        assertFalse(bestillinger.endreStatusHvisUendret(førOverstyring, LagretBestilling.Bestillingsstatus.AVIST, "checker", Instant.now()))
        val afterClaim = bestillinger.findById(id)
        assertNotNull(afterClaim)
        assertEquals(LagretBestilling.Bestillingsstatus.NY, afterClaim.status)
        assertEquals(LagretBestilling.Utførelsesstatus.KJORER, afterClaim.utførelse.status)
        assertEquals(0, repository.avgrensTilMiljø(Miljø.Q2).markerOverride(id, "maker", "konkurrerende", Instant.now()))
        assertTrue(godkjenn.utfør(testkaller("checker"), id) is GodkjenningsResultat.UgyldigTilstand)
        assertTrue(avvis.utfør(testkaller("checker"), id, "avviser ikke under utførelse") is GodkjenningsResultat.UgyldigTilstand)
        assertEquals(LagretBestilling.Bestillingsstatus.NY, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.status)
    }

    @Test
    fun `feil ved lagring av utfallet lar utførelsen stå som KJORER`() {
        val id = saveEligible()
        assertEquals(1, repository.avgrensTilMiljø(Miljø.Q2).markerOverride(id, "maker", "nødkjøring", Instant.now()))

        // Unknown id cannot consume claim; original row remains durable KJORER.
        assertEquals(
            0,
            repository.avgrensTilMiljø(Miljø.Q2).endreUtførelsesstatus(999_999L, LagretBestilling.Utførelsesstatus.FULLFORT, Instant.now(), 200),
        )
        assertEquals(LagretBestilling.Utførelsesstatus.KJORER, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.utførelse?.status)
    }

    @Test
    fun `avvisning med avvikende digest endrer verken status eller logg`() {
        val id = saveEligible()
        jdbc.update(
            "UPDATE bestilling SET skrivekall_json = CAST(:skrivekallJson AS JSON) WHERE id = :id",
            MapSqlParameterSource(mapOf("id" to id, "skrivekallJson" to """{"target":"POPP","method":"PUT","path":"/behandling/43/gjenoppta"}""")),
        )
        val beforeDecisions = jdbc.queryForObject("SELECT count(*) FROM beslutning WHERE bestilling_id = :id", mapOf("id" to id), Int::class.java)
        val beforeLogs = jdbc.queryForObject("SELECT count(*) FROM revisjonslogg WHERE bestilling_id = :id", mapOf("id" to id), Int::class.java)

        assertTrue(avvis.utfør(testkaller("checker"), id, "grunn") is GodkjenningsResultat.UgyldigTilstand)
        assertEquals(LagretBestilling.Bestillingsstatus.NY, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.status)
        assertEquals(beforeDecisions, jdbc.queryForObject("SELECT count(*) FROM beslutning WHERE bestilling_id = :id", mapOf("id" to id), Int::class.java))
        assertEquals(beforeLogs, jdbc.queryForObject("SELECT count(*) FROM revisjonslogg WHERE bestilling_id = :id", mapOf("id" to id), Int::class.java))
    }

    private fun saveEligible(): Long {
        val params = """{"target":"POPP","method":"PUT","path":"/behandling/42/gjenoppta","query":null,"contentType":"application/json","bodyBase64":"e30="}"""
        val bestilling = NyBestilling(
            opphav = Opphav(Miljø.Q2, KlientId(java.util.UUID.randomUUID())),
            opprettelse = Opprettelse("maker", Instant.now()),
            utløperAt = Instant.now().plusSeconds(3600),
            kall = testkall(params),
        )
        return repository.avgrensTilMiljø(Miljø.Q2).opprett(bestilling).id
    }
}
