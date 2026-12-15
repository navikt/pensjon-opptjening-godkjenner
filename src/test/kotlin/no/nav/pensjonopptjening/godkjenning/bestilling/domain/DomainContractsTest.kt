package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.bestilling.lagretTestbestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.testkall

import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.SkrivekallJson
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant

class DomainContractsTest {
    private val tidspunkt = Instant.parse("2026-01-01T00:00:00Z")

    @Test
    fun `ny bestilling har beslutningsstatus VENTER`() {
        val bestilling = bestilling()

        assertEquals(Beslutningsstatus.VENTER, bestilling.beslutningsstatus)
        assertEquals("VENTER", bestilling.beslutningsstatus.wireValue)
    }

    @Test
    fun `avvist bestilling kan ikke ha fullført utførelse`() {
        assertFailsWith<IllegalArgumentException> {
            bestilling(
                status = LagretBestilling.Bestillingsstatus.AVIST,
                utførelse = Utførelse.Fullført(tidspunkt, tidspunkt, "executor", 200),
            )
        }
    }

    @Test
    fun `ettergodkjent bestilling må ha en overstyring`() {
        assertFailsWith<IllegalArgumentException> {
            bestilling(status = LagretBestilling.Bestillingsstatus.ETTERGODKJENT)
        }
    }

    @Test
    fun `utførelse som ikke er påbegynt avviser utførelsesfelter`() {
        assertFailsWith<IllegalArgumentException> {
            Utførelse.from(
                status = LagretBestilling.Utførelsesstatus.IKKE_STARTET,
                startetAt = tidspunkt,
                avsluttetAt = null,
                utførtAv = null,
                httpStatus = null,
                feil = null,
            )
        }
    }

    @Test
    fun `bestillingens status og utførelse bestemmer tilstanden for ordinære kall og hasteutførelse`() {
        assertEquals(
            LagretBestilling.Tilstand.VenterPåGodkjenning,
            bestilling(status = LagretBestilling.Bestillingsstatus.NY).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.KlarForUtførelse,
            bestilling(status = LagretBestilling.Bestillingsstatus.GODKJENT).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.UtførelsePågår,
            bestilling(
                status = LagretBestilling.Bestillingsstatus.GODKJENT,
                utførelse = Utførelse.Kjører(tidspunkt, "executor"),
            ).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.Fullført,
            bestilling(
                status = LagretBestilling.Bestillingsstatus.GODKJENT,
                utførelse = Utførelse.Fullført(tidspunkt, tidspunkt, "executor", 200),
            ).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.Feilet,
            bestilling(
                status = LagretBestilling.Bestillingsstatus.GODKJENT,
                utførelse = Utførelse.Feilet(tidspunkt, tidspunkt, "executor", 500, "feil"),
            ).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.UtførelsePågår,
            bestilling(
                status = LagretBestilling.Bestillingsstatus.NY,
                utførelse = Utførelse.Kjører(tidspunkt, "maker"),
                overstyring = Overstyring("maker", tidspunkt, "kritisk behandling"),
            ).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.VenterPåEttergodkjenning,
            bestilling(
                status = LagretBestilling.Bestillingsstatus.NY,
                utførelse = Utførelse.Fullført(tidspunkt, tidspunkt, "maker", 200),
                overstyring = Overstyring("maker", tidspunkt, "kritisk behandling"),
            ).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.Avvist,
            bestilling(status = LagretBestilling.Bestillingsstatus.AVIST).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.Utløpt,
            bestilling(status = LagretBestilling.Bestillingsstatus.UTLOPT).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.KlarForUtførelse,
            bestilling(
                status = LagretBestilling.Bestillingsstatus.NY,
                overstyring = Overstyring("maker", tidspunkt, "kritisk behandling"),
            ).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.Ettergodkjent,
            bestilling(
                status = LagretBestilling.Bestillingsstatus.ETTERGODKJENT,
                utførelse = Utførelse.Fullført(tidspunkt, tidspunkt, "maker", 200),
                overstyring = Overstyring("maker", tidspunkt, "kritisk behandling"),
            ).tilstand,
        )
        assertEquals(
            LagretBestilling.Tilstand.EttergodkjenningAvvist,
            bestilling(
                status = LagretBestilling.Bestillingsstatus.ETTERGODKJENNING_AVVIST,
                utførelse = Utførelse.Feilet(tidspunkt, tidspunkt, "maker", 500, "feil"),
                overstyring = Overstyring("maker", tidspunkt, "kritisk behandling"),
            ).tilstand,
        )
    }

