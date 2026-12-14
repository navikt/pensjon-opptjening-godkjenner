package no.nav.pensjonopptjening.godkjenning.bestilling.application

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import java.time.Clock
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretSkrivekall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.shared.config.Tidsregler
import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller

class Bestill(
    private val bestillingRepository: BestillingRepository,
    private val tidsregler: Tidsregler,
    meterRegistry: MeterRegistry,
    private val clock: Clock,
) {
    private val log = AppLogger(Bestill::class)

    private val bestillingerCounter = Counter.builder("godkjenning_bestillinger_total")
        .description("Totalt antall bestillinger")
        .register(meterRegistry)

    fun opprett(kaller: Kaller, kall: LagretSkrivekall): LagretBestilling {
        val tidspunkt = clock.instant()
        val nyBestilling = NyBestilling(
            opphav = kaller.opphav,
            opprettelse = Opprettelse(av = kaller.actor.value, tidspunkt = tidspunkt),
            utløperAt = tidspunkt.plus(tidsregler.maksUtløp),
            kall = kall,
        )
        val bestilling = bestillingRepository.avgrensTilMiljø(kaller.opphav.miljø).opprett(nyBestilling)
        bestillingerCounter.increment()
        log.info("Ny bestilling opprettet, bestillingId=${bestilling.id}, mottaker=${kall.validert.mottaker}, miljo=${kaller.opphav.miljø}")
        return bestilling
    }
}
