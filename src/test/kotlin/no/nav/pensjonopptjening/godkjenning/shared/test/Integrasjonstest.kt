package no.nav.pensjonopptjening.godkjenning.shared.test

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.options
import no.nav.security.token.support.spring.test.EnableMockOAuth2Server
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.util.TestPropertyValues
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ApplicationListener
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ContextConfiguration
import org.testcontainers.containers.PostgreSQLContainer

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnableMockOAuth2Server
@ContextConfiguration(initializers = [TestMiljøInitializer::class])
annotation class Integrasjonstest

object TestMiljø {
    val postgres: PostgreSQLContainer<*> by lazy {
        val startNanos = System.nanoTime()
        val container = PostgreSQLContainer("postgres:18")
            .withDatabaseName("godkjenner_test")
            .withUsername("test")
            .withPassword("test")
            .withReuse(true)
        container.start()
        val ms = (System.nanoTime() - startNanos) / 1_000_000
        println(
            "[TID] Testcontainers postgres:18 | oppstart=${ms}ms | reuse=true | container=${container.containerId.take(12)}",
        )
        container
    }

    val wireMock: WireMockServer by lazy {
        val server = WireMockServer(options().dynamicPort()).apply { start() }
        Runtime.getRuntime().addShutdownHook(
            Thread {
                if (server.isRunning) {
                    server.stop()
                }
            },
        )
        server
    }
}

class TestMiljøInitializer : ApplicationContextInitializer<ConfigurableApplicationContext> {
    override fun initialize(applicationContext: ConfigurableApplicationContext) {
        val pg = TestMiljø.postgres
        val wm = TestMiljø.wireMock
        TestPropertyValues.of(
            "spring.datasource.url=${pg.jdbcUrl}",
            "spring.datasource.username=${pg.username}",
            "spring.datasource.password=${pg.password}",
            "spring.datasource.driver-class-name=org.postgresql.Driver",
            "godkjenning.maal.popp.q2.url=${wm.baseUrl()}",
            "godkjenning.maal.afp.url=${wm.baseUrl()}",
        ).applyTo(applicationContext.environment)

        applicationContext.addApplicationListener(
            ApplicationListener<ApplicationReadyEvent> { event ->
                event.applicationContext.getBean(JdbcTemplate::class.java)
                    .execute("TRUNCATE TABLE innsynslogg, revisjonslogg, beslutning, bestilling")
            },
        )
    }
}