    @Test
    fun `bestillingens tilstand avgjør om beslutning kan tas eller må vente`() {
        assertEquals(
            LagretBestilling.Beslutningsvurdering.KlarForGodkjenning,
            bestilling().vurderBeslutning(tidspunkt),
        )
        assertEquals(
            LagretBestilling.Beslutningsvurdering.KlarForEttergodkjenning,
            bestilling(
                status = LagretBestilling.Bestillingsstatus.NY,
                utførelse = Utførelse.Fullført(tidspunkt, tidspunkt, "maker", 200),
                overstyring = Overstyring("maker", tidspunkt, "kritisk behandling"),
            ).vurderBeslutning(tidspunkt),
        )
        assertEquals(
            LagretBestilling.Beslutningsvurdering.Utløpt,
            bestilling(utløperAt = tidspunkt.minus(Duration.ofMinutes(1))).vurderBeslutning(tidspunkt),
        )
        assertEquals(
            LagretBestilling.Beslutningsvurdering.UtførelsePågår,
            bestilling(
                status = LagretBestilling.Bestillingsstatus.NY,
                utførelse = Utførelse.Kjører(tidspunkt, "maker"),
                overstyring = Overstyring("maker", tidspunkt, "kritisk behandling"),
            ).vurderBeslutning(tidspunkt),
        )
        assertEquals(
            LagretBestilling.Beslutningsvurdering.IkkeKlar(LagretBestilling.Tilstand.KlarForUtførelse),
            bestilling(status = LagretBestilling.Bestillingsstatus.GODKJENT).vurderBeslutning(tidspunkt),
        )
    }

    @Test
    fun `fersk kjørende bestilling kan ikke avstemmes før avstemmingsmarginen har passert`() {
        val waiting = bestilling()
        assertEquals(LagretBestilling.Overstyringsvurdering.Klar, waiting.vurderOverstyring())
        assertEquals(
            setOf(
                LagretBestilling.TillattHandling.GODKJENN,
                LagretBestilling.TillattHandling.AVVIS,
                LagretBestilling.TillattHandling.OVERSTYR,
            ),
            waiting.tillatteHandlinger(tidspunkt),
        )

        val running = bestilling(
            status = LagretBestilling.Bestillingsstatus.GODKJENT,
            utførelse = Utførelse.Kjører(tidspunkt, "executor"),
        )
        val førMargin = tidspunkt.plus(LagretBestilling.AVSTEMMINGSMARGIN).minusSeconds(1)
        assertEquals(false, running.kanAvstemmes(førMargin))
        assertEquals(emptySet(), running.tillatteHandlinger(førMargin))

        val vedMargin = tidspunkt.plus(LagretBestilling.AVSTEMMINGSMARGIN)
        assertEquals(true, running.kanAvstemmes(vedMargin))
        assertEquals(setOf(LagretBestilling.TillattHandling.AVSTEM), running.tillatteHandlinger(vedMargin))
    }

    @Test
    fun `avstemt hasteutførelse kan startes på nytt med opprinnelig overstyring`() {
        val overrideRetry = bestilling(
            status = LagretBestilling.Bestillingsstatus.NY,
            overstyring = Overstyring("maker", tidspunkt, "kritisk behandling"),
        )
        assertEquals(LagretBestilling.Overstyringsvurdering.Klar, overrideRetry.vurderOverstyring())
        assertEquals(setOf(LagretBestilling.TillattHandling.OVERSTYR), overrideRetry.tillatteHandlinger(tidspunkt))
    }

