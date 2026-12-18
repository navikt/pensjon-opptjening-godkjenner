package no.nav.pensjonopptjening.godkjenning.bestilling.application

import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertIs
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Hasteoverstyrt
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Overstyring
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.lagretTestbestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingsloggRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.testkall
import no.nav.pensjonopptjening.godkjenning.bestilling.testkaller
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.transaction.support.TransactionOperations

class OverrideServiceTest {
    private val repository = mock<BestillingRepository>()
    private val miljøbestillinger = mock<BestillingRepository.Miljøavgrenset>()
    private val logs = mock<BestillingsloggRepository>()
    private val utfører = mock<Bestillingsutfører>()
    private val clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)
    private val id = 1L
    private val bestilling = eligible()
    private lateinit var overstyr: Overstyr

    @BeforeEach
    fun setUp() {
        whenever(repository.avgrensTilMiljø(Miljø.Q2)) doReturn miljøbestillinger
        whenever(miljøbestillinger.findById(id)) doReturn bestilling
        overstyr = Overstyr(repository, logs, utfører, TransactionOperations.withoutTransaction(), clock)
    }

    @Test
    fun `godkjenningspliktig POPP-kall kan hasteutføres én gang og venter deretter på ettergodkjenning`() {
        val calls = AtomicInteger()
        whenever(miljøbestillinger.markerOverstyring(any(), any())) doReturn true
        whenever(miljøbestillinger.registrerUtførelsesresultat(any(), any())) doReturn true
        whenever(utfører.utfør(any())) doAnswer { calls.incrementAndGet(); Utførelsesresultat.Fullført(200) }

        val resultat = assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(overstyr.utfør(testkaller("maker"), id, "reason"))
        assertEquals(LagretBestilling.Tilstand.VenterPåEttergodkjenning, resultat.data.tilstand)
        assertEquals(1, calls.get())
    }

    @Test
    fun `overstyring som kjører eller har et registrert resultat gjør ikke et nytt eksternt kall`() {
        val calls = AtomicInteger()
        whenever(miljøbestillinger.markerOverstyring(any(), any())) doReturn false
        whenever(utfører.utfør(any())) doAnswer { calls.incrementAndGet(); Utførelsesresultat.Fullført() }
        for (status in listOf(LagretBestilling.Utførelsesstatus.KJORER, LagretBestilling.Utførelsesstatus.FULLFORT, LagretBestilling.Utførelsesstatus.FEILET)) {
            whenever(miljøbestillinger.findById(id)) doReturn bestilling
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
        whenever(miljøbestillinger.markerOverstyring(any(), any())) doReturn false
        whenever(utfører.utfør(any())) doAnswer { calls.incrementAndGet(); Utførelsesresultat.Fullført() }

        assertIs<GodkjenningsResultat.UgyldigTilstand>(overstyr.utfør(testkaller("maker"), id, "reason"))
        assertEquals(0, calls.get())
    }

    @Test
    fun `overstyring som ikke får lagret utfallet avvises uten nytt kall eller logg om fullføring`() {
        val calls = AtomicInteger()
        whenever(miljøbestillinger.markerOverstyring(any(), any())) doReturn true
        whenever(miljøbestillinger.registrerUtførelsesresultat(any(), any())) doReturn false
        whenever(utfører.utfør(any())) doAnswer { calls.incrementAndGet(); Utførelsesresultat.Fullført(200) }

        assertIs<GodkjenningsResultat.UgyldigTilstand>(overstyr.utfør(testkaller("maker"), id, "reason"))
        assertEquals(1, calls.get())
        verify(logs, times(0)).opprett(argThat { hendelse == Bestillingshendelse.UTFORELSE_FULLFORT })
    }

    private fun eligible() = lagretTestbestilling(
        opphav = Opphav(Miljø.Q2, KlientId(UUID.randomUUID())),
        id = id,
        opprettelse = Opprettelse("maker", clock.instant()), utløperAt = clock.instant().plusSeconds(3600),
        kall = testkall("""{"target":"POPP","method":"PUT","path":"/behandling/42/prosesser-behandling-na"}"""),
    )
}

class GodkjennClaimServiceTest {
    private val repository = mock<BestillingRepository>()
    private val logs = mock<BestillingsloggRepository>()
    private val clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)
    private val id = 2L

    @Test
    fun `godkjenning fra en annen bruker lagrer godkjent status og bestillingslogg`() {
        val b = lagretTestbestilling(opphav = Opphav(Miljø.Q2, KlientId(UUID.randomUUID())), id = id,
            opprettelse = Opprettelse("maker", clock.instant()), utløperAt = clock.instant().plusSeconds(3600), kall = testkall())
        val miljøbestillinger = mock<BestillingRepository.Miljøavgrenset>()
        whenever(repository.avgrensTilMiljø(Miljø.Q2)) doReturn miljøbestillinger
        whenever(miljøbestillinger.findById(id)) doReturn b
        whenever(miljøbestillinger.endreStatusHvisUendret(eq(b), eq(LagretBestilling.Bestillingsstatus.GODKJENT), eq(Navident.fra("checker")), any())) doReturn true
        val service = Godkjenn(repository, logs, TransactionOperations.withoutTransaction(), clock)

        val resultat = assertIs<GodkjenningsResultat.Ok<Pair<LagretBestilling, Instant>>>(service.utfør(testkaller("checker"), id))
        assertEquals(LagretBestilling.Bestillingsstatus.GODKJENT, resultat.data.first.status)
        assertEquals(Utførelse.IkkeStartet, resultat.data.first.utførelse)
        verify(miljøbestillinger, times(1)).endreStatusHvisUendret(eq(b), eq(LagretBestilling.Bestillingsstatus.GODKJENT), eq(Navident.fra("checker")), any())
        verify(logs, times(1)).opprett(
            argThat {
                bestillingId == id && hendelse == Bestillingshendelse.GODKJENT && bestillingsdigest == b.bestillingsdigest && detaljer == null
            },
        )
    }
}
