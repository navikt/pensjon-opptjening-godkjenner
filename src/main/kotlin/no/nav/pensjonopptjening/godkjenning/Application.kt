package no.nav.pensjonopptjening.godkjenning

import java.io.File
import java.security.KeyStore
import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import org.springframework.boot.SpringBootVersion
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.boot.runApplication
import org.springframework.context.event.EventListener

fun main(args: Array<String>) {
    System.getenv("NAV_TRUSTSTORE_PATH")?.takeIf(String::isNotBlank)?.let(::konfigurerTruststore)
    runApplication<Application>(*args)
}

private fun konfigurerTruststore(sti: String) {
    val passord = requireNotNull(System.getenv("NAV_TRUSTSTORE_PASSWORD")) {
        "NAV_TRUSTSTORE_PASSWORD mangler for konfigurert truststore"
    }
    val truststore = KeyStore.getInstance(File(sti), passord.toCharArray())
    System.setProperty("javax.net.ssl.trustStore", sti)
    System.setProperty("javax.net.ssl.trustStoreType", truststore.type)
    System.setProperty("javax.net.ssl.trustStorePassword", passord)
}

@SpringBootApplication
class Application {

    private val log = AppLogger(Application::class)

    @EventListener(ApplicationReadyEvent::class)
    fun onStartup() {
        val javaVersion = System.getProperty("java.version")
        val vmName = System.getProperty("java.vm.name")
        log.info("Application startet — Java $javaVersion | JVM $vmName | Spring Boot ${SpringBootVersion.getVersion()}")
    }
}
