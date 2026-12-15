package no.nav.pensjonopptjening.godkjenning

import jakarta.servlet.Filter
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import java.util.Collections
import no.nav.pensjonopptjening.godkjenning.shared.security.testtoken
import no.nav.security.mock.oauth2.MockOAuth2Server
import no.nav.security.token.support.core.JwtTokenConstants.TOKEN_VALIDATION_FILTER_ORDER_PROPERTY
import no.nav.security.token.support.spring.test.MockOAuth2ServerAutoConfiguration
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.core.Ordered

fun main() {
    SpringApplicationBuilder(Application::class.java, MockOAuth2ServerAutoConfiguration::class.java, LokalTestinnlogging::class.java)
        .profiles("dev-gcp", "localrun")
        .run("--server.address=127.0.0.1", "--server.port=8081", "--$TOKEN_VALIDATION_FILTER_ORDER_PROPERTY=${Ordered.HIGHEST_PRECEDENCE + 1}")
}

private class LokalTestinnlogging {
    @Bean
    fun lokaltTesttokenfilter(oauth: MockOAuth2Server): FilterRegistrationBean<Filter> =
        FilterRegistrationBean(Filter { request, response, chain ->
            val http = request as HttpServletRequest
            val authorization = "Authorization"
            if (http.getHeader(authorization) != null) {
                chain.doFilter(request, response)
            } else {
                val bearer = "Bearer ${oauth.testtoken("Z990001")}"
                val medTesttoken = object : HttpServletRequestWrapper(http) {
                    override fun getHeader(name: String): String? = if (name.equals(authorization, ignoreCase = true)) bearer else super.getHeader(name)

                    override fun getHeaders(name: String) = if (name.equals(authorization, ignoreCase = true)) Collections.enumeration(listOf(bearer)) else super.getHeaders(name)

                    override fun getHeaderNames() = Collections.enumeration(Collections.list(super.getHeaderNames()) + authorization)
                }
                chain.doFilter(medTesttoken, response)
            }
        }).apply { order = Ordered.HIGHEST_PRECEDENCE }
}
