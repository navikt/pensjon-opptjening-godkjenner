package no.nav.pensjonopptjening.godkjenning.bestilling.application

import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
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
    private val repository = mock<BestillingRepository>()
    private val miljøbestillinger = mock<BestillingRepository.Miljøavgrenset>()
    private val logs = mock<BestillingsloggRepository>()
    private val utfører = mock<Bestillingsutfører>()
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
        whenever(repository.avgrensTilMiljø(Miljø.Q2)) doReturn miljøbestillinger
        whenever(miljøbestillinger.findById(id)) doReturn bestilling
        whenever(logs.sisteGodkjentTidspunkt(eq(id), any())) doReturn clock.instant().minus(Duration.ofDays(1))
        utfør = Utfør(repository, logs, utfører, TransactionOperations.withoutTransaction(), clock)
    }

    @Test
    fun `bestilleren får utførelsesrett og registreres som utfører`() {
        whenever(miljøbestillinger.claimUtførelse(eq(id), eq("bestiller"), any(), any())) doReturn true
        whenever(miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), anyOrNull(), anyOrNull(), any())) doReturn true
        whenever(utfører.utfør(argThat { aktør.value == "bestiller" })) doReturn Utførelsesresultat.Fullført(200)

        val resultat = assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(utfør.utfør(testkaller("bestiller"), id))

        assertEquals("bestiller", (resultat.data.utførelse as? Utførelse.Fullført)?.utfører?.value)
        assertEquals(LagretBestilling.Utførelsesstatus.FULLFORT, resultat.data.utførelse.status)
        verify(utfører, times(1)).utfør(argThat { aktør.value == "bestiller" })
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
        whenever(miljøbestillinger.claimUtførelse(eq(id), eq("bestiller"), any(), any())) doReturn true
        whenever(utfører.utfør(any())) doAnswer {
            utførerKaltUtenforTransaksjon = !aktivTransaksjon
            throw IllegalStateException("Uventet feil")
        }

        assertFailsWith<IllegalStateException> { utførMedSporetTransaksjon.utfør(testkaller("bestiller"), id) }

        assertEquals(1, fullførteTransaksjoner)
        assertTrue(utførerKaltUtenforTransaksjon)
        verify(logs, times(1)).opprettLogg(any(), any(), eq(Bestillingshendelse.UTFORELSE_STARTET), any(), any(), anyOrNull())
        verify(miljøbestillinger, times(0)).endreUtførelsesstatus(any(), any(), any(), anyOrNull(), anyOrNull(), any())
    }

    @Test
    fun `annen bruker enn bestilleren kan ikke utføre godkjent bestilling`() {
        whenever(logs.sisteGodkjentTidspunkt(eq(id), any())) doReturn clock.instant().minus(Duration.ofDays(31))

        assertIs<GodkjenningsResultat.UgyldigTilstand>(utfør.utfør(testkaller("annen"), id))

        verify(miljøbestillinger, times(0)).markerUtløpt(any(), any(), any())
        verify(miljøbestillinger, times(0)).claimUtførelse(any(), any(), any(), any())
        verify(utfører, times(0)).utfør(any())
        verify(logs, times(0)).opprettLogg(any(), any(), any(), any(), any(), anyOrNull())
    }

    @Test
    fun `bestilleren gjenkjennes uavhengig av store og små bokstaver`() {
        whenever(miljøbestillinger.claimUtførelse(eq(id), eq("BESTILLER"), any(), any())) doReturn true
        whenever(miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), anyOrNull(), anyOrNull(), any())) doReturn true
        whenever(utfører.utfør(argThat { aktør.value == "BESTILLER" })) doReturn Utførelsesresultat.Fullført(200)

        assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(utfør.utfør(testkaller("BESTILLER"), id))

        verify(utfører, times(1)).utfør(argThat { aktør.value == "BESTILLER" })
    }

    @Test
    fun `bestilling uten utførelsesrett gjør ikke eksternt kall`() {
        whenever(miljøbestillinger.claimUtførelse(eq(id), eq("bestiller"), any(), any())) doReturn false

        assertIs<GodkjenningsResultat.UgyldigTilstand>(utfør.utfør(testkaller("bestiller"), id))

        verify(utfører, times(0)).utfør(any())
    }

    @Test
    fun `ikke godkjent bestilling utføres ikke`() {
        whenever(miljøbestillinger.findById(id)) doReturn bestilling.medForløp(Ordinær())

        assertIs<GodkjenningsResultat.UgyldigTilstand>(utfør.utfør(testkaller("bestiller"), id))

        verify(miljøbestillinger, times(0)).claimUtførelse(any(), any(), any(), any())
        verify(utfører, times(0)).utfør(any())
    }

    @Test
    fun `ugyldig kombinert tilstand utføres ikke`() {
        whenever(miljøbestillinger.findById(id)) doReturn bestilling.medForløp(Ordinær()).medUtførelse(
            Utførelse.Fullført(
                startetAt = clock.instant(),
                fullførtAt = clock.instant(),
                utførtAv = "bestiller",
                httpStatus = 200,
            ),
        )

        assertIs<GodkjenningsResultat.UgyldigTilstand>(utfør.utfør(testkaller("bestiller"), id))

        verify(miljøbestillinger, times(0)).claimUtførelse(any(), any(), any(), any())
        verify(utfører, times(0)).utfør(any())
    }

    @Test
    fun `godkjent bestilling kan utføres innen 30 dager`() {
        whenever(miljøbestillinger.claimUtførelse(eq(id), eq("bestiller"), any(), any())) doReturn true
        whenever(miljøbestillinger.endreUtførelsesstatus(any(), any(), any(), anyOrNull(), anyOrNull(), any())) doReturn true
        whenever(logs.sisteGodkjentTidspunkt(eq(id), any())) doReturn clock.instant().minus(Duration.ofDays(29))
        whenever(utfører.utfør(argThat { aktør.value == "bestiller" })) doReturn Utførelsesresultat.Fullført(200)

        assertIs<GodkjenningsResultat.Ok<LagretBestilling>>(utfør.utfør(testkaller("bestiller"), id))

        verify(miljøbestillinger, times(1)).claimUtførelse(eq(id), eq("bestiller"), any(), any())
        verify(utfører, times(1)).utfør(argThat { aktør.value == "bestiller" })
    }

    @Test
    fun `godkjent bestilling utløper etter 30 dager`() {
        whenever(logs.sisteGodkjentTidspunkt(eq(id), any())) doReturn clock.instant().minus(Duration.ofDays(30))
        whenever(miljøbestillinger.markerUtløpt(eq(id), eq("bestiller"), any())) doReturn true

        assertIs<GodkjenningsResultat.Utløpt>(utfør.utfør(testkaller("bestiller"), id))

        verify(miljøbestillinger, times(1)).markerUtløpt(eq(id), eq("bestiller"), any())
        verify(miljøbestillinger, times(0)).claimUtførelse(any(), any(), any(), any())
        verify(utfører, times(0)).utfør(any())
        verify(logs).opprettLogg(any(), any(), eq(Bestillingshendelse.EXPIRED), any(), any(), anyOrNull())
    }

    @Test
    fun `bestilling med godkjent status men uten godkjenningsbeslutning utløper uten utførelse`() {
        whenever(logs.sisteGodkjentTidspunkt(eq(id), any())) doReturn null
        whenever(miljøbestillinger.markerUtløpt(eq(id), eq("bestiller"), any())) doReturn true

        assertIs<GodkjenningsResultat.Utløpt>(utfør.utfør(testkaller("bestiller"), id))

        verify(miljøbestillinger, times(0)).claimUtførelse(any(), any(), any(), any())
        verify(utfører, times(0)).utfør(any())
    }
}
