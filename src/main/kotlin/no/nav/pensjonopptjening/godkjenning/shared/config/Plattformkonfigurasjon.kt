package no.nav.pensjonopptjening.godkjenning.shared.config

import no.nav.pensjonopptjening.godkjenning.shared.downstream.AfpKlient
import no.nav.pensjonopptjening.godkjenning.shared.downstream.AzureTokenkilde
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Målkatalog
import no.nav.pensjonopptjening.godkjenning.shared.downstream.OmsorgKlient
import no.nav.pensjonopptjening.godkjenning.shared.downstream.PoppKlient
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Tokenkilde
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.security.Kallerkontekst
import no.nav.security.token.support.client.core.OAuth2CacheFactory
import no.nav.security.token.support.client.core.context.JwtBearerTokenResolver
import no.nav.security.token.support.client.core.oauth2.ClientCredentialsTokenClient
import no.nav.security.token.support.client.core.oauth2.OAuth2AccessTokenService
import no.nav.security.token.support.client.core.oauth2.OnBehalfOfTokenClient
import no.nav.security.token.support.client.core.oauth2.TokenExchangeClient
import no.nav.security.token.support.client.spring.oauth2.DefaultOAuth2HttpClient
import no.nav.security.token.support.spring.SpringTokenValidationContextHolder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import tools.jackson.databind.ObjectMapper
import java.net.URI
import java.time.Duration

/** Samler tverrgående miljøoppsett, utgående klienter og Azure-tokenoppsett for appen. */
@Configuration(proxyBeanMethods = false)
class Plattformkonfigurasjon {
    @Bean
    fun poppKlient(tokenkilde: Tokenkilde, restClient: RestClient, objectMapper: ObjectMapper) =
        PoppKlient(tokenkilde, restClient, objectMapper)

    @Bean
    fun afpKlient(tokenkilde: Tokenkilde, restClient: RestClient, objectMapper: ObjectMapper): AfpKlient {
        val afpRestClient = restClient.mutate()
            .requestFactory(SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(Duration.ofSeconds(5))
                setReadTimeout(Duration.ofSeconds(60))
            })
            .build()
        return AfpKlient(tokenkilde, afpRestClient, objectMapper)
    }

    @Bean
    fun omsorgKlient(tokenkilde: Tokenkilde, restClient: RestClient) = OmsorgKlient(tokenkilde, restClient)

    @Bean
    fun miljøoppsett(environment: Environment): Miljøoppsett =
        Miljøoppsett.fra(environment::getProperty, environment.activeProfiles.ifEmpty { environment.defaultProfiles }.toSet())

    @Bean
    fun målkatalog(miljøoppsett: Miljøoppsett): Målkatalog = miljøoppsett.målkatalog

    @Configuration(proxyBeanMethods = false)
    class Azure {
        @Bean
        fun kallerkontekst(miljøoppsett: Miljøoppsett): Kallerkontekst =
            Kallerkontekst(miljøoppsett.kallerkatalog)

        @Bean
        fun tokenkilde(environment: Environment): Tokenkilde {
            val klientId = requireNotNull(KlientId.fraClaim(environment.getRequiredProperty("AZURE_APP_CLIENT_ID"))) {
                "AZURE_APP_CLIENT_ID må være en gyldig UUID"
            }
            val httpClient = DefaultOAuth2HttpClient()
            val tokenContext = SpringTokenValidationContextHolder()
            val innkommendeToken = JwtBearerTokenResolver { tokenContext.getTokenValidationContext().firstValidToken?.encodedToken }
            val tokenService = OAuth2AccessTokenService(
                innkommendeToken,
                OnBehalfOfTokenClient(httpClient),
                ClientCredentialsTokenClient(httpClient),
                TokenExchangeClient(httpClient),
                OAuth2CacheFactory.accessTokenResponseCache(TOKEN_CACHE_STORRELSE, TOKEN_CACHE_SKEW_SEKUNDER),
                OAuth2CacheFactory.accessTokenResponseCache(TOKEN_CACHE_STORRELSE, TOKEN_CACHE_SKEW_SEKUNDER),
                OAuth2CacheFactory.accessTokenResponseCache(TOKEN_CACHE_STORRELSE, TOKEN_CACHE_SKEW_SEKUNDER),
            )
            return AzureTokenkilde(
                klientId = klientId,
                klienthemmelighet = environment.getRequiredProperty("AZURE_APP_CLIENT_SECRET"),
                tokenEndepunkt = URI(environment.getRequiredProperty("AZURE_OPENID_CONFIG_TOKEN_ENDPOINT")),
                tokenService = tokenService,
            )
        }

        private companion object {
            const val TOKEN_CACHE_STORRELSE = 1000L
            const val TOKEN_CACHE_SKEW_SEKUNDER = 10L
        }
    }
}
