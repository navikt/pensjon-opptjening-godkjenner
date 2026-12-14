package no.nav.pensjonopptjening.godkjenning.bestilling.application

import no.nav.pensjonopptjening.godkjenning.bestilling.testkaller

import no.nav.pensjonopptjening.godkjenning.bestilling.lagretTestbestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.testkall

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertIs
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Avstemmingsutfall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingstilstandsregler
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp.Ordinær
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.RevisjonsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionStatus

class AvstemmingServiceTest {
    private val repository = mockk<BestillingRepository>()
    private val miljøbestillinger = mockk<BestillingRepository.Miljøavgrenset>()
    private val logs = mockk<RevisjonsloggRepository>(relaxed = true)
    private val transactionManager = mockk<PlatformTransactionManager>(relaxed = true)
    private val transactionStatus = mockk<TransactionStatus>(relaxed = true)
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
            startetAt = tidspunkt.minus(Bestillingstilstandsregler.AVSTEMMINGSMARGIN),
            utførtAv = "executor",
        ),
    )
    private lateinit var avstemming: Avstemming

    @BeforeEach
    fun setup() {
        every { repository.avgrensTilMiljø(Miljø.Q2) } returns miljøbestillinger
        every { transactionManager.getTransaction(any()) } returns transactionStatus
        avstemming = Avstemming(repository, logs, transactionManager, clock)
    }

    @Test
    fun `avstemming fra feil status gir ingen sideeffekt`() {
        every { miljøbestillinger.findById(id) } returns bestilling.medUtførelse(Utførelse.Feilet(
            startetAt = Instant.parse("2025-12-31T23:00:00Z"),
            feiletAt = Instant.parse("2026-01-01T00:00:00Z"),
            utførtAv = "executor",
            httpStatus = 500,
            feil = "feil",
        ))

        assertIs<GodkjenningsResultat.UgyldigTilstand>(
            avstemming.avstem(testkaller("checker"), id, Avstemmingsutfall.BEKREFTET_UTFORT, "grunn"),
        )
        verify(exactly = 0) { miljøbestillinger.avstem(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { logs.opprettLogg(any()) }
    }

    @Test
    fun `avstemming av fersk kjøring innenfor sikkerhetsmarginen avvises uten sideeffekt`() {
        every { miljøbestillinger.findById(id) } returns bestilling.medUtførelse(
            Utførelse.Kjører(tidspunkt.minusSeconds(30), "executor"),
        )

        assertIs<GodkjenningsResultat.UgyldigTilstand>(
            avstemming.avstem(testkaller("checker"), id, Avstemmingsutfall.BEKREFTET_UTFORT, "grunn"),
        )
        verify(exactly = 0) { miljøbestillinger.avstem(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { logs.opprettLogg(any()) }
    }
}
