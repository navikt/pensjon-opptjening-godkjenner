package no.nav.pensjonopptjening.godkjenning.bestilling.web

import no.nav.pensjonopptjening.godkjenning.bestilling.testkall

import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.bestilling.lagretTestbestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingstilstandsregler
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class BestillingPresenterTest {
    private val objectMapper = JsonMapper.builder().build()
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
        val summary = BestillingPresenter(clock).tilVisning(bestilling).parameterSammendrag

        assertEquals("PUT /behandling/42", summary)
        assertTrue("12345678901" !in summary)
        assertTrue("c2Vuc2l0aXZl" !in summary)
    }

    @Test
    fun `bestilling i arbeidskøen har status og utførelsesstatus på samme JSON-nivå`() {
        val presenter = BestillingPresenter(clock)
        val response = Bestillingsliste(listOf(presenter.tilVisning(bestilling)))
        val json = objectMapper.writeValueAsString(response)

        assertTrue("\"approval\"" !in json)
        assertTrue("\"execution\"" !in json)
        assertTrue("\"status\":\"NY\"" in json)
        assertTrue("\"utforelsesStatus\":\"IKKE_STARTET\"" in json)
    }

    @Test
    fun `kjørende bestilling viser AVSTEM i tillatte handlinger først etter avstemmingsmarginen`() {
        val presenter = BestillingPresenter(clock)
        val fersk = bestilling
            .medForløp(Ordinær(Ordinær.Beslutning.Godkjent))
            .medUtførelse(Utførelse.Kjører(tidspunkt.minusSeconds(30), "executor"))
        val gammel = bestilling
            .medForløp(Ordinær(Ordinær.Beslutning.Godkjent))
            .medUtførelse(Utførelse.Kjører(tidspunkt.minus(Bestillingstilstandsregler.AVSTEMMINGSMARGIN), "executor"))

        assertEquals(emptyList<String>(), presenter.tilVisning(fersk).tillatteHandlinger)
        assertEquals(listOf("AVSTEM"), presenter.tilVisning(gammel).tillatteHandlinger)
    }
}
