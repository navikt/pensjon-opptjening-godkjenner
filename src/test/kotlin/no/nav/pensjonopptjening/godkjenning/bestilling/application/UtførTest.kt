package no.nav.pensjonopptjening.godkjenning.bestilling.application

import no.nav.pensjonopptjening.godkjenning.bestilling.testkaller

import no.nav.pensjonopptjening.godkjenning.bestilling.lagretTestbestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.testkall

import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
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
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretSkrivekall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BeslutningRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.RevisjonsloggRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionStatus

class UtførTest {
    private val repository = mockk<BestillingRepository>()
    private val miljøbestillinger = mockk<BestillingRepository.Miljøavgrenset>()
    private val decisions = mockk<BeslutningRepository>()
    private val logs = mockk<RevisjonsloggRepository>(relaxed = true)
    private val utfører = mockk<Bestillingsutfører>()
    private val transactionManager = mockk<PlatformTransactionManager>(relaxed = true)
    private val transactionStatus = mockk<TransactionStatus>(relaxed = true)
    private val clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)
    private val id = 1L
    private val bestilling = lagretTestbestilling(
        opphav = Opphav(Miljø.Q2, KlientId(java.util.UUID.randomUUID())),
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
        every { transactionManager.getTransaction(any()) } returns transactionStatus
        every { miljøbestillinger.findById(id) } returns bestilling
        every { decisions.sisteGodkjentTidspunkt(id, any()) } returns clock.instant().minus(Duration.ofDays(1))
        utfør = Utfør(repository, decisions, logs, utfører, transactionManager, clock)
    }

    @Test
    fun `bestilleren får utførelsesrett og registreres som utfører`() {
        every { miljøbestillinger.claimUtførelse(id, "bestiller", any(), any()) } returns 1
        every { miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), any(), any(), any()) } returns 1
        every { utfører.utfør(match { it.aktør.value == "bestiller" }) } returns Utførelsesresultat.Fullført(200)

        val resultat = assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(utfør.utfør(testkaller("bestiller"), id))

        assertEquals("bestiller", (resultat.data.utførelse as? Utførelse.Fullført)?.utfører?.value)
        assertEquals(LagretBestilling.Utførelsesstatus.FULLFORT, resultat.data.utførelse.status)
        verify(exactly = 1) { utfører.utfør(match { it.aktør.value == "bestiller" }) }
    }

    @Test
    fun `uventet feil etter registrert utførelsesstart lagrer ikke et terminalt utfall`() {
        every { miljøbestillinger.claimUtførelse(id, "bestiller", any(), any()) } returns 1
        every { utfører.utfør(any()) } throws IllegalStateException("Uventet feil")

        assertFailsWith<IllegalStateException> { utfør.utfør(testkaller("bestiller"), id) }

        verify(exactly = 1) { transactionManager.commit(transactionStatus) }
        verify(exactly = 1) { logs.opprettLogg(match { it.action == Revisjonshendelse.UTFORELSE_STARTET }) }
        verify(exactly = 0) { miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `annen bruker enn bestilleren kan ikke utføre godkjent bestilling`() {
        every { decisions.sisteGodkjentTidspunkt(id, any()) } returns clock.instant().minus(Duration.ofDays(31))

        assertIs<GodkjenningsResultat.UgyldigTilstand>(utfør.utfør(testkaller("annen"), id))

        verify(exactly = 0) { miljøbestillinger.markerUtløpt(any(), any(), any()) }
        verify(exactly = 0) { miljøbestillinger.claimUtførelse(any(), any(), any(), any()) }
        verify(exactly = 0) { utfører.utfør(any()) }
        verify(exactly = 0) { logs.opprettLogg(any()) }
    }

    @Test
    fun `bestilleren gjenkjennes uavhengig av store og små bokstaver`() {
        every { miljøbestillinger.claimUtførelse(id, "BESTILLER", any(), any()) } returns 1
        every { miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), any(), any(), any()) } returns 1
        every { utfører.utfør(match { it.aktør.value == "BESTILLER" }) } returns Utførelsesresultat.Fullført(200)

        assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(utfør.utfør(testkaller("BESTILLER"), id))

        verify(exactly = 1) { utfører.utfør(match { it.aktør.value == "BESTILLER" }) }
    }

    @Test
    fun `bestilling uten utførelsesrett gjør ikke eksternt kall`() {
        every { miljøbestillinger.claimUtførelse(id, "bestiller", any(), any()) } returns 0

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
        every { miljøbestillinger.claimUtførelse(id, "bestiller", any(), any()) } returns 1
        every { miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), any(), any(), any()) } returns 1
        every { decisions.sisteGodkjentTidspunkt(id, any()) } returns clock.instant().minus(Duration.ofDays(29))
        every { utfører.utfør(match { it.aktør.value == "bestiller" }) } returns Utførelsesresultat.Fullført(200)

        assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(utfør.utfør(testkaller("bestiller"), id))

        verify(exactly = 1) { miljøbestillinger.claimUtførelse(id, "bestiller", any(), any()) }
        verify(exactly = 1) { utfører.utfør(match { it.aktør.value == "bestiller" }) }
    }

    @Test
    fun `godkjent bestilling utløper etter 30 dager`() {
        every { decisions.sisteGodkjentTidspunkt(id, any()) } returns clock.instant().minus(Duration.ofDays(30))
        every { miljøbestillinger.markerUtløpt(id, "bestiller", any()) } returns 1

        assertIs<GodkjenningsResultat.Utløpt>(utfør.utfør(testkaller("bestiller"), id))

        verify(exactly = 1) { miljøbestillinger.markerUtløpt(id, "bestiller", any()) }
        verify(exactly = 0) { miljøbestillinger.claimUtførelse(any(), any(), any(), any()) }
        verify(exactly = 0) { utfører.utfør(any()) }
        verify(exactly = 1) {
            logs.opprettLogg(match { it.action == Revisjonshendelse.EXPIRED })
        }
    }

    @Test
    fun `bestilling med godkjent status men uten godkjenningsbeslutning utløper uten utførelse`() {
        every { decisions.sisteGodkjentTidspunkt(id, any()) } returns null
        every { miljøbestillinger.markerUtløpt(id, "bestiller", any()) } returns 1

        assertIs<GodkjenningsResultat.Utløpt>(utfør.utfør(testkaller("bestiller"), id))

        verify(exactly = 0) { miljøbestillinger.claimUtførelse(any(), any(), any(), any()) }
        verify(exactly = 0) { utfører.utfør(any()) }
    }
}
