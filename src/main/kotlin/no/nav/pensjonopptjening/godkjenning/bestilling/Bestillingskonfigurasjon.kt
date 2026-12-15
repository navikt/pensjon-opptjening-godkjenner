package no.nav.pensjonopptjening.godkjenning.bestilling

import io.micrometer.core.instrument.MeterRegistry
import java.time.Clock
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Avstemming
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Avvis
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Bestill
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Bestillingsoppslag
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Bestillingsutfører
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Godkjenn
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Overstyr
import no.nav.pensjonopptjening.godkjenning.bestilling.application.StandardBestillingsutfører
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Utfør
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.BestillingsloggRepository
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.SkrivekallJson
import no.nav.pensjonopptjening.godkjenning.bestilling.web.BestillingPresenter
import no.nav.pensjonopptjening.godkjenning.shared.config.Tidsregler
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Målkatalog
import no.nav.pensjonopptjening.godkjenning.shared.downstream.OmsorgKlient
import no.nav.pensjonopptjening.godkjenning.shared.downstream.PoppKlient
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import org.springframework.transaction.support.TransactionOperations
import tools.jackson.databind.ObjectMapper

@Configuration(proxyBeanMethods = false)
class Bestillingskonfigurasjon {
    @Bean
    fun skrivekallJson(objectMapper: ObjectMapper) = SkrivekallJson(objectMapper)

    @Bean
    fun bestillingRepository(jdbc: NamedParameterJdbcOperations, skrivekallJson: SkrivekallJson) =
        BestillingRepository(jdbc, skrivekallJson)

    @Bean
    fun bestillingsloggRepository(jdbc: NamedParameterJdbcOperations) = BestillingsloggRepository(jdbc)

    @Bean
    fun bestill(
        bestillinger: BestillingRepository,
        tidsregler: Tidsregler,
        meterRegistry: MeterRegistry,
        clock: Clock,
    ) = Bestill(bestillinger, tidsregler, meterRegistry, clock)

    @Bean
    fun godkjenn(
        bestillinger: BestillingRepository,
        bestillingslogg: BestillingsloggRepository,
        transactionOperations: TransactionOperations,
        clock: Clock,
    ) = Godkjenn(bestillinger, bestillingslogg, transactionOperations, clock)

    @Bean
    fun avvis(
        bestillinger: BestillingRepository,
        bestillingslogg: BestillingsloggRepository,
        transactionOperations: TransactionOperations,
        clock: Clock,
    ) = Avvis(bestillinger, bestillingslogg, transactionOperations, clock)

    @Bean
    fun bestillingsoppslag(bestillinger: BestillingRepository) = Bestillingsoppslag(bestillinger)

    @Bean
    fun bestillingPresenter(clock: Clock) = BestillingPresenter(clock)

    @Bean
    fun bestillingsutfører(poppKlient: PoppKlient, målkatalog: Målkatalog, omsorgKlient: OmsorgKlient): Bestillingsutfører =
        StandardBestillingsutfører(poppKlient, målkatalog, omsorgKlient)

    @Bean
    fun utfør(
        bestillinger: BestillingRepository,
        bestillingslogg: BestillingsloggRepository,
        utfører: Bestillingsutfører,
        transactionOperations: TransactionOperations,
        clock: Clock,
    ) = Utfør(bestillinger, bestillingslogg, utfører, transactionOperations, clock)

    @Bean
    fun overstyr(
        bestillinger: BestillingRepository,
        bestillingslogg: BestillingsloggRepository,
        utfører: Bestillingsutfører,
        transactionOperations: TransactionOperations,
        clock: Clock,
    ) = Overstyr(bestillinger, bestillingslogg, utfører, transactionOperations, clock)

    @Bean
    fun avstemming(
        bestillinger: BestillingRepository,
        bestillingslogg: BestillingsloggRepository,
        transactionOperations: TransactionOperations,
        clock: Clock,
    ) = Avstemming(bestillinger, bestillingslogg, transactionOperations, clock)
}
