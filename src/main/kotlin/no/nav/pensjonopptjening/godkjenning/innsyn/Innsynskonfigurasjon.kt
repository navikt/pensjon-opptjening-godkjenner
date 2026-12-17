package no.nav.pensjonopptjening.godkjenning.innsyn

import no.nav.pensjonopptjening.godkjenning.innsyn.application.PolInnsynUttrekk
import no.nav.pensjonopptjening.godkjenning.innsyn.application.PoppInnsynUtfører
import no.nav.pensjonopptjening.godkjenning.innsyn.persistence.InnsynsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.downstream.AfpKlient
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Målkatalog
import no.nav.pensjonopptjening.godkjenning.shared.downstream.PoppKlient
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import tools.jackson.databind.ObjectMapper

@Configuration(proxyBeanMethods = false)
class Innsynskonfigurasjon {
    @Bean
    fun innsynsloggRepository(jdbc: NamedParameterJdbcOperations, objectMapper: ObjectMapper) =
        InnsynsloggRepository(jdbc, objectMapper)

    @Bean
    fun polInnsynUttrekk(
        innsynsloggRepository: InnsynsloggRepository,
        målkatalog: Målkatalog,
        poppKlient: PoppKlient,
        afpKlient: AfpKlient,
    ): PolInnsynUttrekk = PolInnsynUttrekk(innsynsloggRepository, målkatalog, poppKlient, afpKlient)

    @Bean
    fun poppInnsynUtfører(
        innsynsloggRepository: InnsynsloggRepository,
        målkatalog: Målkatalog,
        poppKlient: PoppKlient,
    ): PoppInnsynUtfører = PoppInnsynUtfører(innsynsloggRepository, målkatalog, poppKlient)
}
