@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest

import no.nav.pensjonopptjening.godkjenning.bestilling.testkaller
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import no.nav.pensjonopptjening.godkjenning.bestilling.testkall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsgrunnlag
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse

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
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Overstyring
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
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
    lateinit var skrivekallJson: SkrivekallJson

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
        jdbc.jdbcOperations.execute("TRUNCATE TABLE bestillingslogg, bestilling")
    }

    @Test
    fun `lagring av en POPP-bestilling bevarer JSON-teksten som inngår i godkjenningsgrunnlaget`() {
        val parametere = """{"target":"POPP","method":"PUT","path":"/behandling/42/prosesser-behandling-na"}"""
        val bestilling = NyBestilling(
            opphav = Opphav(Miljø.Q2, KlientId(java.util.UUID.randomUUID())),
            grunnlag = Bestillingsgrunnlag(Begrunnelse.fra("kontroll"), testkall(parametere).validert),
            opprettelse = Opprettelse("maker", Instant.now()),
        )
        val bestillinger = repository.avgrensTilMiljø(Miljø.Q2)
        val opprettet = bestillinger.opprett(bestilling)
        val lagret = assertNotNull(bestillinger.findById(opprettet.id))

        assertEquals(opprettet, lagret)
        val forventet = skrivekallJson.lagre(bestilling.grunnlag)
        assertEquals(null, lagret.utløperAt)
        assertEquals(forventet.json, lagret.kall.json)
        assertEquals(BestillingDigest.beregn(Miljø.Q2, forventet), lagret.bestillingsdigest)
        assertEquals(bestilling.grunnlag.handling, lagret.kall.validert)
    }

    @Test
    fun `to samtidige forsøk på overstyring gir bare én utførelsesrett`() {
        val id = saveEligible()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val futures = (1..2).map { worker ->
                pool.submit<Boolean> {
                    assertTrue(start.await(5, TimeUnit.SECONDS))
                    repository.avgrensTilMiljø(Miljø.Q2).markerOverstyring(id, Overstyring("maker-$worker", Instant.now(), "nødkjøring"))
                }
            }
            start.countDown()
            val claims = futures.map { it.get(10, TimeUnit.SECONDS) }

            assertEquals(listOf(false, true), claims.sorted())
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
        assertTrue(repository.avgrensTilMiljø(Miljø.Q2).markerOverstyring(id, Overstyring("maker", claimedAt, "nød-kjøring")))
        assertTrue(
            repository.avgrensTilMiljø(Miljø.Q2).avstem(
                id,
                Navident.fra("checker"),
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
        assertTrue(repository.avgrensTilMiljø(Miljø.Q2).krevOverstyringsutførelse(id, Navident.fra("maker"), Instant.now()))
        val nyttForsøk = assertNotNull(repository.avgrensTilMiljø(Miljø.Q2).findById(id))
        assertEquals("nød-kjøring", assertIs<Hasteoverstyrt>(nyttForsøk.forløp).overstyring.begrunnelse.value)
    }

    @Test
    fun `nytt overstyringsforsøk med lagret KJORER får ikke utførelsesrett`() {
        val id = saveEligible()
        assertTrue(repository.avgrensTilMiljø(Miljø.Q2).markerOverstyring(id, Overstyring("maker", Instant.now(), "nødkjøring")))

        assertFalse(repository.avgrensTilMiljø(Miljø.Q2).markerOverstyring(id, Overstyring("maker", Instant.now(), "nytt forsøk")))
        val claimed = repository.avgrensTilMiljø(Miljø.Q2).findById(id)
        assertNotNull(claimed)
        assertEquals(LagretBestilling.Utførelsesstatus.KJORER, claimed.utførelse.status)
        assertEquals("nødkjøring", assertIs<Hasteoverstyrt>(claimed.forløp).overstyring.begrunnelse.value)
    }

    @Test
    fun `utførelsesresultat kan bare lagres når utførelsen har status KJORER`() {
        val id = saveEligible()
        val startet = Instant.now()
        assertFalse(repository.avgrensTilMiljø(Miljø.Q2).registrerUtførelsesresultat(id, Utførelse.Fullført(startet, Instant.now(), "maker", 200)))
        assertTrue(repository.avgrensTilMiljø(Miljø.Q2).markerOverstyring(id, Overstyring("maker", startet, "nødkjøring")))
        assertTrue(repository.avgrensTilMiljø(Miljø.Q2).registrerUtførelsesresultat(id, Utførelse.Fullført(startet, Instant.now(), "maker", 200)))
        assertFalse(repository.avgrensTilMiljø(Miljø.Q2).registrerUtførelsesresultat(id, Utførelse.Feilet(startet, Instant.now(), "maker", 500, "skal ikke overskrive")))
        assertEquals(LagretBestilling.Utførelsesstatus.FULLFORT, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.utførelse?.status)
    }

    @Test
    fun `utførelsesresultat fra Q1 endrer ikke en kjørende bestilling i Q2`() {
        val id = saveEligible()
        val q2 = repository.avgrensTilMiljø(Miljø.Q2)
        val startet = Instant.now()
        assertTrue(q2.markerOverstyring(id, Overstyring("maker", startet, "nødkjøring")))
        val før = assertNotNull(q2.findById(id))

        val oppdatert = repository.avgrensTilMiljø(Miljø.Q1)
            .registrerUtførelsesresultat(id, Utførelse.Fullført(startet, Instant.now(), "maker", 200))

        assertFalse(oppdatert)
        assertEquals(før, q2.findById(id))
    }

    @Test
    fun `godkjenning og avvisning kan ikke endre en bestilling mens hasteutførelsen kjører`() {
        val id = saveEligible()
        val bestillinger = repository.avgrensTilMiljø(Miljø.Q2)
        val førOverstyring = assertNotNull(bestillinger.findById(id))
        assertTrue(bestillinger.markerOverstyring(id, Overstyring("maker", Instant.now(), "nødkjøring")))

        assertFalse(bestillinger.endreStatusHvisUendret(førOverstyring, LagretBestilling.Bestillingsstatus.GODKJENT, Navident.fra("checker"), Instant.now()))
        assertFalse(bestillinger.endreStatusHvisUendret(førOverstyring, LagretBestilling.Bestillingsstatus.AVIST, Navident.fra("checker"), Instant.now()))
        val afterClaim = bestillinger.findById(id)
        assertNotNull(afterClaim)
        assertEquals(LagretBestilling.Bestillingsstatus.NY, afterClaim.status)
        assertEquals(LagretBestilling.Utførelsesstatus.KJORER, afterClaim.utførelse.status)
        assertFalse(repository.avgrensTilMiljø(Miljø.Q2).markerOverstyring(id, Overstyring("maker", Instant.now(), "konkurrerende")))
        assertTrue(godkjenn.utfør(testkaller("checker"), id) is GodkjenningsResultat.UgyldigTilstand)
        assertTrue(avvis.utfør(testkaller("checker"), id, "avviser ikke under utførelse") is GodkjenningsResultat.UgyldigTilstand)
        assertEquals(LagretBestilling.Bestillingsstatus.NY, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.status)
    }

    @Test
    fun `feil ved lagring av utfallet lar utførelsen stå som KJORER`() {
        val id = saveEligible()
        val startet = Instant.now()
        assertTrue(repository.avgrensTilMiljø(Miljø.Q2).markerOverstyring(id, Overstyring("maker", startet, "nødkjøring")))

        // Unknown id cannot consume claim; original row remains durable KJORER.
        assertFalse(
            repository.avgrensTilMiljø(Miljø.Q2).registrerUtførelsesresultat(999_999L, Utførelse.Fullført(startet, Instant.now(), "maker", 200)),
        )
        assertEquals(LagretBestilling.Utførelsesstatus.KJORER, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.utførelse?.status)
    }

    @Test
    fun `avvisning med avvikende digest endrer verken status eller logg`() {
        val id = requireNotNull(jdbc.queryForObject(
            """INSERT INTO bestilling (miljo, avsender_klient_id, utloper_at, skrivekall_json, bestillingsdigest,
                opprettet_av, opprettet_at, endret_av, endret_at, bestillingsstatus, utforelsesstatus)
               SELECT miljo, avsender_klient_id, utloper_at, '{"target":"POPP","method":"PUT","path":"/behandling/43/gjenoppta","begrunnelse":"kontroll"}'::json,
                bestillingsdigest, opprettet_av, opprettet_at, endret_av, endret_at, bestillingsstatus, utforelsesstatus
               FROM bestilling WHERE id = :id RETURNING id""",
            mapOf("id" to saveEligible()), Long::class.java,
        ))
        val beforeLogs = jdbc.queryForObject("SELECT count(*) FROM bestillingslogg WHERE bestilling_id = :id", mapOf("id" to id), Int::class.java)

        assertTrue(avvis.utfør(testkaller("checker"), id, "grunn") is GodkjenningsResultat.UgyldigTilstand)
        assertEquals(LagretBestilling.Bestillingsstatus.NY, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.status)
        assertEquals(beforeLogs, jdbc.queryForObject("SELECT count(*) FROM bestillingslogg WHERE bestilling_id = :id", mapOf("id" to id), Int::class.java))
    }

    private fun saveEligible(): Long {
        val params = """{"target":"POPP","method":"PUT","path":"/behandling/42/gjenoppta","query":null,"contentType":"application/json","bodyBase64":"e30="}"""
        val bestilling = NyBestilling(
            opphav = Opphav(Miljø.Q2, KlientId(java.util.UUID.randomUUID())),
            opprettelse = Opprettelse("maker", Instant.now()),
            grunnlag = Bestillingsgrunnlag(Begrunnelse.fra("kontroll"), testkall(params).validert),
        )
        return repository.avgrensTilMiljø(Miljø.Q2).opprett(bestilling).id
    }
}
