@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import no.nav.pensjonopptjening.godkjenning.bestilling.testkaller
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import no.nav.pensjonopptjening.godkjenning.bestilling.lagretTestbestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.testkall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretSkrivekall

import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Avstemming
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Avstemmingsutfall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.application.GodkjenningsResultat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull

@Integrasjonstest
class AvstemmingConcurrencyIntegrationTest {
    @Autowired
    private lateinit var repository: BestillingRepository

    @Autowired
    private lateinit var avstemming: Avstemming

    @Autowired
    private lateinit var jdbc: NamedParameterJdbcOperations

    @AfterEach
    fun cleanUp() {
        jdbc.update("TRUNCATE bestillingslogg, bestilling CASCADE", MapSqlParameterSource())
    }

    @Test
    fun `fersk kjøring innenfor sikkerhetsmarginen kan ikke avstemmes mens gammel kjøring kan avstemmes direkte`() {
        val now = Instant.now()
        val old = saveKjører(now.minusSeconds(300), poppKall)
        val fresh = saveKjører(now.minusSeconds(30), omsorgKall)

        assertIs<GodkjenningsResultat.UgyldigTilstand>(
            avstemming.avstem(testkaller("checker"), fresh, Avstemmingsutfall.BEKREFTET_UTFORT, "for tidlig"),
        )
        assertEquals(LagretBestilling.Utførelsesstatus.KJORER, repository.avgrensTilMiljø(Miljø.Q2).findById(fresh)?.utførelse?.status)

        assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(
            avstemming.avstem(testkaller("checker"), old, Avstemmingsutfall.BEKREFTET_UTFORT, "kontrollert"),
        )
        assertEquals(LagretBestilling.Utførelsesstatus.FULLFORT, repository.avgrensTilMiljø(Miljø.Q2).findById(old)?.utførelse?.status)
    }

