package no.nav.pensjonopptjening.godkjenning

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ApplicationListener
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.Ordered
import org.springframework.test.context.TestContext
import org.springframework.test.context.TestExecutionListener

private object AktivTestklasse {
    @Volatile
    var navn: String = "ukjent"
}

class TestklasseSporing : TestExecutionListener, Ordered {
    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE

    override fun beforeTestClass(testContext: TestContext) {
        AktivTestklasse.navn = testContext.testClass.simpleName
    }
}

class KontekstTidsmaler : ApplicationContextInitializer<ConfigurableApplicationContext> {
    private data class TregBean(val navn: String, val ms: Long)

    override fun initialize(applicationContext: ConfigurableApplicationContext) {
        val kontekstNr = antallKontekster.incrementAndGet()
        val trigger = AktivTestklasse.navn
        val startNanos = System.nanoTime()
        val beanStartNanos = ConcurrentHashMap<String, Long>()
        val tregeBeans = CopyOnWriteArrayList<TregBean>()

        applicationContext.beanFactory.addBeanPostProcessor(
            object : BeanPostProcessor {
                override fun postProcessBeforeInitialization(bean: Any, beanName: String): Any {
                    beanStartNanos[beanName] = System.nanoTime()
                    return bean
                }

                override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
                    val startet = beanStartNanos.remove(beanName) ?: return bean
                    val varighetMs = (System.nanoTime() - startet) / 1_000_000
                    if (varighetMs >= TREG_BEAN_TERSKEL_MS) {
                        tregeBeans.add(TregBean(beanName, varighetMs))
                    }
                    return bean
                }
            },
        )

        applicationContext.addApplicationListener(
            ApplicationListener<ApplicationReadyEvent> { event ->
                val env = event.applicationContext.environment
                val totalMs = (System.nanoTime() - startNanos) / 1_000_000
                val bootMs = event.timeTaken?.toMillis() ?: totalMs
                val webModus = when {
                    event.applicationContext.javaClass.simpleName.contains("WebServer") -> "RANDOM_PORT"
                    event.applicationContext.javaClass.simpleName.contains("Web") -> "MOCK"
                    else -> "NONE"
                }
                val dbUrl = env.getProperty("spring.datasource.url") ?: "-"
                val profiler = env.activeProfiles.ifEmpty { env.defaultProfiles }.joinToString(",")
                val toppBeans = tregeBeans
                    .sortedByDescending { it.ms }
                    .take(5)
                    .joinToString(", ") { "${it.navn}=${it.ms}ms" }
                    .ifEmpty { "ingen >= ${TREG_BEAN_TERSKEL_MS}ms" }

                println(
                    "[TID] Spring-kontekst #$kontekstNr | trigger=$trigger | boot=${bootMs}ms (init=${totalMs}ms) | " +
                        "web=$webModus | profiler=[$profiler] | db=$dbUrl | trege beans: $toppBeans",
                )
            },
        )
    }

    private companion object {
        const val TREG_BEAN_TERSKEL_MS = 150L
        val antallKontekster = AtomicInteger(0)
    }
}
