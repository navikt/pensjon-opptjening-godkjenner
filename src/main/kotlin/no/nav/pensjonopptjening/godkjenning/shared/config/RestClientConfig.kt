package no.nav.pensjonopptjening.godkjenning.shared.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import org.springframework.web.util.DefaultUriBuilderFactory
import java.time.Duration

/** Gir nedstrømsklientene felles tidsavbrudd, så de ikke hver for seg må bestemme hvor lenge de venter på en tjeneste. */
@Configuration
class RestClientConfig {

    @Bean
    fun restClient(): RestClient {
        val factory = SimpleClientHttpRequestFactory().apply {
            setConnectTimeout(Duration.ofSeconds(5))
            setReadTimeout(Duration.ofSeconds(30))
        }
        val uriBuilderFactory = DefaultUriBuilderFactory().apply {
            encodingMode = DefaultUriBuilderFactory.EncodingMode.URI_COMPONENT
        }
        return RestClient.builder()
            .requestFactory(factory)
            .uriBuilderFactory(uriBuilderFactory)
            .build()
    }
}
