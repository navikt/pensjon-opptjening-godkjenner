package no.nav.pensjonopptjening.godkjenning.shared.config

import jakarta.servlet.Filter
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class WebFilterConfig {

    @Bean
    fun requestIdMdcFilter(): FilterRegistrationBean<Filter> {
        return FilterRegistrationBean<Filter>(RequestIdMdcFilter()).apply {
            setName("requestIdMdcFilter")
            order = 1
        }
    }
}