    @Test
    fun `ny bestilling med fullført utførelse uten overstyring får ugyldig tilstand`() {
        val tilstand = bestilling(
            status = LagretBestilling.Bestillingsstatus.NY,
            utførelse = Utførelse.Fullført(tidspunkt, tidspunkt, "executor", 200),
        ).tilstand

        assertEquals(
            LagretBestilling.Tilstand.Ugyldig(
                bestillingsstatus = LagretBestilling.Bestillingsstatus.NY,
                utførelsesstatus = LagretBestilling.Utførelsesstatus.FULLFORT,
                harOverstyring = false,
            ),
            tilstand,
        )
    }

    @Test
    fun `lagret POPP-kall normaliserer metoden og dekoder body uten å endre stien`() {
        val skrivekallJson = SkrivekallJson(JsonMapper.builder().build())
        val lagret = skrivekallJson.les("""{"target":"POPP","method":"put","path":"/behandling/42","bodyBase64":"e30="}""")

        assertNotNull(lagret)
        val validert = lagret.validert
        assertEquals(Mottaker.POPP, validert.mottaker)
        assertEquals("PUT", validert.method.name())
        assertEquals("/behandling/42", validert.path.value)
        assertEquals("{}", validert.body.asByteArray()?.toString(Charsets.UTF_8))
    }

    @Test
    fun `lagret POPP-kall avvises ved ukjent metode manglende ledende skråstrek eller ugyldig Base64`() {
        val skrivekallJson = SkrivekallJson(JsonMapper.builder().build())
        assertFailsWith<IllegalArgumentException> { skrivekallJson.les("""{"target":"POPP","method":"PATCHX","path":"/ok"}""") }
        assertFailsWith<IllegalArgumentException> { skrivekallJson.les("""{"target":"POPP","method":"POST","path":"relative"}""") }
        assertFailsWith<IllegalArgumentException> { skrivekallJson.les("""{"target":"POPP","method":"POST","path":"/ok","bodyBase64":"not-base64"}""") }
    }

    @Test
    fun `avvisningshendelse kan ikke opprettes uten begrunnelse`() {
        assertFailsWith<IllegalArgumentException> {
            Bestillingslogg(
                id = 1L,
                bestillingId = 1L,
                aktør = Navident.fra("checker"),
                hendelse = Bestillingshendelse.AVVIST,
                detaljer = null,
                bestillingsdigest = digest(),
                opprettetAt = tidspunkt,
            )
        }
    }

    private fun bestilling(
        status: LagretBestilling.Bestillingsstatus = LagretBestilling.Bestillingsstatus.NY,
        utførelse: Utførelse = Utførelse.IkkeStartet,
        overstyring: Overstyring? = null,
        utløperAt: Instant = tidspunkt.plus(Duration.ofDays(30)),
    ) = lagretTestbestilling(
        opphav = Opphav(Miljø.Q2, KlientId(java.util.UUID.randomUUID())),
        forløp = Bestillingsforløp.fraLagret(status, overstyring),
        opprettelse = Opprettelse("maker", tidspunkt),
        utløperAt = utløperAt,
        kall = testkall(),
        utførelse = utførelse,
    )

    @Test
    fun `bestillingens digest endres når skrivekallet får et annet mål eller miljø`() {
        val kall = testkall()
        val digestQ2 = BestillingDigest.beregn(Miljø.Q2, kall)
        val annetMål = testkall(kall.json.replace("\"POPP\"", "\"OMSORG_BESTEM\""))

        assertNotEquals(digestQ2, BestillingDigest.beregn(Miljø.Q2, annetMål))
        assertNotEquals(digestQ2, BestillingDigest.beregn(Miljø.Q1, kall))
    }

    private fun digest() = bestilling().bestillingsdigest
}
