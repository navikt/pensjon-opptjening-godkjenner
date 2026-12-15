package no.nav.pensjonopptjening.godkjenning.bestilling.application

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.lagretTestbestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingsloggRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.testkall
import no.nav.pensjonopptjening.godkjenning.bestilling.testkaller
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionOperations

class UtførTest {
    private val repository = mockk<BestillingRepository>()
    private val miljøbestillinger = mockk<BestillingRepository.Miljøavgrenset>()
    private val logs = mockk<BestillingsloggRepository>(relaxed = true)
    private val utfører = mockk<Bestillingsutfører>()
    private val clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)
    private val id = 1L
    private val bestilling = lagretTestbestilling(
        opphav = Opphav(Miljø.Q2, KlientId(UUID.randomUUID())),
        id = id,
        forløp = Ordinær(Ordinær.Beslutning.Godkjent),
        opprettelse = Opprettelse("bestiller", clock.instant()),
        utløperAt = clock.instant().plusSeconds(3600),
        kall = testkall(),
    )
    private lateinit var utfør: Utfør

    @BeforeEach
    fun setup() {
        every { repository.avgrensTilMiljø(Miljø.Q2) } returns miljøbestillinger
        every { miljøbestillinger.findById(id) } returns bestilling
        every { logs.sisteGodkjentTidspunkt(id, any()) } returns clock.instant().minus(Duration.ofDays(1))
        utfør = Utfør(repository, logs, utfører, TransactionOperations.withoutTransaction(), clock)
    }

    @Test
    fun `bestilleren får utførelsesrett og registreres som utfører`() {
        every { miljøbestillinger.claimUtførelse(id, "bestiller", any(), any()) } returns true
        every { miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), any(), any(), any()) } returns true
        every { utfører.utfør(match { it.aktør.value == "bestiller" }) } returns Utførelsesresultat.Fullført(200)

        val resultat = assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(utfør.utfør(testkaller("bestiller"), id))

        assertEquals("bestiller", (resultat.data.utførelse as? Utførelse.Fullført)?.utfører?.value)
        assertEquals(LagretBestilling.Utførelsesstatus.FULLFORT, resultat.data.utførelse.status)
        verify(exactly = 1) { utfører.utfør(match { it.aktør.value == "bestiller" }) }
    }

    @Test
    fun `uventet feil etter registrert utførelsesstart lagrer ikke et terminalt utfall`() {
        var aktivTransaksjon = false
        var fullførteTransaksjoner = 0
        var utførerKaltUtenforTransaksjon = false
        val sporetTransaksjon = object : TransactionOperations {
            override fun <T : Any?> execute(action: TransactionCallback<T>): T {
                aktivTransaksjon = true
                return try {
                    action.doInTransaction(SimpleTransactionStatus()).also { fullførteTransaksjoner++ }
                } finally {
                    aktivTransaksjon = false
                }
            }
        }
        val utførMedSporetTransaksjon = Utfør(repository, logs, utfører, sporetTransaksjon, clock)
        every { miljøbestillinger.claimUtførelse(id, "bestiller", any(), any()) } returns true
        every { utfører.utfør(any()) } answers {
            utførerKaltUtenforTransaksjon = !aktivTransaksjon
            throw IllegalStateException("Uventet feil")
        }

        assertFailsWith<IllegalStateException> { utførMedSporetTransaksjon.utfør(testkaller("bestiller"), id) }

        assertEquals(1, fullførteTransaksjoner)
        assertTrue(utførerKaltUtenforTransaksjon)
        verify(exactly = 1) { logs.opprettLogg(any(), any(), Bestillingshendelse.UTFORELSE_STARTET, any(), any(), any()) }
        verify(exactly = 0) { miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `annen bruker enn bestilleren kan ikke utføre godkjent bestilling`() {
        every { logs.sisteGodkjentTidspunkt(id, any()) } returns clock.instant().minus(Duration.ofDays(31))

        assertIs<GodkjenningsResultat.UgyldigTilstand>(utfør.utfør(testkaller("annen"), id))

        verify(exactly = 0) { miljøbestillinger.markerUtløpt(any(), any(), any()) }
        verify(exactly = 0) { miljøbestillinger.claimUtførelse(any(), any(), any(), any()) }
        verify(exactly = 0) { utfører.utfør(any()) }
        verify(exactly = 0) { logs.opprettLogg(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `bestilleren gjenkjennes uavhengig av store og små bokstaver`() {
        every { miljøbestillinger.claimUtførelse(id, "BESTILLER", any(), any()) } returns true
        every { miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), any(), any(), any()) } returns true
        every { utfører.utfør(match { it.aktør.value == "BESTILLER" }) } returns Utførelsesresultat.Fullført(200)

        assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(utfør.utfør(testkaller("BESTILLER"), id))

        verify(exactly = 1) { utfører.utfør(match { it.aktør.value == "BESTILLER" }) }
    }

    @Test
    fun `bestilling uten utførelsesrett gjør ikke eksternt kall`() {
        every { miljøbestillinger.claimUtførelse(id, "bestiller", any(), any()) } returns false

        assertIs<GodkjenningsResultat.UgyldigTilstand>(utfør.utfør(testkaller("bestiller"), id))

        verify(exactly = 0) { utfører.utfør(any()) }
    }

    @Test
    fun `ikke godkjent bestilling utføres ikke`() {
        every { miljøbestillinger.findById(id) } returns bestilling.medForløp(Ordinær())

        assertIs<GodkjenningsResultat.UgyldigTilstand>(utfør.utfør(testkaller("bestiller"), id))

        verify(exactly = 0) { miljøbestillinger.claimUtførelse(any(), any(), any(), any()) }
        verify(exactly = 0) { utfører.utfør(any()) }
    }

    @Test
    fun `ugyldig kombinert tilstand utføres ikke`() {
        every {
            miljøbestillinger.findById(id)
        } returns bestilling.medForløp(Ordinær()).medUtførelse(
            Utførelse.Fullført(
                startetAt = clock.instant(),
                fullførtAt = clock.instant(),
                utførtAv = "bestiller",
                httpStatus = 200,
            ),
        )

        assertIs<GodkjenningsResultat.UgyldigTilstand>(utfør.utfør(testkaller("bestiller"), id))

        verify(exactly = 0) { miljøbestillinger.claimUtførelse(any(), any(), any(), any()) }
        verify(exactly = 0) { utfører.utfør(any()) }
    }

    @Test
    fun `godkjent bestilling kan utføres innen 30 dager`() {
        every { miljøbestillinger.claimUtførelse(id, "bestiller", any(), any()) } returns true
        every { miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), any(), any(), any()) } returns true
        every { logs.sisteGodkjentTidspunkt(id, any()) } returns clock.instant().minus(Duration.ofDays(29))
        every { utfører.utfør(match { it.aktør.value == "bestiller" }) } returns Utførelsesresultat.Fullført(200)

        assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(utfør.utfør(testkaller("bestiller"), id))

        verify(exactly = 1) { miljøbestillinger.claimUtførelse(id, "bestiller", any(), any()) }
        verify(exactly = 1) { utfører.utfør(match { it.aktør.value == "bestiller" }) }
    }

    @Test
    fun `godkjent bestilling utløper etter 30 dager`() {
        every { logs.sisteGodkjentTidspunkt(id, any()) } returns clock.instant().minus(Duration.ofDays(30))
        every { miljøbestillinger.markerUtløpt(id, "bestiller", any()) } returns true

        assertIs<GodkjenningsResultat.Utløpt>(utfør.utfør(testkaller("bestiller"), id))

        verify(exactly = 1) { miljøbestillinger.markerUtløpt(id, "bestiller", any()) }
        verify(exactly = 0) { miljøbestillinger.claimUtførelse(any(), any(), any(), any()) }
        verify(exactly = 0) { utfører.utfør(any()) }
        verify(exactly = 1) {
            logs.opprettLogg(any(), any(), Bestillingshendelse.EXPIRED, any(), any(), any())
        }
    }

    @Test
    fun `bestilling med godkjent status men uten godkjenningsbeslutning utløper uten utførelse`() {
        every { logs.sisteGodkjentTidspunkt(id, any()) } returns null
        every { miljøbestillinger.markerUtløpt(id, "bestiller", any()) } returns true

        assertIs<GodkjenningsResultat.Utløpt>(utfør.utfør(testkaller("bestiller"), id))

        verify(exactly = 0) { miljøbestillinger.claimUtførelse(any(), any(), any(), any()) }
        verify(exactly = 0) { utfører.utfør(any()) }
    }
}
