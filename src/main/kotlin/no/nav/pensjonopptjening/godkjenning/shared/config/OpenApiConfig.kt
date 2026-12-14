package no.nav.pensjonopptjening.godkjenning.shared.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springdoc.core.utils.SpringDocUtils
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {

    init {
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(Kaller::class.java, Opphav::class.java)
    }

    @Bean
    fun openApi(): OpenAPI {
        val bearerAuth = "bearerAuth"
        return OpenAPI()
            .info(Info().title("Godkjenner API"))
            .addSecurityItem(SecurityRequirement().addList(bearerAuth))
            .components(
                Components().addSecuritySchemes(
                    bearerAuth,
                    SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"),
                ),
            )
    }
}
