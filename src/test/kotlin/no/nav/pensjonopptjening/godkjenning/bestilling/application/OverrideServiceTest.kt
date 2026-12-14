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
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Hasteoverstyrt
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Overstyring
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BeslutningRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.RevisjonsloggRepository
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionStatus
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertIs
import kotlin.test.assertEquals

class OverrideServiceTest {
    private val repository = mockk<BestillingRepository>()
    private val miljøbestillinger = mockk<BestillingRepository.Miljøavgrenset>()
    private val decisions = mockk<BeslutningRepository>(relaxed = true)
    private val logs = mockk<RevisjonsloggRepository>(relaxed = true)
    private val utfører = mockk<Bestillingsutfører>()
    private val transactionManager = mockk<PlatformTransactionManager>(relaxed = true)
    private val transactionStatus = mockk<TransactionStatus>(relaxed = true)
    private val clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)
    private val id = 1L
    private val bestilling = eligible()
    private lateinit var overstyr: Overstyr

    @BeforeEach
    fun setUp() {
        every { repository.avgrensTilMiljø(Miljø.Q2) } returns miljøbestillinger
        every { transactionManager.getTransaction(any()) } returns transactionStatus
        every { miljøbestillinger.findById(id) } returns bestilling
        overstyr = Overstyr(repository, decisions, logs, utfører, transactionManager, clock)
    }

    @Test
    fun `godkjenningspliktig POPP-kall kan hasteutføres én gang og venter deretter på ettergodkjenning`() {
        val calls = AtomicInteger()
        every { miljøbestillinger.markerOverride(any(), any(), any(), any()) } returns 1
        every { miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), any(), any(), any()) } returns 1
        every { utfører.utfør(any()) } answers { calls.incrementAndGet(); Utførelsesresultat.Fullført(200) }

        val resultat = assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(overstyr.utfør(testkaller("maker"), id, "reason"))
        assertEquals(LagretBestilling.Tilstand.VenterPåEttergodkjenning, resultat.data.tilstand)
        assertEquals(1, calls.get())
    }

    @Test
    fun `overstyring som kjører eller har et registrert resultat gjør ikke et nytt eksternt kall`() {
        val calls = AtomicInteger()
        every { miljøbestillinger.markerOverride(any(), any(), any(), any()) } returns 0
        every { utfører.utfør(any()) } answers { calls.incrementAndGet(); Utførelsesresultat.Fullført() }
        for (status in listOf(LagretBestilling.Utførelsesstatus.KJORER, LagretBestilling.Utførelsesstatus.FULLFORT, LagretBestilling.Utførelsesstatus.FEILET)) {
            every { miljøbestillinger.findById(id) } returns bestilling
                .medForløp(Hasteoverstyrt(Overstyring("maker", clock.instant(), "reason")))
                .medUtførelse(Utførelse.from(
                    status = status,
                    startetAt = clock.instant(),
                    avsluttetAt = clock.instant().takeIf { status != LagretBestilling.Utførelsesstatus.KJORER },
                    utførtAv = "maker",
                    httpStatus = null,
                    feil = "testfeil".takeIf { status == LagretBestilling.Utførelsesstatus.FEILET },
                ))
            assertIs<GodkjenningsResultat.UgyldigTilstand>(overstyr.utfør(testkaller("maker"), id, "retry"))
        }
        assertEquals(0, calls.get())
    }

    @Test
    fun `overstyring uten utførelsesrett avvises uten eksternt kall`() {
        val calls = AtomicInteger()
        every { miljøbestillinger.markerOverride(any(), any(), any(), any()) } returns 0
        every { utfører.utfør(any()) } answers { calls.incrementAndGet(); Utførelsesresultat.Fullført() }

        assertIs<GodkjenningsResultat.UgyldigTilstand>(overstyr.utfør(testkaller("maker"), id, "reason"))
        assertEquals(0, calls.get())
    }

    @Test
    fun `overstyring som ikke får lagret utfallet avvises uten nytt kall eller logg om fullføring`() {
        val calls = AtomicInteger()
        every { miljøbestillinger.markerOverride(any(), any(), any(), any()) } returns 1
        every { miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), any(), any(), any()) } returns 0
        every { utfører.utfør(any()) } answers { calls.incrementAndGet(); Utførelsesresultat.Fullført(200) }

        assertIs<GodkjenningsResultat.UgyldigTilstand>(overstyr.utfør(testkaller("maker"), id, "reason"))
        assertEquals(1, calls.get())
        verify(exactly = 0) { logs.opprettLogg(match { it.action == no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonshendelse.UTFORELSE_FULLFORT }) }
    }

    private fun eligible() = lagretTestbestilling(
        opphav = Opphav(Miljø.Q2, KlientId(java.util.UUID.randomUUID())),
        id = id,
        opprettelse = Opprettelse("maker", clock.instant()), utløperAt = clock.instant().plusSeconds(3600),
        kall = testkall("""{"target":"POPP","method":"PUT","path":"/behandling/42/prosesser-behandling-na"}"""),
    )
}

class GodkjennClaimServiceTest {
    private val repository = mockk<BestillingRepository>()
    private val decisions = mockk<BeslutningRepository>(relaxed = true)
    private val logs = mockk<RevisjonsloggRepository>(relaxed = true)
    private val clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)
    private val id = 2L

    @Test
    fun `godkjenning fra en annen bruker lagrer godkjent status beslutning og revisjonslogg`() {
        val b = lagretTestbestilling(opphav = Opphav(Miljø.Q2, KlientId(UUID.randomUUID())), id = id,
            opprettelse = Opprettelse("maker", clock.instant()), utløperAt = clock.instant().plusSeconds(3600), kall = testkall())
        val miljøbestillinger = mockk<BestillingRepository.Miljøavgrenset>()
        every { repository.avgrensTilMiljø(Miljø.Q2) } returns miljøbestillinger
        every { miljøbestillinger.findById(id) } returns b
        every { miljøbestillinger.endreStatusHvisUendret(b, LagretBestilling.Bestillingsstatus.GODKJENT, "checker", any()) } returns true
        val service = Godkjenn(repository, decisions, logs, clock)

        val resultat = assertIs<GodkjenningsResultat.Ok<Pair<LagretBestilling, Instant>>>(service.utfør(testkaller("checker"), id))
        assertEquals(LagretBestilling.Bestillingsstatus.GODKJENT, resultat.data.first.status)
        assertEquals(Utførelse.IkkeStartet, resultat.data.first.utførelse)
        verify(exactly = 1) { miljøbestillinger.endreStatusHvisUendret(b, LagretBestilling.Bestillingsstatus.GODKJENT, "checker", any()) }
        verify(exactly = 1) { decisions.opprettBeslutning(any()) }
        verify(exactly = 1) { logs.opprettLogg(any()) }
    }
}