    @Test
    fun `to samtidige avstemminger gir nøyaktig én vinner`() {
        val id = saveKjører(Instant.parse("2025-12-31T23:00:00Z"), omsorgKall)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val results = (1..2).map { index ->
                pool.submit<Boolean> {
                    start.await(5, TimeUnit.SECONDS)
                    avstemming.avstem(testkaller("checker-$index"), id, Avstemmingsutfall.BEKREFTET_UTFORT, "kontrollert") is
                        GodkjenningsResultat.Ok
                }
            }
            start.countDown()
            assertEquals(listOf(false, true), results.map { it.get(10, TimeUnit.SECONDS) }.sorted())
        } finally {
            pool.shutdownNow()
        }
        assertEquals(LagretBestilling.Utførelsesstatus.FULLFORT, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.utførelse?.status)
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM bestillingslogg WHERE bestilling_id = :id AND hendelse = :hendelse",
            mapOf("id" to id, "hendelse" to Bestillingshendelse.AVSTEMT_UTFORT.name),
            Int::class.java,
        ))
    }

    @Test
    fun `bekreftet ikke utført nullstiller utførelse og lar godkjent bestilling kjøres på nytt`() {
        val id = saveKjører(Instant.now().minusSeconds(3600), omsorgKall)

        assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(
            avstemming.avstem(testkaller("checker"), id, Avstemmingsutfall.BEKREFTET_IKKE_UTFORT, "ikke truffet"),
        )

        val row = jdbc.queryForMap(
            "SELECT bestillingsstatus, utforelsesstatus, utfort_av, utforelse_startet_at, " +
                "utforelse_http_status, utforelse_feil, endret_av FROM bestilling WHERE id = :id",
            mapOf("id" to id),
        )
        assertEquals("GODKJENT", row["bestillingsstatus"])
        assertEquals("IKKE_STARTET", row["utforelsesstatus"])
        assertEquals(null, row["utfort_av"])
        assertEquals(null, row["utforelse_startet_at"])
        assertEquals(null, row["utforelse_http_status"])
        assertEquals(null, row["utforelse_feil"])
        assertEquals("checker", row["endret_av"])

        val claimTidspunkt = Instant.now()
        assertEquals(
            true,
            repository.avgrensTilMiljø(Miljø.Q2).krevUtførelse(id, Navident.fra("new-executor"), claimTidspunkt, claimTidspunkt.minus(Duration.ofDays(30))),
        )
        val claimed = jdbc.queryForMap(
            "SELECT bestillingsstatus, utforelsesstatus, utfort_av, utforelse_startet_at FROM bestilling WHERE id = :id",
            mapOf("id" to id),
        )
        assertEquals("GODKJENT", claimed["bestillingsstatus"])
        assertEquals("KJORER", claimed["utforelsesstatus"])
        assertEquals("new-executor", claimed["utfort_av"])
        assertNotNull(claimed["utforelse_startet_at"])

        val secondClaim = repository.avgrensTilMiljø(Miljø.Q2).krevUtførelse(
            id,
            Navident.fra("another-executor"),
            Instant.now(),
            Instant.now().minus(Duration.ofDays(30)),
        )
        assertEquals(false, secondClaim)
    }

    @Test
    fun `bekreftet utført bevarer opprinnelig utfører og starttidspunkt`() {
        val startedAt = Instant.parse("2025-12-31T23:00:00Z")
        val id = saveKjører(startedAt, poppKall)

        assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(
            avstemming.avstem(testkaller("checker"), id, Avstemmingsutfall.BEKREFTET_UTFORT, "kontrollert"),
        )

        val row = jdbc.queryForMap(
            "SELECT bestillingsstatus, utforelsesstatus, utfort_av, " +
                "EXTRACT(EPOCH FROM utforelse_startet_at)::bigint AS started_epoch, endret_av " +
                "FROM bestilling WHERE id = :id",
            mapOf("id" to id),
        )
        assertEquals("GODKJENT", row["bestillingsstatus"])
        assertEquals("FULLFORT", row["utforelsesstatus"])
        assertEquals("executor", row["utfort_av"])
        assertEquals(startedAt.epochSecond, (row["started_epoch"] as Number).toLong())
        assertEquals("checker", row["endret_av"])
    }

    @Test
    fun `godkjenning yngre enn 30 dager gir utførelsesrett og status KJORER`() {
        val id = saveGodkjent(Instant.now().minus(Duration.ofDays(29)))
        val tidspunkt = Instant.now()

        assertEquals(
            true,
            repository.avgrensTilMiljø(Miljø.Q2).krevUtførelse(id, Navident.fra("executor"), tidspunkt, tidspunkt.minus(Duration.ofDays(30))),
        )
        assertEquals(LagretBestilling.Utførelsesstatus.KJORER, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.utførelse?.status)
    }

    @Test
    fun `godkjenning eldre enn 30 dager gir ikke utførelsesrett og kan markeres utløpt`() {
        val id = saveGodkjent(Instant.now().minus(Duration.ofDays(31)))
        val tidspunkt = Instant.now()

        assertEquals(
            false,
            repository.avgrensTilMiljø(Miljø.Q2).krevUtførelse(id, Navident.fra("executor"), tidspunkt, tidspunkt.minus(Duration.ofDays(30))),
        )
        assertEquals(true, repository.avgrensTilMiljø(Miljø.Q2).markerUtløpt(id, Navident.fra("executor"), tidspunkt))

        val row = jdbc.queryForMap(
            "SELECT bestillingsstatus, utforelsesstatus FROM bestilling WHERE id = :id",
            mapOf("id" to id),
        )
        assertEquals("UTLOPT", row["bestillingsstatus"])
        assertEquals("IKKE_STARTET", row["utforelsesstatus"])
    }

    @Test
    fun `bestilling med aktiv utførelse kan ikke markeres utløpt`() {
        val id = saveKjører(Instant.now().minusSeconds(60), poppKall)

        assertEquals(false, repository.avgrensTilMiljø(Miljø.Q2).markerUtløpt(id, Navident.fra("executor"), Instant.now()))
        assertEquals(LagretBestilling.Bestillingsstatus.GODKJENT, repository.avgrensTilMiljø(Miljø.Q2).findById(id)?.status)
    }

    private val poppKall = testkall("""{"target":"POPP","method":"POST","path":"/test"}""")
    private val omsorgKall = testkall("""{"method":"POST","path":"/bestem/stopp-flere","target":"OMSORG_BESTEM"}""")

    private fun saveKjører(startetAt: Instant, kall: LagretSkrivekall): Long = saveBestilling(
        utførelse = Utførelse.Kjører(startetAt, "executor"),
        approvedAt = Instant.now().minusSeconds(60),
        kall = kall,
    )

    private fun saveGodkjent(approvedAt: Instant): Long = saveBestilling(
        utførelse = Utførelse.IkkeStartet,
        approvedAt = approvedAt,
        kall = poppKall,
    )

    private fun saveBestilling(utførelse: Utførelse, approvedAt: Instant, kall: LagretSkrivekall): Long {
        val bestilling = lagretTestbestilling(
            opphav = Opphav(Miljø.Q2, KlientId(java.util.UUID.randomUUID())),
            forløp = Ordinær(Ordinær.Beslutning.Godkjent),
            opprettelse = Opprettelse("maker", Instant.parse("2025-12-31T00:00:00Z")),
            utløperAt = Instant.parse("2026-01-30T00:00:00Z"),
            kall = kall,
            utførelse = utførelse,
        )
        val savedId = jdbc.lagreTestbestilling(bestilling)
        jdbc.update(
            """
                INSERT INTO bestillingslogg (
                    bestilling_id, aktor, opprettet_at, hendelse, bestillingsdigest
                ) VALUES (
                    :bestillingId, 'checker', :approvedAt, 'GODKJENT', :bestillingsdigest
                )
            """.trimIndent(),
            mapOf(
                "bestillingId" to savedId,
                "approvedAt" to approvedAt.tilDatabaseTid(),
                "bestillingsdigest" to bestilling.bestillingsdigest.value,
            ),
        )
        return savedId
    }
}
