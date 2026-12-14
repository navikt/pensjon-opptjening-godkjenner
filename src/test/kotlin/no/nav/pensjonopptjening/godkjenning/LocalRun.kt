package no.nav.pensjonopptjening.godkjenning

import no.nav.pensjonopptjening.godkjenning.shared.security.testtoken
import no.nav.security.mock.oauth2.MockOAuth2Server
import no.nav.security.token.support.spring.test.MockOAuth2ServerAutoConfiguration
import org.springframework.beans.factory.getBean
import org.springframework.boot.builder.SpringApplicationBuilder

/**
 * Lar utviklere prøve Godkjenner-flyten lokalt med Flyway og PostgreSQL, uten å deploye appen.
 *
 * Appen kjører med samme tokenvalidering som i deploy. En lokal mock-OAuth2-server utsteder tokenene,
 * og ved oppstart skrives ett token for bestiller og ett for godkjenner til loggen.
 * Test-runtime brukes fordi Testcontainers og mock-OAuth2-serveren ikke ligger i produksjonsartefaktet.
 *
 * Kjør: ./gradlew runLocal
 * Sjekk: http://localhost:8081/actuator/health
 */
fun main(args: Array<String>) {
    val kontekst = SpringApplicationBuilder(Application::class.java, MockOAuth2ServerAutoConfiguration::class.java)
        .profiles("dev-gcp", "localrun")
        .run(*args)
    val oauth = kontekst.getBean<MockOAuth2Server>()
    println("Bestiller (Z990001): Bearer ${oauth.testtoken("Z990001")}")
    println("Godkjenner (Z990002): Bearer ${oauth.testtoken("Z990002")}")
}
