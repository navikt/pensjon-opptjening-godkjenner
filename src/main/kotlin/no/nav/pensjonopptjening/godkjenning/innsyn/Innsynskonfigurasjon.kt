package no.nav.pensjonopptjening.godkjenning.innsyn

import no.nav.pensjonopptjening.godkjenning.innsyn.application.PolInnsynUttrekk
import no.nav.pensjonopptjening.godkjenning.innsyn.application.RegistrertIntensjon
import no.nav.pensjonopptjening.godkjenning.innsyn.persistence.InnsynsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.downstream.AfpKlient
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Målkatalog
import no.nav.pensjonopptjening.godkjenning.shared.downstream.PoppKlient
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations

@Configuration(proxyBeanMethods = false)
class Innsynskonfigurasjon {
    @Bean
    fun innsynsloggRepository(jdbc: NamedParameterJdbcOperations) = InnsynsloggRepository(jdbc)

    @Bean
    fun intensjonsregister(repository: InnsynsloggRepository): RegistrertIntensjon.Register =
        RegistrertIntensjon.Register(repository)

    @Bean
    fun polInnsynUttrekk(
        intensjonsregister: RegistrertIntensjon.Register,
        målkatalog: Målkatalog,
        poppKlient: PoppKlient,
        afpKlient: AfpKlient,
    ): PolInnsynUttrekk = PolInnsynUttrekk(intensjonsregister, målkatalog, poppKlient, afpKlient)
}
