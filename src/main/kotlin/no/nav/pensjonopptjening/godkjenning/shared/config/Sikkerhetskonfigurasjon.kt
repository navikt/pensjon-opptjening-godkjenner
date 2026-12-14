package no.nav.pensjonopptjening.godkjenning.shared.config

import no.nav.pensjonopptjening.godkjenning.shared.security.KallerArgumentResolver
import no.nav.pensjonopptjening.godkjenning.shared.security.Kallerkontekst
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

@Configuration(proxyBeanMethods = false)
class Sikkerhetskonfigurasjon {

    @Bean
    fun kallerArgumenter(kallerkontekst: Kallerkontekst): WebMvcConfigurer {
        val resolver = KallerArgumentResolver(kallerkontekst)
        return object : WebMvcConfigurer {
            override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
                resolvers.add(resolver)
            }
        }
    }
}
