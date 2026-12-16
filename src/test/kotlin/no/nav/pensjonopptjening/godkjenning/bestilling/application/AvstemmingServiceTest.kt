package no.nav.pensjonopptjening.godkjenning.bestilling.application

import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertIs
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Avstemmingsutfall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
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
import org.springframework.transaction.support.TransactionOperations

class AvstemmingServiceTest {
    private val repository = mock<BestillingRepository>()
    private val miljøbestillinger = mock<BestillingRepository.Miljøavgrenset>()
    private val logs = mock<BestillingsloggRepository>()
    private val tidspunkt = Instant.parse("2026-01-01T00:05:00Z")
    private val clock = Clock.fixed(tidspunkt, ZoneOffset.UTC)
    private val id = 1L
    private val bestilling = lagretTestbestilling(
        id = id,
        opphav = Opphav(Miljø.Q2, KlientId(UUID.randomUUID())),
        kall = testkall(),
        forløp = Ordinær(Ordinær.Beslutning.Godkjent),
        opprettelse = Opprettelse("maker", Instant.parse("2025-12-31T00:00:00Z")),
        utløperAt = Instant.parse("2026-01-30T00:00:00Z"),
        utførelse = Utførelse.Kjører(
            startetAt = tidspunkt.minus(LagretBestilling.AVSTEMMINGSMARGIN),
            utførtAv = "executor",
        ),
    )
    private lateinit var avstemming: Avstemming

    @BeforeEach
    fun setup() {
        whenever(repository.avgrensTilMiljø(Miljø.Q2)) doReturn miljøbestillinger
        avstemming = Avstemming(repository, logs, TransactionOperations.withoutTransaction(), clock)
    }

    @Test
    fun `avstemming fra feil status gir ingen sideeffekt`() {
        whenever(miljøbestillinger.findById(id)) doReturn bestilling.medUtførelse(
            Utførelse.Feilet(
                startetAt = Instant.parse("2025-12-31T23:00:00Z"),
                feiletAt = Instant.parse("2026-01-01T00:00:00Z"),
                utførtAv = "executor",
                httpStatus = 500,
                feil = "feil",
            ),
        )

        assertIs<GodkjenningsResultat.UgyldigTilstand>(
            avstemming.avstem(testkaller("checker"), id, Avstemmingsutfall.BEKREFTET_UTFORT, "grunn"),
        )
        verify(miljøbestillinger, times(0)).avstem(any(), any(), any(), any(), any())
        verify(logs, times(0)).opprettLogg(any(), any(), any(), any(), any(), anyOrNull())
    }

    @Test
    fun `avstemming av fersk kjøring innenfor sikkerhetsmarginen avvises uten sideeffekt`() {
        whenever(miljøbestillinger.findById(id)) doReturn bestilling.medUtførelse(
            Utførelse.Kjører(tidspunkt.minusSeconds(30), "executor"),
        )

        assertIs<GodkjenningsResultat.UgyldigTilstand>(
            avstemming.avstem(testkaller("checker"), id, Avstemmingsutfall.BEKREFTET_UTFORT, "grunn"),
        )
        verify(miljøbestillinger, times(0)).avstem(any(), any(), any(), any(), any())
        verify(logs, times(0)).opprettLogg(any(), any(), any(), any(), any(), anyOrNull())
    }
}
