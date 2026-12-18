package no.nav.pensjonopptjening.godkjenning.bestilling.web

import no.nav.pensjonopptjening.godkjenning.bestilling.testkall

import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.bestilling.lagretTestbestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class BestillingPresenterTest {
    private val objectMapper = JsonMapper.builder().addModule(kotlinModule()).build()
    private val tidspunkt = Instant.parse("2026-01-01T01:05:00Z")
    private val clock = Clock.fixed(tidspunkt, ZoneOffset.UTC)

    private val bestilling = lagretTestbestilling(
        opphav = Opphav(Miljø.Q2, KlientId(java.util.UUID.randomUUID())),
        kall = testkall("""{"target":"POPP","method":"put","path":"/behandling/42","query":"fnr=12345678901","bodyBase64":"c2Vuc2l0aXZl"}"""),
        opprettelse = Opprettelse("maker", Instant.parse("2026-01-01T01:00:00Z")),
        utløperAt = Instant.parse("2026-01-31T01:00:00Z"),
    )

    @Test
    fun `sammendrag for POPP-kall viser normalisert metode og sti uten query eller body`() {
        val summary = BestillingPresenter(clock, objectMapper).tilVisning(bestilling, bestiltAvInnloggetBruker = false).sammendrag

        assertEquals("POPP: PUT /behandling/42", summary)
        assertTrue("12345678901" !in summary)
        assertTrue("c2Vuc2l0aXZl" !in summary)
    }

    @Test
    fun `skrivekall i arbeidskøen viser formatert JSON uten query eller body`() {
        val presenter = BestillingPresenter(clock, objectMapper)
        val response = Bestillingsliste(listOf(presenter.tilVisning(bestilling, bestiltAvInnloggetBruker = false)))
        val json = objectMapper.writeValueAsString(response)

        assertTrue("\"approval\"" !in json)
        assertTrue("\"execution\"" !in json)
        assertTrue("\"bestillingId\":\"${bestilling.id}\"" in json)
        assertTrue("\"bestillingsstatus\":\"NY\"" in json)
        val sak = objectMapper.readTree(json)["bestillinger"][0]
        assertEquals("IKKE_STARTET", sak["utførelsesstatus"].asString())
        val innhold = sak["innhold"].asString()
        assertTrue(innhold.lines().size > 1)
        val felter = objectMapper.readTree(innhold)
        assertEquals(setOf("mottaker", "metode", "sti"), felter.propertyNames().toSet())
        assertEquals("POPP", felter["mottaker"].asString())
        assertEquals("PUT", felter["metode"].asString())
        assertEquals("/behandling/42", felter["sti"].asString())
        assertTrue("12345678901" !in innhold)
        assertTrue("c2Vuc2l0aXZl" !in innhold)
        assertTrue("sensitive" !in innhold)
    }

    @Test
    fun `kjørende bestilling viser AVSTEM i tillatte handlinger først etter avstemmingsmarginen`() {
        val presenter = BestillingPresenter(clock, objectMapper)
        val fersk = bestilling
            .medForløp(Ordinær(Ordinær.Beslutning.Godkjent))
            .medUtførelse(Utførelse.Kjører(tidspunkt.minusSeconds(30), "executor"))
        val gammel = bestilling
            .medForløp(Ordinær(Ordinær.Beslutning.Godkjent))
            .medUtførelse(Utførelse.Kjører(tidspunkt.minus(LagretBestilling.AVSTEMMINGSMARGIN), "executor"))

        assertEquals(emptyList<LagretBestilling.TillattHandling>(), presenter.tilVisning(fersk, bestiltAvInnloggetBruker = false).tillatteHandlinger)
        assertEquals(listOf(LagretBestilling.TillattHandling.AVSTEM), presenter.tilVisning(gammel, bestiltAvInnloggetBruker = false).tillatteHandlinger)
    }
}
